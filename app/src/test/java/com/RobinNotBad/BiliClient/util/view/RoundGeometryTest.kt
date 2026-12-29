package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [RoundGeometry] 的边界：弦宽公式、反解、限宽。
 *
 * 数值以 180dp 圆盘（直径 180、半径 90）为准 —— 本机手表窗口 360×361px@320dpi 就是这一档，
 * 设计稿 `design/watch-bars/` 里的表也按它算。
 */
class RoundGeometryTest {

    @Test
    fun `贴边宽度为零_过圆心等于直径`() {
        assertEquals(0, RoundGeometry.chordWidthPx(180, 0f))
        assertEquals(180, RoundGeometry.chordWidthPx(180, 90f))
        assertEquals(180, RoundGeometry.chordWidthPx(180, 200f)) // 超过半径按半径算
    }

    @Test
    fun `弦宽与设计稿的弦宽表一致`() {
        // design/watch-bars/spec.html「为什么是这些数」那一页的 5 行（向下取整，故 22dp 处是 117 而非 117.9）
        assertEquals(46, RoundGeometry.chordWidthPx(180, 3f))
        assertEquals(74, RoundGeometry.chordWidthPx(180, 8f))
        assertEquals(82, RoundGeometry.chordWidthPx(180, 10f))
        assertEquals(117, RoundGeometry.chordWidthPx(180, 22f))
        assertEquals(134, RoundGeometry.chordWidthPx(180, 30f))
    }

    @Test
    fun `反解出来的位置刚好放得下`() {
        val d = RoundGeometry.distanceForWidthPx(180, 68f)
        assertTrue(d > 6f && d < 7f) // 72dp 胶囊在 180dp 圆盘上要下移到约 6.7dp
        assertEquals(68f, RoundGeometry.chordWidthPx(180, d).toFloat(), 1f)
    }

    @Test
    fun `限宽取弦宽与期望值中小的那个`() {
        // 标题行在 19dp 处弦宽约 110dp，期望 116dp -> 只能给 110dp
        assertEquals(110, RoundGeometry.fitWidthPx(180, 116, 19f))
        // 期望本来就窄，不动它
        assertEquals(80, RoundGeometry.fitWidthPx(180, 80, 19f))
        // 直径未知时不压界面
        assertEquals(116, RoundGeometry.fitWidthPx(0, 116, 19f))
    }

    @Test
    fun `方屏与大屏不会被压成零`() {
        assertEquals(180, RoundGeometry.fitWidthPx(180, 180, 90f))
        assertTrue(RoundGeometry.fitWidthPx(360, 116, 19f) == 116)
    }

    @Test
    fun `椭圆表盘按宽高各自算弦宽_正方时与圆公式一致`() {
        for (d in floatArrayOf(0f, 3f, 8f, 10f, 22f, 30f, 90f, 200f)) {
            assertEquals(
                RoundGeometry.chordWidthPx(180, d),
                RoundGeometry.ellipseChordWidthPx(180, 180, d)
            )
        }
    }

    @Test
    fun `非正方圆屏底部的弦宽比按屏宽当直径更窄`() {
        // 378×496 的圆屏：底栏中线距物理底边约 53px 时，椭圆弦宽 233px；
        // 旧口径拿屏宽 378 当直径会算成 262px，两端各多出约 14px，越出圆弧。
        assertEquals(233, RoundGeometry.ellipseChordWidthPx(378, 496, 53f))
        assertEquals(262, RoundGeometry.chordWidthPx(378, 53f))
        // 贴底为 0，到纵向半径（248px）达到最宽，再往上按最宽算
        assertEquals(0, RoundGeometry.ellipseChordWidthPx(378, 496, 0f))
        assertEquals(378, RoundGeometry.ellipseChordWidthPx(378, 496, 248f))
        assertEquals(378, RoundGeometry.ellipseChordWidthPx(378, 496, 400f))
    }

    @Test
    fun `椭圆弦宽随距底边距离单调不减`() {
        var last = 0
        for (d in 0..300) {
            val chord = RoundGeometry.ellipseChordWidthPx(378, 496, d.toFloat())
            assertTrue(chord >= last)
            last = chord
        }
    }

    @Test
    fun `椭圆表盘尺寸未知时返回零`() {
        assertEquals(0, RoundGeometry.ellipseChordWidthPx(0, 496, 50f))
        assertEquals(0, RoundGeometry.ellipseChordWidthPx(378, 0, 50f))
        assertEquals(0, RoundGeometry.ellipseChordWidthPx(-1, -1, 50f))
        assertEquals(0, RoundGeometry.sideInsetPx(0, 466, 33f))
        assertEquals(0, RoundGeometry.sideInsetPx(466, 0, 33f))
    }

    @Test
    fun `顶栏单侧弦宽内缩覆盖低密度与标准密度圆屏`() {
        // round-466-320 (2.0x)：22dp = 44px → chord ≈ 272px → 单侧 97px（48.5dp）
        assertEquals(97, RoundGeometry.sideInsetPx(466, 466, 44f))
        // round-466-240 (1.5x)：22dp = 33px → chord ≈ 239px → 单侧 114px（76dp），旧硬编码 46dp/56dp 会裁切
        assertEquals(114, RoundGeometry.sideInsetPx(466, 466, 33f))
        // 过圆心（233px）时不需要内缩
        assertEquals(0, RoundGeometry.sideInsetPx(466, 466, 233f))
    }

    @Test
    fun `相对父容器计算单侧内缩不重复叠加已有边距`() {
        // 父容器铺满全屏时与绝对内缩一致
        assertEquals(114, RoundGeometry.relativeSideInsetPx(466, 466, 33f, 0, 466, isEnd = false))
        assertEquals(114, RoundGeometry.relativeSideInsetPx(466, 466, 33f, 0, 466, isEnd = true))
        // 父容器已各自留了 40px 边距时只需再补 74px
        assertEquals(74, RoundGeometry.relativeSideInsetPx(466, 466, 33f, 40, 386, isEnd = false))
        assertEquals(74, RoundGeometry.relativeSideInsetPx(466, 466, 33f, 40, 386, isEnd = true))
        // 父容器边距已超过弦宽内缩时归零，不产生负 margin
        assertEquals(0, RoundGeometry.relativeSideInsetPx(466, 466, 33f, 130, 206, isEnd = false))
        // 未布局（宽度为 0）时回退为绝对内缩
        assertEquals(114, RoundGeometry.relativeSideInsetPx(466, 466, 33f, 0, 0, isEnd = true))
    }
}
