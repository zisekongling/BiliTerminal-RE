package com.RobinNotBad.BiliClient.ui.widget

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CrownCapturePreferenceTest {
    private val original = SharedPreferencesUtil.sharedPreferences

    @Before fun setUp() { SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences() }
    @After fun tearDown() { SharedPreferencesUtil.sharedPreferences = original }

    @Test fun closePersistsUntilSwitchIsTurnedBackOn() {
        val first = CrownCapturePreference()
        assertTrue(first.visible)
        first.close()
        assertFalse(first.visible)
        val restarted = CrownCapturePreference()
        assertFalse(restarted.enabled)
        restarted.show()
        assertFalse(restarted.visible)
        SharedPreferencesUtil.putBoolean(SettingsKeys.CROWN_CAPTURE_ENABLED, true)
        restarted.show()
        assertTrue(restarted.visible)
        assertTrue(CrownCapturePreference().visible)
    }

    @Test fun successfulSaveOnlyHidesForThisRun() {
        val preference = CrownCapturePreference()
        preference.saved()
        assertFalse(preference.visible)
        assertTrue(preference.enabled)
        assertTrue(CrownCapturePreference().visible)
        preference.show()
        assertTrue(preference.visible)
    }

    @Test fun lateSaveCannotUndoDisabledSwitch() {
        val preference = CrownCapturePreference()
        SharedPreferencesUtil.putBoolean(SettingsKeys.CROWN_CAPTURE_ENABLED, false)
        preference.saved()
        assertFalse(preference.visible)
        assertFalse(CrownCapturePreference().visible)
    }
}
