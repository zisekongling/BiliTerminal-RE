package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.*
import org.junit.Test

class SerialPageRunnerTest {
    @Test fun deferredTransferUsesOneRouteAndSwitchesOnRetry() {
        val urls = listOf("主", "备")
        val budget = DownloadReconnectBudget(maxReconnects = 0)
        assertEquals(listOf("主"), budget.candidates(urls))
        assertFalse(budget.canReconnect(true, DownloadPathSpec.ERR_NETWORK, 503))
        budget.retryPage = true
        assertEquals(listOf("备"), budget.candidates(urls))
        assertEquals(listOf("主"), budget.candidates(urls.take(1)))
        assertEquals(urls, DownloadReconnectBudget().candidates(urls))
    }

    @Test fun deferredPagesGetOneMoreTurnEvenWhenSeveralStillFail() {
        val queue = mutableListOf(1L, 2L, 3L, 4L)
        val hits = mutableListOf<Long>()
        val retries = SerialPageRunner.Retries()
        val result = SerialPageRunner.run(queue.first(), { true }, { cid ->
            if (retries.failure(cid) != null) false else {
                hits.add(cid)
                cid == 2L || (cid == 3L && hits.count { it == cid } == 2)
            }
        }, {
            queue.removeAt(0)
            SerialPageRunner.Next.Page(queue.first())
        }, { cid ->
            if (retries.failure(cid) != null) null else {
                retries.defer(cid, "失败$cid")
                queue.add(queue.removeAt(0))
                SerialPageRunner.Next.Page(queue.first())
            }
        })
        assertEquals(SerialPageRunner.Result.FAILED, result)
        assertEquals(listOf(1L, 2L, 3L, 4L, 1L, 3L, 4L), hits)
        assertEquals(listOf(1L, 4L), queue)
        assertEquals("失败1", retries.failure(queue.first()))
    }

    @Test fun cancelledPreparationCannotSubmitOverReplacement() {
        val first = SerialPagePreparation.begin(8, "甲", "", "准备")!!
        assertNull(SerialPagePreparation.begin(8, "乙", "", "准备"))
        assertTrue(SerialPagePreparation.remove(first))
        val second = SerialPagePreparation.begin(8, "乙", "", "准备")!!
        assertFalse(SerialPagePreparation.active(first))
        assertTrue(runCatching { SerialPagePreparation.submit(first) { 1 } }.isFailure)
        assertEquals(2, SerialPagePreparation.submit(second) { 2 })
        assertFalse(SerialPagePreparation.active(second))
    }

    @Test fun largePlanDownloadsOneAtATimeAndCompletesOnce() {
        var cursor = 0
        var transfers = 0
        val result = SerialPageRunner.run(0, { true }, { ++transfers; assertEquals(it, cursor); true }, {
            cursor++
            if (cursor == 360) SerialPageRunner.Next.Done else SerialPageRunner.Next.Page(cursor)
        })
        assertEquals(360, transfers)
        assertEquals(360, cursor)
        assertEquals(SerialPageRunner.Result.COMPLETE, result)
    }

    @Test fun failuresDoNotAdvanceAndRetryStartsAtDurableCursor() {
        val hits = mutableListOf<Int>()
        var cursor = 0
        var fail = true
        fun run() = SerialPageRunner.run(cursor, { true }, { hits.add(it); !fail || it != 1 }, {
            cursor++
            if (cursor == 3) SerialPageRunner.Next.Done else SerialPageRunner.Next.Page(cursor)
        })
        assertEquals(SerialPageRunner.Result.FAILED, run())
        assertEquals(1, cursor)
        fail = false
        assertEquals(SerialPageRunner.Result.COMPLETE, run())
        assertEquals(listOf(0, 1, 1, 2), hits)
    }

    @Test fun pauseOnFinishedPageDoesNotStartNextTransfer() {
        var active = true
        val hits = mutableListOf<Int>()
        val result = SerialPageRunner.run(0, { active }, { hits.add(it); active = false; true }, {
            SerialPageRunner.Next.Page(it+1)
        })
        assertEquals(SerialPageRunner.Result.STOPPED, result)
        assertEquals(listOf(0), hits)
    }

    @Test fun cancelledOrDetachedTaskCannotScheduleAnotherPage() {
        var transfers = 0
        assertEquals(SerialPageRunner.Result.STOPPED, SerialPageRunner.run(1, { true },
            { transfers++; true }, { SerialPageRunner.Next.Stopped }))
        assertEquals(1, transfers)
        assertEquals(SerialPageRunner.Result.STOPPED, SerialPageRunner.run(1, { false },
            { fail("Unexpected transfer"); false }, { error("Unexpected commit") }))
    }
}
