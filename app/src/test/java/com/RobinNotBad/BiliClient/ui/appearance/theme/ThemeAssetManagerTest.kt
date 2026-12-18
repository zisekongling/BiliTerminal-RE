package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * P6 `.rebtheme` 包内资产（字体/背景图/图标）安全解包、魔数拦截、路径沙箱、卸载清理与解析联动单测。
 */
class ThemeAssetManagerTest {

    private fun buildZipWithAssets(
        manifestJson: String,
        themeJson: String,
        extraEntries: Map<String, ByteArray>
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("theme.json"))
            zos.write(themeJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            for ((path, data) in extraEntries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun extractValidAssetsRejectInvalidMagicAndCleanOnUninstall() {
        val baseDir = Files.createTempDirectory("rebili-asset-test").toFile()
        val themeId = "org.test.assetpack"
        val manifest = """
            {"schemaVersion":1,"id":"$themeId","name":"资产主题","author":"tester","version":"1.0.0","supportedScopes":["global"]}
        """.trimIndent()
        val theme = """
            {
              "typography": {"fontAsset": "assets/fonts/custom.ttf"},
              "effects": {"backgroundAsset": "assets/backgrounds/sky.png"}
            }
        """.trimIndent()

        val validTtf = byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x11, 0x22, 0x33, 0x44)
        val validPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val fakeFont = "NOT_A_FONT_FILE".toByteArray(Charsets.UTF_8)
        val fakeImg = "NOT_AN_IMAGE".toByteArray(Charsets.UTF_8)

        val zip = buildZipWithAssets(
            manifest,
            theme,
            mapOf(
                "assets/fonts/custom.ttf" to validTtf,
                "assets/fonts/fake.ttf" to fakeFont,
                "assets/backgrounds/sky.png" to validPng,
                "assets/backgrounds/fake.png" to fakeImg,
                "assets/icons/badge.png" to validPng
            )
        )

        val report = ThemeAssetManager.extractAssetsFromZip(baseDir, themeId, zip)
        assertEquals(
            listOf("assets/backgrounds/sky.png", "assets/fonts/custom.ttf", "assets/icons/badge.png"),
            report.extractedPaths
        )
        assertEquals(
            listOf("assets/backgrounds/fake.png", "assets/fonts/fake.ttf"),
            report.skippedPaths
        )

        assertEquals(
            listOf("assets/fonts/custom.ttf"),
            ThemeAssetManager.listAssets(baseDir, themeId, ThemeAssetManager.AssetCategory.FONT)
        )
        assertEquals(
            listOf("assets/backgrounds/sky.png"),
            ThemeAssetManager.listAssets(baseDir, themeId, ThemeAssetManager.AssetCategory.BACKGROUND)
        )
        assertNotNull(ThemeAssetManager.resolveAssetFile(baseDir, themeId, "assets/fonts/custom.ttf"))
        assertNull("路径穿越必须被拦截", ThemeAssetManager.resolveAssetFile(baseDir, themeId, "assets/fonts/../../evil.ttf"))
        assertNull("非白名单目录必须被拦截", ThemeAssetManager.resolveAssetFile(baseDir, themeId, "manifest.json"))

        // 验证协议解码与 ThemeResolver 完整透传包内资产路径
        val decoded = ThemePackageCodec.decodeZipBytes(zip)
        assertTrue(decoded.isSuccess)
        val registry = ThemeRegistry()
        assertTrue(registry.register(decoded.definition!!).isValid)
        val resolved = ThemeResolver(registry).resolve(ThemeResolveRequest(activeThemeId = themeId, styleThemeId = null))
        assertEquals("assets/fonts/custom.ttf", resolved.fontAssetPath.value)
        assertEquals("assets/backgrounds/sky.png", resolved.backgroundAssetPath.value)

        // 卸载后彻底清空沙箱目录
        ThemeAssetManager.deleteThemeAssets(baseDir, themeId)
        assertFalse(ThemeAssetManager.themeAssetRoot(baseDir, themeId).exists())
        assertTrue(ThemeAssetManager.listAssets(baseDir, themeId, ThemeAssetManager.AssetCategory.FONT).isEmpty())
    }

    @Test
    fun iconOverridesInheritAndContrastColorProtectsReadability() {
        val parent = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.iconparent",
                name = "图标父主题",
                author = "tester",
                version = "1.0.0",
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(
                colors = ColorTokens(background = TokenValue.Explicit(0xFF0D1726.toInt()))
            ),
            iconOverrides = mapOf("icon_like" to "assets/icons/like_p.png", "icon_fav" to "assets/icons/fav.png")
        )
        val child = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.iconchild",
                name = "图标子主题",
                author = "tester",
                version = "1.0.0",
                extendsThemeId = parent.manifest.id,
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(
                colors = ColorTokens(primary = TokenValue.Explicit(0xFFFDE047.toInt()))
            ),
            iconOverrides = mapOf("icon_like" to "assets/icons/like_c.png")
        )
        val reg = ThemeRegistry()
        assertTrue(reg.register(parent).isValid)
        assertTrue(reg.register(child).isValid)

