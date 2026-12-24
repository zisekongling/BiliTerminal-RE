package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSettingsCardSizingTest {
    @Test fun compactSquareViewportPrioritisesListOverTheOldSixtyPercentOfScreenCap() {
        // 240px 屏去掉状态栏、顶栏、卡片外边距后，只有 176px 可用。
        // 旧上限取整个屏 60%（144px）；有些 ROM 的资源指标更小。
        val height = PlayerSettingsCardSizing.maxHeightPx(176, 1f, 1f)
        assertEquals(154, height)
        assertTrue(height > 144)
        assertEquals(22, 176 - height)
    }

    @Test fun largeFontCanGrowTheCardWithoutStealingItsDismissStrip() {
        val normal = PlayerSettingsCardSizing.maxHeightPx(240, 1f, 1f)
        val large = PlayerSettingsCardSizing.maxHeightPx(240, 1f, 2f)
        assertEquals(168, normal)
        assertEquals(208, large)
        assertTrue(large > normal)
        assertTrue(240 - large >= 24)
    }

    @Test fun highDensityAndVeryShortContentStayWithinActualBounds() {
        assertEquals(105, PlayerSettingsCardSizing.maxHeightPx(120, 2f, 2f))
        assertEquals(9, PlayerSettingsCardSizing.maxHeightPx(10, 3f, 2f))
        assertEquals(0, PlayerSettingsCardSizing.maxHeightPx(0, 1f, 1f))
        assertEquals(0, PlayerSettingsCardSizing.maxHeightPx(-1, 1f, 1f))
    }

    @Test fun largeDisplayMaintainsOldAbsoluteCapAndRelativeSize() {
        assertEquals(480, PlayerSettingsCardSizing.maxHeightPx(900, 2f, 1f))
        assertEquals(335, PlayerSettingsCardSizing.maxHeightPx(500, 1.5f, 1f))
    }

    @Test fun abnormalDensityOrFontScaleFallsBackToSafeDefaults() {
        val expected = PlayerSettingsCardSizing.maxHeightPx(180, 1f, 1f)
        assertEquals(expected, PlayerSettingsCardSizing.maxHeightPx(180, Float.NaN, Float.NaN))
        assertEquals(expected, PlayerSettingsCardSizing.maxHeightPx(180, 0f, 0f))
    }
}
