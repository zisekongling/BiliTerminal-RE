package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class ThemeHardwareSpecTest {
    @Test fun finiteWhitelistAndBounds() {
        assertTrue(ThemeHardwareSpec(8, 1, "focus").valid())
        assertTrue(ThemeHardwareSpec(96, 10).valid())
        assertFalse(ThemeHardwareSpec().valid())
        assertFalse(ThemeHardwareSpec(7).valid())
        assertFalse(ThemeHardwareSpec(97).valid())
        assertFalse(ThemeHardwareSpec(playerSeekSeconds = 11).valid())
        assertFalse(ThemeHardwareSpec(playerDpad = "back").valid())
        assertFalse("settings.main" in ThemeHardwareSpec.LIST_PAGES)
    }
    @Test fun partialPulseAccumulatesWithoutDuplicateSeek() {
        val p = ThemeCrownSteps()
        assertEquals(0, p.next(.5f, 0, 2, "A"))
        assertEquals(1, p.next(.5f, 10, 2, "A"))
        assertEquals(0, p.next(1f, 11, 2, "A"))
        assertEquals(0, p.next(.5f, 100, 2, "A"))
        assertEquals(2, p.next(.5f, 130, 2, "A"))
    }
    @Test fun trailingFastTickDeliveredWithoutAnotherInput() {
        val p = ThemeCrownSteps()
        assertEquals(1, p.next(1f, 0, 1, "A"))
        assertEquals(0, p.next(1f, 30, 1, "A"))
        assertEquals(90L, p.pendingDelay(30))
        assertEquals(0, p.drain(119))
        assertEquals(1, p.drain(120))
        assertNull(p.pendingDelay(120))
        assertEquals(0, p.next(1f, 125, 1, "A"))
        assertEquals(0, p.drain(500))
        assertNull(p.pendingDelay(500))
    }
    @Test fun ownerDeviceBackgroundAndGapsDiscardOldMotion() {
        val p = ThemeCrownSteps()
        assertEquals(0, p.next(.6f, 0, 2, "A"))
        assertEquals(0, p.next(.6f, 20, 2, "B"))
        assertEquals(0, p.next(.6f, 30, 3, "B"))
        assertEquals(0, p.next(.6f, 500, 3, "B"))
        p.reset()
        assertEquals(0, p.next(.6f, 510, 3, "B"))
        assertEquals(0, p.next(.6f, 100, 3, "B"))
    }
    @Test fun nonFiniteAndSpikesStayBounded() {
        val p = ThemeCrownSteps()
        assertEquals(3, p.next(Float.MAX_VALUE, 2, 1, "A"))
        assertEquals(0, p.next(Float.NaN, 3, 1, "A"))
        assertEquals(-3, p.next(-100f, 4, 1, "A"))
    }
    @Test fun seekUsesMediaTimeAndStopsAtBothEnds() {
        assertEquals(15_000L, themeSeekTarget(10_000, 25_000, 1, 5))
        assertEquals(25_000L, themeSeekTarget(24_000, 25_000, 3, 10))
        assertEquals(0L, themeSeekTarget(50, 25_000, -3, 10))
        assertNull(themeSeekTarget(25_000, 25_000, 1, 5))
        assertNull(themeSeekTarget(0, 25_000, -1, 5))
        assertNull(themeSeekTarget(0, 0, 1, 5))
        assertNull(themeSeekTarget(0, 25_000, 0, 5))
        assertEquals(Long.MAX_VALUE, themeSeekTarget(Long.MAX_VALUE - 1, Long.MAX_VALUE, 1, 10))
    }
}
