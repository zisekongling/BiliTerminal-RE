package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerSeekDamping] 的纯函数单测（控制台反馈 #449）。
 *
 * 阻尼的「手感」只能人判（L2），这里钉住数学性质：起手最快且逐段减速、单调、对称、钳位、锚点不动。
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
    fun offsetFollowsQuadraticEaseOutAndClamps() {
        assertEquals(0.19f, PlayerSeekDamping.offset(0.1f), eps)
        assertEquals(0.75f, PlayerSeekDamping.offset(0.5f), eps)
        assertEquals(1f, PlayerSeekDamping.offset(1f), eps)
        // 越界的位移按满格算，不许把进度推出轨道
        assertEquals(1f, PlayerSeekDamping.offset(4f), eps)
        assertEquals(-1f, PlayerSeekDamping.offset(-4f), eps)
    }

    @Test
    fun offsetStartsFastestAndDecelerates() {
        var previousValue = PlayerSeekDamping.offset(0f)
        var previousGain = Float.POSITIVE_INFINITY
        // 均匀增加位移：每段增量应严格递减，第一段最大，最后一段最小但仍为正。
        for (step in 1..20) {
            val value = PlayerSeekDamping.offset(step / 20f)
            val gain = value - previousValue
            assertTrue("进度增量必须保持为正", gain > eps)
            assertTrue("位移越大每段增量应越小：上一段 $previousGain，本段 $gain", gain < previousGain - eps)
            previousValue = value
            previousGain = gain
        }
        assertEquals(1f, previousValue, eps)
    }

    @Test
    fun fractionKeepsAnchorAndClampsToTrack() {
        assertEquals(0.5f, PlayerSeekDamping.fraction(0.5f, 0f), eps)
        assertEquals(0.69f, PlayerSeekDamping.fraction(0.5f, 0.1f), eps)
        assertEquals(0.31f, PlayerSeekDamping.fraction(0.5f, -0.1f), eps)
        // 推到轨道外不越界
        assertEquals(1f, PlayerSeekDamping.fraction(0.9f, 0.6f), eps)
        assertEquals(0f, PlayerSeekDamping.fraction(0.1f, -0.6f), eps)
        // 锚点本身越界也先收回 0..1，免得脏存档把进度条拖出范围
        assertEquals(1f, PlayerSeekDamping.fraction(2f, 0f), eps)
        assertEquals(0f, PlayerSeekDamping.fraction(-2f, 0f), eps)
    }
}
