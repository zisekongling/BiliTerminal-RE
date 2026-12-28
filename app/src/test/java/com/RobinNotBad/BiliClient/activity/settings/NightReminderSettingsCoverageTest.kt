package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 夜间提醒继续由通用偏好页持有，搜索目录必须走实际入口，不重复加开关。 */
class NightReminderSettingsCoverageTest {
    @Test fun nightReminderDeclarationPointsToExistingPreferencePage() {
        val descriptor = NonPlayerSettings.row(SharedPreferencesUtil.NIGHT_REMINDER_ENABLE)
        assertEquals("pref", descriptor.group)
        assertEquals(true, descriptor.default)
        val dir = File("src/main/java/com/RobinNotBad/BiliClient/activity/settings")
        val index = dir.resolve("SettingsIndex.kt").readText()
        assertTrue(index.contains("""row.group == "pref" -> openPage(a, SettingPrefActivity::class.java, name, row.key)"""))
        val pref = dir.resolve("SettingPrefActivity.kt").readText()
        assertTrue(pref.contains("SharedPreferencesUtil.NIGHT_REMINDER_ENABLE"))
        val notify = dir.resolve("SettingGroupActivity.kt").readText().substringAfter("private fun buildNotifyGroup() {")
            .substringBefore("private fun buildDisguiseGroup()")
        assertFalse("不要在通知设置重复添加夜间提醒", notify.contains("NIGHT_REMINDER_ENABLE"))
    }
}
