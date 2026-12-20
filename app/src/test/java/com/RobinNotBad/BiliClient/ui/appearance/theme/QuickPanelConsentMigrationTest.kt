package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuickPanelConsentMigrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = "org.test.nativeconsent"
    private fun setting(key: String) = ThemeSettingDef(key, key, ThemeSettingType.SWITCH, "false")
    private fun definition(binding: String?): ThemeDefinition = ThemeDefinition(
        ThemeManifest(id=id, name="Consent", author="Test", version="1", source=ThemeSource.IMPORTED,
            optional=if (binding == null) emptyList() else listOf(NativeThemeModules.QUICK_PANEL)),
        settings=listOf(setting("a"),setting("b")),
        nativeModules=NativeThemeModules(quickPanel=binding?.let { QuickPanelV1(it) }))
    private fun install(s: ThemeStore, key: String?): ThemeDefinition {
        val result = s.importPackage(ThemePackageCodec.encodeZip(definition(key)))
        assertTrue(result.validation.toString(),result.isSuccess)
        return result.definition!!
    }
    private fun on(s: ThemeStore, key: String) {
        assertNull(s.settingsStore.write(id, setting(key), "true"))
    }
    private fun granted(s: ThemeStore): Boolean {
        val owner = s.registry.get(id) ?: return false
        return owner.nativeModules.quickPanel?.enabled(owner, s.settingsStore) == true
    }

    @Test fun normalSettingCannotBeReusedAsConsentOnInstallRebindOrReintroduction() {
        val s=ThemeStore()
        install(s,null); on(s,"a"); on(s,"b")
        install(s,"a"); assertFalse(granted(s)); assertEquals("false",s.settingsStore.readValidated(id,setting("a")).first)
        on(s,"a"); assertTrue(granted(s)); install(s,"a"); assertTrue(granted(s))
        install(s,"b"); assertFalse(granted(s)); on(s,"b"); assertTrue(granted(s))
        install(s,null); on(s,"b"); install(s,"b"); assertFalse(granted(s))
        on(s,"b"); s.settingsStore.resetOne(id,setting("b")); assertFalse(granted(s))
        on(s,"b"); s.uninstall(id); install(s,"b"); assertFalse(granted(s))
    }

    @Test fun coldStartMigratesLegacyOrdinaryTrueAndTornRebindingButPreservesMatchingRealConsent() {
        val disk = ThemeStorePersistence(folder.newFolder())
        val s=ThemeStore()
        val ordinary=install(s,null)
        disk.savePackageBytes(id, ThemePackageCodec.encodeZip(ordinary))
        on(s,"a"); on(s,"b"); disk.saveState(s,s.settingsStore.exportAll())
        disk.savePackageBytes(id,ThemePackageCodec.encodeZip(definition("a")))
        val upgraded=disk.load().store
        assertFalse(granted(upgraded)); assertFalse(granted(disk.load().store))
        on(upgraded,"a"); disk.saveState(upgraded,upgraded.settingsStore.exportAll())
        assertTrue(granted(disk.load().store))
        // New package recorded, but last settings snapshot still belongs to the previous binding.
        disk.savePackageBytes(id,ThemePackageCodec.encodeZip(definition("b")))
        assertFalse(granted(disk.load().store)); assertFalse(granted(disk.load().store))
        disk.deletePackageFile(id); val removed=disk.load().store
        disk.savePackageBytes(id,ThemePackageCodec.encodeZip(definition("a")))
        disk.saveState(removed,removed.settingsStore.exportAll())
        assertFalse(granted(disk.load().store))
    }
}
