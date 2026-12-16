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

/** Layout DSL v2 协议解析、安全边界、渐变求值、ZIP 校验与资产解包单测。 */
class ThemeLayoutDslTest {

    @Test
    fun parseValidDocumentAndCollectSlotsAndBinds() {
        val json = """
            {
              "dslVersion": 2,
              "target": "home.recommend",
              "root": {
                "type": "column",
                "width": "match",
                "height": "match",
                "bg": "gradient:tb:#FF080D16->#FF102138",
                "children": [
                  { "type": "text", "text": "霓虹终端", "textSizeSp": 15, "bold": true, "bind": "page.title" },
                  { "type": "slot", "slot": "feed_list", "width": "match", "height": "0dp", "weight": 1 },
                  {
                    "type": "row",
                    "width": "match",
                    "gapDp": 6,
                    "children": [
                      { "type": "button", "text": "菜单", "action": "@action/open_menu" },
                      { "type": "button", "text": "搜索", "action": "@action/open_search" }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val result = ThemeLayoutParser.parse(json)
        assertTrue("合法 DSL 应通过解析: ${result.errors}", result.isValid)
        val doc = result.document!!
        assertEquals(2, doc.dslVersion)
        assertEquals("home.recommend", doc.target)
        assertEquals(setOf("feed_list"), doc.collectSlotIds())
        assertEquals(setOf("page.title"), doc.collectBindKeys())
        assertTrue(doc.validateRequiredSlots(setOf("feed_list")).isEmpty())
        assertEquals(listOf("search_bar"), doc.validateRequiredSlots(setOf("feed_list", "search_bar")))
        assertEquals(6, doc.countNodes())
    }

    @Test
    fun rejectUnknownNodeTypeAndDisallowedActionAndTraversalSvg() {
        val badType = """{"root":{"type":"webview","width":"match"}}"""
        assertFalse(ThemeLayoutParser.parse(badType).isValid)

        val badAction = """{"root":{"type":"button","text":"x","action":"@action/exec_shell"}}"""
        val actRes = ThemeLayoutParser.parse(badAction)
        assertFalse(actRes.isValid)
        assertTrue(actRes.errors.any { it.contains("不允许的宿主动作") })

        val badSvg = """{"root":{"type":"svg","svgAsset":"assets/icons/../../etc/passwd.svg"}}"""
        val svgRes = ThemeLayoutParser.parse(badSvg)
        assertFalse(svgRes.isValid)
        assertTrue(svgRes.errors.any { it.contains("非法 svgAsset 路径") })

        val missingSlot = """{"root":{"type":"slot"}}"""
        assertFalse(ThemeLayoutParser.parse(missingSlot).isValid)
    }

    @Test
    fun rejectExcessiveDepthAndNodeCount() {
        // 构造深度 14（上限 12）
        var nested = """{"type":"text","text":"deep"}"""
        repeat(14) { nested = """{"type":"column","children":[$nested]}""" }
        val deepRes = ThemeLayoutParser.parse("""{"root":$nested}""")
        assertFalse(deepRes.isValid)
        assertTrue(deepRes.errors.any { it.contains("嵌套深度") })

        // 构造超过 80 节点（3 个分枝 × 30 子节点 = 94 节点）
        val leaf30 = (1..30).joinToString(",") { """{"type":"spacer"}""" }
        val bigJson = """{"root":{"type":"column","children":[{"type":"row","children":[$leaf30]},{"type":"row","children":[$leaf30]},{"type":"row","children":[$leaf30]}]}}"""
        val bigRes = ThemeLayoutParser.parse(bigJson)
        assertFalse(bigRes.isValid)
        assertTrue(bigRes.errors.any { it.contains("总节点数超过上限") })
    }

    @Test
    fun resolveColorAndGradientSemanticTokens() {
        val resolver = ThemeResolver(ThemeRegistry())
        val appearance = resolver.resolve(ThemeResolveRequest())

        assertEquals(appearance.primaryColor.value, ThemeLayoutParser.resolveColorSpec("\$primary", appearance))
        assertEquals(appearance.secondaryColor.value, ThemeLayoutParser.resolveColorSpec("\$secondary", appearance))
        assertEquals(0xFF112233.toInt(), ThemeLayoutParser.resolveColorSpec("#112233", appearance))
        assertEquals(0x80112233.toInt(), ThemeLayoutParser.resolveColorSpec("#80112233", appearance))

        val grad = ThemeLayoutParser.resolveGradientSpec("gradient:lr:\$primary->#FF00FFCC", appearance)
        assertNotNull(grad)
        assertEquals("lr", grad!!.direction)
        assertEquals(2, grad.colors.size)
        assertEquals(appearance.primaryColor.value, grad.colors[0])
        assertEquals(0xFF00FFCC.toInt(), grad.colors[1])
    }

    @Test
    fun zipImportExtractsLayoutAndIsolatesDisguisePage() {
        val manifest = """
            {
              "schemaVersion": 1,
              "id": "org.test.dsl",
              "name": "DSL测试主题",
              "author": "test",
              "version": "1.0.0",
              "requires": ["layout.dsl_v2"],
              "supportedScopes": ["global", "page"]
            }
        """.trimIndent()
        val theme = """
            {
              "colors": { "primary": "#FF00E5FF" },
              "layouts": {
                "item.video_card": "layouts/video_card.json",
                "home.recommend": "layouts/home.recommend.json"
              }
            }
        """.trimIndent()
        val cardLayout = """
            {
              "dslVersion": 2,
              "target": "item.video_card",
              "root": {
                "type": "card",
                "children": [
                  { "type": "image", "bind": "video.cover", "aspectRatio": 1.7778, "width": "match" },
                  { "type": "text", "bind": "video.title", "maxLines": 2 }
                ]
              }
            }
        """.trimIndent()
        val pageLayout = """
            {
              "dslVersion": 2,
              "target": "home.recommend",
              "root": {
                "type": "column",
                "width": "match",
                "height": "match",
                "children": [
                  { "type": "slot", "slot": "feed_list", "width": "match", "height": "0dp", "weight": 1 }
                ]
              }
            }
        """.trimIndent()

        val zipBytes = buildZip(
            mapOf(
                "manifest.json" to manifest,
                "theme.json" to theme,
                "layouts/video_card.json" to cardLayout,
                "layouts/home.recommend.json" to pageLayout
            )
        )

        val imported = ThemePackageCodec.decodeZipBytes(zipBytes)
        assertTrue("带合法 layouts 的包应通过导入校验: ${imported.validation.errors}", imported.isSuccess)
        val def = imported.definition!!
        assertEquals("layouts/video_card.json", def.layoutOverrides["item.video_card"])

        // 验证资产解包与缓存读取
        val tmpFilesDir = Files.createTempDirectory("dsl_test").toFile()
        try {
            val baseDir = File(tmpFilesDir, "rebili_themes")
            val report = ThemeAssetManager.extractAssetsFromZip(baseDir, def.manifest.id, zipBytes)
            assertTrue("layouts/video_card.json" in report.extractedPaths)
            assertTrue("layouts/home.recommend.json" in report.extractedPaths)

            val loadedCard = ThemeAssetManager.loadLayout(tmpFilesDir, def.manifest.id, "layouts/video_card.json")
            assertNotNull(loadedCard)
            assertEquals(setOf("video.cover", "video.title"), loadedCard!!.collectBindKeys())

            // 验证伪装隔离页绝不应用外部 layoutOverrides
            val registry = ThemeRegistry().apply { register(def) }
            val resolver = ThemeResolver(registry)
            val normal = resolver.resolve(ThemeResolveRequest(activeThemeId = def.manifest.id, scope = AppearanceScope.Page("home.recommend")))
            assertEquals("layouts/home.recommend.json", normal.layoutOverrides["home.recommend"])

            val isolated = resolver.resolve(ThemeResolveRequest(activeThemeId = def.manifest.id, scope = AppearanceScope.Page("disguise.calculator")))
            assertTrue("隔离伪装页必须清空 layoutOverrides", isolated.layoutOverrides.isEmpty())

            // 验证缺布局文件的包会被拦截
            val missingZip = buildZip(mapOf("manifest.json" to manifest, "theme.json" to theme))
            val missingRes = ThemePackageCodec.decodeZipBytes(missingZip)
            assertFalse(missingRes.isSuccess)
            assertNull(missingRes.definition)
        } finally {
            ThemeAssetManager.clearAllCaches()
            tmpFilesDir.deleteRecursively()
        }
    }

    @Test
    fun childThemeInheritsAndOverridesLayoutMappings() {
        val parent = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.parent_dsl",
                name = "父DSL",
                author = "test",
                version = "1.0.0",
                source = ThemeSource.IMPORTED
            ),
            layoutOverrides = mapOf(
                "item.video_card" to "layouts/base_card.json",
                "home.recommend" to "layouts/base_home.json"
            )
        )
        val child = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.child_dsl",
                name = "子DSL",
                author = "test",
                version = "1.0.0",
                extendsThemeId = "org.test.parent_dsl",
                source = ThemeSource.IMPORTED
            ),
            layoutOverrides = mapOf(
                "item.video_card.grid" to "layouts/grid_card.json",
                "home.recommend" to "layouts/custom_home.json"
            )
        )
        val registry = ThemeRegistry().apply {
            register(parent)
            register(child)
        }
        val resolved = ThemeResolver(registry).resolve(
            ThemeResolveRequest(activeThemeId = "org.test.child_dsl", scope = AppearanceScope.Page("home.recommend"))
        )
        assertEquals("layouts/base_card.json", resolved.layoutOverrides["item.video_card"])
        assertEquals("layouts/grid_card.json", resolved.layoutOverrides["item.video_card.grid"])
        assertEquals("layouts/custom_home.json", resolved.layoutOverrides["home.recommend"])
    }

    private fun buildZip(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, text) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
