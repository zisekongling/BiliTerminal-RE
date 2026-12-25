package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.*
import org.junit.Test

class RoundedHeaderPolicyTest {
    private val p = ScreenProfile(400, 440, 0, ScreenProfile.Shape.ROUNDED,
        left = 5, top = 7, right = 9, bottom = 3, radii = listOf(66, 24, 80, 68))
    private val zero = RoundInsets.PaddingPercents(0, 0, 0)
    @Test fun rootNeverPaysLargestCornerEvenIfItIsAtTheBottom() {
        assertEquals(7, RoundedHeaderPolicy.topInset(p, zero))
        assertTrue(p.safe(zero).top > 7)
        assertEquals(44, RoundedHeaderPolicy.topInset(p, zero.copy(top = 10)))
    }
    @Test fun independentPhysicalBandsSubtractSpaceAlreadyProvidedByParent() {
        val t = p.band(8, 30); val c = p.band(16, 36)
        val e = RoundedHeaderPolicy.edges(p, p.horizontalFloor(zero), 10, 397,
            8, 22, 16, 20, 4, 4, false, 120)
        assertEquals(maxOf(4, t.left - 10), e.start)
        assertEquals(maxOf(4, c.right - 3), e.end)
        assertEquals(0, e.down)
    }
    @Test fun rtlAndManualHorizontalFloor() {
        val f = p.horizontalFloor(zero.copy(h = 12)); val e = RoundedHeaderPolicy.edges(p, f, 4, 387,
            7, 26, 10, 21, 2, 3, true, 105)
        assertEquals(maxOf(2, f.right - 13, p.band(7, 33).right - 13), e.start)
        assertEquals(maxOf(3, f.left - 4, p.band(10, 31).left - 4), e.end)
        assertEquals(0, e.down)
    }
    @Test fun largeCornersLowerLabelsOnlyAsFarAsNeededForLargeClock() {
        val pill = ScreenProfile(240, 370, 0, ScreenProfile.Shape.ROUNDED, radii = List(4) { 116 })
        val e = RoundedHeaderPolicy.edges(pill, pill.horizontalFloor(zero), 0, 240,
            0, 28, 0, 30, 0, 0, false, 132)
        assertTrue(e.down > 0)
        assertTrue(240 - e.start - e.end >= 132)
        assertTrue(240 - 2 * pill.band(e.down - 1, e.down + 29).left < 132)
        assertTrue(e.down < pill.safe(zero).top)
    }
    @Test fun smallPositiveHeaderHeightOnPillCornerExpandsToReadableWidthAndStaysStable() {
        val pill = ScreenProfile(240, 370, 0, ScreenProfile.Shape.ROUNDED, radii = List(4) { 116 })
        val floor = pill.horizontalFloor(zero)
        val natural = 34
        val widthNeeded = 132
        // 用户自定义 1px：非零即开 CENTER_VERTICAL，但自然高度下的上圆角仍会裁切两标签。
        fun layout(height: Int, minimum: Int) = RoundedHeaderPolicy.centered(
            pill, floor, 0, 240, (height - 28) / 2, 28, (height - 30) / 2, 30,
            0, 0, false, widthNeeded, height, natural, minimum)
        val result = layout(natural, 1)
        assertTrue(result.minimumHeight > natural)
        assertTrue(240 - result.edges.start - result.edges.end >= widthNeeded)
        val after = layout(result.minimumHeight, 1)
        assertEquals("下一帧不可重复收缩或跳回自然高度", result, after)
        val roomy = layout(80, 80)
        assertEquals("用户下界已足够，不能额外挪动", 80, roomy.minimumHeight)
        assertEquals(0, roomy.edges.down)
    }

    @Test fun fullTextAreaWhenSystemAlreadyAvoidsTheCorners() {
        val e = RoundedHeaderPolicy.edges(p, p.horizontalFloor(zero), 12, 386,
            95, 22, 94, 20, 8, 4, false, 150)
        assertEquals(RoundedHeaderPolicy.Edges(8, 4, 0), e)
    }
}
