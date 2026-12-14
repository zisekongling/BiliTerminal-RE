package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.player.PlayerVolumePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioVolumeBoostPolicyTest {

    @Test
    fun `100 及以下不放大`() {
        assertEquals(0, AudioVolumeBoostPolicy.boostMillibels(0))
        assertEquals(0, AudioVolumeBoostPolicy.boostMillibels(30))
        assertEquals(0, AudioVolumeBoostPolicy.boostMillibels(100))
        assertEquals(0, AudioVolumeBoostPolicy.boostMillibels(-20))
    }

    @Test
    fun `放大档换算成毫贝`() {
        assertEquals(3500, AudioVolumeBoostPolicy.boostMillibels(150))
        assertEquals(1750, AudioVolumeBoostPolicy.boostMillibels(125))
        assertEquals(700, AudioVolumeBoostPolicy.boostMillibels(110))
        // 越界值先钳到上限再换算
        assertEquals(3500, AudioVolumeBoostPolicy.boostMillibels(999))
    }

    @Test
    fun `放大随档位单调递增`() {
        var last = 0
        for (percent in 100..150) {
            val boost = AudioVolumeBoostPolicy.boostMillibels(percent)
            assertTrue("percent=$percent boost=$boost", boost >= last)
            last = boost
        }
        assertEquals(AudioVolumeBoostPolicy.MAX_BOOST_MILLIBELS, last)
    }

    @Test
    fun `钳制范围`() {
        assertEquals(0, AudioVolumeBoostPolicy.clampPercent(-5))
        assertEquals(75, AudioVolumeBoostPolicy.clampPercent(75))
        assertEquals(150, AudioVolumeBoostPolicy.clampPercent(150))
        assertEquals(150, AudioVolumeBoostPolicy.clampPercent(1000))
    }

    @Test
    fun `不放大上限与播放器内核一致`() {
        assertEquals(PlayerVolumePolicy.MAX_PERCENT, AudioVolumeBoostPolicy.BASE_PERCENT)
        // 内核只吃 0~100：放大档喂给它必须被钳回满格，而不是变成更大的增益
        assertEquals(1f, PlayerVolumePolicy.percentToGain(125), 0.0001f)
        assertEquals(1f, PlayerVolumePolicy.percentToGain(150), 0.0001f)
    }
}
