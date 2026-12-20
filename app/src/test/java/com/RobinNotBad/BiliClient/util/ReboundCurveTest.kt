package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp

/**
 * 非线性回弹曲线的纯数学性质：预览动画本身要靠设备看，但「起点/终点精确」「中途确实过冲」
 * 「越界阻尼单调且有上限」都能在 JVM 上验证。
 */
class ReboundCurveTest {

    @Test
    fun spring_起点为0_终点精确为1() {
        assertEquals(0f, ReboundCurve.spring(0f), 0f)
        assertEquals(1f, ReboundCurve.spring(1f), 0f)
    }

    @Test
    fun spring_输入越界会被夹住() {
        assertEquals(0f, ReboundCurve.spring(-1f), 0f)
        assertEquals(1f, ReboundCurve.spring(2f), 0f)
    }

    @Test
    fun spring_默认阻尼下会冲过终点再回落() {
        var max = 0f
        var peakAt = 0f
        for (i in 0..1000) {
            val t = i / 1000f
            val v = ReboundCurve.spring(t)
            if (v > max) {
                max = v
                peakAt = t
            }
        }
        // 阻尼比 0.35：理论峰值约 1.31，出现在动画约 37% 处
        assertTrue("峰值应明显大于 1，实际 $max", max > 1.2f)
        assertTrue("峰值不该离谱，实际 $max", max < 1.5f)
        assertTrue("峰值应在前半段，实际 $peakAt", peakAt > 0.2f && peakAt < 0.6f)
        // 尾段已经收敛在终点附近，最终一帧精确落到 1
        assertTrue(abs(ReboundCurve.spring(0.999f) - 1f) < 0.05f)
    }

    @Test
    fun spring_阻尼越大过冲越小() {
        fun peak(damping: Float): Float {
            var max = 0f
            for (i in 1..1000) {
                val v = ReboundCurve.spring(i / 1000f, damping, 9f)
                if (v > max) max = v
            }
            return max
        }
        val bouncy = peak(0.25f)
        val normal = peak(0.35f)
        val damped = peak(0.55f)
        assertTrue("阻尼越大峰值应越小：$bouncy / $normal / $damped", bouncy > normal && normal > damped)
        assertTrue("阻尼大时仍保留一点过冲：$damped", damped > 1f)
    }

    @Test
    fun spring_任意输入都返回有限数() {
        for (damping in listOf(0.05f, 0.2f, 0.5f, 0.95f)) {
            for (frequency in listOf(0.5f, 4f, 9f, 30f)) {
                for (i in 0..20) {
                    val v = ReboundCurve.spring(i / 20f, damping, frequency)
                    assertTrue("d=$damping w=$frequency v=$v", v.isFinite())
                }
            }
        }
    }

    @Test
    fun dampedDrag_零与负数返回零() {
        assertEquals(0f, ReboundCurve.dampedDrag(0f, 100f), 0f)
        assertEquals(0f, ReboundCurve.dampedDrag(-20f, 100f), 0f)
        assertEquals(0f, ReboundCurve.dampedDrag(20f, 0f), 0f)
    }

    @Test
    fun dampedDrag_随距离单调增加且永远小于上限() {
        var prev = 0f
        for (i in 1..2000) {
            val v = ReboundCurve.dampedDrag(i * 0.5f, 100f)
            assertTrue("应单调递增：$prev -> $v", v > prev)
            assertTrue("应小于上限：$v", v < 100f)
            prev = v
        }
        assertEquals(100f * (1f - exp(-1f)), ReboundCurve.dampedDrag(100f, 100f), 0.01f)
        // 拖得再远也只逼近上限
        assertEquals(100f, ReboundCurve.dampedDrag(1_000_000f, 100f), 0.01f)
    }
}
