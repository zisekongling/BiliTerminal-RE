package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 分组页与搜索必须消费同一份隐私设置声明。真实跳转与开关另由设备用例验证。 */
class PrivacyModeSettingsCoverageTest {
    @Test fun privacyModeDeclarationIsRenderedInSearchTargetGroup() {
        val key = SharedPreferencesUtil.PRIVACY_MODE
        val descriptor = NonPlayerSettings.row(key)
        assertEquals(GROUP_DISGUISE, descriptor.group)
        assertEquals(false, descriptor.default)
        val groupPage = File("src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingGroupActivity.kt").readText()
        val body = groupPage.substringAfter("private fun buildDisguiseGroup() {")
            .substringBefore("private fun buildDownloadGroup()")
            .replace(Regex("\\s+"), "")
        assertTrue(groupPage.contains("GROUP_DISGUISE -> buildDisguiseGroup()"))
        assertTrue("搜索落点漏掉已有隐私模式", body.contains("sections.add(NonPlayerSettings.row(SharedPreferencesUtil.PRIVACY_MODE).switch(this))"))
    }
}
