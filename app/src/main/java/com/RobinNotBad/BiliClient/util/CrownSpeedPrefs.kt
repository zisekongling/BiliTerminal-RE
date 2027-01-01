package com.RobinNotBad.BiliClient.util

import android.content.Context
import com.RobinNotBad.BiliClient.R

/**
 * 旧版表冠每格滚动距离倍率（百分数字符串，"50" = 0.5×）。
 *
 * 现已迁入分场景灵敏度（[CrownTuning]）；当用户尚未写过场景键与旧浮点数键时，
 * 这里仍作为默认回退值读取，避免升级后老用户的倍率设置丢失。
 */
object CrownSpeedPrefs {

    /** 默认倍率：1.0×，与系统基准一致。 */
    const val DEFAULT_VALUE = "100"

    /** 可选档位的存储值（百分数）。 */
    val VALUES: List<String> = listOf("40", "60", "80", "100", "130", "160", "200")

    /** 与 [VALUES] 一一对应的本地化显示名。 */
    fun labels(context: Context): List<String> =
        context.resources.getStringArray(R.array.setting_crown_speed_labels).toList()

    /** 当前倍率（百分数）；越界或无法解析时回落默认 100。 */
    fun percent(): Int =
        SharedPreferencesUtil.getString(SettingsKeys.CROWN_SCROLL_SCALE, DEFAULT_VALUE)
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it in 20..400 }
            ?: 100

    /** 当前倍率（1.0 = 系统基准）。 */
    fun scale(): Float = percent() / 100f
}
