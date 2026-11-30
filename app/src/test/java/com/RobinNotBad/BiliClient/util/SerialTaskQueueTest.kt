package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** [SerialTaskQueue] 的纯 JVM 调度测试，不依赖 Android 或真实缓存目录。 */
class SerialTaskQueueTest {
    /** 手动执行器：先检查排队行为，再由用例决定何时开始 drain。 */
    private class ManualExecutor : Executor {
        val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }
        fun drain() {
            assertEquals("队列空闲时不应重复提交 drain", 1, tasks.size)
            tasks.removeFirst().run()
        }
    }

    @Test
    fun `普通任务按提交顺序串行执行`() {
        val executor = ManualExecutor()
        val queue = SerialTaskQueue(executor)
        val calls = mutableListOf<String>()

        queue.execute { calls.add("扫描") }
        queue.execute { calls.add("删除") }
        queue.execute { calls.add("重扫") }

        assertEquals(1, executor.tasks.size)
        assertTrue(calls.isEmpty())
        executor.drain()
        assertEquals(listOf("扫描", "删除", "重扫"), calls)
        assertTrue(executor.tasks.isEmpty())
    }

    @Test
    fun `同步执行器下任务内追加不会嵌套执行`() {
        val queue = SerialTaskQueue(Executor(Runnable::run))
        val calls = mutableListOf<String>()
        queue.execute {
            calls.add("外层开始")
            queue.execute { calls.add("内层") }
            calls.add("外层结束")
        }

        assertEquals(listOf("外层开始", "外层结束", "内层"), calls)
    }

    @Test
    fun `待执行刷新合并且保留最后一次请求`() {
        val executor = ManualExecutor()
        val queue = SerialTaskQueue(executor)
        val calls = mutableListOf<String>()

        queue.refresh { calls.add("旧扫描") }
        queue.refresh { calls.add("新扫描") }
        queue.execute { calls.add("删除") }
        executor.drain()

        assertEquals(listOf("新扫描", "删除"), calls)
    }

    @Test
    fun `运行中的刷新之后最多补扫一次`() {
        val executor = ManualExecutor()
        val queue = SerialTaskQueue(executor)
        var scans = 0
        queue.refresh { scans++ }
        executor.drain()
        queue.refresh { scans++ }
        queue.refresh { scans++ }

        assertEquals(1, scans)
        assertEquals(1, executor.tasks.size)
        executor.drain()
        assertEquals(2, scans)
        assertTrue(executor.tasks.isEmpty())
    }

    @Test
    fun `关闭后保留已入队删除并丢弃未开始刷新`() {
        val executor = ManualExecutor()
        val queue = SerialTaskQueue(executor)
        val calls = mutableListOf<String>()
        queue.execute { calls.add("首载") }
        queue.execute { calls.add("删除") }
        queue.refresh { calls.add("冗余重扫") }

        queue.close()
        queue.close()
        assertFalse(queue.execute { calls.add("关闭后删除") })
        assertFalse(queue.refresh { calls.add("关闭后刷新") })
        executor.drain()

        assertEquals(listOf("首载", "删除"), calls)
    }

    @Test
    fun `运行中关闭仍执行完当前任务和后续普通任务`() {
        val executor = ManualExecutor()
        val queue = SerialTaskQueue(executor)
        val calls = mutableListOf<String>()
        queue.execute {
            calls.add("开始删除")
            queue.close()
            calls.add("完成删除")
        }
        queue.execute { calls.add("后续操作") }
        executor.drain()

        assertEquals(listOf("开始删除", "完成删除", "后续操作"), calls)
    }

    @Test
    fun `任务异常不阻断后续删除`() {
        val errors = mutableListOf<String>()
        val queue = SerialTaskQueue(Executor(Runnable::run)) { errors.add(it.message.orEmpty()) }
        val calls = mutableListOf<String>()
        queue.execute {
            calls.add("扫描")
            throw IllegalStateException("扫描失败")
        }
        queue.execute { calls.add("删除") }

        assertEquals(listOf("扫描", "删除"), calls)
        assertEquals(listOf("扫描失败"), errors)
    }

    @Test
    fun `错误回调异常也不阻断后续删除`() {
        val queue = SerialTaskQueue(Executor(Runnable::run)) { throw IllegalStateException("日志失败") }
        val calls = mutableListOf<String>()
        queue.execute {
            calls.add("扫描")
            throw IllegalStateException("扫描失败")
        }
        queue.execute { calls.add("删除") }

        assertEquals(listOf("扫描", "删除"), calls)
    }

    @Test
    fun `真实线程执行时并发数不超过一`() {
        val active = AtomicInteger()
        val maxActive = AtomicInteger()
        val finished = CountDownLatch(2)
        val queue = SerialTaskQueue(Executor { task -> Thread(task).start() })
        repeat(2) {
            queue.execute {
                val now = active.incrementAndGet()
                maxActive.accumulateAndGet(now, ::maxOf)
                Thread.sleep(30)
                active.decrementAndGet()
                finished.countDown()
            }
        }

        assertTrue("后台任务未在限定时间内结束", finished.await(3, TimeUnit.SECONDS))
        assertEquals(1, maxActive.get())
        queue.close()
    }
}
