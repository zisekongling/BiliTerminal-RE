package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外挂音轨倍速能力的版本判据：API 23 才有 PlaybackParams.setSpeed，低于它必须继续锁 1x。
 */
class PlayerExternalAudioSpeedPolicyTest {

    @Test
    fun `Android 6_0 及以上支持外挂音轨倍速`() {
        assertTrue(PlayerExternalAudioSpeedPolicy.supportsPlaybackParams(23))
        assertTrue(PlayerExternalAudioSpeedPolicy.supportsPlaybackParams(34))
    }

    @Test
    fun `Android 6_0 以下不支持外挂音轨倍速`() {
        assertFalse(PlayerExternalAudioSpeedPolicy.supportsPlaybackParams(19))
        assertFalse(PlayerExternalAudioSpeedPolicy.supportsPlaybackParams(22))
    }
}
