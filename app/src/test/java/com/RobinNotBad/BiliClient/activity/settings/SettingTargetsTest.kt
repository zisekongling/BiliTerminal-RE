package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingTargetsTest {
    private fun choice(id: String) = SettingSection(
        "list_choose", "默认值", id, "", "a",
        SettingsAdapter.ListChooseHolder.ListChooseExtra(listOf("甲", "乙"), listOf("a", "b"))
    )

    @Test fun `重排后按原键找到同名项`() {
        val rows = listOf(choice("other"), choice("wanted"))
        assertEquals(1, SettingTargets.choice(rows, "wanted", "b"))
        assertEquals(1, SettingTargets.highlight(rows, "wanted", "默认值"))
        assertEquals(0, SettingTargets.highlight(rows, null, "默认值"))
    }

    @Test fun `过期或不唯一的结果不会写给邻行`() {
        val row = choice("old")
        val rows = listOf(row)
        for (key in listOf(null, "", "deleted")) {
            assertEquals(-1, SettingTargets.choice(rows, key, "a"))
        }
        assertEquals(-1, SettingTargets.choice(rows, "old", "gone"))
        assertEquals(-1, SettingTargets.choice(rows + choice("old"), "old", "a"))
        row.enabled = false
        assertEquals(-1, SettingTargets.choice(rows, "old", "a"))
    }

    @Test fun `同键已换成开关或不再有候选项时丢弃`() {
        val row = SettingSection("switch", "开关", "old", "", "true")
        assertEquals(-1, SettingTargets.choice(listOf(row), "old", "a"))
        assertEquals(-1, SettingTargets.choice(emptyList(), "old", "a"))
        assertEquals(-1, SettingTargets.highlight(listOf(row), null, null))
    }
}
