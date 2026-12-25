package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.*
import org.junit.Test

class SerialPageRunnerTest {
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
