package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RightSwipeEdgeBandTest {
    private fun band(w: Int = 360, h: Int = 720, left: Int = 24, ml: Int = 0, mt: Int = 0,
                     mr: Int = 0, mb: Int = 0, max: Int = 200) =
        RightSwipeEdgeBand.calculate(w, h, left, ml, mt, mr, mb, max)

    @Test fun onlyTheMiddleOfThePhysicalLeftEdgeIsRequested() {
        assertEquals(RightSwipeEdgeBand(0, 260, 24, 460), band())
    }

    @Test fun respectsMandatoryInsetsOnRoundDisplays() {
        assertEquals(RightSwipeEdgeBand(4, 12, 20, 148), band(160, 180, 20, 4, 12, 0, 32))
    }

    @Test fun followsResizeAndDensityCap() {
        assertEquals(RightSwipeEdgeBand(0, 0, 38, 100), band(320, 100, 38))
        assertEquals(RightSwipeEdgeBand(0, 160, 24, 560), band(max = 400))
    }

    @Test fun doesNotClaimTheRightEdgeEvenWithBrokenReportedInsets() {
        assertEquals(RightSwipeEdgeBand(0, 260, 150, 460), band(w = 300, left = 900))
        assertEquals(RightSwipeEdgeBand(0, 260, 10, 460), band(w = 300, left = 900, mr = 290))
    }

    @Test fun buttonNavigationOrNoOptionalSpaceHasNoExclusion() {
        assertNull(band(left = 0))
        assertNull(band(ml = 24))
        assertNull(band(mt = 400, mb = 320))
        assertNull(band(w = 0))
        assertNull(band(h = 0))
        assertNull(band(max = 0))
    }
}
