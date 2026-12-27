package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSideStripPolicyTest {
    @Test
    fun singleGroup_usesAllSpaceBetweenColumns() {
        assertEquals(112, PlayerSideStripPolicy.maxStripWidthPx(240, 64, 64, bothOpen = false))
        assertEquals(141, PlayerSideStripPolicy.maxStripWidthPx(213, 36, 36, bothOpen = false))
    }

    @Test
    fun roundScreen_reservesUnequalPaddingAndColumnWidths() {
        assertEquals(260, PlayerSideStripPolicy.maxStripWidthPx(466, 96, 110, bothOpen = false))
        assertEquals(260, PlayerSideStripPolicy.maxStripWidthPx(466, 110, 96, bothOpen = false))
    }

    @Test
    fun simultaneousGroups_shareSpaceWithoutOverlapping() {
        assertEquals(70, PlayerSideStripPolicy.maxStripWidthPx(213, 40, 32, bothOpen = true))
    }

    @Test
    fun leavesOneGapBetweenTheStripAndItsNeighbor() {
        assertEquals(243, PlayerSideStripPolicy.maxStripWidthPx(416, 85, 84, bothOpen = false, gapPx = 4))
        assertEquals(121, PlayerSideStripPolicy.maxStripWidthPx(416, 85, 84, bothOpen = true, gapPx = 4))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(82, 40, 40, bothOpen = true, gapPx = 4))
    }

    @Test
    fun absentColumn_leavesItsWidthAvailable() {
        assertEquals(150, PlayerSideStripPolicy.maxStripWidthPx(200, 0, 50, bothOpen = false))
    }

    @Test
    fun oversizedOrInvalidDimensions_areClamped() {
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(120, 60, 61, bothOpen = false))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(-100, 40, 0, bothOpen = false))
        assertEquals(200, PlayerSideStripPolicy.maxStripWidthPx(200, -10, -20, bothOpen = false))
    }
}
