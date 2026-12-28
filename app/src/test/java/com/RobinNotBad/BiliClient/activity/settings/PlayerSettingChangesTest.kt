package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSettingChangesTest {
    @Test fun returningToDefaultRestoresPreviousCount() {
        val prefs = FakeSharedPreferences()
        val previous = SharedPreferencesUtil.sharedPreferences
        val rows = listOf(
            SettingSection("choose", "", "codec", "", "true"),
            SettingSection("switch", "", "audio", "", "false"),
            SettingSection("list_choose", "", "display", "", "surface"),
            SettingSection("input_int", "", "speed", "", "80"),
            SettingSection("nav", "", "link", "", "")
        )
        fun count() = rows.count(PlayerSettingChanges::isChanged)
        try {
            SharedPreferencesUtil.sharedPreferences = prefs
            assertEquals(0, count())
            prefs.edit().putBoolean("audio", true).putString("link", "ignored").apply()
            assertEquals(1, count())
            prefs.edit().putBoolean("codec", false).putString("display", "texture").putInt("speed", 116).apply()
            assertEquals(4, count())
            prefs.edit().putBoolean("codec", true).putString("display", "surface").putInt("speed", 80).apply()
            assertEquals(1, count())
            prefs.edit().putBoolean("audio", false).apply()
            assertEquals(0, count())
            assertTrue(prefs.contains("codec"))
        } finally {
            SharedPreferencesUtil.sharedPreferences = previous
        }
    }

    @Test fun numbersUseStoredTypeButOptionIdsRemainStrings() {
        assertFalse(PlayerSettingChanges.differs("1.00", 1f))
        assertFalse(PlayerSettingChanges.differs("01", 1))
        assertTrue(PlayerSettingChanges.differs("01", "1"))
        assertTrue(PlayerSettingChanges.differs("1.00", 1.5f))
    }
}
