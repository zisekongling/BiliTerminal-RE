package com.RobinNotBad.BiliClient.ui.appearance

import android.app.Activity
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 外观模块：**界面风格**（整体观感的成套切换）。
 *
 * 常规风格组合配色、明暗和玻璃。严格档单独采用 Wear Material 3 的暗色与尺寸，
 * 只改变显示时的取值，保留其它风格使用的偏好。
 *
 * ## 为什么是列表而不是开关
 * 以后要加「苹果风」之类的新风格，按下面的约定加一份样式定义就行，不用再动这个对象的结构：
 * 1. 新建一个 `res/values/themes_<风格>.xml`，写该风格的样式与一个 [overlayResId] 对应的覆盖层；
 * 2. 在 [VALUES] / [DISPLAY_NAMES] 各加一项，在 [overlayResId] 加一个分支；
 * 3. 在 `strings.xml` 加一条文案（若显示名不用字面量）。
 * 布局与页面代码一律不动——这是本模块存在的意义。
 *
 * ## 机制
 * [applyTo] 在 `BaseActivity.onCreate` 里（`setTheme` 之后、[GlassStyle] 之前）对 Activity 主题
 * `applyStyle(force = true)` 一次：经典覆盖层替换 `radioButtonStyle` / `switchStyle` 两个具体样式引用
 * 与一批播放器皮肤属性（见 `attrs_ui_style.xml`）；`materialCardViewStyle` / `materialButtonStyle`
 * 交给调色板给——覆盖层在调色板之后叠，同名属性会把它盖掉。能量没有调色板，这两项仍在它自己的覆盖层里。
 * 默认的 Material 3 不叠任何覆盖层，`overlayResId` 返回 0。
 * 经典还会先叠一层配色调色板（[paletteResId]）：PR #48 把不少颜色改成了 M3 颜色角色，
 * 形状覆盖层换不掉它们，得按当前 7 套配色把角色映射回旧值；卡片样式按配色分两份
 * （六套给 `CardStyle.Classic`，终端给 `CardStyle.Classic.Terminal`），按钮样式只有终端给。
 *
 * 开关控件本身的形状没法只靠样式换（MaterialSwitch 与旧 SwitchMaterial 是两个类），
 * 经典风格下由 [ClassicSwitchFactory] 在内容视图挂上之后把控件换掉，见它的注释。
 */
object UiStyle {

    const val KEY = SettingsKeys.UI_STYLE

    /** Material 3（PR #48 起的观感），默认。 */
    const val M3 = "m3"

    /** Wear Material 3 基准，使用 AndroidX 的固定调色板。 */
    const val STRICT = "m3_strict"

    /**
     * 旧版第五档「液态玻璃」的存档值，**只用于迁移**。
     *
     * 26.12.17 起液态玻璃不再是一种风格，而是独立开关（[isLiquid] / `SettingsKeys.UI_LIQUID_GLASS`）。
     * 读到这个旧值一律迁成「严格 M3 + 液态开关开启」，见 [current]。
     */
    const val LIQUID = "liquid_glass"

    /**
     * 能量：卡片画边界（1dp 描边）、按钮成胶囊、标题收紧。
     *
     * 见 `res/values/themes_ui_style_energy.xml`。与「经典」的区别是**不叠调色板**：
     * 它只换材料与形状，颜色一律取 M3 颜色角色，所以 7 套配色与明暗两种模式自动跟着走。
     */
    const val ENERGY = "energy"

    /** 经典：PR #48 之前的观感。 */
    const val CLASSIC = "classic"

    const val DEFAULT = M3

    /** 存进偏好里的取值，顺序即列表显示顺序。液态玻璃已拆成独立开关，不再在这里。 */
    val VALUES = listOf(M3, STRICT, ENERGY, CLASSIC)

    /** 列表里显示的档位名。 */
    val DISPLAY_NAMES = listOf(
        UiText.of("Material 3"), UiText.of("严格 M3"),
        UiText.of("能量"), UiText.of("经典")
    )

    /** 把存档值规整到合法档位；旧液态玻璃档位迁到严格 M3；不认识的值一律当默认。 */
    fun normalize(value: String?): String = when {
        value == LIQUID -> STRICT
        value != null && value in VALUES -> value
        else -> DEFAULT
    }

    /**
     * 当前界面风格。读到旧版第五档 `liquid_glass` 时顺手迁移成
     * 「严格 M3 + 液态玻璃开关开启」，保住用户原来的观感（写入是同步的，只发生一次）。
     */
    fun current(): String {
        val raw = SharedPreferencesUtil.getString(KEY, DEFAULT)
        if (raw == LIQUID) {
            SharedPreferencesUtil.putStringSync(KEY, STRICT)
            SharedPreferencesUtil.putBooleanSync(SettingsKeys.UI_LIQUID_GLASS, true)
            return STRICT
        }
        return normalize(raw)
    }

    fun isClassic(style: String = current()): Boolean = normalize(style) == CLASSIC

    /** 严格 M3：共用 Wear M3 的形状、触控尺寸、暗色角色和随屏宽变化的字号。 */
    fun isStrict(style: String = current()): Boolean = normalize(style) == STRICT

