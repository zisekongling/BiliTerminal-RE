package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerSeekDamping] 的纯函数单测（控制台反馈 #449）。
 *
 * 阻尼的「手感」只能人判（L2），这里只钉住四条数学性质：单调、对称、钳位、锚点不动。
 */
class PlayerSeekDampingTest {

    private val eps = 0.0001f

    @Test
    fun offsetStaysMonotonic() {
        var previous = -1f
        var ratio = -1f
        while (ratio <= 1f) {
            val value = PlayerSeekDamping.offset(ratio)
            assertTrue("ratio 处不再单调递增", value > previous - eps)
            previous = value
            ratio += 0.05f
        }
    }

    @Test
    fun offsetIsSymmetric() {
        for (ratio in listOf(0.1f, 0.25f, 0.5f, 0.87f, 1f)) {
            assertEquals(-PlayerSeekDamping.offset(ratio), PlayerSeekDamping.offset(-ratio), eps)
        }
        assertEquals(0f, PlayerSeekDamping.offset(0f), eps)
    }

    @Test
    fun offsetSquaresTheRatioAndClamps() {
        assertEquals(0.01f, PlayerSeekDamping.offset(0.1f), eps)
        assertEquals(0.25f, PlayerSeekDamping.offset(0.5f), eps)
        assertEquals(1f, PlayerSeekDamping.offset(1f), eps)
        // 越界的位移按满格算，不许把进度推出轨道
        assertEquals(1f, PlayerSeekDamping.offset(4f), eps)
        assertEquals(-1f, PlayerSeekDamping.offset(-4f), eps)
    }

    @Test
    fun fractionKeepsAnchorAndClampsToTrack() {
        assertEquals(0.5f, PlayerSeekDamping.fraction(0.5f, 0f), eps)
        assertEquals(0.51f, PlayerSeekDamping.fraction(0.5f, 0.1f), eps)
        assertEquals(0.49f, PlayerSeekDamping.fraction(0.5f, -0.1f), eps)
        // 推到轨道外不越界
        assertEquals(1f, PlayerSeekDamping.fraction(0.9f, 0.6f), eps)
        assertEquals(0f, PlayerSeekDamping.fraction(0.1f, -0.6f), eps)
        // 锚点本身越界也先收回 0..1，免得脏存档把进度条拖出范围
        assertEquals(1f, PlayerSeekDamping.fraction(2f, 0f), eps)
        assertEquals(0f, PlayerSeekDamping.fraction(-2f, 0f), eps)
    }
}
