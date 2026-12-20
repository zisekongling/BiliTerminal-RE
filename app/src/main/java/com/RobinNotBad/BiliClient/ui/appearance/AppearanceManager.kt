package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * **外观门面**：配色 / 卡片圆角 / 字体三模块的统一入口。
 *
 * ## 职责边界（手表性能优先）
 * 只做三件事，**绝不做几何计算**：
 * 1. 汇总当前外观为一份 [Appearance]（[snapshot]），供调用方一次读取；
 * 2. 提供唯一的写入入口（[setTheme] / [setCornerRadius] / [setFontPath] / [clearFontPath]），
 *    每次写入都递增「外观版本号」；
 * 3. 版本号（[version]）让 Activity **只比一个 Int** 就能判断外观是否变过，
 *    而不必随模块增加而增加比较项——现有 `BaseActivity` 只记一个 `appliedTheme` 字符串，
 *    加到第 4 个模块时那种写法必然要改 `BaseActivity`，这里从根上避免。
 *
 * ## 为什么不缓存
 * [snapshot] **刻意不缓存**。它是「每次 Activity 创建读一次」的冷路径，缓存收益为零；
 * 而缓存失效点会随模块增加而变多（配色已有 `setTheme`，圆角/字体还会有各自的写入点），
 * 是一类只会引入 bug 的复杂度。热路径的重复读取问题已由
 * [ColorScheme.getCurrentTheme] 的色表缓存单独解决，不需要在这里再来一层。
 *
 * ## 写入为什么要「同步」落盘
 * 每个写入点后面紧接着就是 `recreate()` 重新读外观，用异步写入存在读到旧值的窗口——
 * 与原先 `ThemeManager.setTheme`（已并入本包 `ColorScheme`）的做法保持一致。代价是每个用户动作一次同步写盘，可忽略。
 * （注：旧注释称「apply() 存在读到旧值的窗口」并不成立——`apply()` 会同步更新内存映射，
 *  只把落盘放到异步；这里保留同步写入仅为不改动既有行为。）
 */
object AppearanceManager {

    /**
     * 外观版本号的 SharedPreferences key。
     *
     * 任何外观设置的写入都必须让它 +1。Activity 记录自己创建时的版本号，
     * `onResume` 时比一次即可知道是否需要重建。
     */
    const val PREF_KEY_VERSION = "appearance_version"

    /** 没有过任何外观写入时的版本号。 */
    const val INITIAL_VERSION = 0

    /**
     * 当前外观的一份快照：三个模块的档位 + 版本号。
     *
     * 存的是**档位存档位名**而非具体数值（6dp / 1.15f 之类），
     * 这样以后调整档位对应的数值不需要迁移用户数据。
     */
    data class Appearance(
        val themeKey: String,
        val colorMode: String,
        /** 界面风格，见 [UiStyle.VALUES]。 */
        val uiStyle: String,
        /** 菜单样式（[MenuStyle.FOLLOW] / [MenuStyle.ICON] / [MenuStyle.TEXT]）。 */
        val menuStyle: String,
        val cornerRadius: String,
        val fontPath: String,
        /** 自定义背景图绝对路径；空串 = 未设置（见 [BackgroundImage]）。 */
        val backgroundPath: String,
        /** 背景图适配方式：填满 / 适应（[BackgroundImage.FIT_COVER] / [BackgroundImage.FIT_CONTAIN]）。 */
        val backgroundFit: String,
        /** 背景图遮罩强度百分比 0..100（[BackgroundImage.DEFAULT_SCRIM]）。 */
        val backgroundScrim: Int,
        val ambientGlow: Boolean,
        val ambientGlowSource: String,
        val glassComponents: Boolean,
        /** 玻璃质感预设档位（[GlassPreset.BALANCED] / [GlassPreset.STEADY] / [GlassPreset.CRYSTAL]）。 */
        val glassPreset: String,
        /** 液态玻璃效果开关（独立于界面风格，见 [UiStyle.isLiquid]）。 */
        val liquidGlass: Boolean,
        val version: Int
    )

    /**
     * 完整外观快照（T03 兼容补齐）：在不改变旧 [Appearance] 构造签名的前提下，
     * 补齐 `cardStroke`、`textLineSpacing`、`videoCardStyle` 全部已接入设置项。
     */
    data class FullAppearance(
        val base: Appearance,
        val cardStroke: String,
        val textLineSpacing: String,
        val videoCardStyle: String
    )

    // ==================== 版本号 ====================

    /** 当前外观版本号。 */
    fun version(): Int = SharedPreferencesUtil.getInt(PREF_KEY_VERSION, INITIAL_VERSION)

    /** 外观写入后调用：版本号 +1，让所有已创建的页面在下次 `onResume` 时重建。 */
    private fun bumpVersion() {
        SharedPreferencesUtil.putIntSync(PREF_KEY_VERSION, version() + 1)
    }

