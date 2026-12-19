package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection

/** 搜索可以兼容旧标题。写入必须匹配原选项，不能猜测某个位置现在属于谁。 */
internal object SettingTargets {
    const val CHOICE_ID = "setting_choice_id"
    const val HIGHLIGHT_ID = "highlight_id"

    fun highlight(rows: List<SettingSection>, id: String?, title: String?): Int {
        if (!id.isNullOrBlank()) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) return index
        }
        return if (title.isNullOrEmpty()) -1 else rows.indexOfFirst { it.name == title }
    }

    fun choice(rows: List<SettingSection>, id: String?, value: String): Int {
        if (id.isNullOrBlank()) return -1
        var match = -1
        for ((index, row) in rows.withIndex()) {
            if (row.id != id || row.type != "list_choose") continue
            if (match >= 0 || !row.enabled) return -1
            val extra = row.extra as? SettingsAdapter.ListChooseHolder.ListChooseExtra ?: return -1
            if (extra.actualValues.indexOf(value) !in extra.displayNames.indices) return -1
            match = index
        }
        return match
    }
}
