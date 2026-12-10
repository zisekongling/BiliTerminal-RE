package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 横划浮层里「当前播放位置」竖线的偏移换算。 */
class SwipeSeekPlayheadPolicyTest {

    private val track = 120
    private val marker = 3

    @Test
    fun unknownDuration_hidesMarker() {
        assertNull(SwipeSeekPlayheadPolicy.offsetX(0L, 0L, track, marker))
        assertNull(SwipeSeekPlayheadPolicy.offsetX(5_000L, -1L, track, marker))
    }

    @Test
    fun invalidWidths_hidesMarker() {
        assertNull(SwipeSeekPlayheadPolicy.offsetX(5_000L, 60_000L, 0, marker))
        assertNull(SwipeSeekPlayheadPolicy.offsetX(5_000L, 60_000L, track, 0))
    }

    @Test
    fun positionAtStart_sitsAtLeftEdge() {
        assertEquals(0f, SwipeSeekPlayheadPolicy.offsetX(0L, 60_000L, track, marker)!!, 0.001f)
    }

    @Test
    fun positionAtEnd_sitsAtRightEdge() {
        val expected = (track - marker).toFloat()
        assertEquals(expected, SwipeSeekPlayheadPolicy.offsetX(60_000L, 60_000L, track, marker)!!, 0.001f)
    }

    @Test
    fun middle_centresMarkerOnPosition() {
        // 50% → 轨道中心 60px，竖线以中心对位，左边缘 60 - 1.5 = 58.5px
        assertEquals(58.5f, SwipeSeekPlayheadPolicy.offsetX(30_000L, 60_000L, track, marker)!!, 0.001f)
    }

    @Test
    fun outOfRangePositions_clampInsideTrack() {
        assertEquals(0f, SwipeSeekPlayheadPolicy.offsetX(-2_000L, 60_000L, track, marker)!!, 0.001f)
        val expected = (track - marker).toFloat()
        assertEquals(expected, SwipeSeekPlayheadPolicy.offsetX(90_000L, 60_000L, track, marker)!!, 0.001f)
    }

    @Test
    fun markerWiderThanTrack_doesNotCrash() {
        assertEquals(0f, SwipeSeekPlayheadPolicy.offsetX(30_000L, 60_000L, 2, 3)!!, 0.001f)
    }
}
