package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 外观模块四：**正文行距**（反馈 #464）。
 *
 * ## 为什么要有这一档
 * #464 的根因是 Material 3 文本角色自带写死的行高（见 `res/values/styles_m3_pages.xml` 文件头），
 * 那部分已经靠「六个 TextAppearance 不再继承角色」根治。但根治之后仍有人觉得手表小屏上
 * 正文偏松（尤其两三行的动态正文与设置项说明），而且行高这件事没有主题属性可以承载
 * ——维度属性的 `?attr/` 间接层在真机解析不出来（同 [CornerStyle] 与 [AppearanceApplier] 的注释），
 * 所以只能走「内容视图遍历时给每个 TextView 设一次 `setLineSpacing`」。
 *
 * ## 两档的理由
 * 与圆角、描边一致：档位越少，需要预烤的东西越少。手表上一屏就几行字，
 * 「标准（= 现状）」与「紧凑」两档已经覆盖诉求，四档属于收益递减。
 *
 * ## 本对象不做几何计算、也不缓存
 * 它只回答「现在是什么档」「要不要在运行时覆盖」「覆盖时乘多少」，
 * 真正的遍历与 setLineSpacing 在 [AppearanceApplier]，它才是热点路径。
 */
object TextLineSpacing {

    /** SharedPreferences key。 */
    const val KEY = SettingsKeys.UI_TEXT_LINE_SPACING

    /** 标准：不动任何行距（= 修复 #464 之后的当前观感）。 */
    const val STANDARD = "standard"

    /** 紧凑：行距乘 0.92，两三行正文明显收紧。 */
    const val COMPACT = "compact"

    /** 默认档位。 */
    const val DEFAULT = STANDARD

    /** 供设置页 `listChoose` 使用的候选值（与 [DISPLAY_NAMES] 一一对应）。 */
    val VALUES = listOf(STANDARD, COMPACT)

    /** 供设置页展示的中文名（与 [VALUES] 一一对应）。 */
    val DISPLAY_NAMES = listOf(UiText.of("标准"), UiText.of("紧凑"))

    /**
     * 紧凑档的行距倍数（`TextView.setLineSpacing(0f, multiplier)` 的第二个参数）。
     *
     * 0.92 是「看不太出但两三行能省下一行」的量：再小（0.85 以下）11sp 的中文字在手表上会
     * 贴到上一行的降部，反而更难读。
     */
    const val COMPACT_MULTIPLIER = 0.92f

    /** 把存档值规整到合法档位；未知值一律回落 [DEFAULT]。 */
    fun normalize(saved: String?): String = if (saved != null && saved in VALUES) saved else DEFAULT

    /** 读取当前档位（已规整）。 */
    fun current(): String = normalize(SharedPreferencesUtil.getString(KEY, DEFAULT))

    /**
     * 是否需要在运行时覆盖行距。
     *
     * 默认档等于「什么都不做」，[AppearanceApplier] 靠它保持零开销。
     */
    fun needsRuntimeOverride(value: String = current()): Boolean = normalize(value) == COMPACT

    /** 档位 → 行距倍数；默认档返回 1f（= 不改）。 */
    fun multiplier(value: String = current()): Float = if (normalize(value) == COMPACT) COMPACT_MULTIPLIER else 1f
}
