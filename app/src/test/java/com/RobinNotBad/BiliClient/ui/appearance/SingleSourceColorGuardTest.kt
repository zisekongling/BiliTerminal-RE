package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.ui.appearance.theme.BuiltinThemeCatalog
import com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * P3 单一数据源（tools/appearance/themes_source.json）与生产色表（ColorScheme.kt）JVM 守门测试。
 *
 * 防止后续手动修改 ColorScheme.kt 或 themes_source.json 任意一侧而忘记同步，造成双源漂移。
 */
class SingleSourceColorGuardTest {

    private fun locateThemesSource(): File {
        val candidates = listOf(
            File("tools/appearance/themes_source.json"),
            File("../tools/appearance/themes_source.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("找不到单一数据源文件 tools/appearance/themes_source.json（cwd=${File(".").absolutePath}）")
    }

    private fun parseHexArgb(hex: String): Int {
        val clean = hex.trim().removePrefix("#")
        require(clean.length == 8) { "色值必须为 #AARRGGBB 格式：$hex" }
        return clean.toLong(16).toInt()
    }

    @Test
    fun themesSourceMatchesColorSchemeDarkAndLightPalettes() {
        val root = JSONObject(locateThemesSource().readText(Charsets.UTF_8))
        val schemes = root.getJSONArray("schemes")
        assertTrue("至少应包含 7 套内置配色", schemes.length() >= 7)

        val builtinIds = BuiltinThemeCatalog.buildAll().map { it.manifest.id }.toSet()

        for (i in 0 until schemes.length()) {
            val sc = schemes.getJSONObject(i)
            val id = sc.getString("id")
            val legacyKey = sc.getString("legacyKey")
            assertTrue("内置主题目录缺少 $id", builtinIds.contains(id))

            val darkJson = sc.getJSONObject("dark")
            val dark = ColorScheme.paletteOf(legacyKey, isLight = false)
            assertEquals("$legacyKey.dark.primary", parseHexArgb(darkJson.getString("primary")), dark.PRIMARY)
            assertEquals("$legacyKey.dark.primaryDark", parseHexArgb(darkJson.getString("primaryDark")), dark.PRIMARY_DARK)
            assertEquals("$legacyKey.dark.primaryLight", parseHexArgb(darkJson.getString("primaryLight")), dark.PRIMARY_LIGHT)
            assertEquals("$legacyKey.dark.secondary", parseHexArgb(darkJson.getString("secondary")), dark.SECONDARY)
            assertEquals("$legacyKey.dark.background", parseHexArgb(darkJson.getString("background")), dark.BACKGROUND)
            assertEquals("$legacyKey.dark.surface", parseHexArgb(darkJson.getString("surface")), dark.SURFACE)
            assertEquals("$legacyKey.dark.card", parseHexArgb(darkJson.getString("card")), dark.CARD)
            assertEquals("$legacyKey.dark.textPrimary", parseHexArgb(darkJson.getString("textPrimary")), dark.TEXT_PRIMARY)
            assertEquals("$legacyKey.dark.textSecondary", parseHexArgb(darkJson.getString("textSecondary")), dark.TEXT_SECONDARY)
            assertEquals("$legacyKey.dark.textTertiary", parseHexArgb(darkJson.getString("textTertiary")), dark.TEXT_TERTIARY)

            val lightJson = sc.getJSONObject("light")
            val light = ColorScheme.paletteOf(legacyKey, isLight = true)
            assertEquals("$legacyKey.light.primary", parseHexArgb(lightJson.getString("primary")), light.PRIMARY)
            assertEquals("$legacyKey.light.primaryDark", parseHexArgb(lightJson.getString("primaryDark")), light.PRIMARY_DARK)
            assertEquals("$legacyKey.light.primaryLight", parseHexArgb(lightJson.getString("primaryLight")), light.PRIMARY_LIGHT)
            assertEquals("$legacyKey.light.secondary", parseHexArgb(lightJson.getString("secondary")), light.SECONDARY)
            assertEquals("$legacyKey.light.textPrimary", parseHexArgb(lightJson.getString("textPrimary")), light.TEXT_PRIMARY)
            assertEquals("$legacyKey.light.textSecondary", parseHexArgb(lightJson.getString("textSecondary")), light.TEXT_SECONDARY)
            assertEquals("$legacyKey.light.textTertiary", parseHexArgb(lightJson.getString("textTertiary")), light.TEXT_TERTIARY)
            assertEquals("$legacyKey.light.link", parseHexArgb(lightJson.getString("link")), light.LINK)
        }
    }

    @Test
    fun componentRendererFallsBackCleanlyWithoutContext() {
        assertEquals(ColorScheme.PRIMARY, ComponentRenderer.resolvePrimaryColor(null))
        assertEquals(ColorScheme.PRIMARY_LIGHT, ComponentRenderer.resolvePrimaryLightColor(null))
        assertEquals(ColorScheme.TEXT_PRIMARY, ComponentRenderer.resolveTextPrimaryColor(null))
        assertEquals(ColorScheme.TEXT_SECONDARY, ComponentRenderer.resolveTextSecondaryColor(null))
        assertEquals(SegmentedBarStyle.barColors(), SegmentedBarStyle.barColors(null))
    }
}
