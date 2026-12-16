package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.settings.ThemeManagerActivity
import com.RobinNotBad.BiliClient.activity.settings.ThemeSafeRecoveryActivity
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity
import com.RobinNotBad.BiliClient.debug.AppearanceShowcaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.AppearancePerfStats
import com.RobinNotBad.BiliClient.ui.appearance.CardStrokeStyle
import com.RobinNotBad.BiliClient.ui.appearance.CornerStyle
import com.RobinNotBad.BiliClient.ui.appearance.TextLineSpacing
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.BuiltinThemeCatalog
import com.RobinNotBad.BiliClient.ui.appearance.theme.ColorTokens
import com.RobinNotBad.BiliClient.ui.appearance.theme.DesignTokens
import com.RobinNotBad.BiliClient.ui.appearance.theme.PageOverrideDef
import com.RobinNotBad.BiliClient.ui.appearance.theme.ShapeTokens
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeManifest
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemePackageCodec
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSource
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeStorePersistence
import com.RobinNotBad.BiliClient.ui.appearance.theme.TokenValue
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * P1/P4/P6 Android 运行时端到端仪器测试（仅空白测试设备 `cleanTestDevice=yes` 运行）。
 *
 * 1. 实测 T04「默认 M3（零开销）」vs「非默认覆写（经典开关 + 圆角 + 粗描边 + 紧凑行距）」真实分段耗时与计数；
 * 2. 实测 Android 文件系统上 `.rebtheme` 导入、持久化、单页主题生效、试用崩溃回滚与安全恢复页。
 */
