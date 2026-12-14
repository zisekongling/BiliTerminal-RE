package com.RobinNotBad.BiliClient.ui.appearance

import android.content.Context
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 外观模块四：**卡片描边明显度**。
 *
 * ## 它解决什么问题
 * 手表屏幕小、卡片底色与页面底色本来就接近，默认的 `CardStyle` 是 `strokeWidth=0dp`
 * （`res/values/styles.xml` 注释写明了原因：逐帧重算阴影 / 描边在低端表上掉帧），
 * 于是「卡片边界在哪」全靠明暗差。给两档加粗就是给需要的人一条出路，不需要的人保持 0 开销。
 *
 * ## 为什么默认「跟随主题」而不是直接加粗
 * 本项目的观感已经过多次对齐（经典终端 / 六套主题 / 玻璃质感各自的 `strokeWidth` 都不同，
 * 玻璃主题本来就是 1dp）。默认档必须等于**现状**，否则一升级所有用户的界面都变了。
 * 所以默认档不做任何运行时写入，[needsRuntimeOverride] 为 false 时 [AppearanceApplier] 整条短路。
 *
 * ## 只改 `MaterialCardView`
 * 描边是 Material 卡片的属性（`strokeWidth` / `strokeColor`）；普通 `androidx.cardview.CardView`
 * 根本没有描边 API，`MaterialButton` 的描边语义是「轮廓按钮」，加粗会把按钮画变形。
 * 所以本模块只碰 `MaterialCardView`，其描边色仍由主题的 `strokeColor`（`?attr/colorOutlineVariant`）决定。
 */
object CardStrokeStyle {

    /** SharedPreferences key。 */
    const val KEY = SettingsKeys.UI_CARD_STROKE

    /** 跟随主题：不改任何卡片的描边，等于现状。 */
    const val THEME = "theme"

    /** 细：1dp，刚好能看出边界又不抢戏。 */
    const val THIN = "thin"

    /** 明显：2dp，表上离得远也能分清卡片。 */
    const val BOLD = "bold"

    /** 默认档位。 */
    const val DEFAULT = THEME

    private const val THIN_DP = 1f
    private const val BOLD_DP = 2f

    /** 供设置页 `listChoose` 使用的候选值（与 [DISPLAY_NAMES] 一一对应）。 */
    val VALUES = listOf(THEME, THIN, BOLD)

    /** 供设置页展示的中文名（与 [VALUES] 一一对应）。 */
    val DISPLAY_NAMES = listOf(UiText.of("跟随主题"), UiText.of("细"), UiText.of("明显"))

    /** 把存档值规整到合法档位；未知值（改坏的 prefs、将来删掉的档）一律回落到 [DEFAULT]。 */
    fun normalize(saved: String?): String = if (saved != null && saved in VALUES) saved else DEFAULT

    /** 读取当前档位（已规整）。 */
    fun current(): String = normalize(SharedPreferencesUtil.getString(KEY, DEFAULT))

    /**
     * 当前档位是否需要**在运行时覆盖**卡片已有的描边。
     *
     * `false` 表示不改任何东西——这就是默认档「零运行时开销」的落点，
     * 也是 [AppearanceApplier] 的短路条件之一。
     */
    fun needsRuntimeOverride(value: String = current()): Boolean = normalize(value) != THEME

    /** 档位 → 描边宽度（dp）。[THEME] 返回 0，调用方不该在那一档使用本值。 */
    fun strokeDp(value: String = current()): Float = when (normalize(value)) {
        THIN -> THIN_DP
        BOLD -> BOLD_DP
        else -> 0f
    }

    /** 档位 → 描边像素值。 */
    fun strokePx(context: Context, value: String = current()): Float =
        strokeDp(value) * context.resources.displayMetrics.density
}
