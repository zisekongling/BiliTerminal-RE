package com.RobinNotBad.BiliClient.ui.appearance.theme

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeModuleContractTest {
    private fun manifest(id: String, vararg optional: String) = JSONObject()
        .put("schemaVersion", 1).put("name", id).put("id", id).put("author", "test").put("version", "1")
        .put("optional", JSONArray(optional.toList()))
    private fun decode(m: JSONObject, theme: JSONObject) = ThemePackageCodec.decodeJson(m, theme, ThemeSource.IMPORTED)
    private fun modules(vararg entries: Pair<String, JSONObject>) = JSONObject().put("nativeModules",
        JSONObject().apply { entries.forEach { (k, v) -> put(k, v) } })

    @Test fun oldAndFutureOptionalUseNativeButNeverDispatchUnknownFields() {
        val old = decode(manifest("org.test.old"), JSONObject())
        assertEquals(NativeThemeModules(), old.nativeModules)
        assertFalse(ThemePackageCodec.encodeTheme(old).has("nativeModules"))
        val id = "menu.unreleased_v8"
        val future = decode(manifest("org.test.future", id), modules(id to JSONObject().put("presentation", 3)))
        val result = ThemeValidator.validateDefinition(future)
        assertTrue(result.isValid); assertTrue(result.warnings.any { id in it })
        assertEquals(NativeThemeModules(), future.nativeModules)
        assertTrue(runCatching { decode(manifest("org.test.missing"), modules(id to JSONObject())) }.isFailure)
        assertTrue(runCatching { decode(manifest("org.test.badshape", NativeThemeModules.MENU),
            modules(NativeThemeModules.MENU to JSONObject().put("paging", 7))) }.isFailure)
    }

    @Test fun requiredNeedsPayloadButOptionalMayUseNativeOnOlderHosts() {
        val key = NativeThemeModules.MESSAGE
        val required = manifest("org.test.required").put("requires", JSONArray(listOf(key)))
        val missing = ThemeValidator.validateDefinition(decode(required, JSONObject()))
        assertFalse(missing.isValid)
        val d = decode(required, modules(key to JSONObject().put("bubbleRadiusDp", 4)))
        assertTrue(ThemeValidator.validateDefinition(d).isValid)
        assertFalse(ThemeValidator.validateDefinition(d, hostCapabilities = ThemeValidator.KNOWN_HOST_CAPABILITIES - key).isValid)
        val optional = d.copy(manifest = d.manifest.copy(requires = emptyList(), optional = listOf(key)))
        val stale = ThemeValidator.validateDefinition(optional, hostCapabilities = ThemeValidator.KNOWN_HOST_CAPABILITIES - key)
        assertTrue(stale.isValid); assertTrue(stale.warnings.any { key in it })
        val requiredWheel = manifest("org.test.wheel").put("requires", JSONArray(listOf(NativeThemeModules.MENU)))
        assertFalse(ThemeValidator.validateDefinition(decode(requiredWheel, modules(NativeThemeModules.MENU to JSONObject()))).isValid)
    }

    @Test fun childInheritsWholeModulesButCannotChangeOwnerOrCrossNativeGuards() {
        val store = ThemeStore()
        val q = NativeThemeModules.QUICK_PANEL
        val msg = NativeThemeModules.MESSAGE
        val parent = decode(manifest("org.test.parent", q, msg),
            modules(q to JSONObject().put("enabledSetting","panel"), msg to JSONObject().put("bubbleRadiusDp",8))
                .put("settings", JSONArray().put(JSONObject().put("id","panel").put("title","Panel")
                    .put("type","switch").put("default",false))))
        assertTrue(store.registry.register(parent).isValid)
        val child = decode(manifest("org.test.child", msg).put("extends", parent.manifest.id),
            modules(msg to JSONObject().put("toolColumns", 1)))
        assertTrue(store.registry.register(child).isValid)
        val look = store.preview(child.manifest.id, AppearanceScope.Page("message.private"), false, ScreenProfile.defaultRoundWatch())
        assertEquals(parent.manifest.id, look.nativeModules.quickPanelOwner)
        assertEquals(child.nativeModules.message, look.nativeModules.message)
        assertNull(look.nativeModules.message!!.bubbleRadiusDp)
        assertEquals(NativeThemeModules(), store.preview(child.manifest.id, AppearanceScope.Page("disguise.calculator"),
            false, ScreenProfile.defaultRoundWatch()).nativeModules)
        assertEquals(NativeThemeModules(), store.preview(child.manifest.id, AppearanceScope.Page("message.private"),
            false, ScreenProfile.defaultRoundWatch().copy(touchExploration = true)).nativeModules)
    }

    @Test fun independentlySelectedDonorsAndFollowCannotOverrideAccessibility() {
        val s = ThemeStore()
        val donor = ThemeDefinition(ThemeManifest(id = "org.test.donor", name = "donor", author = "test", version = "1",
            optional = listOf(NativeThemeModules.PLAYER, NativeThemeModules.MENU), source = ThemeSource.IMPORTED),
            layoutOverrides = mapOf(PlayerHudContract.TARGET to "layouts/player.json", MenuSurfaceContract.TARGET to "layouts/menu.json"),
            iconOverrides = mapOf("example" to "assets/icons/example.svg"),
            nativeModules = NativeThemeModules(player = PlayerControlsV2(), menu = MenuWheelV2()))
        assertTrue(s.registry.register(donor).isValid)
        val id = donor.manifest.id
        val standard = ScreenProfile.defaultRoundWatch()
        for (screen in listOf(standard.copy(touchExploration = true), standard.copy(highContrast = true),
                standard.copy(fontScale = 1.6f))) {
            for (slot in listOf(ThemeModuleSlot.PLAYER, ThemeModuleSlot.MENU)) {
                val page = if (slot == ThemeModuleSlot.PLAYER) "player.main" else "menu.main"
                val original = s.resolveCurrent(AppearanceScope.Page(page), false, screen)
                assertTrue(s.selectModule(slot, id))
                assertNull(s.surfaceAppearance(slot, original))
                assertTrue(s.selectModule(slot, null))
                assertNull(s.surfaceAppearance(slot, s.preview(id, AppearanceScope.Page(page), false, screen)))
            }
            assertTrue(s.selectModule(ThemeModuleSlot.PLAYER, id))
            val actual = s.playerModuleAppearance(screen, 0)
            assertTrue(actual.layoutOverrides.isEmpty()); assertTrue(actual.iconOverrides.isEmpty())
            assertTrue(actual.layoutOwners.isEmpty()); assertEquals(NativeThemeModules(), actual.nativeModules)
            assertEquals("", actual.fontAssetPath.value)
            s.selectModule(ThemeModuleSlot.PLAYER, null)
        }
    }

    /** Optional sibling checkout; exercised by SDK tools/check_native_host.py rather than using hand-made archives. */
    @Test fun sdkPackageInteroperability() {
        val input = System.getenv("REBILI_NATIVE_PACKAGE_DIR")
        org.junit.Assume.assumeTrue("Run the paired SDK interoperability check", !input.isNullOrBlank())
        val store = ThemeStore()
        for ((name, hold) in listOf("orbit" to "sleep_timer", "station" to "velocity_seek")) {
            val bytes = File(input!!, "$name.rebtheme").readBytes()
            val result = store.importPackage(bytes)
            assertTrue(result.validation.toString(), result.isSuccess)
            val d = result.definition!!
            assertEquals(hold, d.nativeModules.player?.playHold)
            assertNotNull(d.nativeModules.menu); assertNotNull(d.nativeModules.quickPanel); assertNotNull(d.nativeModules.message)
            assertEquals(PlayerControlScene.targets + MenuSurfaceContract.TARGET + PlayerHudContract.TARGET, d.layoutOverrides.keys)
            val original = ThemeValidator.readSecureZip(bytes.inputStream()).first.filterKeys { it.startsWith("layouts/") }
            val again = ThemePackageCodec.decodeZipBytes(store.exportPackage(d.manifest.id, original))
            assertTrue(again.validation.toString(), again.isSuccess)
            assertEquals(d.nativeModules, again.definition?.nativeModules)
            assertTrue(store.selectModule(ThemeModuleSlot.PLAYER, d.manifest.id))
            val screen = ScreenProfile.defaultRoundWatch()
            assertEquals(hold, store.playerModuleAppearance(screen, 0).nativeModules.player?.playHold)
            assertTrue(store.selectModule(ThemeModuleSlot.PLAYER, ThemeModuleSlot.NATIVE))
            assertNull(store.playerModuleAppearance(screen, 0).nativeModules.player)
        }
    }
}
