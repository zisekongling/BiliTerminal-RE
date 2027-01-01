package com.RobinNotBad.BiliClient.service

import com.RobinNotBad.BiliClient.service.DownloadBatchCoordinator.Finish
import com.RobinNotBad.BiliClient.service.DownloadBatchCoordinator.Result
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadBatchCoordinatorTest {
    private val batches = DownloadBatchCoordinator(Any())

    @Test
    fun 最后一次查空后入队_同一批次重查且只收尾一次() {
        assertTrue(batches.requestStart())
        val batch = batches.begin(1)!!
        val queue = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val empty = CountDownLatch(1)
        val enqueued = CountDownLatch(1)
        val worker = java.util.concurrent.FutureTask {
            val processed = mutableListOf<Int>()
            do {
                while (true) processed.add(queue.poll() ?: break)
                empty.countDown()
                check(enqueued.await(5, TimeUnit.SECONDS))
                val finish = batches.finish(batch, Result.DRAINED)
            } while (finish == Finish.RECHECK)
            processed
        }
        Thread(worker).start()
        try {
            assertTrue(empty.await(5, TimeUnit.SECONDS))
            queue.add(101)
            assertFalse(batches.requestStart())
            queue.add(102)
            assertFalse(batches.requestStart())
        } finally {
            enqueued.countDown()
        }
        assertEquals(listOf(101, 102), worker.get(5, TimeUnit.SECONDS))
        assertFalse(batches.started)
        assertEquals(Finish.STALE, batches.finish(batch, Result.DRAINED))
    }

    @Test
    fun 退出后新启动_旧销毁既不能吞掉待投递请求也不能停止新批次() {
        assertTrue(batches.requestStart())
        val old = batches.begin(7)!!
        assertEquals(Finish.STOP, batches.finish(old, Result.DRAINED))
        assertTrue(batches.requestStart())
        assertFalse(batches.destroy(old))
        assertTrue(batches.started)
        val next = batches.begin(8)!!
        assertFalse(batches.destroy(old))
        assertEquals(Finish.STALE, batches.finish(old, Result.FAILED))
        assertEquals(7, old.startId)
        assertTrue(batches.started)
        assertEquals(Finish.STOP, batches.finish(next, Result.DRAINED))
        assertEquals(8, next.startId)
    }

    @Test
    fun 重复投递只重查一次并用最新启动号停止() {
        assertTrue(batches.requestStart())
        val batch = batches.begin(5)!!
        assertNull(batches.begin(6))
        assertNull(batches.begin(7))
        assertEquals(Finish.RECHECK, batches.finish(batch, Result.DRAINED))
        assertTrue(batches.started)
        assertEquals(Finish.STOP, batches.finish(batch, Result.DRAINED))
        assertEquals(7, batch.startId)
        assertFalse(batches.started)
    }

    @Test
    fun 粘性重建查空时有入队则重查_无唤醒则直接退出() {
        val idle = batches.begin(1)!!
        assertEquals(Finish.STOP, batches.finish(idle, Result.STICKY_EMPTY))
        val waking = batches.begin(2)!!
        assertFalse(batches.requestStart())
        assertEquals(Finish.RECHECK, batches.finish(waking, Result.STICKY_EMPTY))
        assertEquals(Finish.STOP, batches.finish(waking, Result.DRAINED))
    }

    @Test
    fun 串行遇错或异常不因之前的唤醒而自动续跑() {
        for (end in listOf(Result.HALTED, Result.FAILED)) {
            assertTrue(batches.requestStart())
            val batch = batches.begin(1)!!
            assertFalse(batches.requestStart())
            assertEquals(Finish.STOP, batches.finish(batch, end))
            assertFalse(batches.started)
        }
    }

    @Test
    fun 主动中断仅清理当前批次且迟到的查空回调无效() {
        val batch = batches.begin(1)!!
        assertFalse(batches.requestStart())
        assertTrue(batches.destroy(batch))
        assertFalse(batches.started)
        assertFalse(batches.destroy(batch))
        assertEquals(Finish.STALE, batches.finish(batch, Result.DRAINED))
        assertTrue(batches.requestStart())
    }
}
