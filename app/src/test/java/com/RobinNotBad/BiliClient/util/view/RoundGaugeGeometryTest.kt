package com.RobinNotBad.BiliClient.util.view

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 圆屏 112° 同心贴表圈弧形进度条的纯几何单测（反馈 #377，26.12.29 重绘）。
 *
 * 只验「是否与物理表盘同心、外缘边距是否恒为 3dp、三行文字四角是否严格留在弧内」——
 * 真机视觉观感仍走 L2 人工验收。
 */
class RoundGaugeGeometryTest {

    private val watchConfigs = listOf(
        320 to 1.5f,
        320 to 2.0f,
        360 to 2.0f,
        380 to 2.0f,
        454 to 2.0f,
        466 to 2.0f,
        466 to 2.25f
    )

    private fun dp(value: Float, density: Float): Int = (value * density + 0.5f).toInt()

    @Test
    fun 角度口径与听歌模式112度底部弧一致且左右对称() {
        assertEquals(112f, RoundGaugeGeometry.SWEEP_ANGLE, 0.001f)
        assertEquals(34f, RoundGaugeGeometry.START_ANGLE, 0.001f)
        assertEquals(146f, RoundGaugeGeometry.END_ANGLE, 0.001f)
        assertEquals(90f, RoundGaugeGeometry.angleAt(0.5f), 0.001f)
        assertEquals(3f, RoundGaugeGeometry.STROKE_DP, 0.001f)
        assertEquals(3f, RoundGaugeGeometry.INSET_DP, 0.001f)
    }

    @Test
    fun 整段弧与表盘物理圆心严格同心且外缘均匀内缩3dp() {
        for ((d, density) in watchConfigs) {
            val inset = dp(RoundGaugeGeometry.INSET_DP, density).toFloat()
            val stroke = dp(RoundGaugeGeometry.STROKE_DP, density).toFloat()
            val edgeInset = RoundGaugeGeometry.edgeInsetPx(inset, stroke)
            val radius = RoundGaugeGeometry.arcRadiusPx(d.toFloat(), edgeInset)
            val cx = RoundGaugeGeometry.centerXPx(d.toFloat())
            val cy = RoundGaugeGeometry.centerYPx(d.toFloat())

            assertTrue("直径 $d@$density：半径应为正", radius > 0f)
            assertEquals("直径 $d@$density：外缘距表圈应等于 inset", inset, d * 0.5f - (radius + stroke * 0.5f), 0.001f)

            for (i in 0..20) {
                val p = i / 20f
                val angle = RoundGaugeGeometry.angleAt(p)
                val rad = Math.toRadians(angle.toDouble())
                val x = cx + radius * cos(rad).toFloat()
                val y = cy + radius * sin(rad).toFloat()
                // 每一点到物理圆心的距离都恒等于 radius
                assertEquals("直径 $d@$density p=$p：不同心", radius, hypot(x - cx, y - cy), 0.01f)
                // 描边外缘绝不越界
                assertTrue("x=$x 超出左界", x - stroke * 0.5f >= inset - 0.01f)
                assertTrue("x=$x 超出右界", x + stroke * 0.5f <= d - inset + 0.01f)
                assertTrue("y=$y 超出底界", y + stroke * 0.5f <= d - inset + 0.01f)
            }
        }
    }

    @Test
    fun 弧带高度完整包住描边且浮层高度不裁切弧或文字() {
        for ((d, density) in watchConfigs) {
            val inset = dp(RoundGaugeGeometry.INSET_DP, density).toFloat()
            val stroke = dp(RoundGaugeGeometry.STROKE_DP, density).toFloat()
            val bottomInset = dp(RoundGaugeGeometry.TEXT_BOTTOM_INSET_DP, density)
            val lineHeight = dp(RoundGaugeGeometry.TEXT_LINE_HEIGHT_DP, density)
            val arcBand = RoundGaugeGeometry.arcBandHeightPx(d.toFloat(), inset, stroke)
            val viewH = RoundGaugeGeometry.viewHeightPx(d, inset, stroke, bottomInset, lineHeight)

            val edgeInset = RoundGaugeGeometry.edgeInsetPx(inset, stroke)
            val radius = RoundGaugeGeometry.arcRadiusPx(d.toFloat(), edgeInset)
            val endY = RoundGaugeGeometry.centerYPx(d.toFloat()) +
                radius * sin(Math.toRadians(RoundGaugeGeometry.START_ANGLE.toDouble())).toFloat()
            val neededFromBottom = d - (endY - stroke * 0.5f)
            assertTrue("直径 $d@$density：arcBand=$arcBand 应 >= $neededFromBottom", arcBand >= neededFromBottom - 0.01f)
            assertTrue("直径 $d@$density：viewH=$viewH 应 >= arcBand=$arcBand", viewH >= arcBand)
            assertTrue("直径 $d@$density：viewH=$viewH 应 >= 三行文字高 ${bottomInset + lineHeight * 3}", viewH >= bottomInset + lineHeight * 3)
        }
    }

