package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 圆屏弧形进度条的纯几何单测（反馈 #377 第二轮）。
 *
 * 这里只验「形状对不对、会不会出界」——真机上弧线的粗细、颜色、刻度疏密只能人看（L2）。
 */
class RoundGaugeGeometryTest {

    @Test
    fun 弧的最低点压在视图底边上() {
        for (d in intArrayOf(320, 360, 380, 466)) {
            val h = RoundGaugeGeometry.viewHeightPx(d)
            val radius = RoundGaugeGeometry.arcRadiusPx(d, h)
            assertTrue("直径 $d：半径应为正", radius > 0f)
            // 进度到一半正好是正下方 90°：横坐标是中线、纵坐标落在底边
            val mid = RoundGaugeGeometry.angleAt(0.5f)
            assertEquals(90f, mid, 0.001f)
            assertEquals(d / 2f, RoundGaugeGeometry.knobXPx(d, radius, mid), 0.5f)
            assertEquals(h.toFloat(), RoundGaugeGeometry.knobYPx(h, radius, mid), 0.5f)
        }
    }

    @Test
    fun 弧两端左右对称且都留在视图内() {
        for (d in intArrayOf(320, 360, 380, 466)) {
            val h = RoundGaugeGeometry.viewHeightPx(d)
            val radius = RoundGaugeGeometry.arcRadiusPx(d, h)
            val startAngle = RoundGaugeGeometry.angleAt(0f)
            val endAngle = RoundGaugeGeometry.angleAt(1f)
            assertEquals(RoundGaugeGeometry.START_ANGLE, startAngle, 0.001f)
            assertEquals(
                RoundGaugeGeometry.START_ANGLE + RoundGaugeGeometry.SWEEP_ANGLE,
                endAngle,
                0.001f
            )
            val startX = RoundGaugeGeometry.knobXPx(d, radius, startAngle)
            val endX = RoundGaugeGeometry.knobXPx(d, radius, endAngle)
            assertEquals("直径 $d：两端应关于中线对称", d.toFloat(), startX + endX, 1f)
            assertTrue("直径 $d：左端出了左边界", startX >= 0f)
            assertTrue("直径 $d：右端出了右边界", endX <= d.toFloat())
            assertEquals(RoundGaugeGeometry.knobYPx(h, radius, startAngle), RoundGaugeGeometry.knobYPx(h, radius, endAngle), 0.5f)
        }
    }

    @Test
    fun 滑块在整段进度里都不出界() {
        for (d in intArrayOf(320, 360, 380, 466)) {
            val h = RoundGaugeGeometry.viewHeightPx(d)
            val radius = RoundGaugeGeometry.arcRadiusPx(d, h)
            var lastAngle = Float.NEGATIVE_INFINITY
            for (i in 0..20) {
                val progress = i / 20f
                val angle = RoundGaugeGeometry.angleAt(progress)
                assertTrue("直径 $d：角度应随进度单调增大", angle > lastAngle)
                lastAngle = angle
                val x = RoundGaugeGeometry.knobXPx(d, radius, angle)
                val y = RoundGaugeGeometry.knobYPx(h, radius, angle)
                assertTrue("直径 $d、进度 $progress：滑块 x=$x 出界", x in 0f..d.toFloat())
                assertTrue("直径 $d、进度 $progress：滑块 y=$y 出界", y in 0f..h.toFloat())
            }
        }
    }

    @Test
    fun 半径被半宽封顶且脏输入不炸() {
        // 视图极宽极矮时按高度反推；极窄时按「半宽减余量」封顶
        val tall = RoundGaugeGeometry.arcRadiusPx(400, 200)
        assertTrue(tall <= 200f - RoundGaugeGeometry.EDGE_MARGIN_PX)
        val narrow = RoundGaugeGeometry.arcRadiusPx(40, 600)
        assertEquals(40f / 2f - RoundGaugeGeometry.EDGE_MARGIN_PX, narrow, 0.001f)
        // 高度不足两倍余量 / 尺寸为 0：半径为 0，调用方据此不画
        assertEquals(0f, RoundGaugeGeometry.arcRadiusPx(380, 8), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.arcRadiusPx(0, 0), 0.001f)
        assertEquals(0, RoundGaugeGeometry.viewHeightPx(0))
        assertEquals(0, RoundGaugeGeometry.viewHeightPx(-100))
    }

    @Test
    fun 进度超界夹紧且高度随直径成比例() {
        assertEquals(RoundGaugeGeometry.START_ANGLE, RoundGaugeGeometry.angleAt(-1f), 0.001f)
        assertEquals(
            RoundGaugeGeometry.START_ANGLE + RoundGaugeGeometry.SWEEP_ANGLE,
            RoundGaugeGeometry.angleAt(2f),
            0.001f
        )
        for (d in intArrayOf(320, 360, 380, 466)) {
            val h = RoundGaugeGeometry.viewHeightPx(d)
            assertTrue("直径 $d：高度应约为 0.34×直径", kotlin.math.abs(h - d * 0.34f) <= 1f)
        }
    }
}
