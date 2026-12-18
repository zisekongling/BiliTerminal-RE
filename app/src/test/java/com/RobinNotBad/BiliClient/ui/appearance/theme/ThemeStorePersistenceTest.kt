package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** [ThemeStorePersistence] 纯 JVM 单测：跨重启恢复、损坏自愈与冷启崩溃守卫回滚。 */
class ThemeStorePersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun persistAndReload_restoresImportedThemePageScopeMixinAndTrialCrashRecovery() {
        val baseDir = tempFolder.newFolder("themes")
        val persistence = ThemeStorePersistence(baseDir)
        assertFalse(persistence.hasPersistedState())

        val initial = persistence.load().store
        val custom = ThemeDefinition(
            manifest = ThemeManifest(
                id = "org.test.persisted",
                name = "持久化测试主题",
                author = "tester",
                version = "1.0.0",
                extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID,
                source = ThemeSource.IMPORTED
            ),
            darkTokens = DesignTokens(colors = ColorTokens(primary = TokenValue.Explicit(0xFF123456.toInt())))
        )
        val zip = ThemePackageCodec.encodeZip(custom)
        assertTrue(initial.importPackage(zip).isSuccess)
        persistence.savePackageBytes(custom.manifest.id, zip)

        assertTrue(initial.setPageTheme("video.detail", custom.manifest.id))
        assertTrue(initial.setComponentMixin("card", custom.manifest.id))
        assertTrue(initial.startTrial(custom.manifest.id, nowMs = 1000L, durationMs = 15_000L))
        persistence.saveState(initial, emptyMap())
        assertTrue(persistence.hasPersistedState())