    // ==================== 读取 ====================

    /** 汇总当前外观。每次调用都会真实读取，见类注释「为什么不缓存」。 */
    fun snapshot(): Appearance = Appearance(
        // 用配色模块的读取入口而不是自己拼默认值，避免默认主题出现第二份定义。
        themeKey = ColorScheme.getCurrentThemeName(),
        colorMode = ColorMode.current(),
        uiStyle = UiStyle.current(),
        menuStyle = MenuStyle.current(),
        cornerRadius = CornerStyle.current(),
        fontPath = FontStyle.currentPath(),
        backgroundPath = BackgroundImage.currentPath(),
        backgroundFit = BackgroundImage.currentFit(),
        backgroundScrim = BackgroundImage.currentScrimPercent(),
        ambientGlow = AmbientGlow.isEnabled(),
        ambientGlowSource = AmbientGlow.currentSource(),
        glassComponents = GlassStyle.isEnabled(),
        glassPreset = GlassPreset.current(),
        liquidGlass = UiStyle.isLiquid(),
        version = version()
    )

    /** 读取完整外观快照（含描边、行距、视频卡片样式）。 */
    fun fullSnapshot(): FullAppearance = FullAppearance(
        base = snapshot(),
        cardStroke = CardStrokeStyle.current(),
        textLineSpacing = TextLineSpacing.current(),
        videoCardStyle = CardStyle.current()
    )

    // ==================== 写入（唯一入口，统一递增版本号） ====================

    /** 写入主题配色。写完立即失效 [ColorScheme] 的色表缓存。 */
    fun setTheme(themeKey: String) {
        SharedPreferencesUtil.putStringSync(SettingsKeys.THEME, themeKey)
        ColorScheme.invalidateCache()
        bumpVersion()
    }

    /**
     * 写入暗色 / 亮色模式（已规整到合法值）。色表缓存随之失效。
     *
     * 只管落盘 + 版本号；让资源真正切换的 `ColorMode.applyGlobal()` 与刷新全局 context
     * 由调用方（设置页）紧接着做——它们要碰 Android 类，放这里会让本对象没法在 JVM 单测里跑。
     */
    fun setColorMode(mode: String) {
        SharedPreferencesUtil.putStringSync(ColorMode.KEY, ColorMode.normalize(mode))
        ColorScheme.invalidateCache()
        bumpVersion()
    }

    /**
     * 保存已校验的尺寸设置，省略的项沿用原值。绝对 DPI 输入框会逐字调用，
     * 尺寸与版本号用同一次 apply 更新内存，避免每次按键都在主线程等待写盘。
     * 调用方用 Application 的原始上下文刷新全局资源，旧页面在返回时按版本重建。
     */
    fun setDisplayScale(uiScale: Float? = null, densityDpi: Int? = null, fontScale: Float? = null) {
        SharedPreferencesUtil.edit { editor ->
            if (uiScale != null) editor.putFloat(SettingsKeys.DPI, uiScale)
            if (densityDpi != null) editor.putInt(SettingsKeys.DENSITY, densityDpi)
            if (fontScale != null) editor.putFloat(SettingsKeys.FONT_SIZE_SCALE, fontScale)
            editor.putInt(PREF_KEY_VERSION, version() + 1)
        }
    }

    /** 写入界面风格（已规整到合法值）。风格在创建页面时决定，靠版本号让其它页面重建。 */
    fun setUiStyle(value: String) {
        SharedPreferencesUtil.putStringSync(UiStyle.KEY, UiStyle.normalize(value))
        ColorScheme.invalidateCache()
        bumpVersion()
    }

    /** 写入菜单样式（已规整到合法值）。菜单行在每次进页面时重建，靠版本号让其它页面一起跟上。 */
    fun setMenuStyle(value: String) {
        SharedPreferencesUtil.putStringSync(MenuStyle.KEY, MenuStyle.normalize(value))
        bumpVersion()
    }

    /** 写入卡片圆角档位（已规整到合法值）。 */
    fun setCornerRadius(value: String) {
        SharedPreferencesUtil.putStringSync(CornerStyle.KEY, CornerStyle.normalize(value))
        bumpVersion()
    }

    /** 写入卡片描边明显度（已规整到合法值）。描边在内容视图遍历时覆盖，靠版本号让其它页面重建。 */
    fun setCardStroke(value: String) {
        SharedPreferencesUtil.putStringSync(CardStrokeStyle.KEY, CardStrokeStyle.normalize(value))
        bumpVersion()
    }

    /** 写入正文行距档位（已规整到合法值）。行距同样在内容视图遍历时覆盖，靠版本号让其它页面重建。 */
    fun setTextLineSpacing(value: String) {
        SharedPreferencesUtil.putStringSync(TextLineSpacing.KEY, TextLineSpacing.normalize(value))
        bumpVersion()
    }

