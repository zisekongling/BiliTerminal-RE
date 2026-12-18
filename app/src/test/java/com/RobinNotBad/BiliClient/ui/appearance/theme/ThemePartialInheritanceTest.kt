package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.R
import org.junit.Assert.*
import org.junit.Test

/** 只用既有 manifest.extends。未声明能力的旧包、可单独分发的子包都走生产注册表/解析器。 */
class ThemePartialInheritanceTest {
    private val parent = "org.example.paper"
    private val child = "org.example.paper_reader"
    private fun def(id: String, extends: String? = null, partial: Boolean = false) = ThemeDefinition(
        ThemeManifest(id = id, name = "测试", author = "作者", version = "1", source = ThemeSource.IMPORTED,
            extendsThemeId = extends, requires = if (partial) listOf(ThemeValidator.PARTIAL_CAPABILITY) else emptyList())
    )
    private fun ThemeStore.add(def: ThemeDefinition, files: Map<String, ByteArray> = emptyMap()): ThemeImportResult =
        importPackage(ThemePackageCodec.encodeZip(def, files))

    @Test fun childCanInstallFirstButNeverActivatesWithoutParent() {
        val store = ThemeStore()
        val result = store.add(def(child, parent, true))
        assertTrue(result.isSuccess)
        assertTrue(result.validation.messageWarnings.any {
            it.resourceId == R.string.msg_theme_partial_parent_missing && it.args == listOf("$child -> $parent")
        })
        assertFalse(store.startTrial(child, 0))
        assertFalse(store.setPageTheme("video.detail", child))
        assertNotEquals(child, store.preview(child).themeId)
        assertTrue(store.add(def(parent)).isSuccess)
        assertTrue(store.startTrial(child, 0))
        assertTrue(store.confirmTrial(1))
        assertTrue(store.setPageTheme("video.detail", child))
        assertTrue(store.setComponentMixin("card", child))
        assertTrue(store.startTrial(child, 5))
        assertEquals(true to listOf(child), store.uninstall(parent))
        val saved = store.currentConfig()
        assertNotEquals(child, saved.activeThemeId)
        assertTrue(saved.pageThemeOverrides.isEmpty() && saved.componentMixins.isEmpty())
        assertNull(saved.trial)
        store.restoreConfig(child, child)
        assertNotEquals(child, store.currentConfig().effectiveThemeId)
        assertNotNull(store.registry.get(child))
        assertTrue(store.add(def(parent)).isSuccess)
        assertNotEquals(child, store.currentConfig().effectiveThemeId)
        assertTrue(store.startTrial(child, 10))
    }

    @Test fun rootToLeafTokensPerAxisAndOriginPerSlot() {
        val font = "assets/fonts/paper.ttf"
        val icon = "assets/icons/mark.svg"
        val base = def(parent).copy(
            darkTokens = DesignTokens(typography = TypographyTokens(fontAssetPath = TokenValue.Explicit(font)),
                spacing = SpacingTokens(paddingHPercent = TokenValue.Explicit(4), paddingBottomPercent = TokenValue.Explicit(7))),
            pageOverrides = listOf(PageOverrideDef("video.detail", tokens = DesignTokens(
                colors = ColorTokens(card = TokenValue.Explicit(0xff336677.toInt())),
                typography = TypographyTokens(pageTitleSp = TokenValue.Explicit(18f))))),
            iconOverrides = mapOf("toolbar" to icon, "mark" to icon), cardSvg = CardSvgDecoration(icon),
            layoutOverrides = mapOf("page.default" to "layouts/shared.json", "item.video_card" to "layouts/shared.json"))
        val overlay = def(child, parent, true).copy(darkTokens = DesignTokens(
            typography = TypographyTokens(cardTitleSp = TokenValue.Explicit(16f)),
            spacing = SpacingTokens(paddingBottomPercent = TokenValue.ExplicitZero)),
            layoutOverrides = mapOf("item.video_card" to "layouts/shared.json"), iconOverrides = mapOf("mark" to icon))
        val store = ThemeStore()
        assertTrue(store.registry.register(base).isValid)
        assertTrue(store.registry.register(overlay).isValid)
        val r = store.preview(child, AppearanceScope.Page("video.detail"))
        assertEquals(child, r.themeId)
        assertEquals(parent, r.cardSvgOwner)
        assertEquals(parent, r.fontOwner)
        assertEquals(font, r.fontAssetPath.value)
        assertEquals(18f, r.pageTitleSp.value)
        assertEquals(16f, r.cardTitleSp.value)
        assertEquals(0xff336677.toInt(), r.cardColor.value)
        assertEquals(4, r.paddingHPercent)
        assertEquals(0, r.paddingBottomPercent)
        assertNull(r.paddingTopPercent)
        assertEquals(parent, r.layoutOwner("page.default"))
        assertEquals(child, r.layoutOwner("item.video_card"))
        assertEquals(parent, r.iconOwner("toolbar"))
        assertEquals(child, r.iconOwner("mark"))
        assertTrue(store.preview(child, AppearanceScope.Page("disguise.calculator")).layoutOwners.isEmpty())
    }

