package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.CardStrokeStyle
import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.TextLineSpacing
import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * P4/P5/P6 端到端集成单测：
 * - T03 fullSnapshot 完整性
 * - P4/P5 PageAppearanceContext 缓存命中与失效
 * - P6 全部 7 类真实 `.rebtheme` 示例包的导入、预览、试用、超时自动撤销、崩溃守卫回滚、
 *   原子确认、单页独立主题、组件混搭、卸载依赖清理、主题专属设置隔离、升级迁移与往返导出。
 */
class ThemeLifecycleP4P5P6Test {

    private val fakePrefs = FakeSharedPreferences()

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = fakePrefs
        fakePrefs.edit().clear().apply()
        PageAppearanceContext.clearCache()
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
        PageAppearanceContext.clearCache()
    }

    @Test
    fun fullSnapshot_includesCardStrokeSpacingAndVideoCardStyle() {
        AppearanceManager.setCardStroke(CardStrokeStyle.BOLD)
        AppearanceManager.setTextLineSpacing(TextLineSpacing.COMPACT)
        AppearanceManager.setVideoCardStyle(CardStyle.BILI)

        val full = AppearanceManager.fullSnapshot()
        assertEquals(CardStrokeStyle.BOLD, full.cardStroke)
        assertEquals(TextLineSpacing.COMPACT, full.textLineSpacing)
        assertEquals(CardStyle.BILI, full.videoCardStyle)
        assertEquals(AppearanceManager.version(), full.base.version)
    }

    @Test
    fun pageAppearanceContext_cachesHotPathAndInvalidatesOnVersionBump() {
        val store = ThemeStore()
        val screen = ScreenProfile.defaultRoundWatch()
        val r1 = store.resolveCurrent(AppearanceScope.Page("home.recommend"), screen = screen, appearanceVersion = 1)
        val r2 = store.resolveCurrent(AppearanceScope.Page("home.recommend"), screen = screen, appearanceVersion = 1)
        assertEquals(r1, r2)
        assertEquals(1L, PageAppearanceContext.cacheMisses)
        assertEquals(1L, PageAppearanceContext.cacheHits)

        // 外观版本号变化后立即失效重算
        store.resolveCurrent(AppearanceScope.Page("home.recommend"), screen = screen, appearanceVersion = 2)
        assertEquals(2L, PageAppearanceContext.cacheMisses)
    }

    @Test
    fun fullLifecycle_sevenExamplePackagesImportTrialRecoveryPageScopeMixinAndExport() {
        val store = ThemeStore()

        // 构造全部 7 套真实示例主题包（通过 ThemePackageCodec.encodeZip 生成真实 ZIP 字节流）
        val ex1Minimal = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.rebili.example.minimal_ocean", name = "极简深海", author = "RE", version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID, requires = listOf("colors.semantic"),
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(colors = ColorTokens(primary = TokenValue.Explicit(0xFF398BFF.toInt())))
        )
        val ex2Components = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.rebili.example.custom_components", name = "自定义组件", author = "RE", version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID, source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(14f), buttonRadiusDp = TokenValue.Explicit(999f)))
        )
        val ex3DayNight = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.rebili.example.full_day_night", name = "完整明暗", author = "RE", version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID, source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(colors = ColorTokens(primary = TokenValue.Explicit(0xFFFF9F43.toInt()))),
            lightTokens = DesignTokens(colors = ColorTokens(primary = TokenValue.Explicit(0xFFD97706.toInt())))
        )
        val ex4VideoDetail = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.rebili.example.video_detail_compact", name = "单页详情", author = "RE", version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID, supportedScopes = setOf("page"), source = ThemeSource.IMPORTED
            ),
            pageOverrides = listOf(
                PageOverrideDef(
                    pageId = "video.detail",
                    layoutTemplate = "compact",
                    tokens = DesignTokens(colors = ColorTokens(primary = TokenValue.Explicit(0xFF00D2D3.toInt())))
                )
            )
        )
        val ex5CardMixin = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.rebili.example.card_mixin", name = "卡片混搭", author = "RE", version = "1.0.0",
                supportedScopes = setOf("component"), source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(16f), cardStrokeDp = TokenValue.Explicit(2f)))
        )
        val ex6Adaptive = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.rebili.example.adaptive_watch", name = "自适应圆窄屏", author = "RE", version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID, source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(8f))),
            screenRules = listOf(
                ThemeScreenRule(
                    id = "round_rule", whenShape = ScreenShape.ROUND,
                    applyTokens = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(16f)))
                ),
                ThemeScreenRule(
                    id = "compact_rule", maxWidthDp = 200f,
                    applyTokens = DesignTokens(typography = TypographyTokens(pageTitleSp = TokenValue.Explicit(12f)))
                )
            )
        )
        val ex7Settings = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.rebili.example.configurable", name = "带设置项主题", author = "RE", version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID, source = ThemeSource.IMPORTED
            ),
            settings = listOf(
                ThemeSettingDef("card_opacity", "卡片不透明度", ThemeSettingType.SLIDER, "80", min = 20f, max = 100f, unit = "%"),
                ThemeSettingDef("accent_preset", "强调色", ThemeSettingType.SINGLE_CHOICE, "violet", options = listOf("violet", "cyan"))
            )
        )

        val all7 = listOf(ex1Minimal, ex2Components, ex3DayNight, ex4VideoDetail, ex5CardMixin, ex6Adaptive, ex7Settings)
        for (def in all7) {
            val zip = ThemePackageCodec.encodeZip(def)
            val imp = store.importPackage(zip)
            assertTrue("导入 ${def.manifest.id} 失败: ${imp.validation.errors}", imp.isSuccess)
        }

        // 1. 预览不改生效配置
        val prevActive = store.currentConfig().activeThemeId
        val previewSnap = store.preview("org.rebili.example.minimal_ocean")
        assertEquals(0xFF398BFF.toInt(), previewSnap.primaryColor.value)
        assertEquals(prevActive, store.currentConfig().activeThemeId)

        // 2. 试用 + 超时自动撤销
        assertTrue(store.startTrial("org.rebili.example.minimal_ocean", nowMs = 1000L, durationMs = 15_000L))
        assertEquals("org.rebili.example.minimal_ocean", store.currentConfig().activeThemeId)
        assertFalse(store.checkAutoRecovery(nowMs = 10_000L, isColdStart = false))
        assertTrue("超过 15 秒未确认必须自动撤销", store.checkAutoRecovery(nowMs = 17_000L, isColdStart = false))
        assertEquals(prevActive, store.currentConfig().activeThemeId)

        // 3. 试用期间异常冷启动崩溃恢复
        assertTrue(store.startTrial("org.rebili.example.full_day_night", nowMs = 20_000L, durationMs = 15_000L))
        assertTrue("冷启动发现 crashGuardArmed 必须立即自动回滚", store.checkAutoRecovery(nowMs = 22_000L, isColdStart = true))
        assertEquals(prevActive, store.currentConfig().activeThemeId)

        // 4. 试用并确认生效（明暗两态验证）
        assertTrue(store.startTrial("org.rebili.example.full_day_night", nowMs = 30_000L))
        assertTrue(store.confirmTrial())
        assertEquals(0xFFFF9F43.toInt(), store.resolveCurrent(isLightMode = false).primaryColor.value)
        assertEquals(0xFFD97706.toInt(), store.resolveCurrent(isLightMode = true).primaryColor.value)

        // 5. 仅应用视频详情页 + 单页恢复不影响全局
        assertTrue(store.setPageTheme("video.detail", "org.rebili.example.video_detail_compact"))
        assertEquals(0xFF00D2D3.toInt(), store.resolveCurrent(AppearanceScope.Page("video.detail")).primaryColor.value)
        assertEquals("首页必须保持全局主题不变", 0xFFFF9F43.toInt(), store.resolveCurrent(AppearanceScope.Page("home.recommend")).primaryColor.value)
        assertTrue(store.setPageTheme("video.detail", null))
        assertEquals(0xFFFF9F43.toInt(), store.resolveCurrent(AppearanceScope.Page("video.detail")).primaryColor.value)

        // 6. 组件混搭：仅换卡片，按钮不动；卸载混搭包后自动回退基础风格
        assertTrue(store.setComponentMixin("card", "org.rebili.example.card_mixin"))
        val mixed = store.resolveCurrent()
        assertEquals(16f, mixed.cardRadiusDp.value, 0.001f)
        assertEquals(6f, mixed.buttonRadiusDp.value, 0.001f)
        val (uninstalled, _) = store.uninstall("org.rebili.example.card_mixin")
        assertTrue(uninstalled)
        assertEquals(6f, store.resolveCurrent().cardRadiusDp.value, 0.001f)

        // 7. 自适应屏幕规则：圆屏 16dp，窄屏(180dp) 标题 12sp
        assertTrue(store.startTrial("org.rebili.example.adaptive_watch", nowMs = 40_000L))
        assertTrue(store.confirmTrial())
        assertEquals(16f, store.resolveCurrent(screen = ScreenProfile.defaultRoundWatch()).cardRadiusDp.value, 0.001f)
        val narrowScreen = ScreenProfile(ScreenShape.SQUARE, 360, 360, systemDensityDpi = 320) // 180dp
        assertEquals(12f, store.resolveCurrent(screen = narrowScreen).pageTitleSp.value, 0.001f)

        // 8. 主题专属设置隔离、越界拒绝与升级后自动重置
        val opacityDef = ex7Settings.settings[0]
        assertNull(store.settingsStore.write("org.rebili.example.configurable", opacityDef, "65"))
        assertEquals("65" to false, store.settingsStore.readValidated("org.rebili.example.configurable", opacityDef))
        assertTrue(store.settingsStore.write("org.rebili.example.configurable", opacityDef, "999") != null)
        // 升级后下限收紧到 70，原 65 越界自动回退默认 80
        val tightened = opacityDef.copy(min = 70f)
        val migrated = store.settingsStore.migrateAfterUpdate("org.rebili.example.configurable", listOf(tightened))
        assertEquals(listOf("card_opacity"), migrated)
        assertEquals("80" to false, store.settingsStore.readValidated("org.rebili.example.configurable", tightened))

        // 9. 导出再导入往返一致 + 一键安全恢复回内置默认
        val exportedBytes = store.exportPackage("org.rebili.example.minimal_ocean")
        val freshStore = ThemeStore()
        val reimported = freshStore.importPackage(exportedBytes)
        assertTrue(reimported.isSuccess)
        assertEquals("org.rebili.example.minimal_ocean", reimported.definition!!.manifest.id)

        store.safeRecoverToBuiltinDefault()
        assertEquals(BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT), store.currentConfig().activeThemeId)
        assertTrue(store.currentConfig().pageThemeOverrides.isEmpty())
    }
}
