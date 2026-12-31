package com.RobinNotBad.BiliClient.util

import android.content.Context
import com.RobinNotBad.BiliClient.R

/**
 * 表冠每格滚动距离的公共可调项（公共构建没有私有灵敏度注入时生效）。
 *
 * 换算口径：位移 = 轴值 × 系统滚动基准（`config_verticalScrollFactor`，正常机 64dp × density）× 倍率，
 * 因此倍率直接线性改变每格滚动的像素数：1.0× 即系统基准量（手表上约 64dp）。
 * 用户在「设置 → 手表操作 → 表冠与输入 → 表冠滚动倍率」里调整，存百分数字符串（"50" = 0.5×）。
 *
 * 私有构建由 `FeatureHolder` 提供按控件分档的灵敏度（见 [OptionalFeatures.inputSensitivity]），
 * 它优先于这里的倍率，所以私有包不受本项影响。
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
