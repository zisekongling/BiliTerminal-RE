package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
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

        // 模拟冷启动：发现未确认的 crashGuardArmed 试用态 → 自动回滚 activeThemeId，保留合法单页与混搭
        val coldReload = persistence.load(nowMs = 2000L, isColdStart = true)
        assertTrue("冷启动必须触发试用崩溃守卫回滚", coldReload.recoveredFromTrialGuard)
        assertEquals(
            BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
            coldReload.store.currentConfig().activeThemeId
        )
        assertEquals(custom.manifest.id, coldReload.store.currentConfig().pageThemeOverrides["video.detail"])
        assertEquals(custom.manifest.id, coldReload.store.currentConfig().componentMixins["card"])
    }

    @Test
    fun corruptStateJsonAndCorruptZip_recoverSafelyToBuiltinDefault() {
        val baseDir = tempFolder.newFolder("corrupt_themes")
        File(baseDir, "packages").mkdirs()
        File(baseDir, "packages/broken.rebtheme").writeText("not-a-zip")
        File(baseDir, "state.json").writeText("{broken-json")

        val report = ThemeStorePersistence(baseDir).load(isColdStart = true)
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
}