    @Test fun parentUpgradeIsAtomicAndCannotCreateACycleOrInvalidateConfirmedTheme() {
        val store = ThemeStore()
        assertTrue(store.add(def(parent)).isSuccess)
        assertTrue(store.add(def(child, parent, true)).isSuccess)
        val cycle = store.add(def(parent, child, true))
        assertFalse(cycle.isSuccess)
        assertTrue(cycle.validation.errors.any { it.contains("$parent -> $child -> $parent") })
        assertNull(store.registry.get(parent)!!.manifest.extendsThemeId)
        assertTrue(store.startTrial(child, 0))
        assertTrue(store.confirmTrial(1))
        assertTrue(store.add(def(parent, "missing.ancestor", true)).isSuccess)
        assertNotEquals(child, store.currentConfig().effectiveThemeId)
        assertFalse(store.startTrial(child, 2))
    }

    @Test fun newestParentCannotPushRegisteredDescendantPastEightEdges() {
        val r = ThemeRegistry()
        for (i in 0..8) assertTrue(r.register(def("x.t$i", if (i == 8) null else "x.t${i+1}", i != 8)).isValid)
        assertFalse(r.register(def("x.t8", "x.t9", true)).isValid)
        assertNull(r.get("x.t8")!!.manifest.extendsThemeId)
    }

    @Test fun legacyOrphansAndLegacyPagePrecedenceRemainUnchanged() {
        val r = ThemeStore()
        val legacy = def(child, parent)
        assertTrue(r.add(legacy).isSuccess)
        assertTrue(r.startTrial(child, 0))
        assertEquals(child, r.preview(child).themeId)
        assertTrue(r.add(def(parent).copy(pageOverrides = listOf(PageOverrideDef("video.detail",
            tokens = DesignTokens(typography = TypographyTokens(pageTitleSp = TokenValue.Explicit(25f))))))).isSuccess)
        assertNotEquals(25f, r.preview(child, AppearanceScope.Page("video.detail")).pageTitleSp.value)
        assertFalse(r.add(def("x.partial", null, true)).isSuccess)
    }

    @Test fun explicitForeignAssetRejectedInsteadOfSearchingParent() {
        val r = ThemeStore()
        val overlay = def(child, parent, true)
        for (path in listOf("assets/fonts/missing.ttf", "../paper/face.ttf", "/assets/fonts/font.ttf")) {
            val bad = r.add(overlay.copy(darkTokens = DesignTokens(typography = TypographyTokens(fontAssetPath = TokenValue.Explicit(path)))))
            assertFalse(bad.isSuccess)
            assertTrue(bad.validation.messageErrors.any {
                it.resourceId == R.string.msg_theme_partial_asset_invalid && it.args == listOf(path, "assets/fonts/")
            })
        }
        assertTrue(r.add(overlay).isSuccess)
    }
}
