package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerTimelineTouchTest {
    @Test fun paddedPortraitAndWideUnpaddedTracksFollowTouch() {
        // 窗口留白不属于局部坐标，非对称内边距则不属于轨道。
        for ((width, left, right) in listOf(Triple(240, 11, 29), Triple(240, 0, 0), Triple(640, 20, 20))) {
            for (percent in listOf(0, 10, 50, 75, 100)) {
                val x = left + (width - left - right) * percent / 100f
                assertEquals(percent * 1000, PlayerTimelineTouch.valueAt(x, width, left, right, 100_000))
            }
            assertEquals(0, PlayerTimelineTouch.valueAt(-10f, width, left, right, 100_000))
            assertEquals(100_000, PlayerTimelineTouch.valueAt(width + 10f, width, left, right, 100_000))
        }
    }

    @Test fun unpaddedTrackCanReachEndAtLastTouchablePixel() {
        assertEquals(100_000, PlayerTimelineTouch.valueAt(239f, 240, 0, 0, 100_000))
    }

    @Test fun invalidTrackCannotSeek() {
        assertNull(PlayerTimelineTouch.valueAt(10f, 24, 14, 14, 30))
        assertNull(PlayerTimelineTouch.valueAt(10f, 240, 14, 14, 0))
        assertNull(PlayerTimelineTouch.valueAt(Float.NaN, 240, 14, 14, 30))
    }
}
