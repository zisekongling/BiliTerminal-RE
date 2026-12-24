package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashAudioFollowerTest {
    @Test
    fun singleLateFrameAndInvalidClocksDoNotSlowPlayback() {
        val follower = DashAudioFollower()
        for (diff in listOf(-0.12f, -0.03f, -0.12f, Float.NaN, -0.12f, Float.NEGATIVE_INFINITY, 0.12f)) {
            assertEquals(1f, follower.update(diff), 0f)
        }
    }

    @Test
    fun persistentLagIsBoundedAndRecoversAtNormalSpeed() {
        val follower = DashAudioFollower()
        assertEquals(1f, follower.update(-0.080f), 0f)
        assertEquals(0.98f, follower.update(-0.080f), 0f)
        repeat(8) { follower.update(-3.378f) }
        assertEquals(0.90f, follower.rate, 0f)
        assertEquals(0.92f, follower.update(0.030f), 0f)
        assertEquals(1f, follower.update(-0.010f), 0f)
        assertEquals(1f, follower.update(-0.100f), 0f)
    }

    @Test
    fun resetDiscardsHistoryWhenSeekingOrSwitchingSpeed() {
        val follower = DashAudioFollower()
        repeat(2) { follower.update(-0.1f) }
        follower.reset()
        assertEquals(1f, follower.rate, 0f)
        assertEquals(1f, follower.update(-0.1f), 0f)
    }

    @Test
    fun sustainedVideoDeficitDoesNotAccumulateSecondsOfLag() {
        val follower = DashAudioFollower()
        var diff = 0f
        // 每秒画面仅推进 953ms，以进度循环的 250ms 为一拍。
        repeat(72 * 4) {
            diff += (0.953f - follower.update(diff)) * 0.25f
            assertTrue(diff > -0.1f)
        }
        assertTrue(diff in -0.065f..0f)
    }
}
