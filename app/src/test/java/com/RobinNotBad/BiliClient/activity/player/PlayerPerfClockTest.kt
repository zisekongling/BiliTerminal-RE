package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerPerfClockTest {
    private val clock = PlayerPerfClock()
    private val first = PlayerPerfClock.Interval()

    @Test fun onlyAdvancingVodSamplesCount() {
        assertNull(clock.record(1000, 0, 20, "1×", false))
        assertEquals(first, clock.record(2000, 100, 50, "1×", false))
        assertNull(clock.record(2100, 200, 60, "1×", false))
        assertEquals(PlayerPerfClock.Interval(1000, 950, 120f), clock.record(3000, 1050, 1250, "1×", false))
        assertNull(clock.record(4000, 1050, 1400, "1×", false))
        assertNull(clock.record(5000, 1050, 1500, "1×", false))
        assertEquals(first, clock.record(6000, 2050, 2400, "1×", false))
    }

    @Test fun pauseSeekAndSpeedChangesSplitIntervals() {
        clock.record(1000, 100, 50, "1×", false)
        clock.reset()
        assertEquals(first, clock.record(2000, 800, 920, "1×", false))
        assertEquals(first, clock.record(3000, 1900, 1800, "2×", false))
        assertEquals(PlayerPerfClock.Interval(1000, 2000, 100f), clock.record(4000, 3900, 2800, "2×", false))
        assertEquals(first, clock.record(5000, 800, 3900, "2×", false))
        clock.reset()
        assertEquals(first, clock.record(6000, 95000, 4500, "2×", false))
    }

    @Test fun liveCanReportFramesWithoutAPlaybackPosition() {
        assertEquals(first, clock.record(1000, 0, 50, "直播", true))
        assertEquals(PlayerPerfClock.Interval(1000, 0, 60f), clock.record(2000, 0, 650, "直播", true))
    }
}
