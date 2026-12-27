package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Test

class LandscapeContentTest {
    @Test
    fun smallWindowsNeedNoExtraMargins() {
        assertEquals(0, LandscapeContent.insetPx(416, 1.75f))
        assertEquals(0, LandscapeContent.insetPx(480, 1f))
        assertEquals(0, LandscapeContent.insetPx(960, 2f))
        assertEquals(0, LandscapeContent.insetPx(0, 1f))
    }

    @Test
    fun mediumWindowsHaveAtLeast480dpForContent() {
        assertEquals(40, LandscapeContent.insetPx(561, 1f))
        assertEquals(120, LandscapeContent.insetPx(1200, 2f))
    }

    @Test
    fun largeTabletKeepsOneSixthPerSide() {
        assertEquals(160, LandscapeContent.insetPx(960, 1f))
        assertEquals(160, LandscapeContent.insetPx(960, 1.25f))
    }
}
