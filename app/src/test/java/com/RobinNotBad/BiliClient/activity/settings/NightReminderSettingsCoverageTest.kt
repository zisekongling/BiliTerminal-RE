package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 分组页与搜索必须消费同一份夜间提醒设置声明。真实跳转与开关另由设备用例验证。 */
class NightReminderSettingsCoverageTest {
    @Test fun nightReminderDeclarationIsRenderedInSearchTargetGroup() {
        val key = SharedPreferencesUtil.NIGHT_REMINDER_ENABLE
        val descriptor = NonPlayerSettings.row(key)
        assertEquals(GROUP_NOTIFY, descriptor.group)
        assertEquals(true, descriptor.default)
        val groupPage = File("src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt").readText()
        val body = groupPage.substringAfter("private fun buildNotifyGroup() {")
            .substringBefore("private fun buildDisguiseGroup()")
            .replace(Regex("\\s+"), "")
        assertTrue(groupPage.contains("GROUP_NOTIFY -> buildNotifyGroup()"))
        assertTrue("搜索落点漏掉已有夜间提醒", body.contains("sections.add(NonPlayerSettings.row(SharedPreferencesUtil.NIGHT_REMINDER_ENABLE).switch(this))"))
    }
}
