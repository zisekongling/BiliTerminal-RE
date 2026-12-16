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
}