    /**
     * 液态玻璃效果是否开启。与界面风格互相独立：任何风格下都能开，控件形状仍按各自风格。
     * 见 [SettingsKeys.UI_LIQUID_GLASS]。
     */
    fun isLiquid(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_LIQUID_GLASS, false)

    /**
     * 莫奈取色开关是否打开（Android 12+ 系统动态色）。是否真的能用见
     * [ColorScheme.isMonetAvailable]：关闭、旧系统或系统取色失败时都回退到所选主题。
     */
    fun isMonetEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_MONET, false)

    /**
     * 该风格对应的主题覆盖层；Material 3 没有覆盖层，返回 0。
     *
     * [light] 由调用方给：页面用 [ColorMode.isLight]；播放器与闪屏恒用暗色资源，必须显式传 false。
     */
    fun overlayResId(style: String = current(), light: Boolean = ColorMode.isLight()): Int {
        return when (normalize(style)) {
            STRICT -> R.style.ThemeOverlay_ReBili_UiStyle_Strict
            CLASSIC -> if (light) R.style.ThemeOverlay_ReBili_UiStyle_Classic_Light
            else R.style.ThemeOverlay_ReBili_UiStyle_Classic
            ENERGY -> if (light) R.style.ThemeOverlay_ReBili_UiStyle_Energy_Light
            else R.style.ThemeOverlay_ReBili_UiStyle_Energy
            else -> 0
        }
    }

    /**
     * 经典风格的配色调色板（7 套配色各一份）。
     *
     * PR #48 把卡片、弹窗、搜索框、多选与顶栏动作位按钮的颜色从「具体色名」改成了 M3 颜色角色，
     * 形状覆盖层换不掉这些角色，于是经典只剩形状回退、配色仍是 M3 的观感。
     * 这里按当前配色挑一份把角色映射回 PR #48 之前取值的调色板，M3 一侧不叠；
     * 卡片与按钮的具体样式引用也写在这七份调色板里（按配色区分），公共覆盖层不设。
     * 明暗共用一份：调色板引用的都是 `*_dark` 颜色名，`values-notnight` 已把它们整体重定义成浅色值。
     */
    fun paletteResId(
        scheme: String = ColorScheme.getCurrentThemeName(),
        style: String = current()
    ): Int {
        // 只有经典需要把 M3 颜色角色映射回 PR #48 之前的取值；能量与 M3 直接用角色本身，
        // 返回 0 表示「不叠调色板」，调用方必须跳过 applyStyle(0)。
        if (normalize(style) != CLASSIC) return 0
        return when (scheme) {
            ColorScheme.THEME_ZHIHU_BLUE -> R.style.ThemeOverlay_ReBili_UiStyle_Classic_Palette_Zhihu
            ColorScheme.THEME_IQIYI_GREEN -> R.style.ThemeOverlay_ReBili_UiStyle_Classic_Palette_Iqiyi
            ColorScheme.THEME_PURPLE_FANTASY -> R.style.ThemeOverlay_ReBili_UiStyle_Classic_Palette_PurpleFantasy
            ColorScheme.THEME_RAINBOW_FANTASY -> R.style.ThemeOverlay_ReBili_UiStyle_Classic_Palette_Rainbow
            ColorScheme.THEME_CLASSIC_GRAY -> R.style.ThemeOverlay_ReBili_UiStyle_Classic_Palette_ClassicGray
            ColorScheme.THEME_CLASSIC_TERMINAL -> R.style.ThemeOverlay_ReBili_UiStyle_Classic_Palette_Terminal
            else -> R.style.ThemeOverlay_ReBili_UiStyle_Classic_Palette_Pink
        }
    }

    /** 给 Activity 叠一次风格覆盖层（必须早于子类 setContentView）。 */
    fun applyTo(activity: Activity, style: String = current(), light: Boolean = ColorMode.isLight()) {
        val resId = overlayResId(style, light)
        if (resId != 0) {
            // 先叠调色板再叠形状：顺序不能反——经典覆盖层后叠，它设的属性会盖掉调色板里的同名属性。
            // 两者只在 materialCardViewStyle / materialButtonStyle 上可能撞名：这两项只由调色板设，覆盖层不设。
            // 能量没有调色板（paletteResId 返回 0），必须跳过——applyStyle(0) 会抛 NotFoundException。
            val palette = paletteResId(style = style)
            if (palette != 0) activity.theme.applyStyle(palette, true)
            activity.theme.applyStyle(resId, true)
        }
        // 液态玻璃是独立开关：严格 M3 档沿用原来的玻璃覆盖层（半透明容器 + 玻璃按钮），
        // 观感与拆分前一致；其它风格先用各自覆盖层，玻璃只由 LiquidGlass 在背景绘制。
        if (isLiquid() && normalize(style) == STRICT) {
            activity.theme.applyStyle(R.style.ThemeOverlay_ReBili_UiStyle_Liquid, true)
        }
        // 莫奈取色最后叠：开启且系统取得到动态色时，用系统角色色覆盖所选主题（含经典调色板）的
        // 强调色 / 表面色；取不到（Android 12 以下 / 系统资源缺失）就什么都不叠，仍用所选主题。
        if (isMonetEnabled() && ColorScheme.isMonetAvailable(activity)) {
            activity.theme.applyStyle(ColorScheme.monetStyleResId(light), true)
        }
    }
}
