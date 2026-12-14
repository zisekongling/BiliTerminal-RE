package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 表情动图准入判定（26.11.28，反馈 #212）。 */
class EmoteAnimationPolicyTest {

    @Test
    fun animatesWhenEverythingAllows() {
        assertTrue(EmoteAnimationPolicy.shouldAnimate(28, true, 2048L))
        assertTrue(EmoteAnimationPolicy.shouldAnimate(34, true, EmoteAnimationPolicy.MAX_BYTES))
    }

    @Test
    fun switchOffAlwaysStatic() {
        assertFalse(EmoteAnimationPolicy.shouldAnimate(34, false, 2048L))
        assertFalse(EmoteAnimationPolicy.shouldAnimate(34, false, 0L))
    }

    @Test
    fun oldSystemAlwaysStatic() {
        // 27 及以下没有 ImageDecoder / AnimatedImageDrawable
        assertFalse(EmoteAnimationPolicy.shouldAnimate(21, true, 2048L))
        assertFalse(EmoteAnimationPolicy.shouldAnimate(27, true, 2048L))
        assertTrue(EmoteAnimationPolicy.shouldAnimate(28, true, 2048L))
    }

    @Test
    fun oversizedOrEmptyFileStatic() {
        assertFalse(EmoteAnimationPolicy.shouldAnimate(34, true, EmoteAnimationPolicy.MAX_BYTES + 1))
        assertFalse(EmoteAnimationPolicy.shouldAnimate(34, true, 0L))
        assertFalse(EmoteAnimationPolicy.shouldAnimate(34, true, -1L))
    }
}
