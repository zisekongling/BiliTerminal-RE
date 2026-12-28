package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundScreenCompatTest {
    private val pageOptions = mapOf(
        "ui_round_topbar" to SettingsKeys.UI_ROUND_TOPBAR,
        "ui_round_reply" to SettingsKeys.UI_ROUND_REPLY,
        "ui_round_dialog_image" to SettingsKeys.UI_ROUND_IMAGE
    )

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
    fun oldDialogImageValueAffectsOnlyViewerAndRetiredSwitchesCannotOverrideGeneral() {
        val previous = SharedPreferencesUtil.sharedPreferences
        try {
            val prefs = FakeSharedPreferences()
            SharedPreferencesUtil.sharedPreferences = prefs
            val legacy = listOf("player_ui_round_controls", "media_ui_round_layout", "ui_round_menu",
                "ui_round_download", "ui_round_reading", "ui_round_disguise", "ui_round_dialog_image")
            for (general in listOf(false, true)) {
                legacy.forEach { SharedPreferencesUtil.putBoolean(it, !general) }
                SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND, general)
                assertEquals(general, RoundScreenCompat.resolveRoundOption(SettingsKeys.UI_ROUND) { !general })
                assertEquals(!general, RoundScreenCompat.resolveRoundOption(SettingsKeys.UI_ROUND_IMAGE) { general })
            }
        } finally {
            SharedPreferencesUtil.sharedPreferences = previous
        }
    }

    @Test
    fun pageOptionsFollowTheirCurrentFallbackUntilExplicitlySetAndStayIndependent() {
        val previous = SharedPreferencesUtil.sharedPreferences
        try {
            for ((expectedKey, key) in pageOptions) {
                assertEquals(expectedKey, key)
                val prefs = FakeSharedPreferences()
                SharedPreferencesUtil.sharedPreferences = prefs
                assertTrue(key, RoundScreenCompat.resolveRoundOption(key) { true })
                assertFalse(key, RoundScreenCompat.resolveRoundOption(key) { false })
                assertFalse(key, prefs.contains(key))

                for (enabled in listOf(false, true)) {
                    SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND, !enabled)
                    SharedPreferencesUtil.putBoolean(key, enabled)
                    val before = prefs.getAll()
                    assertEquals(key, enabled, RoundScreenCompat.resolveRoundOption(key) {
                        error("显式设置 $key 后不应再查询默认状态")
                    })
                    for (other in pageOptions.values - key) {
                        assertEquals("$key 不应影响 $other", !enabled,
                            RoundScreenCompat.resolveRoundOption(other) { !enabled })
                    }
                    assertEquals("读取 $key 或其他开关不应改写偏好", before, prefs.getAll())
                }
            }
        } finally {
            SharedPreferencesUtil.sharedPreferences = previous
        }
    }

    @Test
    fun quickActionsChangeOnlyFiveOptionsAndPaddingAndNeverTouchVideoFit() {
        val previous = SharedPreferencesUtil.sharedPreferences
        try {
            val prefs = FakeSharedPreferences()
            SharedPreferencesUtil.sharedPreferences = prefs

            val layout = pageOptions.values + SettingsKeys.UI_ROUND
            val switches = layout + SettingsKeys.UI_ROUND_LIST_EFFECT
            val padding = listOf(SettingsKeys.PADDING_H, SettingsKeys.PADDING_TOP, SettingsKeys.PADDING_BOTTOM)
            val fit = SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT
            RoundScreenCompat.applyAllRoundAdaptations(true)
            assertEquals((switches + padding).toSet(), prefs.all.keys)
            for (key in switches) assertTrue(key, prefs.getBoolean(key, false))
            assertEquals(listOf(5, 3, 0), padding.map { prefs.getInt(it, -1) })
            assertFalse(RoundScreenCompat.isPlayerRoundVideoFitEnabled())

            SharedPreferencesUtil.putBoolean(fit, true)
            RoundScreenCompat.resetRoundLayout()
            for (key in layout) assertFalse(key, prefs.getBoolean(key, true))
            assertTrue(prefs.getBoolean(SettingsKeys.UI_ROUND_LIST_EFFECT, false))
            assertTrue(RoundScreenCompat.isPlayerRoundVideoFitEnabled())
            assertEquals(listOf(0, 0, 0), padding.map { prefs.getInt(it, -1) })

            RoundScreenCompat.applyAllRoundAdaptations(true)
            RoundScreenCompat.applyAllRoundAdaptations(false)
            for (key in switches) assertFalse(key, prefs.getBoolean(key, true))
            assertTrue(RoundScreenCompat.isPlayerRoundVideoFitEnabled())
            assertEquals(listOf(0, 0, 0), padding.map { prefs.getInt(it, -1) })
        } finally {
            SharedPreferencesUtil.sharedPreferences = previous
        }
    }
}
