package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [AppearanceManager] 的纯 JVM 单测。
 *
 * 核心是**版本号机制**：它是「Activity 只比一个 Int 就知道外观变没变」的唯一依据。
 * 任何一个写入点漏了 `bumpVersion`，症状都是「改了设置但页面不刷新」——
 * 而且在手工测试里很容易被 `recreate()` 掩盖（设置页自己会重建，返回上一页才发现没变）。
 */
class AppearanceManagerTest {

    private val fakePrefs = FakeSharedPreferences()

    /** 模拟一个已安装到私有目录的字体文件路径。 */
    private val fontPath = "/data/user/0/com.RobinNotBad.BiliClient/files/custom_font/custom_font.ttf"

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = fakePrefs
        // 色表是单例缓存，借 setTheme 清一次；随后清空假 prefs 回到「无任何存档」状态。
        AppearanceManager.setTheme(ColorScheme.THEME_DEFAULT)
        fakePrefs.edit().clear().apply()
    }

    @After
    fun tearDown() {
        ColorScheme.invalidateCache()
        SharedPreferencesUtil.sharedPreferences = null
    }

    @Test
    fun strictStyle_followsSelectedThemeAndRestoresCustomAppearance() {
        AppearanceManager.setColorMode(ColorMode.LIGHT)
        AppearanceManager.setTheme(ColorScheme.THEME_ZHIHU_BLUE)
        AppearanceManager.setGlassComponents(true)
        AppearanceManager.setAmbientGlow(true)
        AppearanceManager.setCornerRadius(CornerStyle.ROUNDED)
        val before = AppearanceManager.snapshot()
        val primary = ColorScheme.PRIMARY
        val background = ColorScheme.BACKGROUND

        AppearanceManager.setUiStyle(UiStyle.STRICT)
        assertTrue(UiStyle.isStrict())
        assertFalse(ColorMode.isLight())
        assertFalse(GlassStyle.isEnabled())
        assertFalse(ColorScheme.hasWindowBackdrop())
        // 严格 M3 不再用固定紫粉表：自绘色表就是所选主题（知乎蓝）的暗色表。
        assertEquals(ColorScheme.ZhihuBlue.BACKGROUND, ColorScheme.BACKGROUND)
        assertEquals(ColorScheme.ZhihuBlue.PRIMARY, ColorScheme.PRIMARY)
        assertEquals(ColorScheme.ZhihuBlue.PRIMARY, ColorScheme.darkColors().PRIMARY)
        assertEquals(ColorMode.LIGHT, ColorMode.current())
        assertEquals(before.cornerRadius, CornerStyle.current())

        AppearanceManager.setUiStyle(before.uiStyle)
        assertTrue(ColorMode.isLight())
        assertTrue(GlassStyle.isEnabled())
        assertTrue(ColorScheme.hasWindowBackdrop())
        assertEquals(primary, ColorScheme.PRIMARY)
        assertEquals(background, ColorScheme.BACKGROUND)
    }

    @Test
    fun monetSwitch_fallsBackToSelectedThemeWhenDynamicColorUnavailable() {
        AppearanceManager.setUiStyle(UiStyle.STRICT)
        AppearanceManager.setTheme(ColorScheme.THEME_CLASSIC_TERMINAL)
        val version = AppearanceManager.version()

        AppearanceManager.setMonetEnabled(true)
        assertTrue(UiStyle.isMonetEnabled())
        assertEquals(version + 1, AppearanceManager.version())
        // 纯 JVM 没有系统动态色上下文：取色失败，回退到所选主题（经典终端）的暗色表。
        assertEquals(ColorScheme.ClassicTerminal.PRIMARY, ColorScheme.PRIMARY)
        assertEquals(ColorScheme.ClassicTerminal.BACKGROUND, ColorScheme.BACKGROUND)

        AppearanceManager.setMonetEnabled(false)
        assertFalse(UiStyle.isMonetEnabled())
        assertEquals(ColorScheme.ClassicTerminal.PRIMARY, ColorScheme.PRIMARY)
    }

    @Test
    fun strictStyle_hasItsOwnSlotAndPreservesExistingKeys() {
        assertEquals(UiStyle.VALUES.size, UiStyle.DISPLAY_NAMES.size)
        assertEquals(UiStyle.M3, UiStyle.normalize(null))
        assertEquals(UiStyle.M3, UiStyle.normalize("unknown"))
        for (style in listOf("m3", "classic", "energy", "m3_strict")) {
            assertEquals(style, UiStyle.normalize(style))
        }
        // 26.12.17：液态玻璃不再是一档风格，旧存档值归一成严格 M3（开关由 UiStyle.current 补写）。
        assertEquals(UiStyle.STRICT, UiStyle.normalize(UiStyle.LIQUID))
        val overlay = UiStyle.overlayResId(UiStyle.STRICT, light = false)
        assertTrue(overlay != 0)
        assertEquals(overlay, UiStyle.overlayResId(UiStyle.STRICT, light = true))
    }

    @Test
    fun liquidGlass_isAnIndependentSwitch() {
        AppearanceManager.setUiStyle(UiStyle.M3)
        assertFalse(UiStyle.isLiquid())
        AppearanceManager.setLiquidGlass(true)
        assertTrue(UiStyle.isLiquid())
        // 开关只管效果，不动界面风格、配色和字号
        assertEquals(UiStyle.M3, UiStyle.current())
        assertFalse(UiStyle.isStrict())
        assertEquals(0, UiStyle.overlayResId(UiStyle.M3))
        assertTrue(UiStyle.overlayResId(UiStyle.STRICT) != 0)
        AppearanceManager.setLiquidGlass(false)
        assertFalse(UiStyle.isLiquid())
    }

    @Test
    fun legacyLiquidStyle_migratesToStrictPlusLiquidSwitch() {
        SharedPreferencesUtil.putString(UiStyle.KEY, UiStyle.LIQUID)
        assertEquals(UiStyle.STRICT, UiStyle.current())
        assertTrue(UiStyle.isLiquid())
        // 迁移只发生一次：存档里的档位值被改写，下次直接读到 STRICT
        assertEquals(UiStyle.STRICT, SharedPreferencesUtil.getString(UiStyle.KEY, ""))
    }

    // ==================== 版本号 ====================

    @Test
    fun initialVersion_isZero() {
        assertEquals(AppearanceManager.INITIAL_VERSION, AppearanceManager.version())
    }

    @Test
    fun setTheme_persistsAndBumpsVersion() {
        AppearanceManager.setTheme(ColorScheme.THEME_ZHIHU_BLUE)
        assertEquals(
            "主题写入必须落盘，否则 recreate() 后读到旧主题",
            ColorScheme.THEME_ZHIHU_BLUE, ColorScheme.getCurrentThemeName()
        )
        assertEquals(
            "主题写入必须递增外观版本号，否则其它页面在 onResume 时不会重建",
            AppearanceManager.INITIAL_VERSION + 1, AppearanceManager.version()
        )
    }

    @Test
    fun setCornerRadius_persistsAndBumpsVersion() {
        AppearanceManager.setCornerRadius(CornerStyle.ROUNDED)
        assertEquals(CornerStyle.ROUNDED, CornerStyle.current())
        assertEquals(AppearanceManager.INITIAL_VERSION + 1, AppearanceManager.version())
    }

    @Test
    fun setFontPath_persistsAndBumpsVersion() {
        AppearanceManager.setFontPath(fontPath)
        assertEquals(fontPath, FontStyle.currentPath())
        assertEquals(AppearanceManager.INITIAL_VERSION + 1, AppearanceManager.version())
    }

    @Test
    fun clearFontPath_resetsToSystemFontAndBumpsVersion() {
        AppearanceManager.setFontPath(fontPath)
        AppearanceManager.clearFontPath()
        assertEquals("清除后应回到系统字体", "", FontStyle.currentPath())
        assertEquals(AppearanceManager.INITIAL_VERSION + 2, AppearanceManager.version())
    }

    @Test
    fun setGlassPreset_persistsAndBumpsVersion() {
        AppearanceManager.setGlassPreset(GlassPreset.CRYSTAL)
        assertEquals(
            "预设写入必须落盘，否则 recreate() 后读回默认档",
            GlassPreset.CRYSTAL, GlassPreset.current()
        )
        assertEquals(
            "预设写入必须递增外观版本号，否则其它页面带着旧样式继续存在",
            AppearanceManager.INITIAL_VERSION + 1, AppearanceManager.version()
        )
    }

    @Test
    fun setGlassPreset_normalizesBeforeSaving() {
        AppearanceManager.setGlassPreset("garbage")
        // 落盘的就是合法值，设置页不会显示空白、覆盖层也不会映射到不存在的档位
        assertEquals(GlassPreset.DEFAULT, GlassPreset.current())
    }

    @Test
    fun everyWriteBumpsVersion_independently() {
        AppearanceManager.setTheme(ColorScheme.THEME_IQIYI_GREEN)
        AppearanceManager.setCornerRadius(CornerStyle.ROUNDED)
        AppearanceManager.setFontPath(fontPath)
        AppearanceManager.clearFontPath()
        assertEquals(AppearanceManager.INITIAL_VERSION + 4, AppearanceManager.version())
    }

    @Test
    fun version_isMonotonic() {
        val before = AppearanceManager.version()
        AppearanceManager.setCornerRadius(CornerStyle.ROUNDED)
        AppearanceManager.setCornerRadius(CornerStyle.SQUARE)
        assertEquals(before + 2, AppearanceManager.version())
    }

    // ==================== 写入前规整 ====================

    @Test
    fun writes_normalizeInvalidValuesBeforeSaving() {
        AppearanceManager.setCornerRadius("garbage")
        // 落盘的就是合法值，设置页不会显示空白
        assertEquals(CornerStyle.DEFAULT, CornerStyle.current())
    }

    // ==================== 快照 ====================

    @Test
    fun snapshot_withEmptyPrefs_reportsAllDefaults() {
        val snapshot = AppearanceManager.snapshot()
        assertEquals(ColorScheme.THEME_DEFAULT, snapshot.themeKey)
        assertEquals(CornerStyle.DEFAULT, snapshot.cornerRadius)
        assertEquals("", snapshot.fontPath)
        assertEquals(GlassPreset.DEFAULT, snapshot.glassPreset)
        assertEquals(AppearanceManager.INITIAL_VERSION, snapshot.version)
    }

    @Test
    fun snapshot_reflectsEverySavedValue() {
        AppearanceManager.setTheme(ColorScheme.THEME_PURPLE_FANTASY)
        AppearanceManager.setCornerRadius(CornerStyle.ROUNDED)
        AppearanceManager.setFontPath(fontPath)
        AppearanceManager.setGlassPreset(GlassPreset.STEADY)

        val snapshot = AppearanceManager.snapshot()
        assertEquals(ColorScheme.THEME_PURPLE_FANTASY, snapshot.themeKey)
        assertEquals(GlassPreset.STEADY, snapshot.glassPreset)
        assertEquals(CornerStyle.ROUNDED, snapshot.cornerRadius)
        assertEquals(fontPath, snapshot.fontPath)
        assertEquals(AppearanceManager.version(), snapshot.version)
    }

    @Test
    fun snapshot_isNotCached_staleReadsAreImpossible() {
        // 刻意不缓存：外部直接改 prefs（模拟其它进程/旧代码路径）后，快照必须立即反映，
        // 否则又会引入一类「缓存没失效」的 bug。
        assertEquals(CornerStyle.DEFAULT, AppearanceManager.snapshot().cornerRadius)
        SharedPreferencesUtil.putString(CornerStyle.KEY, CornerStyle.ROUNDED)
        assertEquals(CornerStyle.ROUNDED, AppearanceManager.snapshot().cornerRadius)
    }
}
