package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class CrownCapturePlanTest {
    @Test fun inclusiveStartsAndExclusiveEnds() {
        val times = listOf(-1L, 0, 2999, 3000, 3999, 4000, 6999, 7000, 9999, 10000, 12999, 13000, 17999, 18000)
        assertEquals(listOf(0, 0, 0, 1, 1, 0, 0, 2, 2, 0, 0, 3, 3, 0), times.map(CrownCapturePlan::roundAt))
    }

    @Test fun promptsMatchEntireWindowsAndPrep() {
        var t = 0L
        for (round in 1..3) {
            assertEquals(round, CrownCapturePlan.promptRound(t))
            t += 3000
            assertEquals(t, CrownCapturePlan.startMs(round))
            t += CrownCapturePlan.durationMs(round)
            assertEquals(round, CrownCapturePlan.promptRound(t - 1))
        }
        assertEquals(CrownCapturePlan.END_MS, t)
    }
}
