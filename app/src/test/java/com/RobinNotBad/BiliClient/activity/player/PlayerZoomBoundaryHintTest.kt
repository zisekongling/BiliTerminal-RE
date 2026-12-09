package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerZoomPolicy.boundaryHint] 与 [PlayerZoomPolicy.startThreshold]（反馈 #479：缩放卡住 / 缩放不了）。
 *
 * 只覆盖纯函数：震动有没有真的震出来、双击推迟后手感如何，仍需真机验证。
 */
class PlayerZoomBoundaryHintTest {

    @Test
    fun 顶到最大值还在继续放大时提示上界() {
        assertEquals(PlayerZoomPolicy.Boundary.MAX, PlayerZoomPolicy.boundaryHint(5f, 6f))
        assertEquals(
            "刚好停在 5 倍、手指还在推也算到头",
            PlayerZoomPolicy.Boundary.MAX,
            PlayerZoomPolicy.boundaryHint(5f, 5.2f)
        )
    }

    @Test
    fun 缩到最小还在继续缩小时提示下界() {
        assertEquals(PlayerZoomPolicy.Boundary.MIN, PlayerZoomPolicy.boundaryHint(1f, 0.8f))
    }

    @Test
    fun 区间内的缩放不提示() {
        assertEquals(PlayerZoomPolicy.Boundary.NONE, PlayerZoomPolicy.boundaryHint(2f, 3f))
        assertEquals("离上限还差一点就不该震", PlayerZoomPolicy.Boundary.NONE, PlayerZoomPolicy.boundaryHint(4.9f, 5.5f))
        assertEquals("离下限还差一点就不该震", PlayerZoomPolicy.Boundary.NONE, PlayerZoomPolicy.boundaryHint(1.2f, 0.95f))
    }

    @Test
    fun 比例是NaN时不提示也不崩() {
        assertEquals(PlayerZoomPolicy.Boundary.NONE, PlayerZoomPolicy.boundaryHint(Float.NaN, 3f))
        assertEquals(PlayerZoomPolicy.Boundary.NONE, PlayerZoomPolicy.boundaryHint(3f, Float.NaN))
    }

    @Test
    fun 起手门槛覆盖手表屏常见的三组初始跨度() {
        // 466px 见方的表盘上，两指初始距离常见 80 / 200 / 300px；slop 按 mSpanSlop / 2 传入。
        // 80 与 200 的 6%（4.8 / 12px）都没到 16px 的 slop，门槛取 slop；
        // 300 的 6% 是 18px，超过 slop，门槛跟着初始距离抬起来。
        assertEquals(16f, PlayerZoomPolicy.startThreshold(80f, 16), 0.01f)
        assertEquals(16f, PlayerZoomPolicy.startThreshold(200f, 16), 0.01f)
        assertEquals(18f, PlayerZoomPolicy.startThreshold(300f, 16), 0.01f)
    }

    @Test
    fun 起手门槛取固定slop与初始距离百分比里的较大者() {
        // 初始双指距离 200px，6% 只有 12px，比 slop 小 —— 门槛仍是 slop
        assertEquals(24f, PlayerZoomPolicy.startThreshold(200f, 24), 0.0f)
        // 大屏上初始距离 1000px，6% 是 60px，比 slop 大 —— 门槛跟着距离放大
        assertEquals(60f, PlayerZoomPolicy.startThreshold(1000f, 24), 0.0f)
        assertTrue("门槛永远不小于 slop", PlayerZoomPolicy.startThreshold(0f, 24) >= 24f)
    }
}