class ThemePluginEndToEndTest {

    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun requireCleanDevice() {
        assertEquals("仅限空白测试设备", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
    }

    @Test
    fun t04DefaultVsOverrideComparison() {
        requireCleanDevice()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(
            SettingsKeys.UI_STYLE, SettingsKeys.UI_CORNER_RADIUS,
            SettingsKeys.UI_CARD_STROKE, SettingsKeys.UI_TEXT_LINE_SPACING
        )
        val before = prefs.all
        val outDir = File(inst.targetContext.filesDir, "appearance-t04-e2e").apply { mkdirs() }
        try {
            // 1. 默认档：必须走零遍历短路
            AppearanceManager.setUiStyle(UiStyle.M3)
            AppearanceManager.setCornerRadius(CornerStyle.SQUARE)
            AppearanceManager.setCardStroke(CardStrokeStyle.THEME)
            AppearanceManager.setTextLineSpacing(TextLineSpacing.STANDARD)
            var defaultSnap: AppearancePerfStats.Snapshot? = null
            ActivityScenario.launch<AppearanceShowcaseActivity>(
                Intent(inst.targetContext, AppearanceShowcaseActivity::class.java)
                    .putExtra("export_json", "yes")
            ).use {
                SystemClock.sleep(800)
                defaultSnap = AppearancePerfStats.snapshot()
            }
            val d = defaultSnap!!
            assertTrue("默认档应触发短路", d.skippedDefaultCalls >= 1)
            assertEquals("默认档遍历节点数必须为 0", 0L, d.visitedViews)
            assertEquals("默认档监听器数必须为 0", 0L, d.hookedGroups)
            assertEquals("默认档替换开关数必须为 0", 0L, d.replacedSwitches)

            // 2. 非默认覆写档：经典开关 + 圆角 + 粗描边 + 紧凑行距
            AppearanceManager.setUiStyle(UiStyle.CLASSIC)
            AppearanceManager.setCornerRadius(CornerStyle.ROUNDED)
            AppearanceManager.setCardStroke(CardStrokeStyle.BOLD)
            AppearanceManager.setTextLineSpacing(TextLineSpacing.COMPACT)
            var overrideSnap: AppearancePerfStats.Snapshot? = null
            ActivityScenario.launch<AppearanceShowcaseActivity>(
                Intent(inst.targetContext, AppearanceShowcaseActivity::class.java)
                    .putExtra("export_json", "yes")
            ).use {
                SystemClock.sleep(1000)
                overrideSnap = AppearancePerfStats.snapshot()
            }
            val o = overrideSnap!!
            assertTrue("非默认档必须实际遍历视图树", o.visitedViews > 10L)
            assertTrue("非默认档必须挂接容器监听", o.hookedGroups > 0L)
            assertTrue("经典风格必须替换至少 3 枚 MaterialSwitch", o.replacedSwitches >= 3L)

            val summary = JSONObject().apply {
                put("default", snapToJson(d))
                put("override_classic_rounded_bold_compact", snapToJson(o))
            }
            File(outDir, "t04-comparison.json").writeText(summary.toString(2), Charsets.UTF_8)
            Log.i("ThemeE2E", "T04 对比完成：$summary")
        } finally {
            val edit = prefs.edit()
            for (k in keys) {
                val old = before[k]
                if (old == null) edit.remove(k) else edit.putString(k, old.toString())
            }
            assertTrue(edit.commit())
            AppearancePerfStats.enabled = false
        }
    }

    @Test
    fun importPageScopeThemePersistAndRecover() {
        requireCleanDevice()
        val filesDir = inst.targetContext.filesDir
        val themeDir = File(filesDir, "rebili_themes")
        try {
            // 构造并导入单页主题（仅修改 downloads.list 的主色与圆角）
            val pageOnly = ThemeDefinition(
                manifest = ThemeManifest(
                    id = "org.e2e.downloads_only",
                    name = "下载页专属主题",
                    author = "E2E",
                    version = "1.0.0",
                    extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID,
                    supportedScopes = setOf("page"),
                    source = ThemeSource.IMPORTED
                ),
                pageOverrides = listOf(
                    PageOverrideDef(
                        pageId = "downloads.list",
                        tokens = DesignTokens(
                            colors = ColorTokens(primary = TokenValue.Explicit(0xFF00C896.toInt())),
                            shapes = ShapeTokens(cardRadiusDp = TokenValue.Explicit(16f))
                        )
                    )
                )
            )
            val zipBytes = ThemePackageCodec.encodeZip(pageOnly)
            val imp = AppThemeStore.importAndPersist(filesDir, zipBytes)
            assertTrue("运行时导入 .rebtheme 必须成功: ${imp.validation.errors}", imp.isSuccess)
            AppThemeStore.get(filesDir).setPageTheme("downloads.list", pageOnly.manifest.id)
            AppThemeStore.persistCurrent(filesDir)
            assertTrue(AppThemeStore.hasActivePluginOverrides(filesDir))

            // 1. 启动 DownloadListActivity 验证单页主题真实命中
            ActivityScenario.launch(DownloadListActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val resolved = activity.resolvedAppearance()
                    assertEquals("下载页必须命中单页专属主色", 0xFF00C896.toInt(), resolved.primaryColor.value)
                    assertEquals("下载页卡片圆角应为 16dp", 16f, resolved.cardRadiusDp.value, 0.01f)
                }
            }

            // 2. 启动 ThemeManagerActivity 与独立 ThemeSafeRecoveryActivity 验证零崩溃
            ActivityScenario.launch(ThemeManagerActivity::class.java).use { SystemClock.sleep(400) }
            ActivityScenario.launch(ThemeSafeRecoveryActivity::class.java).use { SystemClock.sleep(400) }

            // 3. 验证冷启动崩溃守卫跨重加载自动回滚
            val store = AppThemeStore.get(filesDir)
            assertTrue(store.startTrial(pageOnly.manifest.id, nowMs = 1000L, durationMs = 15_000L))
            AppThemeStore.persistCurrent(filesDir)
            val reloaded = ThemeStorePersistence(themeDir).load(nowMs = 2000L, isColdStart = true)
            assertTrue("冷启动必须触发未确认试用的自动回滚", reloaded.recoveredFromTrialGuard)
            assertFalse(reloaded.store.currentConfig().activeThemeId == pageOnly.manifest.id)
        } finally {
            AppThemeStore.uninstallAndPersist(filesDir, "org.e2e.downloads_only")
            AppThemeStore.get(filesDir).safeRecoverToBuiltinDefault()
            themeDir.deleteRecursively()
        }
    }

    private fun snapToJson(s: AppearancePerfStats.Snapshot): JSONObject = JSONObject().apply {
        put("applyCalls", s.applyCalls)
        put("skippedDefaultCalls", s.skippedDefaultCalls)
        put("resolveTotalNs", s.resolveTotalNs)
        put("traverseTotalNs", s.traverseTotalNs)
        put("visitedViews", s.visitedViews)
        put("hookedGroups", s.hookedGroups)
        put("dynamicChildCallbacks", s.dynamicChildCallbacks)
        put("switchPassCalls", s.switchPassCalls)
        put("switchCollectTotalNs", s.switchCollectTotalNs)
        put("switchReplaceTotalNs", s.switchReplaceTotalNs)
        put("replacedSwitches", s.replacedSwitches)
        put("totalRuntimeNs", s.totalRuntimeNs)
    }
}
