package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ThemeModuleMixTest {
    @get:Rule val tmp = TemporaryFolder()
    private val player = ThemeModuleSlot.PLAYER
    private val menu = ThemeModuleSlot.MENU
    private val palette = ThemeModuleSlot.PALETTE
    private val native = ThemeModuleSlot.NATIVE
    private val path = "layouts/surface.json"
    private val setting = ThemeSettingDef("accent", "主色", ThemeSettingType.COLOR, "#123456", bindTarget = "colors.primary")

    private fun def(id: String, vararg slots: ThemeModuleSlot, color: Int = 0xff407080.toInt()): ThemeDefinition {
        val layouts = linkedMapOf<String, String>()
        if (player in slots) layouts[PlayerHudContract.TARGET] = path
        if (menu in slots) layouts[MenuSurfaceContract.TARGET] = path
        return ThemeDefinition(
            manifest = ThemeManifest(id = id, name = id, author = "tester", version = "1",
                source = ThemeSource.IMPORTED, moduleExports = slots.map { it.key }),
            darkTokens = DesignTokens(colors = ColorTokens(primary = TokenValue.Explicit(color))),
            layoutOverrides = layouts, settings = listOf(setting)
        )
    }

    private fun install(store: ThemeStore, d: ThemeDefinition) {
        val result = store.registry.register(d)
        assertTrue(result.errors.toString(), result.isValid)
    }

    private fun surface(s: ThemeStore, slot: ThemeModuleSlot): ResolvedAppearance? {
        val page = if (slot == player) "player.main" else "menu.main"
        return s.surfaceAppearance(slot, s.resolveCurrent(AppearanceScope.Page(page)))
    }

    @Test fun threeIndependentSelectionsShareColorsNotLayoutsSettingsOrActiveId() {
        val s = ThemeStore()
        val p = def("org.mix.surface", player)
        val m = def("org.mix.surface.menu", menu)
        val c = def("org.mix.colors", palette, color = 0xffaa4400.toInt())
        val active = s.currentConfig().activeThemeId
        for (d in listOf(p, m, c)) install(s, d)
        assertFalse(s.selectModule(menu, p.manifest.id))
        assertTrue(s.selectModule(player, p.manifest.id))
        assertTrue(s.selectModule(menu, m.manifest.id))
        assertTrue(s.selectModule(palette, c.manifest.id))
        assertNull(s.settingsStore.write(p.manifest.id, setting, "#778899"))
        assertNull(s.settingsStore.write(c.manifest.id, setting, "#AA5522"))
        s.notifySettingsChanged()
        val hud = surface(s, player)!!
        val nav = surface(s, menu)!!
        assertEquals(mapOf(PlayerHudContract.TARGET to path), hud.layoutOverrides)
        assertEquals(mapOf(MenuSurfaceContract.TARGET to path), nav.layoutOverrides)
        assertEquals(p.manifest.id, hud.themeId)
        assertEquals(m.manifest.id, nav.themeId)
        assertEquals(0xffaa5522.toInt(), hud.primaryColor.value)
        assertEquals(hud.primaryColor.value, nav.primaryColor.value)
        assertEquals(ResolutionLayer.COMPONENT_MIXIN, hud.primaryColor.winner.layer)
        assertEquals(setting.defaultValue, s.settingsStore.readValidated(m.manifest.id, setting).first)
        assertEquals(active, s.resolveCurrent().themeId)
        assertEquals(active, s.currentConfig().activeThemeId)
        assertNull(s.surfaceAppearance(player, s.resolveCurrent(AppearanceScope.Page("menu.main"))))
    }

    @Test fun explicitNativeIsDifferentFromFollowDuringTrialAndNeverAutoRebinds() {
        val s = ThemeStore()
        val d = def("org.mix.hud", player)
        install(s, d)
        val active = s.currentConfig().activeThemeId
        assertTrue(s.selectModule(player, native))
        assertTrue(s.setPageTheme("player.main", d.manifest.id))
        assertNull(surface(s, player))
        assertTrue(s.selectModule(player, null))
        assertEquals(d.manifest.id, surface(s, player)!!.themeId)
        assertTrue(s.setPageTheme("player.main", null))
        assertTrue(s.selectModule(player, d.manifest.id))
        assertTrue(s.startTrial(d.manifest.id, 0))
        assertFalse(s.selectModule(player, native))
        assertTrue(s.expireTrial(16000))
        assertEquals(active, s.currentConfig().activeThemeId)
        assertEquals(d.manifest.id, surface(s, player)!!.themeId)
        assertTrue(s.uninstall(d.manifest.id).first)
        assertEquals(native, s.currentConfig().moduleChoices[player])
        install(s, d)
        assertNull(surface(s, player))
        s.safeRecoverToBuiltinDefault()
        assertTrue(s.currentConfig().moduleChoices.isEmpty())
    }

    @Test fun failedUpdateOrFailedSaveKeepsPinsAndSuccessfulWithdrawalSelectsNative() {
        val s = ThemeStore()
        val original = def("org.mix.palette", palette)
        val id = original.manifest.id
        assertTrue(s.importPackage(ThemePackageCodec.encodeZip(original)).isSuccess)
        assertTrue(s.selectModule(palette, id))
        val saved = s.currentConfig()
        // 异常升级仍是同一包 ID，但清单写了没有实际内容的菜单。
        val entries = ThemeValidator.readSecureZip(ThemePackageCodec.encodeZip(original).inputStream()).first
        val bad = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bad).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(if (name == "manifest.json") JSONObject(String(bytes, Charsets.UTF_8)).apply {
                    put("moduleExports", org.json.JSONArray(listOf("menu")))
                }.toString().toByteArray(Charsets.UTF_8) else bytes)
                zip.closeEntry()
            }
        }
        assertFalse(s.importPackage(bad.toByteArray()).isSuccess)
        assertSame(saved, s.currentConfig())
        assertFalse(s.selectModule(palette, native) { throw IOException("只读") })
        assertSame(saved, s.currentConfig())
        val noExport = original.copy(manifest = original.manifest.copy(moduleExports = emptyList(), version = "2"))
        assertTrue(s.importPackage(ThemePackageCodec.encodeZip(noExport)).isSuccess)
        assertEquals(native, s.currentConfig().moduleChoices[palette])
        assertTrue(s.importPackage(ThemePackageCodec.encodeZip(original)).isSuccess)
        assertEquals(native, s.currentConfig().moduleChoices[palette])
        assertEquals(saved.activeThemeId, s.currentConfig().activeThemeId)
    }

    @Test fun paletteDoesNotCopyLayoutAndCannotOverrideHostGuardOrUser() {
        val s = ThemeStore()
        val d = def("org.mix.tinted", palette, color = 0xffac7625.toInt())
        val protectedPage = AppearanceScope.Page("disguise.calculator")
        val before = s.resolveCurrent(protectedPage)
        install(s, d)
        s.selectModule(palette, d.manifest.id)
        val other = s.resolveCurrent(AppearanceScope.Page("home.recommend"))
        assertEquals(0xffac7625.toInt(), other.primaryColor.value)
        assertSame(other, s.resolveCurrent(AppearanceScope.Page("home.recommend")))
        assertEquals(before.primaryColor, s.resolveCurrent(protectedPage).primaryColor)
        assertFalse(s.resolveCurrent(AppearanceScope.Page("player.main"), isLightMode = true).isLightMode)
        val userColor = 0xff010203.toInt()
        val user = DesignTokens(colors = ColorTokens(primary = TokenValue.Explicit(userColor)))
        assertEquals(userColor, s.resolveCurrent(userOverrides = user).primaryColor.value)
        val nativeId = s.currentConfig().activeThemeId
        val nativeStore = ThemeStore(nativePaletteId = { nativeId })
        install(nativeStore, d)
        nativeStore.setPageTheme("home.recommend", d.manifest.id)
        nativeStore.selectModule(palette, native)
        assertTrue(nativeStore.selectModule(palette, nativeId))
        assertEquals(ResolutionLayer.COMPONENT_MIXIN, nativeStore.resolveCurrent().primaryColor.winner.layer)
        assertTrue(nativeStore.selectModule(palette, native))
        assertNotEquals(other.primaryColor.value,
            nativeStore.resolveCurrent(AppearanceScope.Page("home.recommend")).primaryColor.value)
    }

    @Test fun restartPersistsOnlyHostChoicesAndDamagedOrMissingOwnerFailsClosed() {
        val dir = tmp.newFolder("store")
        val disk = ThemeStorePersistence(dir)
        val s = disk.load().store
        val d = def("org.mix.persisted", palette)
        val bytes = ThemePackageCodec.encodeZip(d)
        assertTrue(s.importPackage(bytes).isSuccess)
        disk.savePackageBytes(d.manifest.id, bytes)
        assertTrue(s.selectModule(palette, d.manifest.id))
        assertTrue(s.selectModule(menu, native))
        assertTrue(s.startTrial(d.manifest.id, 100))
        disk.saveState(s, s.settingsStore.exportAll())
        val cold = disk.load().store.currentConfig()
        assertNull(cold.trial)
        assertEquals(s.currentConfig().moduleChoices, cold.moduleChoices)
        val reexported = ThemePackageCodec.decodeZipBytes(s.exportPackage(d.manifest.id))
        assertEquals(listOf("palette"), reexported.definition?.manifest?.moduleExports)
        assertNull(ThemeValidator.readSecureZip(bytes.inputStream()).first["state.json"])
        disk.deletePackageFile(d.manifest.id)
        val wrongFile = File(dir, "packages/org.mix.wrong.rebtheme")
        wrongFile.writeBytes(bytes)
        assertEquals(listOf(wrongFile.name), disk.load().skippedCorruptPackages)
        val f = File(dir, "state.json")
        val json = JSONObject(f.readText())
        json.getJSONObject("moduleChoices").put("player", 42)
        f.writeText(json.toString())
        val noOwner = disk.load().store
        assertEquals(mapOf(palette to native, menu to native, player to native), noOwner.currentConfig().moduleChoices)
        assertNull(surface(noOwner, player))
    }

    @Test fun explicitModuleRetainsItsOwnFontButNeverInheritedOrPaletteProvidersFile() {
        val s = ThemeStore()
        val font = "assets/fonts/module.ttf"
        val tokens = DesignTokens(typography = TypographyTokens(fontAssetPath = TokenValue.Explicit(font)))
        val parent = def("org.mix.fonts", player).copy(darkTokens = tokens)
        val original = def("org.mix.fonts.child", player)
        val child = original.copy(manifest = original.manifest.copy(extendsThemeId = parent.manifest.id))
        install(s, parent)
        install(s, child)
        assertTrue(s.selectModule(player, parent.manifest.id))
        assertEquals(font, surface(s, player)!!.fontAssetPath.value)
        assertTrue(s.selectModule(player, child.manifest.id))
        assertEquals("", surface(s, player)!!.fontAssetPath.value)
        val color = def("org.mix.fonts.colors", palette)
        install(s, color.copy(darkTokens = color.darkTokens.copy(typography = tokens.typography)))
        assertTrue(s.selectModule(palette, color.manifest.id))
        assertEquals("", s.resolveCurrent().fontAssetPath.value)
    }

    @Test fun persistedOwnerIsUsedToLoadAndReexportIdenticalLayoutPaths() {
        val files = tmp.newFolder("files")
        val diskRoot = File(files, "rebili_themes")
        val disk = ThemeStorePersistence(diskRoot)
        val s = disk.load().store
        val p = def("org.mix.paths", player)
        val m = def("org.mix.paths.menu", menu)
        val layouts = listOf(
            Triple(player, p, """{"type":"row","children":[{"type":"button","text":"返回","action":"@player/back"},{"type":"button","text":"播放","action":"@player/toggle"}]}"""),
            Triple(menu, m, """{"type":"radial","items":"menu.enabled","pageSize":4,"activation":"tap","children":[{"type":"button","bind":"menu.label"}]}""")
        )
        for ((slot, def, tree) in layouts) {
            val target = def.layoutOverrides.keys.single()
            val cap = if (slot == player) PlayerHudContract.CAPABILITY else MenuSurfaceContract.CAPABILITY
            val provider = def.copy(manifest = def.manifest.copy(requires = listOf("layout.dsl_v2", cap)))
            val json = """{"dslVersion":2,"target":"$target","root":$tree}"""
            val bytes = ThemePackageCodec.encodeZip(provider, mapOf(path to json.toByteArray()))
            assertTrue(s.importPackage(bytes).isSuccess)
            disk.savePackageBytes(def.manifest.id, bytes)
            assertTrue(s.selectModule(slot, def.manifest.id))
        }
        disk.saveState(s, s.settingsStore.exportAll())
        val cold = disk.load().store
        for ((slot, def, _) in layouts) {
            val look = surface(cold, slot)!!
            val target = def.layoutOverrides.keys.single()
            assertEquals(def.manifest.id, look.themeId)
            assertEquals(path, look.layoutOverrides[target])
            assertEquals(target, ThemeAssetManager.loadLayout(files, look.themeId, path)?.target)
            val entries = ThemeAssetManager.collectThemeFiles(diskRoot, look.themeId)
            assertEquals(target, JSONObject(String(entries.getValue(path), Charsets.UTF_8)).optString("target"))
            assertTrue(ThemePackageCodec.decodeZipBytes(cold.exportPackage(look.themeId, entries)).isSuccess)
        }
        assertTrue(cold.selectModule(player, native))
        assertTrue(cold.playerModuleAppearance(ScreenProfile.defaultRoundWatch(), 0).layoutOverrides.isEmpty())
        assertEquals(m.manifest.id, surface(cold, menu)!!.themeId)
    }

    @Test fun onlyLocalExplicitPayloadCanBeOfferedAndOmittedDiffersFromOptOut() {
        val s = ThemeStore()
        val p = def("org.mix.legacy", player)
        assertTrue(player.offeredBy(p.copy(manifest = p.manifest.copy(moduleExports = null))))
        assertFalse(player.offeredBy(p.copy(manifest = p.manifest.copy(moduleExports = emptyList()))))
        val noLayouts = p.copy(layoutOverrides = emptyMap())
        install(s, p)
        val child = noLayouts.copy(manifest = p.manifest.copy(id = "org.mix.child", extendsThemeId = p.manifest.id))
        assertFalse(s.registry.register(child).isValid)
        for (bad in listOf(listOf("player", "player"), listOf("unknown"), listOf("menu"))) {
            assertFalse(s.registry.register(p.copy(manifest = p.manifest.copy(moduleExports = bad))).isValid)
        }
        val four = noLayouts.copy(layoutOverrides = PlayerControlScene.targets.associateWith { path })
        assertFalse(player.hasPayload(four)) // Legacy package: four scenes alone never exported a donor.
        assertTrue(player.hasPayload(four.copy(nativeModules = NativeThemeModules(player = PlayerControlsV2()))))
        assertFalse(player.hasPayload(noLayouts.copy(layoutOverrides = mapOf("player.controls.normal" to path),
            nativeModules = NativeThemeModules(player = PlayerControlsV2()))))
        assertTrue(player.hasPayload(noLayouts.copy(layoutOverrides = mapOf(PlayerHudContract.TARGET to path))))
        val duplicate = p.copy(manifest = p.manifest.copy(moduleExports = listOf("player", "player")))
        assertEquals(listOf(ThemeModuleExportError.DUPLICATE.encode()), ThemeModuleSlot.validate(duplicate))
    }
}
