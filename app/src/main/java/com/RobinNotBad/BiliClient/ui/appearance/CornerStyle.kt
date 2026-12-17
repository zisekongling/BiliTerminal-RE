package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.UiText

import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 外观模块二：**卡片圆角**。
 *
 * ## 为什么只有两档
 * 手表性能优先：档位越少，需要预烤的资源与运行时分枝越少。两档刚好覆盖核心诉求
 * （「要方的」/「要圆的」），四档属于收益递减。
 *
 * ## 两档的来历（已对上游实测核实）
 * - [SQUARE] = **还原原项目**。上游 BiliClient（gitee `develop`，HEAD `f2b1aca`）全项目唯一的
 *   卡片圆角是 `@dimen/card_round`（`values/dimens.xml` 第 7 行 = 6dp），经主题的
 *   `materialCardViewStyle=@style/CardStyle` 全局下发，布局里几乎不写圆角。
 *   **上游并不存在「0dp 直角」外观，也没有任何圆角设置项**——所以本档位叫「方角」但值是
 *   `card_round`，语义是「还原原项目」，不是「做成直角」。
 * - [ROUNDED] = 本项目主题化改造时给 6 套主题硬编码的值（12dp），保留下来作为可选项。
 *
 * ## 默认档位的选择
 * 默认 [SQUARE]。因为当前默认主题是「经典终端」，它本来就走 `@dimen/card_round`，
 * 所以默认档位 = **现有用户观感零变化**，不会因为引入本模块而突然改掉所有人的卡片外观。
 *
 * ## 真源是 dimen，不是这里的数字
 * 本对象只保存「档位存档位名」。实际 dp 值来自 `@dimen/card_round`（方角 6dp）与
 * `card_round_large`（圆角 12dp），两者**全平台统一、不在 `values-w300dp` 放大**：
 * 原项目 BiliClient 只有一个 `values/`、`card_round` 全局 6dp，宽屏放大是本项目后加的，
 * 会把「方角」在手机上变成 10dp 而看起来仍是圆的（实测过），与设置项语义冲突。
 * **本对象不做任何几何计算**，也不缓存——它不是热路径（只在读写设置时调用）。
 */
object CornerStyle {

    /** SharedPreferences key。 */
    const val KEY = SettingsKeys.UI_CORNER_RADIUS

    /** 方角：还原原项目 BiliClient 的 `card_round`。 */
    const val SQUARE = "square"

    /** 圆角：本项目主题化改造后各主题硬编码的 12dp。 */
    const val ROUNDED = "rounded"

    /** 默认档位。 */
    const val DEFAULT = SQUARE

    /** 供设置页 `listChoose` 使用的候选值（与 [DISPLAY_NAMES] 一一对应）。 */
    val VALUES = listOf(SQUARE, ROUNDED)

    /** 供设置页展示的中文名（与 [VALUES] 一一对应）。 */
    val DISPLAY_NAMES = listOf(UiText.of("方角"), UiText.of("圆角"))

    /**
     * 把存档值规整到合法档位。
     *
     * 未知值（用户改坏了 prefs、或将来删掉了某档）一律回落到 [DEFAULT]，
     * 避免设置页显示空白、以及下游 `when` 走进未定义分支。
     */
    fun normalize(saved: String?): String = if (saved != null && saved in VALUES) saved else DEFAULT

    /** 读取当前档位（已规整）。 */
    fun current(): String = normalize(SharedPreferencesUtil.getString(KEY, DEFAULT))

    /**
     * 档位 → dimen 资源 id。
     *
     * 这是圆角数值的**唯一真源**（全平台统一，无宽屏变体），XML 里的
     * `CardStyle*`/`ButtonStyle*` 直接引用 `@dimen/card_round`（即 [SQUARE] 档的值）。
     */
    fun radiusDimenResId(value: String = current()): Int = when (normalize(value)) {
        ROUNDED -> R.dimen.card_round_large
        else -> R.dimen.card_round
    }

    /** 档位 → 圆角像素值。 */
    fun radiusPx(context: Context, value: String = current()): Float =
        context.resources.getDimension(if (UiStyle.isStrict()) R.dimen.strict_corner_large else radiusDimenResId(value))

    /**
     * 当前档位是否需要**在运行时覆盖** XML 里已有的圆角。
     *
     * `false` 表示 XML 里 `CardStyle*`/`ButtonStyle*` 的 `@dimen/card_round` 已经是目标值，
     * 什么都不用做——这就是默认档「零运行时开销」的落点，也是 [AppearanceApplier] 的短路条件。
     */
    fun needsRuntimeOverride(value: String = current()): Boolean =
        normalize(value) != SQUARE
}