    @Test
    fun 进度从左端146度起涨且线性夹紧() {
        assertEquals(0f, RoundGaugeGeometry.progressSweepDeg(-1f), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.progressSweepDeg(0f), 0.001f)
        assertEquals(56f, RoundGaugeGeometry.progressSweepDeg(0.5f), 0.001f)
        assertEquals(112f, RoundGaugeGeometry.progressSweepDeg(1f), 0.001f)
        assertEquals(112f, RoundGaugeGeometry.progressSweepDeg(2f), 0.001f)

        val d = 466f
        val cx = RoundGaugeGeometry.centerXPx(d)
        val radius = RoundGaugeGeometry.arcRadiusPx(d, 9f)
        val leftX = cx + radius * cos(Math.toRadians(RoundGaugeGeometry.END_ANGLE.toDouble())).toFloat()
        val rightX = cx + radius * cos(Math.toRadians(RoundGaugeGeometry.START_ANGLE.toDouble())).toFloat()
        assertTrue("左端应在圆心左侧", leftX < cx)
        assertTrue("右端应在圆心右侧", rightX > cx)
        assertEquals("两端应关于中线对称", d, leftX + rightX, 0.5f)
    }

    @Test
    fun 三行文字安全宽度自下而上递增且四角不碰弧线() {
        for ((d, density) in watchConfigs) {
            val inset = dp(RoundGaugeGeometry.INSET_DP, density).toFloat()
            val stroke = dp(RoundGaugeGeometry.STROKE_DP, density).toFloat()
            val gap = dp(RoundGaugeGeometry.TEXT_INNER_GAP_DP, density).toFloat()
            val bottomInset = dp(RoundGaugeGeometry.TEXT_BOTTOM_INSET_DP, density)
            val lineHeight = dp(RoundGaugeGeometry.TEXT_LINE_HEIGHT_DP, density)

            val widths = (0..2).map { line ->
                val lineBottom = RoundGaugeGeometry.textLineBottomPx(bottomInset, lineHeight, line)
                RoundGaugeGeometry.textLineWidthPx(d.toFloat(), inset, stroke, gap, lineBottom.toFloat())
            }
            assertTrue("直径 $d@$density：宽度应自下而上递增：$widths", widths[0] < widths[1] && widths[1] < widths[2])
            // 最下行至少 50dp 宽（容得下「即将完成 / 计算中...」）
            assertTrue("直径 $d@$density：最下行宽度 ${widths[0]}px 过窄", widths[0] >= (50f * density).roundToInt())

            // 核验每行左右下角点到物理圆心距离 <= 弧内缘 - gap
            val maxDist = d * 0.5f - (inset + stroke + gap)
            val cx = d * 0.5f
            val cy = d * 0.5f
            for (line in 0..2) {
                val lineBottomFromScreenBottom = RoundGaugeGeometry.textLineBottomPx(bottomInset, lineHeight, line)
                val cornerY = d - lineBottomFromScreenBottom.toFloat()
                val cornerX = cx + widths[line] * 0.5f
                val dist = hypot(cornerX - cx, cornerY - cy)
                assertTrue(
                    "直径 $d@$density 第 $line 行下角点越过内缘安全圆：dist=$dist > maxDist=$maxDist",
                    dist <= maxDist + 0.01f
                )
            }
        }
    }

    @Test
    fun 脏输入不抛异常且返回0() {
        assertEquals(0f, RoundGaugeGeometry.arcRadiusPx(0f, 9f), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.arcRadiusPx(10f, 10f), 0.001f)
        assertEquals(0, RoundGaugeGeometry.arcBandHeightPx(0f, 6f, 6f))
        assertEquals(0, RoundGaugeGeometry.arcBandHeightPx(-100f, 6f, 6f))
        assertEquals(0, RoundGaugeGeometry.viewHeightPx(0, 6f, 6f, 28, 34))
        assertEquals(0, RoundGaugeGeometry.viewHeightPx(-320, 6f, 6f, 28, 34))
        assertEquals(0, RoundGaugeGeometry.textLineWidthPx(0f, 6f, 6f, 6f, 28f))
        assertEquals(0, RoundGaugeGeometry.textLineWidthPx(320f, 6f, 6f, 6f, 10f))
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(0f, 10f), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(100f, 0f), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(100f, 200f), 0.001f)
        assertEquals(100f, RoundGaugeGeometry.bowlHalfWidthPx(100f, 100f), 0.001f)
        assertTrue(abs(RoundGaugeGeometry.angleAt(0.25f) - (34f + 28f)) < 0.001f)
    }
}
