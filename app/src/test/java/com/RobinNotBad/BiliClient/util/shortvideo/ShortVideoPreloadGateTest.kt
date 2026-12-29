package com.RobinNotBad.BiliClient.util.shortvideo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 预取闸门：滑动后等当前条真正出帧才放行一次下一条的取流预取。 */
class ShortVideoPreloadGateTest {

    @Test
    fun initialWaitsForFirstFrame() {
        val gate = ShortVideoPreloadGate()
        assertFalse(gate.canPreloadOnLoad())
        assertTrue(gate.onPlaybackStarted())
        assertFalse(gate.onPlaybackStarted())
        assertTrue(gate.canPreloadOnLoad())
    }

    @Test
    fun swipeRearmsUntilNextFirstFrame() {
        val gate = ShortVideoPreloadGate()
        assertTrue(gate.onPlaybackStarted())
        gate.onSwipeToIndex()
        assertFalse(gate.canPreloadOnLoad())
        assertTrue(gate.onPlaybackStarted())
        assertFalse(gate.onPlaybackStarted())
    }

    @Test
    fun rapidSwipeStaysArmed() {
        val gate = ShortVideoPreloadGate()
        assertTrue(gate.onPlaybackStarted())
        gate.onSwipeToIndex()
        gate.onSwipeToIndex()
        assertFalse(gate.canPreloadOnLoad())
        assertTrue(gate.onPlaybackStarted())
        assertTrue(gate.canPreloadOnLoad())
    }
}
