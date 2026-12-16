package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** `.rebtheme` 编解码全字段往返、沙箱资产导出与持久化恢复回归测试。 */
class ThemePackageRoundTripTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fullTokens(): DesignTokens = DesignTokens(
        colors = ColorTokens(
            primary = TokenValue.Explicit(0xFF101112.toInt()),
            primaryDark = TokenValue.Explicit(0xFF202122.toInt()),
            primaryLight = TokenValue.Explicit(0xFF303132.toInt()),
            secondary = TokenValue.Explicit(0xFF404142.toInt()),
            surface = TokenValue.Explicit(0xFF505152.toInt()),
            surfaceContainerHigh = TokenValue.Explicit(0xFF606162.toInt()),
            surfaceContainerHighest = TokenValue.Explicit(0xFF707172.toInt()),
            card = TokenValue.Explicit(0xFF808182.toInt()),
            background = TokenValue.Explicit(0xFF909192.toInt()),
            textPrimary = TokenValue.Explicit(0xFFA0A1A2.toInt()),
            textSecondary = TokenValue.Explicit(0xFFB0B1B2.toInt()),
            textTertiary = TokenValue.Explicit(0xFFC0C1C2.toInt()),
            onPrimary = TokenValue.Explicit(0xFFD0D1D2.toInt()),
            onSurface = TokenValue.Explicit(0xFFE0E1E2.toInt()),
            error = TokenValue.Explicit(0xFFFF3344.toInt()),
            warning = TokenValue.Explicit(0xFFFFAA00.toInt()),
            success = TokenValue.Explicit(0xFF33CC66.toInt()),
            outlineVariant = TokenValue.Explicit(0xFF777777.toInt()),
            link = TokenValue.Explicit(0xFF3399FF.toInt())
        ),
        typography = TypographyTokens(
            pageTitleSp = TokenValue.Explicit(17f),
            cardTitleSp = TokenValue.Explicit(15f),
            bodySp = TokenValue.Explicit(13f),
            captionSp = TokenValue.Explicit(10f),
            lineSpacingMultiplier = TokenValue.Explicit(1.3f),
            fontAssetPath = TokenValue.Explicit("assets/fonts/demo.ttf")
        ),
        shapes = ShapeTokens(
            cardRadiusDp = TokenValue.Explicit(14f),
            buttonRadiusDp = TokenValue.Explicit(9f),
            dialogRadiusDp = TokenValue.Explicit(18f),
            cardStrokeDp = TokenValue.Explicit(2f)
        ),
        spacing = SpacingTokens(
            paddingHPercent = TokenValue.Explicit(8),
            paddingTopPercent = TokenValue.Explicit(5),
            paddingBottomPercent = TokenValue.Explicit(6),
            cardPaddingDp = TokenValue.Explicit(11f)
        ),
        effects = EffectTokens(
            glassEnabled = TokenValue.Explicit(true),
            glassPreset = TokenValue.Explicit("steady"),
            ambientGlowEnabled = TokenValue.Explicit(true),
            ambientGlowSource = TokenValue.Explicit("left"),
            backgroundScrimPercent = TokenValue.Explicit(35),
            cardElevationDp = TokenValue.Explicit(6f),
            backgroundAssetPath = TokenValue.Explicit("assets/backgrounds/demo.png")
        ),
        motion = MotionTokens(
            loadTransitionEnabled = TokenValue.Explicit(true),
            pageMotionEnabled = TokenValue.Explicit(false),
            emoteAnimationEnabled = TokenValue.Explicit(true)
        ),
        components = ComponentStyleTokens(
            switchWidgetKind = TokenValue.Explicit(SwitchWidgetKind.CLASSIC_SWITCH_MATERIAL),
            menuStyle = TokenValue.Explicit("icon"),
            videoCardStyle = TokenValue.Explicit("compact")
        )
    )

    @Test
    fun encodeZipRoundTripsAllDesignTokens() {
        val tokens = fullTokens()
        val def = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.fulltokens",
                name = "全字段往返",
                author = "tester",
                version = "1.0.0",
                source = ThemeSource.IMPORTED
            ),
            darkTokens = tokens,
            lightTokens = tokens.copy(colors = tokens.colors.copy(primary = TokenValue.Explicit(0xFF00AAFF.toInt())))
        )
        val decoded = ThemePackageCodec.decodeZipBytes(ThemePackageCodec.encodeZip(def))
        assertTrue("全字段令牌往返必须通过校验：${decoded.validation.errors}", decoded.isSuccess)
        val out = decoded.definition!!
        assertEquals(tokens, out.darkTokens)
        assertEquals(def.lightTokens, out.lightTokens)
    }

    @Test
    fun encodeZipWritesExtraAssetsAndRejectsUnsafePaths() {
        val def = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.assets_export",
                name = "资产导出",
                author = "tester",
                version = "1.0.0",
                source = ThemeSource.IMPORTED
            ),
            layoutOverrides = mapOf("home.recommend" to "layouts/home.recommend.json")
        )
        val layout = """{"dslVersion":2,"target":"home.recommend","root":{"type":"slot","slot":"page_body"}}""".encodeToByteArray()
        val icon = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M2 2L22 22"/></svg>""".encodeToByteArray()
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val extras = mapOf(
            "layouts/home.recommend.json" to layout,
            "assets/icons/demo.svg" to icon,
            "assets/backgrounds/demo.png" to png
        )
        val bytes = ThemePackageCodec.encodeZip(def, extras)
        val decoded = ThemePackageCodec.decodeZipBytes(bytes)
        assertTrue("携带资产的导出包必须可再次导入：${decoded.validation.errors}", decoded.isSuccess)
        val entries = ThemeValidator.readSecureZip(bytes.inputStream()).first
        assertEquals(layout.toList(), entries["layouts/home.recommend.json"]!!.toList())
        assertEquals(icon.toList(), entries["assets/icons/demo.svg"]!!.toList())
        assertArrayEquals(png, entries["assets/backgrounds/demo.png"])

        for (bad in listOf("manifest.json", "/assets/x.png", "assets/../secret.png", "assets\\x.png", "other/x.png")) {
            var threw = false
            try {
                ThemePackageCodec.encodeZip(def.copy(layoutOverrides = emptyMap()), mapOf(bad to byteArrayOf(1, 2, 3)))
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("非法条目路径必须拒绝：$bad", threw)
        }
        var missingThrew = false
        try {
            ThemePackageCodec.encodeZip(def, mapOf("assets/icons/demo.svg" to icon))
        } catch (_: IllegalArgumentException) {
            missingThrew = true
        }
        assertTrue("声明了布局却未提供布局文件必须拒绝导出", missingThrew)
    }

    @Test
    fun appThemeStoreExportKeepsLayoutsAndAssetsForFreshImport() {
        val filesA = tempFolder.newFolder("filesA")
        val filesB = tempFolder.newFolder("filesB")
        AppThemeStore.resetForTest()
        try {
            val def = ThemeDefinition(
                manifest = ThemeManifest(
                    id = "org.test.exportable",
                    name = "可导出主题",
                    author = "tester",
                    version = "1.0.0",
                    source = ThemeSource.IMPORTED
                ),
                darkTokens = DesignTokens(
                    typography = TypographyTokens(fontAssetPath = TokenValue.Explicit("assets/fonts/demo.ttf")),
                    effects = EffectTokens(backgroundAssetPath = TokenValue.Explicit("assets/backgrounds/demo.png"))
                ),
                iconOverrides = mapOf("search" to "assets/icons/demo.svg"),
                layoutOverrides = mapOf("home.recommend" to "layouts/home.recommend.json")
            )
            val extras = mapOf(
                "layouts/home.recommend.json" to """{"dslVersion":2,"target":"home.recommend","root":{"type":"slot","slot":"page_body"}}""".encodeToByteArray(),
                "assets/icons/demo.svg" to """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M2 2L22 22"/></svg>""".encodeToByteArray(),
                "assets/backgrounds/demo.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0),
                "assets/fonts/demo.ttf" to byteArrayOf(0x00, 0x01, 0x00, 0x00, 1, 2, 3, 4)
            )
            val zip = ThemePackageCodec.encodeZip(def, extras)
            assertTrue(AppThemeStore.importAndPersist(filesA, zip).isSuccess)

            val exported = AppThemeStore.exportPackage(filesA, def.manifest.id)
            // 单例进程内 store/persistence 绑定首个 filesDir，切目录前必须复位
            AppThemeStore.resetForTest()
            ThemeAssetManager.clearAllCaches()
            val reimported = AppThemeStore.importAndPersist(filesB, exported)
            assertTrue("导出包必须能在全新目录再次导入：${reimported.validation.errors}", reimported.isSuccess)
            val out = reimported.definition!!
            assertEquals(def.layoutOverrides, out.layoutOverrides)
            assertEquals(def.iconOverrides, out.iconOverrides)
            assertEquals(def.darkTokens.typography.fontAssetPath, out.darkTokens.typography.fontAssetPath)
            assertEquals(def.darkTokens.effects.backgroundAssetPath, out.darkTokens.effects.backgroundAssetPath)

            val baseB = File(filesB, "rebili_themes")
            assertEquals(listOf("layouts/home.recommend.json"), ThemeAssetManager.listAssets(baseB, def.manifest.id, ThemeAssetManager.AssetCategory.LAYOUT))
            assertEquals(listOf("assets/icons/demo.svg"), ThemeAssetManager.listAssets(baseB, def.manifest.id, ThemeAssetManager.AssetCategory.ICON))
            assertEquals(listOf("assets/backgrounds/demo.png"), ThemeAssetManager.listAssets(baseB, def.manifest.id, ThemeAssetManager.AssetCategory.BACKGROUND))
            assertEquals(listOf("assets/fonts/demo.ttf"), ThemeAssetManager.listAssets(baseB, def.manifest.id, ThemeAssetManager.AssetCategory.FONT))
        } finally {
            AppThemeStore.resetForTest()
            ThemeAssetManager.clearAllCaches()
        }
    }

    @Test
    fun reloadKeepsLastKnownGoodDistinctFromActiveTheme() {
        val baseDir = tempFolder.newFolder("reload_themes")
        val persistence = ThemeStorePersistence(baseDir)
        val store = persistence.load().store
        val custom = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.active_custom",
                name = "自定义生效主题",
                author = "tester",
                version = "1.0.0",
                source = ThemeSource.IMPORTED
            )
        )
        val zip = ThemePackageCodec.encodeZip(custom)
        assertTrue(store.importPackage(zip).isSuccess)
        persistence.savePackageBytes(custom.manifest.id, zip)

        val defaultId = BuiltinThemeCatalog.schemeThemeId(com.RobinNotBad.BiliClient.ui.appearance.ColorScheme.THEME_DEFAULT)
        val raw = JSONObject()
            .put("activeThemeId", custom.manifest.id)
            .put("lastKnownGoodThemeId", defaultId)
            .put("revision", 1)
            .put("pageThemeOverrides", JSONObject())
            .put("componentMixins", JSONObject())
            .put("themeSettings", JSONObject())
        File(baseDir, "state.json").writeText(raw.toString(2), Charsets.UTF_8)

        val report = persistence.load(nowMs = 5_000L, isColdStart = false)
        assertFalse(report.recoveredFromTrialGuard)
        val cfg = report.store.currentConfig()
        assertEquals(custom.manifest.id, cfg.activeThemeId)
        assertEquals("没有试用态时不得把 lastKnownGood 改写成当前生效主题", defaultId, cfg.lastKnownGoodThemeId)
    }

    @Test
    fun dependentsOfIncludesIndirectChildren() {
        val registry = ThemeRegistry()
        val parent = ThemeDefinition(
            manifest = ThemeManifest(id = "org.test.dep_parent", name = "父", author = "t", version = "1.0.0", source = ThemeSource.IMPORTED)
        )
        val child = parent.copy(
            manifest = parent.manifest.copy(id = "org.test.dep_child", name = "子", extendsThemeId = parent.manifest.id)
        )
        val grandChild = parent.copy(
            manifest = parent.manifest.copy(id = "org.test.dep_grand", name = "孙", extendsThemeId = child.manifest.id)
        )
        assertTrue(registry.register(parent).isValid)
        assertTrue(registry.register(child).isValid)
        assertTrue(registry.register(grandChild).isValid)
        assertEquals(setOf(child.manifest.id, grandChild.manifest.id), registry.dependentsOf(parent.manifest.id).toSet())
        val (removed, deps) = registry.unregister(parent.manifest.id)
        assertTrue(removed)
        assertEquals(setOf(child.manifest.id, grandChild.manifest.id), deps.toSet())
    }
}
