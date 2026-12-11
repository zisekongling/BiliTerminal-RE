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
}
