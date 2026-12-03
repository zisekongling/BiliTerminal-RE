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
            assertEquals(d / 2f, arcPointX(d, radius, mid), 0.5f)
            assertEquals(h.toFloat(), arcPointY(h, radius, mid), 0.5f)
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
            val startX = arcPointX(d, radius, startAngle)
            val endX = arcPointX(d, radius, endAngle)
            assertEquals("直径 $d：两端应关于中线对称", d.toFloat(), startX + endX, 1f)
            assertTrue("直径 $d：左端出了左边界", startX >= 0f)
            assertTrue("直径 $d：右端出了右边界", endX <= d.toFloat())
            assertEquals(arcPointY(h, radius, startAngle), arcPointY(h, radius, endAngle), 0.5f)
        }
    }

    @Test
    fun 整段进度弧都不出界且随进度线性前进() {
        for (d in intArrayOf(320, 360, 380, 466)) {
            val h = RoundGaugeGeometry.viewHeightPx(d)
            val radius = RoundGaugeGeometry.arcRadiusPx(d, h)
            var lastAngle = Float.NEGATIVE_INFINITY
            for (i in 0..20) {
                val progress = i / 20f
                val angle = RoundGaugeGeometry.angleAt(progress)
                assertTrue("直径 $d：角度应随进度单调增大", angle > lastAngle)
                lastAngle = angle
                // 进度条端点就是弧上这个角度的点，整段都待在视图里才不会画出屏幕
                val x = arcPointX(d, radius, angle)
                val y = arcPointY(h, radius, angle)
                assertTrue("直径 $d、进度 $progress：弧端点 x=$x 出界", x in 0f..d.toFloat())
                assertTrue("直径 $d、进度 $progress：弧端点 y=$y 出界", y in 0f..h.toFloat())
            }
            // 线性：进度每涨 20%，角度就该走整段扫角的 20%（与普通进度条口径一致）
            assertEquals(
                RoundGaugeGeometry.SWEEP_ANGLE * 0.2f,
                RoundGaugeGeometry.angleAt(0.6f) - RoundGaugeGeometry.angleAt(0.4f),
                0.001f
            )
        }
    }

    /** 弧上某个角度对应的 x（与 Canvas 的极角口径一致：0° 在 3 点钟、顺时针增大）。 */
    private fun arcPointX(diameterPx: Int, radiusPx: Float, angleDeg: Float): Float =
        RoundGaugeGeometry.centerXPx(diameterPx) +
            radiusPx * kotlin.math.cos(Math.toRadians(angleDeg.toDouble())).toFloat()

    /** 弧上某个角度对应的 y。 */
    private fun arcPointY(viewHeightPx: Int, radiusPx: Float, angleDeg: Float): Float =
        RoundGaugeGeometry.centerYPx(viewHeightPx, radiusPx) +
            radiusPx * kotlin.math.sin(Math.toRadians(angleDeg.toDouble())).toFloat()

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

    @Test
    fun 进度弧从左端起涨且左端角度在左半侧() {
        // 左端 = 起始角 + 整段扫角：20 + 140 = 160°，落在 9 点钟下方（左半侧、y 向下为正）
        assertEquals(160f, RoundGaugeGeometry.END_ANGLE, 0.001f)
        assertEquals(
            RoundGaugeGeometry.START_ANGLE + RoundGaugeGeometry.SWEEP_ANGLE,
            RoundGaugeGeometry.END_ANGLE,
            0.001f
        )
        // 从左端往回扫（负扫角），左端的 x 必须小于圆心，才叫「左边」
        val diameter = 380
        val height = RoundGaugeGeometry.viewHeightPx(diameter)
        val radius = RoundGaugeGeometry.arcRadiusPx(diameter, height)
        assertTrue(
            "左端应落在圆心左侧",
            arcPointX(diameter, radius, RoundGaugeGeometry.END_ANGLE) < RoundGaugeGeometry.centerXPx(diameter)
        )
        // 填出来的角度就是进度本身：0 不填、1 填满整段、中间线性
        assertEquals(0f, RoundGaugeGeometry.progressSweepDeg(0f), 0.001f)
        assertEquals(RoundGaugeGeometry.SWEEP_ANGLE, RoundGaugeGeometry.progressSweepDeg(1f), 0.001f)
        assertEquals(RoundGaugeGeometry.SWEEP_ANGLE / 2f, RoundGaugeGeometry.progressSweepDeg(0.5f), 0.001f)
        // 越界夹紧，不会画到轨道之外
        assertEquals(0f, RoundGaugeGeometry.progressSweepDeg(-2f), 0.001f)
        assertEquals(RoundGaugeGeometry.SWEEP_ANGLE, RoundGaugeGeometry.progressSweepDeg(3f), 0.001f)
        // 起点固定不动：任何进度下都是从左端起画，往回走的扫角 = 填了多少
        for (p in floatArrayOf(0.05f, 0.25f, 0.75f, 0.95f)) {
            val endOfFill = RoundGaugeGeometry.END_ANGLE - RoundGaugeGeometry.progressSweepDeg(p)
            assertTrue("进度 $p：填充端点仍应落在弧内", endOfFill >= RoundGaugeGeometry.START_ANGLE - 0.001f)
            assertTrue("进度 $p：填充端点不应越过左端", endOfFill <= RoundGaugeGeometry.END_ANGLE + 0.001f)
        }
    }

    @Test
    fun 三行数据竖排在碗底且每行都放得下() {
        // 每行至少要放得下的半宽：最下一行是「预计剩余」（最短），最上一行是百分比（最长）
        val minHalfByLine = floatArrayOf(70f, 105f, 120f)
        for (d in intArrayOf(320, 360, 380, 466)) {
            val h = RoundGaugeGeometry.viewHeightPx(d)
            val radius = RoundGaugeGeometry.arcRadiusPx(d, h)
            val inset = RoundGaugeGeometry.textBlockBottomInsetPx(h)
            val lineHeight = RoundGaugeGeometry.textLineHeightPx(h)

            assertTrue("直径 $d：底部余量应为正", inset > 0)
            assertTrue("直径 $d：底部余量不该超过高度的 1/8", inset <= h / 8)
            // 三行摞起来不能顶出底栏（底栏只有弧那么高）
            assertTrue(
                "直径 $d：三行文字块 ${inset + lineHeight * 3}px 顶出了底栏 ${h}px",
                inset + lineHeight * 3 < h
            )

            val halves = (0..2).map {
                val center = RoundGaugeGeometry.textLineCenterPx(h, it)
                assertTrue("直径 $d：第 $it 行跑到弧外面了（$center > $h）", center < h)
                RoundGaugeGeometry.bowlHalfWidthPx(radius, center)
            }
            // 碗越往上越宽：下面能放下的，上面一定也放得下
            assertTrue("直径 $d：碗宽应自下而上递增：$halves", halves[1] > halves[0] && halves[2] > halves[1])
            for (line in 0..2) {
                assertTrue(
                    "直径 $d：第 $line 行可用宽度只有 ${halves[line] * 2}px，放不下",
                    halves[line] >= minHalfByLine[line]
                )
            }
        }
    }

    @Test
    fun 底部余量与行高随高度变化且脏输入不崩() {
        assertEquals(0, RoundGaugeGeometry.textBlockBottomInsetPx(0))
        assertEquals(0, RoundGaugeGeometry.textLineHeightPx(0))
        assertEquals(0, RoundGaugeGeometry.textLineCenterPx(0, 2).toInt())
        // 380 表盘：129 × 6% ≈ 8px，129 × 26% ≈ 34px
        assertEquals(8, RoundGaugeGeometry.textBlockBottomInsetPx(129))
        assertEquals(34, RoundGaugeGeometry.textLineHeightPx(129))
        var lastInset = -1
        var lastLineHeight = -1
        for (h in intArrayOf(80, 109, 129, 158)) {
            val inset = RoundGaugeGeometry.textBlockBottomInsetPx(h)
            val lineHeight = RoundGaugeGeometry.textLineHeightPx(h)
            assertTrue("高度 $h：底部余量应随高度递增", inset > lastInset)
            assertTrue("高度 $h：行高应随高度递增", lineHeight > lastLineHeight)
            lastInset = inset
            lastLineHeight = lineHeight
        }
        // 负数高度按 0 处理，不抛异常也不返回负值
        assertEquals(0, RoundGaugeGeometry.textBlockBottomInsetPx(-50))
        assertEquals(0, RoundGaugeGeometry.textLineHeightPx(-50))
    }

    @Test
    fun 碗的半宽先宽后窄且两端收敛() {
        val radius = 177.8f // 380 表盘的弧半径
        // 弧的最低点只有一个点：贴着底边时半宽为 0，正对圆心（离底边一个半径）时最宽等于半径
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(radius, 0f), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(radius, -10f), 0.001f)
        assertEquals(radius, RoundGaugeGeometry.bowlHalfWidthPx(radius, radius), 0.001f)
        // 到 2R（视图顶边）收成 0，再往上仍是 0
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(radius, radius * 2f), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(radius, radius * 3f), 0.001f)
        // 半径非法时一律 0，避免脏输入算出 NaN 传给布局
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(0f, 10f), 0.001f)
        assertEquals(0f, RoundGaugeGeometry.bowlHalfWidthPx(-5f, 10f), 0.001f)
        // 下半个碗（文字块所在的那一小段）越往上越宽，上半个碗越往上越窄
        var last = -1f
        var d = 0f
        while (d <= radius) {
            val half = RoundGaugeGeometry.bowlHalfWidthPx(radius, d)
            assertTrue("离底边 $d 处半宽 $half 应不小于上一档 $last", half >= last)
            last = half
            d += 4f
        }
        while (d <= radius * 2f) {
            val half = RoundGaugeGeometry.bowlHalfWidthPx(radius, d)
            assertTrue("离底边 $d 处半宽 $half 应不大于上一档 $last", half <= last)
            last = half
            d += 4f
        }
    }
}
