package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundScreenCompatTest {
    @Test
    fun explicitRoundModeWinsWithoutProbingTheDevice() {
        assertTrue(RoundScreenCompat.resolveMode(true) { error("显式开启不应探测设备") })
        assertFalse(RoundScreenCompat.resolveMode(false) { error("显式关闭不应探测设备") })
    }

    @Test
    fun missingPreferenceFollowsTheCurrentFallbackResult() {
        assertTrue(RoundScreenCompat.resolveMode(null) {
            RoundScreenCompat.isLikelyRoundWatch(480, 480, 2f, true, "acme")
        })
        assertFalse(RoundScreenCompat.resolveMode(null) {
            RoundScreenCompat.isLikelyRoundWatch(402, 476, 2f, true, "acme")
        })
        assertFalse(RoundScreenCompat.resolveMode(null) { false })
    }

    @Test
    fun brandWatchWithSquareSmallScreenFallsBack() {
        assertTrue(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 480,
                heightPx = 480,
                density = 2f,
                watchUi = false,
                brandHints = "OPPO Watch 4 Pro"
            )
        )
    }

    @Test
    fun wearUiWithUnknownBrandFallsBack() {
        assertTrue(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 454,
                heightPx = 454,
                density = 2f,
                watchUi = true,
                brandHints = "acme"
            )
        )
    }

    @Test
    fun rectangularWatchIsNotForcedRound() {
        assertFalse(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 402,
                heightPx = 476,
                density = 2f,
                watchUi = true,
                brandHints = "OPPO Watch"
            )
        )
    }

    @Test
    fun unknownSquareDeviceIsNotForcedRound() {
        assertFalse(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 480,
                heightPx = 480,
                density = 2f,
                watchUi = false,
                brandHints = "acme"
            )
        )
    }

    @Test
    fun largeRoundScreenIsNotTreatedAsWatchFallback() {
        assertFalse(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 800,
                heightPx = 800,
                density = 2f,
                watchUi = true,
                brandHints = "oppo"
            )
        )
    }

    @Test
    fun invalidDisplayMetricsAreRejected() {
        assertFalse(RoundScreenCompat.isLikelyRoundWatch(0, 0, 2f, true, "oppo"))
        assertFalse(RoundScreenCompat.isLikelyRoundWatch(480, 480, 0f, true, "oppo"))
    }

    @Test
    fun mediaRoundModePrefersExplicitSubSwitchThenGlobalThenDevice() {
        assertTrue(RoundScreenCompat.resolveMediaRoundMode(true, false) { false })
        assertFalse(RoundScreenCompat.resolveMediaRoundMode(false, true) { true })
        assertTrue(RoundScreenCompat.resolveMediaRoundMode(null, true) { false })
        assertFalse(RoundScreenCompat.resolveMediaRoundMode(null, false) { true })
        assertTrue(RoundScreenCompat.resolveMediaRoundMode(null, null) { true })
        assertFalse(RoundScreenCompat.resolveMediaRoundMode(null, null) { false })
    }

    @Test
    fun dialogImageFollowsGeneralUntilExplicitlySetWithoutSavingTheFallback() {
        val previous = SharedPreferencesUtil.sharedPreferences
        try {
            val prefs = FakeSharedPreferences()
            SharedPreferencesUtil.sharedPreferences = prefs
            val key = SettingsKeys.UI_ROUND_DIALOG_IMAGE
            assertEquals("ui_round_dialog_image", key)
            assertTrue(RoundScreenCompat.resolveDialogImageRoundMode { true })
            assertFalse(RoundScreenCompat.resolveDialogImageRoundMode { false })
            assertFalse(prefs.contains(key))

            for (enabled in listOf(false, true)) {
                SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND, !enabled)
                SharedPreferencesUtil.putBoolean(key, enabled)
                assertEquals(enabled, RoundScreenCompat.resolveDialogImageRoundMode {
                    error("设过避让开关后不应再查询通用圆屏状态")
                })
                assertEquals(!enabled, prefs.getBoolean(SettingsKeys.UI_ROUND, enabled))
            }
        } finally {
            SharedPreferencesUtil.sharedPreferences = previous
        }
    }

    @Test
    fun applyAllRoundAdaptationsSetsAllSixSwitchesAndRecommendedPadding() {
        val previous = SharedPreferencesUtil.sharedPreferences
        try {
            val prefs = FakeSharedPreferences()
            SharedPreferencesUtil.sharedPreferences = prefs

            RoundScreenCompat.applyAllRoundAdaptations(true)
            assertTrue(prefs.getBoolean(SettingsKeys.UI_ROUND, false))
            assertTrue(prefs.getBoolean(SettingsKeys.UI_ROUND_LIST_EFFECT, false))
            assertTrue(prefs.getBoolean(SettingsKeys.PLAYER_UI_ROUND_CONTROLS, false))
            assertTrue(prefs.getBoolean(SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT, false))
            assertTrue(prefs.getBoolean(SettingsKeys.MEDIA_UI_ROUND_LAYOUT, false))
            assertTrue(prefs.getBoolean(SettingsKeys.UI_ROUND_DIALOG_IMAGE, false))
            assertTrue(RoundScreenCompat.isPlayerRoundVideoFitEnabled())
            assertEquals(5, prefs.getInt(SettingsKeys.PADDING_H, -1))
            assertEquals(3, prefs.getInt(SettingsKeys.PADDING_TOP, -1))
            assertEquals(0, prefs.getInt(SettingsKeys.PADDING_BOTTOM, -1))

            RoundScreenCompat.applyAllRoundAdaptations(false)
            assertFalse(prefs.getBoolean(SettingsKeys.UI_ROUND, true))
            assertFalse(prefs.getBoolean(SettingsKeys.UI_ROUND_LIST_EFFECT, true))
            assertFalse(prefs.getBoolean(SettingsKeys.PLAYER_UI_ROUND_CONTROLS, true))
            assertFalse(prefs.getBoolean(SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT, true))
            assertFalse(prefs.getBoolean(SettingsKeys.MEDIA_UI_ROUND_LAYOUT, true))
            assertFalse(prefs.getBoolean(SettingsKeys.UI_ROUND_DIALOG_IMAGE, true))
            assertFalse(RoundScreenCompat.isPlayerRoundVideoFitEnabled())
            assertEquals(0, prefs.getInt(SettingsKeys.PADDING_H, -1))
            assertEquals(0, prefs.getInt(SettingsKeys.PADDING_TOP, -1))
            assertEquals(0, prefs.getInt(SettingsKeys.PADDING_BOTTOM, -1))
        } finally {
            SharedPreferencesUtil.sharedPreferences = previous
        }
    }
}
