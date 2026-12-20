package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.GlassPreset
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * P2 统一主题模型、优先级追踪、单页作用域、组件混搭、插件边界、.rebtheme 安全与 168 组新旧并行比对单测。
 */
class ThemeSystemP2Test {

    @Test
    fun priorityTraceAndUserOverrideReset_matchesRoadmapExample() {
        val registry = ThemeRegistry()
        val parent = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.parent",
                name = "父主题",
                author = "tester",
                version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID,
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(10f)))
        )
        val child = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.child",
                name = "子主题",
                author = "tester",
                version = "1.0.0",
                extendsThemeId = "org.test.parent",
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(12f))),
            screenRules = listOf(
                ThemeScreenRule(
                    id = "round_radius",
                    whenShape = ScreenShape.ROUND,
                    applyTokens = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(16f)))
                )
            )
        )
        assertTrue(registry.register(parent).isValid)
        assertTrue(registry.register(child).isValid)

        val resolver = ThemeResolver(registry)
        val roundScreen = ScreenProfile.defaultRoundWatch()

        // 基础 6 -> 父 10 -> 子 12 -> 圆屏 16 -> 用户 8 => 最终 8dp
        val withUser = resolver.resolve(
            ThemeResolveRequest(
                activeThemeId = "org.test.child",
                styleThemeId = null,
                screen = roundScreen,
                userOverrides = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(8f)))
            )
        )
        assertEquals(8f, withUser.cardRadiusDp.value, 0.001f)
        assertEquals(ResolutionLayer.USER_OVERRIDE, withUser.cardRadiusDp.winner.layer)
        assertTrue("来源链应包含完整 5 层覆盖", withUser.cardRadiusDp.trace.size >= 5)

        // 取消用户覆盖（ResetToDefault）后恢复为圆屏规则 16dp
        val afterReset = resolver.resolve(
            ThemeResolveRequest(
                activeThemeId = "org.test.child",
                styleThemeId = null,
                screen = roundScreen,
                userOverrides = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.ResetToDefault))
            )
        )
        assertEquals(16f, afterReset.cardRadiusDp.value, 0.001f)
        assertEquals(ResolutionLayer.SCREEN_RULE, afterReset.cardRadiusDp.winner.layer)
    }

    @Test
    fun tokenSemantics_distinguishUnspecifiedExplicitZeroAndExplicitOff() {
        val registry = ThemeRegistry()
        val zeroTheme = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.sharp",
                name = "直角无玻璃",
                author = "tester",
                version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_CLASSIC_ID,
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(
                shapes = ShapeTokens(
                    cardRadiusDp = TokenValue.ExplicitZero,
                    cardStrokeDp = TokenValue.Unspecified
                ),
                effects = EffectTokens(glassEnabled = TokenValue.ExplicitOff)
            )
        )
        assertTrue(registry.register(zeroTheme).isValid)
        val resolved = ThemeResolver(registry).resolve(
            ThemeResolveRequest(activeThemeId = "org.test.sharp", styleThemeId = null)
        )
        assertEquals("显式零值必须覆盖父级为 0dp", 0f, resolved.cardRadiusDp.value, 0.001f)
        assertEquals("未指定必须继承父级经典描边 1dp", 1f, resolved.cardStrokeDp.value, 0.001f)
        assertFalse("显式关闭应生效", resolved.glassEnabled.value)
    }

    @Test
    fun pageScopedThemeAndComponentMixin_doNotPolluteGlobal() {
        val registry = ThemeRegistry()
        val ocean = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.example.ocean",
                name = "深海",
                author = "tester",
                version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID,
                supportedScopes = setOf("global", "page"),
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(
                colors = ColorTokens(primary = TokenValue.Explicit(0xFF398BFF.toInt())),
                shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(14f))
            )
        )
        val cardPack = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.example.cardpack",
                name = "描边卡片包",
                author = "tester",
                version = "1.0.0",
                supportedScopes = setOf("component"),
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(
                colors = ColorTokens(
                    primary = TokenValue.Explicit(0xFF00FF00.toInt()),
                    card = TokenValue.Explicit(0xFF112233.toInt())
                ),
                shapes = ShapeTokens(
                    cardRadiusDp = TokenValue.Explicit(18f),
                    cardStrokeDp = TokenValue.Explicit(2f),
                    buttonRadiusDp = TokenValue.Explicit(999f)
                )
            )
        )
        assertTrue(registry.register(ocean).isValid)
        assertTrue(registry.register(cardPack).isValid)

        val resolver = ThemeResolver(registry)
        val pageMap = mapOf("home.recommend" to "org.example.ocean")

        val homeRes = resolver.resolve(
            ThemeResolveRequest(
                activeThemeId = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_BILIBILI_PINK),
                scope = AppearanceScope.Page("home.recommend"),
                pageThemeOverrides = pageMap
            )
        )
        val detailRes = resolver.resolve(
            ThemeResolveRequest(
                activeThemeId = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_BILIBILI_PINK),
                scope = AppearanceScope.Page("video.detail"),
                pageThemeOverrides = pageMap,
                componentMixins = mapOf("card" to "org.example.cardpack")
            )
        )

        assertEquals("首页应命中深海主色", 0xFF398BFF.toInt(), homeRes.primaryColor.value)
        assertEquals("详情页主色不应被首页主题或卡片混搭污染", ColorScheme.BilibiliPink.PRIMARY, detailRes.primaryColor.value)
        assertEquals("卡片混搭应改变卡片圆角", 18f, detailRes.cardRadiusDp.value, 0.001f)
        assertEquals("卡片混搭应改变卡片底色", 0xFF112233.toInt(), detailRes.cardColor.value)
        assertEquals("卡片混搭绝不应修改按钮圆角", 6f, detailRes.buttonRadiusDp.value, 0.001f)
    }

    @Test
    fun hostGuards_enforcePlayerDarkDisguiseIsolationAndLowPowerDegrade() {
        val resolver = ThemeResolver()

        val playerLight = resolver.resolve(
            ThemeResolveRequest(
                activeThemeId = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_BILIBILI_PINK),
                isLightMode = true,
                scope = AppearanceScope.Page("player.main")
            )
        )
        assertFalse("播放器必须恒暗", playerLight.isLightMode)
        assertEquals(ColorScheme.BilibiliPink.BACKGROUND, playerLight.backgroundColor.value)

        val disguise = resolver.resolve(
            ThemeResolveRequest(
                activeThemeId = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_ZHIHU_BLUE),
                scope = AppearanceScope.Page("disguise.calculator"),
                userOverrides = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(20f)))
            )
        )
        assertEquals("伪装页应保持独立默认，不读知乎蓝", ColorScheme.ClassicTerminal.PRIMARY, disguise.primaryColor.value)
        assertEquals("伪装页不受用户圆角覆盖", 6f, disguise.cardRadiusDp.value, 0.001f)

        val lowPower = resolver.resolve(
            ThemeResolveRequest(
                screen = ScreenProfile.defaultRoundWatch().copy(lowPowerMode = true),
                userOverrides = DesignTokens(
                    effects = EffectTokens(
                        glassEnabled = TokenValue.Explicit(true),
                        ambientGlowEnabled = TokenValue.Explicit(true)
                    )
                )
            )
        )
        assertFalse("低功耗应强制关闭玻璃", lowPower.glassEnabled.value)
        assertFalse("低功耗应强制关闭氛围光", lowPower.ambientGlowEnabled.value)
        assertTrue(lowPower.degradedReasons.isNotEmpty())
    }

    @Test
    fun validatorAndRegistry_blockPluginBoundaryViolationsAndCycles() {
        val registry = ThemeRegistry()

        // 1. 同 ID 不同来源拒绝覆盖内置主题
        val spoofBuiltin = ThemeDefinition(
            manifest = ThemeManifest(
                id = BuiltinThemeCatalog.STYLE_M3_ID,
                name = "伪造M3",
                author = "evil",
                version = "9.9.9",
                source = ThemeSource.IMPORTED
            )
        )
        assertFalse(registry.register(spoofBuiltin).isValid)

        // 2. 跨页新增操作 + 隐藏必留返回按钮 + 未知必需能力 + 合法可选能力降级
        val badPlugin = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.bad.plugin",
                name = "越权主题",
                author = "evil",
                version = "1.0.0",
                requires = listOf("unknown.native.hook"),
                optional = listOf("future.sensor.tilt"),
                source = ThemeSource.IMPORTED
            ),
            pageOverrides = listOf(
                PageOverrideDef(
                    pageId = "home.recommend",
                    requestedActions = listOf("action_watch_later"),
                    hiddenComponents = setOf("topbar_back")
                )
            )
        )
        val res = registry.register(badPlugin)
        assertFalse(res.isValid)
        assertTrue(res.errors.any { it.contains("缺少必需宿主能力") })
        assertTrue(res.errors.any { it.contains("禁止引入跨页或未授权操作") })
        assertTrue(res.errors.any { it.contains("禁止隐藏必留组件") })
        assertTrue(res.warnings.any { it.contains("可选能力") })

        // 3. 循环继承 A -> B -> A
        val themeA = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.cycle.a",
                name = "A",
                author = "t",
                version = "1.0.0",
                extendsThemeId = "org.cycle.b",
                source = ThemeSource.IMPORTED
            )
        )
        val themeB = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.cycle.b",
                name = "B",
                author = "t",
                version = "1.0.0",
                extendsThemeId = "org.cycle.a",
                source = ThemeSource.IMPORTED
            )
        )
        assertTrue(registry.register(themeA).isValid)
        val cycleRes = registry.register(themeB)
        assertFalse(cycleRes.isValid)
        assertTrue(cycleRes.errors.any { it.contains("循环继承") })
    }

    @Test
    fun codecRoundTripAndSecurityRejection() {
        val original = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.example.minimal",
                name = "最小深海",
                author = "作者",
                version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID,
                requires = listOf("colors.semantic"),
                supportedScopes = setOf("global", "page"),
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(
                colors = ColorTokens(primary = TokenValue.Explicit(0xFF398BFF.toInt())),
                shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(12f), cardStrokeDp = TokenValue.ExplicitZero)
            ),
            lightTokens = DesignTokens(
                colors = ColorTokens(primary = TokenValue.Explicit(0xFF1A6DE0.toInt())),
                shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(12f), cardStrokeDp = TokenValue.ExplicitZero)
            ),
            settings = listOf(
                ThemeSettingDef(
                    id = "opacity",
                    title = "卡片不透明度",
                    type = ThemeSettingType.SLIDER,
                    defaultValue = "80",
                    min = 20f,
                    max = 100f,
                    unit = "%"
                )
            )
        )
        val zipBytes = ThemePackageCodec.encodeZip(original)
        val decoded = ThemePackageCodec.decodeZipBytes(zipBytes)
        assertTrue("编码后再解码应校验通过：${decoded.validation.errors}", decoded.isSuccess)
        val def = decoded.definition!!
        assertEquals(original.manifest.id, def.manifest.id)
        assertEquals(TokenValue.Explicit(0xFF398BFF.toInt()), def.darkTokens.colors.primary)
        assertEquals(TokenValue.Explicit(0xFF1A6DE0.toInt()), def.lightTokens.colors.primary)
        assertEquals(TokenValue.ExplicitZero, def.darkTokens.shapes.cardStrokeDp)
        assertEquals(1, def.settings.size)

        // 恶意包：路径穿越 + 可执行 .dex
        val evilZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("../evil.txt"))
                zos.write("x".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write("dex".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        val evilRes = ThemePackageCodec.decodeZipBytes(evilZip)
        assertFalse(evilRes.isSuccess)
        assertTrue(evilRes.validation.errors.any { it.contains("穿越") })
        assertTrue(evilRes.validation.errors.any { it.contains("可执行") })
    }

    @Test
    fun legacyEnergyArchive_fallsBackSilentlyToMaterial3() {
        assertEquals(UiStyle.M3, UiStyle.normalize("energy"))
        assertEquals(0, UiStyle.overlayResId("energy", false))
        assertEquals(0, UiStyle.overlayResId("energy", true))
        assertEquals(BuiltinThemeCatalog.STYLE_M3_ID, BuiltinThemeCatalog.styleThemeId("energy"))
    }

    @Test
    fun legacyParity_all168CoreCombinationsMatchLegacyModules() {
        val resolver = ThemeResolver()
        val schemes = BuiltinThemeCatalog.SCHEME_KEY_TO_THEME_ID.keys.toList()
        val styles = UiStyle.VALUES
        val modes = ColorMode.VALUES
        val glassStates = listOf("off") + GlassPreset.VALUES
        assertEquals(7, schemes.size)
        assertEquals(setOf(UiStyle.M3, UiStyle.STRICT, UiStyle.CLASSIC), styles.toSet())
        assertEquals(2, modes.size)
        assertEquals(4, glassStates.size)

        var checked = 0
        for (schemeKey in schemes) {
            for (styleKey in styles) {
                for (modeKey in modes) {
                    val isLight = modeKey == ColorMode.LIGHT
                    val legacyPalette = legacyPaletteFor(schemeKey, isLight)
                    for (glassState in glassStates) {
                        val glassOn = glassState != "off" && !UiStyle.isStrict(styleKey)
                        val preset = if (glassOn) glassState else GlassPreset.DEFAULT
                        val resolved = resolver.resolve(
                            ThemeResolveRequest(
                                activeThemeId = BuiltinThemeCatalog.schemeThemeId(schemeKey),
                                styleThemeId = BuiltinThemeCatalog.styleThemeId(styleKey),
                                isLightMode = isLight,
                                userOverrides = DesignTokens(
                                    effects = EffectTokens(
                                        glassEnabled = if (glassOn) TokenValue.Explicit(true) else TokenValue.ExplicitOff,
                                        glassPreset = TokenValue.Explicit(preset)
                                    )
                                ),
                                legacyParityMode = true
                            )
                        )
                        assertEquals("$schemeKey/$modeKey PRIMARY", legacyPalette.PRIMARY, resolved.primaryColor.value)
                        assertEquals("$schemeKey/$modeKey BACKGROUND", legacyPalette.BACKGROUND, resolved.backgroundColor.value)
                        assertEquals("$schemeKey/$modeKey CARD", legacyPalette.CARD, resolved.cardColor.value)
                        assertEquals("$schemeKey/$modeKey TEXT_PRIMARY", legacyPalette.TEXT_PRIMARY, resolved.textPrimaryColor.value)
                        assertEquals(glassOn, resolved.glassEnabled.value)
                        assertEquals(preset, resolved.glassPreset.value)
                        val expectedSwitch = if (UiStyle.isClassic(styleKey)) {
                            SwitchWidgetKind.CLASSIC_SWITCH_MATERIAL
                        } else {
                            SwitchWidgetKind.M3_MATERIAL_SWITCH
                        }
                        assertEquals(expectedSwitch, resolved.switchWidgetKind.value)
                        val expectedMenu = MenuStyle.resolve(MenuStyle.FOLLOW, styleKey)
                        assertEquals(expectedMenu, resolved.menuStyle.value)
                        assertNotNull(resolved.cardRadiusDp.winner)
                        checked++
                    }
                }
            }
        }
        assertEquals("必须完整比对全部 168 组核心组合", 168, checked)
    }

    private fun legacyPaletteFor(schemeKey: String, isLight: Boolean): ColorScheme.ThemeColors =
        ColorScheme.paletteOf(schemeKey, isLight)
}
