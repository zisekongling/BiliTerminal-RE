package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.util.view.RoundInsets
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import org.junit.Assert.*
import org.junit.Test

class CalibrationGuidePolicyTest {
    private val pad = RoundInsets.PaddingPercents(0, 0, 0)
    private val display = ScreenProfile(466, 466, 0)
    private val circle = display.copy(shape = ScreenProfile.Shape.CIRCLE, left = 3, right = 3, top = 3, bottom = 3)

    @Test fun onlyNeverCalibratedAndNeverOffered() {
        fun offer(seen: Boolean = false, raw: String = "", pending: Boolean = false, notice: String = "", backup: String = "") =
            CalibrationGuidePolicy.offer(seen, raw, pending, notice, backup)
        assertTrue(offer()) // same eligibility for new installs and older installs after upgrade
        assertFalse(offer(seen = true)); assertFalse(offer(raw = circle.encode()))
        assertFalse(offer(raw = "broken")); assertFalse(offer(pending = true))
        assertFalse(offer(notice = "rollback")); assertFalse(offer(backup = circle.encode()))
    }

    @Test fun timeoutCannotBeExtendedBySwitchingPagesOrSleep() {
        assertFalse(CalibrationRegion.expired(100L, 60_099L)); assertTrue(CalibrationRegion.expired(100L, 60_100L))
        assertTrue(CalibrationRegion.expired(100L, 9_000_000L))
    }

    @Test fun noRecordIsNotASelectedSquare() {
        assertNull(CalibrationRegion.saved("", display, pad)); assertNull(CalibrationRegion.saved("invalid", display, pad))
    }

    @Test fun unavailableDisplayNeverOverwritesOrStretches() {
        assertNull(CalibrationRegion.saved(circle.encode(), display.copy(width = 400), pad))
        val tooSmall = ScreenProfile(32, 32, 0)
        assertNull(CalibrationRegion.saved(tooSmall.encode(), tooSmall, pad))
    }

    @Test fun asymmetricPhysicalOutlineUsesWindowOriginNotViewportScale() {
        val p = ScreenProfile(400, 500, 0, left = 12, top = 22, right = 28, bottom = 34)
        val out = requireNotNull(CalibrationRegion.saved(p.encode(), p, pad))
        assertEquals(CalibrationRegion.Box(12, 22, 372, 466), out.outline)
        assertEquals(CalibrationRegion.Box(4, -8, 364, 436), out.outline.atOrigin(8, 30))
        assertEquals(out.outline, out.safe)
    }

    @Test fun usesInscribedRectRatherThanOutermostCircleOrWidestRow() {
        val out = requireNotNull(CalibrationRegion.saved(circle.encode(), display, pad))
        val safe = circle.safe(pad)
        assertEquals(CalibrationRegion.Box(3, 3, 463, 463), out.outline)
        assertEquals(CalibrationRegion.Box(safe.left, safe.top, 466 - safe.right, 466 - safe.bottom), out.safe)
        assertTrue(out.safe.left > out.outline.left && out.safe.bottom < out.outline.bottom)
    }

    @Test fun frameRotatesRoundedCornersAndRespectsUserPadding() {
        val p = ScreenProfile(400, 500, 0, ScreenProfile.Shape.ROUNDED, 5, 10, 20, 30, listOf(30, 20, 10, 5))
        val equivalent = p.atRotation(1)
        val out = requireNotNull(CalibrationRegion.saved(p.encode(), ScreenProfile(500,400,1), RoundInsets.PaddingPercents(10,15,12)))
        assertEquals(equivalent, out.profile); assertEquals(CalibrationRegion.Box(10, 20, 470, 395), out.outline)
        assertTrue(out.safe.left >= 50 && out.safe.top >= 60)
    }
}