    /** 写入自定义字体路径（已落盘的私有文件路径）。写完作废字体缓存。 */
    fun setFontPath(path: String) {
        SharedPreferencesUtil.putStringSync(FontStyle.KEY_PATH, path)
        FontStyle.invalidateCache()
        bumpVersion()
    }

    /** 写入弥散光晕开关。下次创建 / 重建的页面按新值画背景。 */
    fun setAmbientGlow(enabled: Boolean) {
        SharedPreferencesUtil.putBooleanSync(AmbientGlow.KEY, enabled)
        bumpVersion()
    }

    /**
     * 写入视频卡片样式（已规整到合法值）。
     *
     * 卡片布局在 `onCreateViewHolder` 里 inflate，已创建的列表靠外观版本号在 `onResume` 重建，
     * 所以这里同样只递增版本号，不做任何运行时替换。
     */
    fun setVideoCardStyle(value: String) {
        SharedPreferencesUtil.putStringSync(CardStyle.KEY, CardStyle.normalize(value))
        bumpVersion()
    }

    /** 写入弥散光晕的光源位置（已规整到合法值）。 */
    fun setAmbientGlowSource(source: String) {
        SharedPreferencesUtil.putStringSync(AmbientGlow.KEY_SOURCE, AmbientGlow.normalizeSource(source))
        bumpVersion()
    }

    /** 写入玻璃质感组件开关。组件样式在创建页面时决定，所以同样靠版本号让其它页面重建。 */
    fun setGlassComponents(enabled: Boolean) {
        SharedPreferencesUtil.putBooleanSync(GlassStyle.KEY, enabled)
        bumpVersion()
    }

    /** 写入玻璃质感预设档位（已规整到合法值）。与开关一样在创建页面时决定样式，靠版本号让其它页面重建。 */
    fun setGlassPreset(value: String) {
        SharedPreferencesUtil.putStringSync(GlassPreset.KEY, GlassPreset.normalize(value))
        bumpVersion()
    }

    /**
     * 写入液态玻璃效果开关。
     *
     * 与界面风格互相独立——不动风格、配色和字号，只决定是否在窗口背景上画液态玻璃。
     * 靠 [bumpVersion] 让已创建的页面在下次 `onResume` 时重建。
     */
    fun setLiquidGlass(enabled: Boolean) {
        SharedPreferencesUtil.putBooleanSync(SettingsKeys.UI_LIQUID_GLASS, enabled)
        bumpVersion()
    }

    /** 莫奈开关独立于风格和配色，关闭后保留自选颜色并恢复原主题。 */
    fun setMonetEnabled(enabled: Boolean) {
        SharedPreferencesUtil.putBooleanSync(SettingsKeys.UI_MONET, enabled)
        ColorScheme.invalidateCache()
        bumpVersion()
    }

    /** 保存 Android 12 以下设备使用的莫奈种子色。 */
    fun setMonetSeedColor(color: Int) {
        SharedPreferencesUtil.putIntSync(SettingsKeys.UI_MONET_SEED, color or 0xFF000000.toInt())
        ColorScheme.invalidateCache()
        bumpVersion()
    }

    /** 清除自定义字体，回到系统字体。 */
    fun clearFontPath() {
        SharedPreferencesUtil.putStringSync(FontStyle.KEY_PATH, "")
        FontStyle.invalidateCache()
        bumpVersion()
    }

    /**
     * 写入整份背景图列表（多张轮换，26.12.14）。写完作废解码缓存。
     * 空列表等于「没有背景图」。
     *
     * @param bump 是否递增外观版本号。读路径上的内部整理（剔死路径、老图迁移）传 false，
     *   否则每进一次页面就把所有页面的重建版本往上顶一次。
     */
    fun setBackgroundList(paths: List<String>, bump: Boolean = true) {
        SharedPreferencesUtil.putStringSync(BackgroundImage.KEY_LIST, BackgroundImage.joinList(paths))
        BackgroundImage.invalidateCache()
        if (bump) bumpVersion()
    }

    /** 清除自定义背景图，回到纯色 / 弥散光晕背景。 */
    fun clearBackgroundPath(bump: Boolean = true) {
        SharedPreferencesUtil.putStringSync(BackgroundImage.KEY_PATH, "")
        BackgroundImage.invalidateCache()
        if (bump) bumpVersion()
    }

    /** 设置背景图适配方式（填满 / 适应）。非法值由 [BackgroundImage.normalizeFit] 归一化。 */
    fun setBackgroundFit(fit: String) {
        SharedPreferencesUtil.putStringSync(BackgroundImage.KEY_FIT, BackgroundImage.normalizeFit(fit))
        bumpVersion()
    }

    /** 设置背景图遮罩强度（0..100 百分比）。 */
    fun setBackgroundScrim(percent: Int) {
        SharedPreferencesUtil.putStringSync(
            BackgroundImage.KEY_SCRIM,
            percent.coerceIn(0, 100).toString()
        )
        bumpVersion()
    }
}
