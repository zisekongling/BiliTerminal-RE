package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil as Prefs

/** 折叠摘要只统计与默认值不同的设置。用户改回原值时保留其显式保存的偏好。 */
internal object PlayerSettingChanges {
    fun isChanged(section: SettingSection): Boolean {
        val key = section.id
        if (key.isNullOrBlank() || !Prefs.contains(key)) return false
        val initial = section.defaultValue
        val current = when (section.type) {
            "switch", "choose" -> (section.extra as? SettingsAdapter.SwitchExtra)?.readValue?.invoke()
                ?: Prefs.getBoolean(key, initial.toBoolean())
            "input_int" -> (section.extra as? SettingsAdapter.InputExtra)?.readInt?.invoke()
                ?: Prefs.getInt(key, initial.toIntOrNull() ?: return false)
            "input_float" -> Prefs.getFloat(key, initial.toFloatOrNull() ?: return false)
            "list_choose" -> (section.extra as? SettingsAdapter.ListChooseHolder.ListChooseExtra)?.readValue?.invoke()
                ?: Prefs.getString(key, initial)
            "input_string", "input_digits" -> Prefs.getString(key, initial)
            else -> return false
        }
        return differs(initial, current)
    }

    /** 数值按存档类型比较。列表项的字符串是标识符，不能把 "01" 和 "1" 合并。 */
    internal fun differs(initial: String, current: Any?): Boolean = when (current) {
        is Boolean -> current != initial.toBoolean()
        is Int -> current != initial.toIntOrNull()
        is Float -> current != initial.toFloatOrNull()
        is String -> current != initial
        else -> false
    }
}