        val resolved = ThemeResolver(reg).resolve(ThemeResolveRequest(activeThemeId = child.manifest.id, styleThemeId = null))
        assertEquals("assets/icons/like_c.png", resolved.iconOverrides["icon_like"])
        assertEquals("assets/icons/fav.png", resolved.iconOverrides["icon_fav"])
        assertTrue("外部显式主色应被识别为插件覆写", ComponentRenderer.isExplicitPluginOverride(resolved.primaryColor))
        assertTrue("继承自外部父主题的底色也应识别为插件覆写", ComponentRenderer.isExplicitPluginOverride(resolved.backgroundColor))
        assertFalse("未覆写的错误色不应误判为插件覆写", ComponentRenderer.isExplicitPluginOverride(resolved.errorColor))

        // 浅黄主色自动配深字，深蓝主色自动配白字
        assertEquals(0xFF1B1B1F.toInt(), ComponentRenderer.contrastOnColor(0xFFFDE047.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), ComponentRenderer.contrastOnColor(0xFF1D4ED8.toInt()))
    }

    @Test
    fun svgSecurityFilterCardSvgCodecAndUnmodifiedSettingsDoNotClobberPageOverrides() {
        assertTrue(MiniSvgParser.isSafeSvgText("""<svg viewBox="0 0 24 24"><path d="M0 0 L24 24" fill="${'$'}primary"/></svg>"""))
        assertFalse(MiniSvgParser.isSafeSvgText("""<svg><script>alert(1)</script></svg>"""))
        assertFalse(MiniSvgParser.isSafeSvgText("""<!DOCTYPE svg [<!ENTITY xxe "bad">]><svg/>"""))

        val baseDir = Files.createTempDirectory("rebili-svg-test").toFile()
        val themeId = "org.test.svg_and_page"
        val validSvg = """<svg viewBox="0 0 24 24"><path d="M2 2 L22 22" stroke="${'$'}primary"/></svg>"""
        val badSvg = """<svg><script>evil()</script></svg>"""
        val manifest = """
            {"schemaVersion":1,"id":"$themeId","name":"SVG与单页回归","author":"tester","version":"1.0.0","supportedScopes":["global","page"]}
        """.trimIndent()
        val theme = """
            {
              "colors": {"primary": "#FFB703", "background": "#081C15"},
              "cardSvg": {"asset": "assets/icons/corner.svg", "gravity": "top_end", "sizeDp": 30, "alpha": 0.4, "tint": "primary"},
              "pages": {
                "downloads.list": {
                  "template": "compact",
                  "hiddenComponents": ["topbar_clock"],
                  "colors": {"primary": "#00E5FF", "background": "#061B24"},
                  "cardSvg": {"asset": "assets/icons/corner.svg", "gravity": "bottom_end", "sizeDp": 32, "alpha": 0.55, "tint": "#00E5FF"}
                }
              },
              "settings": [
                {"id": "p", "title": "主色", "type": "color", "default": "#FFB703", "bindTarget": "colors.primary"}
              ]
            }
        """.trimIndent()

        val zip = buildZipWithAssets(
            manifest,
            theme,
            mapOf(
                "assets/icons/corner.svg" to validSvg.toByteArray(Charsets.UTF_8),
                "assets/icons/evil.svg" to badSvg.toByteArray(Charsets.UTF_8)
            )
        )
        val report = ThemeAssetManager.extractAssetsFromZip(baseDir, themeId, zip)
        assertEquals(listOf("assets/icons/corner.svg"), report.extractedPaths)
        assertEquals(listOf("assets/icons/evil.svg"), report.skippedPaths)

        val store = ThemeStore()
        assertTrue(store.importPackage(zip).isSuccess)
        assertTrue(store.startTrial(themeId, nowMs = 1_000L))
        assertTrue(store.confirmTrial(2_000L))

        // 回归验证：用户未改过全局专属设置时，downloads.list 单页配色、cardSvg 与声明式布局绝不能被全局默认值反杀！
        val resolvedDownloads = store.resolveCurrent(scope = AppearanceScope.Page("downloads.list"))
        assertEquals(0xFF00E5FF.toInt(), resolvedDownloads.primaryColor.value)
        assertEquals(0xFF061B24.toInt(), resolvedDownloads.backgroundColor.value)
        assertEquals("compact", resolvedDownloads.pageLayout.layoutTemplate)
        assertTrue("topbar_clock" in resolvedDownloads.pageLayout.hiddenComponents)
        assertEquals("bottom_end", resolvedDownloads.cardSvg?.gravity)
        assertEquals("#00E5FF", resolvedDownloads.cardSvg?.tintMode)

        // 全局页面保持全局琥珀金与右上角 cardSvg
        val resolvedGlobal = store.resolveCurrent(scope = AppearanceScope.Global)
        assertEquals(0xFFFFB703.toInt(), resolvedGlobal.primaryColor.value)
        assertEquals("top_end", resolvedGlobal.cardSvg?.gravity)
    }
}
