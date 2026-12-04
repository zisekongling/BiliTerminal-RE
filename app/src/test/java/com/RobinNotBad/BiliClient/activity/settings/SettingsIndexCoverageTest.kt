package com.RobinNotBad.BiliClient.activity.settings

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 可见设置项必须进入总搜索，且索引名与页内用于 highlight 的行名同源。 */
class SettingsIndexCoverageTest {
    private val index = File(
        "src/main/java/com/RobinNotBad/BiliClient/activity/settings/SettingsIndex.kt"
    ).readText().replace(Regex("\\s+"), "")

    @Test
    fun `常驻设置与操作入口均有同名高亮索引`() {
        val required = listOf(
            "settingtext_settinggroupactivity_097" to "account",
            "appearance_background_pick" to "GROUP_APPEARANCE",
            "setting_index_ui_style" to "GROUP_APPEARANCE",
            "btn_reset" to "\"layout\"",
            "btn_preview" to "\"layout\"",
            "setting_recommend_restore_hide" to "\"lab\""
        )
        for ((name, group) in required) {
            val marker = "text(R.string.$name)"
            val start = index.indexOf(marker)
            assertTrue("索引缺少 $name", start >= 0)
            val end = index.indexOf('}', start).takeIf { it >= 0 } ?: index.length
            val block = index.substring(start, end)
            assertTrue("$name 必须跳到真实分组 $group", block.contains(group))
            assertTrue("$name 的跳转必须按同名行高亮", block.indexOf(marker, startIndex = marker.length) >= 0)
        }
    }

    @Test
    fun `灵动岛索引仍受功能总开关控制`() {
        assertTrue(index.contains("if(IslandPolicy.FEATURE_ENABLED)"))
    }
}
