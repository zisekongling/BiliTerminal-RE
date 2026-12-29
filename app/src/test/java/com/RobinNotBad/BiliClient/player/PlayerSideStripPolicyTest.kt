package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSideStripPolicyTest {
    @Test
    fun singleGroup_stopsAtSeventyPercent() {
        // 240px 方表：70% 为 168px；右列占 30px → 右展开条宽 138px，左列占 40px → 左展开条宽 128px
        assertEquals(138, PlayerSideStripPolicy.maxStripWidthPx(240, occupiedPx = 30, oppositeOccupiedPx = 40, gapPx = 2))
        assertEquals(128, PlayerSideStripPolicy.maxStripWidthPx(240, occupiedPx = 40, oppositeOccupiedPx = 30, gapPx = 2))
    }

    @Test
    fun oddScreenWidth_roundsDownToAvoidCrossingLimit() {
        // 213px 宽屏：70% 向下取整为 149px，扣除本侧 36px 得 113px
        assertEquals(113, PlayerSideStripPolicy.maxStripWidthPx(213, occupiedPx = 36, oppositeOccupiedPx = 36))
    }

    @Test
    fun roundScreen_computesEachSideIndependently() {
        // 466px 圆表：70% 向下取整为 326px；右列占 96px → 230px，左列占 110px → 216px
        assertEquals(230, PlayerSideStripPolicy.maxStripWidthPx(466, occupiedPx = 96, oppositeOccupiedPx = 110, gapPx = 4))
        assertEquals(216, PlayerSideStripPolicy.maxStripWidthPx(466, occupiedPx = 110, oppositeOccupiedPx = 96, gapPx = 4))
    }

    @Test
    fun simultaneousGroups_fallBackToCenterWithGap() {
        // 416px 屏宽：双侧同开各自退回中线 208px，gap=4px 各退 2px → 左 121px，右 122px，中间刚好 4px
        assertEquals(121, PlayerSideStripPolicy.maxStripWidthPx(416, occupiedPx = 85, oppositeOccupiedPx = 84, bothOpen = true, gapPx = 4))
        assertEquals(122, PlayerSideStripPolicy.maxStripWidthPx(416, occupiedPx = 84, oppositeOccupiedPx = 85, bothOpen = true, gapPx = 4))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(82, occupiedPx = 40, oppositeOccupiedPx = 40, bothOpen = true, gapPx = 4))
    }

    @Test
    fun wideOppositeColumn_stillClampsBeforeOppositeEdge() {
        // 对侧列超宽越过 70% 线（140px）时，不能压到对侧列，需在 gap 之前停住（200-30-100-4=66）
        assertEquals(66, PlayerSideStripPolicy.maxStripWidthPx(200, occupiedPx = 30, oppositeOccupiedPx = 100, gapPx = 4))
    }

    @Test
    fun absentOppositeColumn_stillStopsAtSeventyPercent() {
        // 200px 屏宽 70% = 140px，扣除 50px 得 90px
        assertEquals(90, PlayerSideStripPolicy.maxStripWidthPx(200, occupiedPx = 50, oppositeOccupiedPx = 0))
    }

    @Test
    fun oversizedOrInvalidDimensions_areClamped() {
        // 120px 屏宽 70% = 84px，本侧占 85px → 归零
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(120, occupiedPx = 85, oppositeOccupiedPx = 20))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(0, occupiedPx = 40))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(-100, occupiedPx = 40))
        assertEquals(140, PlayerSideStripPolicy.maxStripWidthPx(200, occupiedPx = -10, oppositeOccupiedPx = -20))
    }
}
