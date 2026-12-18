package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.junit.Assert.*
import org.junit.Test

class ThemeLibraryPresentationTest {
    private val builtins = BuiltinThemeCatalog.buildAll()
    private val saved = builtins.first()
    private val added = ThemeDefinition(ThemeManifest(id = "example.personal", name = saved.manifest.name,
        author = "Example", version = "1", source = ThemeSource.IMPORTED))

    @Test fun trialAndSavedAreDifferentEvenWhenDisplayNamesCollide() {
        val config = ActiveThemeConfig(activeThemeId = saved.manifest.id, trial = TrialState(added.manifest.id, 15000))
        val page = ThemeLibraryPresentation(builtins + added, config)
        assertEquals(saved, page.saved)
        assertEquals(added, page.trying)
        assertEquals(listOf(added, *builtins.toTypedArray()), page.choices)
        assertNull(ThemeLibraryPresentation(page.choices, config.copy(trial = null)).trying)
    }

    @Test fun packageSourceDoesNotDependOnDisplayName() {
        assertEquals(R.string.text_theme_tag_imported, ThemeLibraryPresentation.sourceLabel(added))
        assertEquals(R.string.text_theme_library_local, ThemeLibraryPresentation.sourceLabel(
            added.copy(manifest = added.manifest.copy(source = ThemeSource.USER_LOCAL))))
        assertEquals(R.string.text_theme_library_builtin_style,
            ThemeLibraryPresentation.sourceLabel(builtins.first { it.legacyUiStyleKey != null }))
        assertEquals(R.string.text_theme_library_builtin_colors,
            ThemeLibraryPresentation.sourceLabel(builtins.first { it.legacySchemeKey != null }))
    }

    @Test fun previewAndRollbackLeaveTheSavedSelectionAlone() {
        val store = ThemeStore()
        val before = store.currentConfig()
        val other = store.registry.all().first { it.manifest.id != before.activeThemeId }.manifest.id
        fun page() = ThemeLibraryPresentation(store.registry.all(), store.currentConfig())
        store.preview(candidateThemeId = other)
        assertEquals(before, store.currentConfig())
        assertTrue(store.startTrial(other, nowMs = 1))
        assertEquals(other, page().trying?.manifest?.id)
        assertEquals(before.activeThemeId, page().saved?.manifest?.id)
        assertTrue(store.expireTrial(nowMs = 15001))
        assertNull(page().trying)
        assertEquals(before.activeThemeId, page().saved?.manifest?.id)
        assertTrue(store.startTrial(other, nowMs = 20000))
        assertTrue(store.confirmTrial(nowMs = 20001))
        assertEquals(other, page().saved?.manifest?.id)
        assertNull(page().trying)
    }
}
