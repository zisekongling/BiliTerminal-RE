package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ShortVideoCodecFallbackPolicy] 的单测：反馈 #454 的「短视频跟随解码设置 + 硬解失败回落一次」。
 */
class ShortVideoCodecFallbackPolicyTest {

    @Test
    fun hardwareIsRequestedOnlyWhenUserWantsItAndNotFallenBack() {
        assertTrue(ShortVideoCodecFallbackPolicy.useHardware(true, false))
        assertFalse(ShortVideoCodecFallbackPolicy.useHardware(true, true))
        assertFalse(ShortVideoCodecFallbackPolicy.useHardware(false, false))
    }

    @Test
    fun fallbackNeedsAllThreeConditions() {
        assertTrue(ShortVideoCodecFallbackPolicy.shouldFallback(false, true, PlayerErrorPolicy.WHAT_UNKNOWN))
        // 已经回退过一次：不再回退，否则软解也失败时会无限重建
        assertFalse(ShortVideoCodecFallbackPolicy.shouldFallback(true, true, PlayerErrorPolicy.WHAT_UNKNOWN))
        // 用户本来选的就是软解：没有「硬解失败」可言
        assertFalse(ShortVideoCodecFallbackPolicy.shouldFallback(false, false, PlayerErrorPolicy.WHAT_UNKNOWN))
    }

    @Test
    fun onlyUnknownMediaErrorTriggersFallback() {
        // -1010（解码器吃不下这条流）之类不属于「硬解起播失败」，按原有错误处理走
        assertFalse(ShortVideoCodecFallbackPolicy.shouldFallback(false, true, -1010))
        assertFalse(ShortVideoCodecFallbackPolicy.shouldFallback(false, true, 100))
    }
}
