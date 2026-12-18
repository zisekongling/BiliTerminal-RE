package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class ThemeSettingsFormTest {
    private val color = ThemeSettingDef("accent", "主题色", ThemeSettingType.COLOR, "#FFEEDD", bindTarget = "colors.primary", scope = "global")
    private fun rank(id: String, n: Int) = ThemeSettingDef(id, id, ThemeSettingType.NUMBER, n.toString(), min = 1f, max = 3f, scope = "player", orderGroup = "buttons")
    private val rows = listOf(color, rank("a", 1), rank("b", 2), rank("c", 3))
    private fun theme(id: String = "a.b", ds: List<ThemeSettingDef> = rows) =
        ThemeDefinition(manifest = ThemeManifest(id = id, name = "主题", author = "示例", version = "1", requires = listOf(ThemeSettingsForm.CAPABILITY)), settings = ds)

    @Test fun previewNeverMutatesHostUntilExplicitCommit() {
        val store = ThemeSettingsStore()
        val d = ThemeSettingsDraft(theme(), store)
        assertNull(d.set(color, "#112233")); assertEquals("#112233", d.value(color))
        assertNull(store.explicit("a.b", color.id))
        assertFalse(ThemeSettingsDraft(theme(), store).dirty)
        assertNotEquals(store.buildBoundTokens("a.b", rows), d.preview.buildBoundTokens("a.b", rows))
        assertTrue(d.canApply(store)); d.applyChanges(store)
        assertEquals("#112233", store.explicit("a.b", color.id)); assertNull(store.explicit("other.id", color.id))
    }

    @Test fun resetDropsOverrideRatherThanPinningDarkDefault() {
        val store = ThemeSettingsStore()
        store.write("a.b", color, "#112233")
        val d = ThemeSettingsDraft(theme(), store)
        d.reset(color)
        assertEquals(color.defaultValue, d.value(color))
        assertEquals("#112233", store.explicit("a.b", color.id))
        assertEquals(DesignTokens(), d.preview.buildBoundTokens("a.b", rows))
        d.applyChanges(store)
        assertNull(store.explicit("a.b", color.id))
    }

    @Test fun sortingPermutesActualValuesAndCanResetOnePosition() {
        val s = ThemeSettingsStore()
        val d = ThemeSettingsDraft(theme(), s)
        assertFalse(d.move("buttons", "b", 3)); assertFalse(d.move("other", "a", 1))
        assertTrue(d.move("buttons", "c", 0))
        assertEquals(listOf("c","a","b"), d.sorted("buttons").map { it.id })
        assertEquals("3",s.readValidated("a.b",rows.last()).first)
        d.resetPosition(rows.last())
        assertEquals(listOf("a","b","c"), d.sorted("buttons").map { it.id })
        assertFalse(d.dirty)
    }

    @Test fun rejectsUndeclaredFieldsBadGroupsAndChangedValues() {
        assertTrue(ThemeSettingsForm.validate(rows, emptyList()).isNotEmpty())
        assertTrue(ThemeSettingsForm.validate(rows, listOf(ThemeSettingsForm.CAPABILITY)).isEmpty())
        for (bad in listOf(rows[2].copy(scope="prefs"), rows[2].copy(defaultValue="1"), rows[2].copy(max=2f), rows[2].copy(orderGroup="bad/key")))
            assertTrue(ThemeSettingsForm.validate(rows.toMutableList().also { it[2]=bad }, listOf(ThemeSettingsForm.CAPABILITY)).isNotEmpty())
        val store=ThemeSettingsStore(); val d=ThemeSettingsDraft(theme(), store)
        assertNotNull(d.set(color.copy(id="outside"),"#112233"))
        assertNotNull(d.set(color,"NaN"))
        d.set(color,"#112233"); store.write("a.b",color,"#223344")
        assertFalse(d.canApply(store))
    }

    @Test fun applyIsTheOnlyDiskCommitAndReplacedPackageInvalidatesDraft() {
        val dir = java.nio.file.Files.createTempDirectory("plugin-form-test").toFile()
        AppThemeStore.resetForTest()
        try {
            val initial = theme()
            val imported = AppThemeStore.importAndPersist(dir, ThemePackageCodec.encodeZip(initial))
            assertTrue(imported.validation.errors.toString(), imported.isSuccess)
            val s = AppThemeStore.get(dir)
            val loaded = s.registry.get(initial.manifest.id)!!
            val current = ThemeSettingsDraft(loaded, s.settingsStore)
            val state = java.io.File(dir, "rebili_themes/state.json")
            val before = state.readText()
            current.set(color, "#112233")
            assertEquals(before, state.readText())
            assertTrue(AppThemeStore.applySettingsDraft(dir, current))
            assertTrue(state.readText().contains("#112233"))
            val stale = ThemeSettingsDraft(loaded, s.settingsStore)
            stale.set(color, "#8899AA")
            assertTrue(AppThemeStore.importAndPersist(dir, ThemePackageCodec.encodeZip(initial)).isSuccess)
            assertFalse(AppThemeStore.applySettingsDraft(dir, stale))
            AppThemeStore.resetForTest()
            assertEquals("#112233", AppThemeStore.get(dir).settingsStore.readValidated("a.b", color).first)
        } finally {
            AppThemeStore.resetForTest()
            dir.deleteRecursively()
        }
    }

    @Test fun dottedNamesCannotCollideDuringReadDeleteOrMigration() {
        val left=color.copy(id="d.e"); val right=color.copy(id="e")
        val a=theme("a.b",listOf(left,color)); val b=theme("a.b.d",listOf(right))
        val map=mutableMapOf("theme_setting.a.b.d.e" to "#112233","theme_setting.a.b.accent" to "#332211")
        val s=ThemeSettingsStore(map)
        s.migrateLegacy(listOf(a,b))
        assertEquals("#332211",s.explicit("a.b","accent"))
        assertNull(s.explicit("a.b","d.e")); assertNull(s.explicit("a.b.d","e"))
        s.write("a.b",left,"#112233"); s.write("a.b.d",right,"#334455")
        s.clearTheme("a.b")
        assertEquals("#334455",s.explicit("a.b.d","e"))
    }
}