        // 即便在试用中保存其他设置，磁盘也只有已提交主题；冷启动不需要启动任何守卫。
        val coldReload = persistence.load()
        assertFalse(JSONObject(File(baseDir, "state.json").readText()).has("trial"))
        assertFalse(coldReload.recoveredFromTrialGuard)
        assertEquals(null, coldReload.store.currentConfig().trial)
        assertEquals(
            BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
            coldReload.store.currentConfig().activeThemeId
        )
        assertEquals(custom.manifest.id, coldReload.store.currentConfig().pageThemeOverrides["video.detail"])
        assertEquals(custom.manifest.id, coldReload.store.currentConfig().componentMixins["card"])
    }

    @Test
    fun oldOnDiskCandidateIsNeverResumedEvenBeforeItsOldDeadline() {
        val dir = tempFolder.newFolder("legacy")
        val candidate = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_IQIYI_GREEN)
        val good = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_ZHIHU_BLUE)
        val state = File(dir, "state.json")
        state.writeText(JSONObject().put("activeThemeId", candidate).put("lastKnownGoodThemeId", good)
            .put("trial", JSONObject().put("candidateThemeId", candidate).put("expiresAtMs", Long.MAX_VALUE)).toString())
        val report = ThemeStorePersistence(dir).load()
        assertTrue(report.recoveredFromTrialGuard)
        assertEquals(good, report.store.currentConfig().effectiveThemeId)
        assertFalse(JSONObject(state.readText()).has("trial"))
    }

    @Test
    fun corruptStateJsonAndCorruptZip_recoverSafelyToBuiltinDefault() {
        val baseDir = tempFolder.newFolder("corrupt_themes")
        File(baseDir, "packages").mkdirs()
        File(baseDir, "packages/broken.rebtheme").writeText("not-a-zip")
        File(baseDir, "state.json").writeText("{broken-json")

        val report = ThemeStorePersistence(baseDir).load()
        assertTrue(report.recoveredFromCorruption)
        assertEquals(listOf("broken.rebtheme"), report.skippedCorruptPackages)
        assertEquals(
            BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
            report.store.currentConfig().activeThemeId
        )
    }

    @Test
    fun appThemeStore_zeroOverheadShortCircuitWhenNoCustomOverrides() {
        val filesDir = tempFolder.newFolder("app_files")
        AppThemeStore.resetForTest()
        try {
            assertFalse("默认无外部主题时必须短路为 false", AppThemeStore.hasActivePluginOverrides(filesDir))
            val rev0 = AppThemeStore.storeRevision()
            val custom = ThemeDefinition(
                manifest = ThemeManifest(
                    id = "org.test.pageonly",
                    name = "单页测试",
                    author = "tester",
                    version = "1.0.0",
                    source = ThemeSource.IMPORTED
                )
            )
            assertTrue(AppThemeStore.importAndPersist(filesDir, ThemePackageCodec.encodeZip(custom)).isSuccess)
            assertTrue(AppThemeStore.storeRevision() > rev0)
            AppThemeStore.get(filesDir).setPageTheme("video.detail", custom.manifest.id)
            AppThemeStore.persistCurrent(filesDir)
            assertTrue("绑定单页主题后必须激活覆盖钩子", AppThemeStore.hasActivePluginOverrides(filesDir))
        } finally {
            AppThemeStore.resetForTest()
        }
    }

    @Test
    fun themeSettingsPersistAcrossRestartAndDriveResolver() {
        AppThemeStore.resetForTest()
        val filesDir = java.nio.file.Files.createTempDirectory("rebili-theme-settings-test").toFile()
        try {
            val accentDef = ThemeSettingDef(
                id = "accent",
                title = "主色",
                type = ThemeSettingType.COLOR,
                defaultValue = "#FF398BFF",
                bindTarget = "colors.primary"
            )
            val radiusDef = ThemeSettingDef(
                id = "radius",
                title = "圆角",
                type = ThemeSettingType.SLIDER,
                defaultValue = "10",
                min = 0f,
                max = 24f,
                unit = "dp",
                bindTarget = "shapes.cardRadiusDp"
            )
            val illegalDef = ThemeSettingDef(
                id = "bad",
                title = "越权项",
                type = ThemeSettingType.SWITCH,
                defaultValue = "false",
                bindTarget = "global.hijack"
            )
            val custom = ThemeDefinition(
                manifest = ThemeManifest(
                    id = "org.test.configurable",
                    name = "可配置主题",
                    author = "tester",
                    version = "1.0.0",
                    source = ThemeSource.IMPORTED
                ),
                settings = listOf(accentDef, radiusDef)
            )
            // 验证导入期直接拒绝含 global.hijack 越权绑定的主题包
            val illegalPkg = custom.copy(
                manifest = custom.manifest.copy(id = "org.test.illegal_setting"),
                settings = listOf(illegalDef)
            )
            assertTrue(
                "导入期应拒绝越权绑定全局偏好的主题包",
                !AppThemeStore.importAndPersist(filesDir, ThemePackageCodec.encodeZip(illegalPkg)).isSuccess
            )
            assertTrue(AppThemeStore.importAndPersist(filesDir, ThemePackageCodec.encodeZip(custom)).isSuccess)
            val store1 = AppThemeStore.get(filesDir)
            assertTrue(store1.startTrial(custom.manifest.id, nowMs = 1_000L))
            assertTrue(store1.confirmTrial(2_000L))
            assertEquals(null, store1.settingsStore.write(custom.manifest.id, accentDef, "#FF22C58B"))
            assertEquals(null, store1.settingsStore.write(custom.manifest.id, radiusDef, "18"))
            assertTrue(
                "禁止修改宿主全局偏好",
                store1.settingsStore.write(custom.manifest.id, illegalDef, "true") != null
            )
            AppThemeStore.persistCurrent(filesDir)

            // 模拟进程冷重启重新加载
            AppThemeStore.resetForTest()
            val store2 = AppThemeStore.get(filesDir)
            assertEquals("#FF22C58B", store2.settingsStore.readValidated(custom.manifest.id, accentDef).first)
            assertEquals("18", store2.settingsStore.readValidated(custom.manifest.id, radiusDef).first)

            val resolved = store2.resolveCurrent()
            assertEquals(0xFF22C58B.toInt(), resolved.primaryColor.value)
            assertEquals(18f, resolved.cardRadiusDp.value, 0.001f)
            assertEquals("theme_settings:${custom.manifest.id}", resolved.cardRadiusDp.winner.sourceId)

            // 宿主用户显式覆盖仍应高于主题专属设置
            val userOverride = store2.resolveCurrent(
                userOverrides = DesignTokens(shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(6f)))
            )
            assertEquals(6f, userOverride.cardRadiusDp.value, 0.001f)
            assertEquals(ResolutionLayer.USER_OVERRIDE, userOverride.cardRadiusDp.winner.layer)
        } finally {
            AppThemeStore.resetForTest()
        }
    }
}
