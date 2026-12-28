package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSideStripPolicyTest {
    @Test
    fun singleGroup_stopsAtScreenCenter() {
        // 240px 方表：右列占 30px、左列占 40px → 右展开条左缘精准停在 120px 中线（宽 90px）
        assertEquals(90, PlayerSideStripPolicy.maxStripWidthPx(240, occupiedPx = 30, oppositeOccupiedPx = 40, gapPx = 2))
        assertEquals(80, PlayerSideStripPolicy.maxStripWidthPx(240, occupiedPx = 40, oppositeOccupiedPx = 30, gapPx = 2))
    }

    @Test
    fun oddScreenWidth_roundsDownToAvoidCrossingCenter() {
        // 213px 宽屏：一半向下取整为 106px，不越过中线
        assertEquals(70, PlayerSideStripPolicy.maxStripWidthPx(213, occupiedPx = 36, oppositeOccupiedPx = 36))
    }

    @Test
    fun roundScreen_computesEachSideIndependently() {
        // 466px 圆表：一半 233px；右列占 96px → 137px，左列占 110px → 123px
        assertEquals(137, PlayerSideStripPolicy.maxStripWidthPx(466, occupiedPx = 96, oppositeOccupiedPx = 110, gapPx = 4))
        assertEquals(123, PlayerSideStripPolicy.maxStripWidthPx(466, occupiedPx = 110, oppositeOccupiedPx = 96, gapPx = 4))
    }

    @Test
    fun simultaneousGroups_leaveGapAcrossCenter() {
        // 416px 屏宽：中线 208px，gap=4px 时各退 2px → 左 208-85-2=121，右 208-84-2=122，中间刚好 4px
        assertEquals(121, PlayerSideStripPolicy.maxStripWidthPx(416, occupiedPx = 85, oppositeOccupiedPx = 84, bothOpen = true, gapPx = 4))
        assertEquals(122, PlayerSideStripPolicy.maxStripWidthPx(416, occupiedPx = 84, oppositeOccupiedPx = 85, bothOpen = true, gapPx = 4))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(82, occupiedPx = 40, oppositeOccupiedPx = 40, bothOpen = true, gapPx = 4))
    }

    @Test
    fun wideOppositeColumn_stillClampsBeforeOppositeEdge() {
        // 对侧列超宽越过中线时，不能压到对侧列，需在 gap 之前停住
        assertEquals(36, PlayerSideStripPolicy.maxStripWidthPx(200, occupiedPx = 30, oppositeOccupiedPx = 130, gapPx = 4))
    }

    @Test
    fun absentOppositeColumn_stillStopsAtScreenCenter() {
        assertEquals(50, PlayerSideStripPolicy.maxStripWidthPx(200, occupiedPx = 50, oppositeOccupiedPx = 0))
    }

    @Test
    fun oversizedOrInvalidDimensions_areClamped() {
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(120, occupiedPx = 61, oppositeOccupiedPx = 20))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(0, occupiedPx = 40))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(-100, occupiedPx = 40))
        assertEquals(100, PlayerSideStripPolicy.maxStripWidthPx(200, occupiedPx = -10, oppositeOccupiedPx = -20))
    }
}
