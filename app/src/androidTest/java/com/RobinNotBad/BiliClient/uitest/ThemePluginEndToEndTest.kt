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
            val reloaded = ThemeStorePersistence(themeDir).load()
            assertEquals("重启后不能恢复未确认的试用", null, reloaded.store.currentConfig().trial)
            assertFalse(reloaded.store.currentConfig().activeThemeId == pageOnly.manifest.id)
        } finally {
            AppThemeStore.uninstallAndPersist(filesDir, "org.e2e.downloads_only")
            AppThemeStore.get(filesDir).safeRecoverToBuiltinDefault()
            themeDir.deleteRecursively()
        }
    }

    @Test
    fun themeSettingsDynamicFormAndDeclarativeSkinEndToEnd() {
        requireCleanDevice()
        val filesDir = inst.targetContext.filesDir
        val themeDir = File(filesDir, "rebili_themes")
        val themeId = "org.e2e.full_skin"
        try {
            val accentSetting = com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingDef(
                id = "accent",
                title = "主色",
                type = com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingType.COLOR,
                defaultValue = "#FF398BFF",
                bindTarget = "colors.primary"
            )
            val radiusSetting = com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingDef(
                id = "radius",
                title = "圆角",
                type = com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSettingType.SLIDER,
                defaultValue = "12",
                min = 0f,
                max = 24f,
                unit = "dp",
                bindTarget = "shapes.cardRadiusDp"
            )
            val fullSkin = ThemeDefinition(
                manifest = ThemeManifest(
                    id = themeId,
                    name = "全链路换肤与声明式布局",
                    author = "E2E",
                    version = "1.0.0",
                    extendsThemeId = BuiltinThemeCatalog.STYLE_M3_ID,
                    supportedScopes = setOf("global", "page"),
                    source = ThemeSource.IMPORTED
                ),
                darkTokens = DesignTokens(
                    colors = ColorTokens(
                        primary = TokenValue.Explicit(0xFF398BFF.toInt()),
                        background = TokenValue.Explicit(0xFF0D1726.toInt())
                    )
                ),
                pageOverrides = listOf(
                    PageOverrideDef(
                        pageId = "downloads.list",
                        layoutTemplate = "compact",
                        hiddenComponents = setOf("topbar_clock")
                    )
                ),
                settings = listOf(accentSetting, radiusSetting)
            )
            val imp = AppThemeStore.importAndPersist(filesDir, ThemePackageCodec.encodeZip(fullSkin))
            assertTrue("导入应成功: ${imp.validation.errors}", imp.isSuccess)
            val store = AppThemeStore.get(filesDir)
            assertTrue(store.startTrial(themeId, nowMs = 1_000L))
            assertTrue(store.confirmTrial(2_000L))
            // 通过专属设置修改主色与圆角
            assertEquals(null, store.settingsStore.write(themeId, accentSetting, "#FF22C58B"))
            assertEquals(null, store.settingsStore.write(themeId, radiusSetting, "18"))
            AppThemeStore.persistCurrent(filesDir)

            // 1. 拉起手表端动态设置表单页验证 0 崩溃且预览卡已渲染
            val settingsIntent = com.RobinNotBad.BiliClient.activity.settings.ThemeSettingsActivity.createIntent(
                inst.targetContext,
                themeId
            )
            ActivityScenario.launch<com.RobinNotBad.BiliClient.activity.settings.ThemeSettingsActivity>(settingsIntent).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val container = act.findViewById<android.widget.LinearLayout>(
                        com.RobinNotBad.BiliClient.R.id.themeSettingsContainer
                    )
                    val id = com.RobinNotBad.BiliClient.R.string.theme_form_reset_named
                    val resetActions = (0 until container.childCount).map(container::getChildAt)
                        .filterIsInstance<android.widget.Button>()
                    assertEquals(setOf(act.getString(id, accentSetting.title), act.getString(id, radiusSetting.title)),
                        resetActions.map { it.contentDescription.toString() }.toSet())
                    resetActions.first { it.contentDescription == act.getString(id, accentSetting.title) }.performClick()
                    assertTrue(act.findViewById<android.view.View>(
                        com.RobinNotBad.BiliClient.R.id.btnApplyThemeSettings).isEnabled)
                    assertEquals("#FF22C58B", store.settingsStore.readValidated(themeId, accentSetting).first)
                    act.findViewById<android.view.View>(com.RobinNotBad.BiliClient.R.id.btnCancelThemeSettings).performClick()
                }
            }

            // 2. 启动真实 DownloadListActivity 验证整页换肤（顶栏主色+窗口底色）与声明式隐藏时钟（保留必留标题）
            ActivityScenario.launch(DownloadListActivity::class.java).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val pageName = act.findViewById<android.widget.TextView>(com.RobinNotBad.BiliClient.R.id.pageName)
                    val clock = act.findViewById<android.view.View>(com.RobinNotBad.BiliClient.R.id.timeText)
                    assertEquals("必留页面标题必须保持可见", android.view.View.VISIBLE, pageName.visibility)
                    assertEquals("顶栏标题应命中专属设置覆写后的主色", 0xFF22C58B.toInt(), pageName.currentTextColor)
                    assertEquals("非必要顶栏时钟应按声明式布局隐藏", android.view.View.GONE, clock.visibility)
                    val bg = act.window.decorView.background
                    assertTrue(
                        "窗口背景应直装主题包显式底色",
                        bg is android.graphics.drawable.ColorDrawable && bg.color == 0xFF0D1726.toInt()
                    )
                }
            }
        } finally {
            AppThemeStore.uninstallAndPersist(filesDir, themeId)
            AppThemeStore.get(filesDir).safeRecoverToBuiltinDefault()
            themeDir.deleteRecursively()
        }
    }

    @Test
    fun layoutDslV2RedesignPageAndVideoCardEndToEnd() {
        requireCleanDevice()
        val filesDir = inst.targetContext.filesDir
        val themeDir = File(filesDir, "rebili_themes")
        val themeId = "org.e2e.dsl_redesign"
        try {
            val manifestJson = """
                {
                  "schemaVersion": 1,
                  "id": "$themeId",
                  "name": "DSL整页重画E2E",
                  "author": "E2E",
                  "version": "1.0.0",
                  "requires": ["layout.dsl_v2"],
                  "supportedScopes": ["global", "page"]
                }
            """.trimIndent()
            val themeJson = """
                {
                  "colors": { "primary": "#FF00F0FF", "secondary": "#FFFF2E93", "background": "#FF050811" },
                  "layouts": {
                    "item.video_card": "layouts/video_card.json",
                    "menu.main": "layouts/menu.main.json",
                    "downloads.list": "layouts/downloads.list.json",
                    "search.main": "layouts/search.main.json",
                    "home.recommend": "layouts/home.recommend.json",
                    "settings.main": "layouts/settings.main.json",
                    "page.primary": "layouts/page.primary.json",
                    "page.secondary": "layouts/page.secondary.json"
                  }
                }
            """.trimIndent()
            val svgText = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path fill="${'$'}primary" d="M12 2L15 9L22 12L15 15L12 22L9 15L2 12L9 9Z"/></svg>"""
            val videoCardLayout = """
                {
                  "dslVersion": 2,
                  "target": "item.video_card",
                  "root": {
                    "type": "card",
                    "width": "match",
                    "radiusDp": 16,
                    "strokeDp": 1.5,
                    "strokeColor": "${'$'}primary",
                    "bg": "#FF0C1424",
                    "children": [
                      {
                        "type": "stack",
                        "width": "match",
                        "aspectRatio": 1.7778,
                        "children": [
                          { "type": "image", "bind": "video.cover", "width": "match", "height": "match", "scaleType": "center_crop" },
                          { "type": "text", "bind": "video.duration", "layoutGravity": "top_end", "marginDp": 6, "paddingHDp": 6, "paddingVDp": 2, "bg": "${'$'}secondary", "radiusDp": 8, "textSizeSp": 10 },
                          {
                            "type": "column",
                            "width": "match",
                            "layoutGravity": "bottom",
                            "paddingDp": 8,
                            "bg": "gradient:tb:#00050811->#E6050811",
                            "children": [
                              { "type": "text", "bind": "video.title", "maxLines": 2, "bold": true, "textColor": "#FFFFFFFF", "textSizeSp": 13 },
                              { "type": "text", "bind": "video.upName", "singleLine": true, "textColor": "#CC00F0FF", "textSizeSp": 10 }
                            ]
                          }
                        ]
                      }
                    ]
                  }
                }
            """.trimIndent()
            val menuLayout = """
                {
                  "dslVersion": 2,
                  "target": "menu.main",
                  "root": {
                    "type": "column",
                    "width": "match",
                    "height": "match",
                    "bg": "gradient:tb:#FF050811->#FF0E1B30",
                    "children": [
                      {
                        "type": "row",
                        "width": "match",
                        "paddingDp": 8,
                        "gravity": "center_vertical",
                        "children": [
                          { "type": "svg", "svgAsset": "assets/icons/star.svg", "width": "18dp", "height": "18dp" },
                          { "type": "text", "text": "霓虹主控台", "bold": true, "textSizeSp": 14, "textColor": "${'$'}primary", "marginStartDp": 6 }
                        ]
                      },
                      { "type": "slot", "slot": "menu_items", "width": "match", "height": "0dp", "weight": 1 },
                      { "type": "button", "text": "返回", "action": "@action/back", "width": "match", "marginDp": 6, "paddingVDp": 6 }
                    ]
                  }
                }
            """.trimIndent()
            val cacheLayout = """
                {
                  "dslVersion": 2,
                  "target": "downloads.list",
                  "root": {
                    "type": "column",
                    "width": "match",
                    "height": "match",
                    "children": [
                      { "type": "text", "bind": "page.title", "bold": true, "paddingDp": 8, "textColor": "${'$'}primary" },
                      { "type": "slot", "slot": "cache_list", "width": "match", "height": "0dp", "weight": 1 },
                      { "type": "button", "text": "返回", "action": "@action/back", "width": "match", "marginDp": 6, "paddingVDp": 5 }
                    ]
                  }
                }
            """.trimIndent()
            val searchLayout = """
                {
                  "dslVersion": 2,
                  "target": "search.main",
                  "root": {
                    "type": "column",
                    "width": "match",
                    "height": "match",
                    "children": [
                      { "type": "slot", "slot": "search_body", "width": "match", "height": "0dp", "weight": 1 },
                      { "type": "slot", "slot": "search_bar", "width": "match", "height": "wrap" }
                    ]
                  }
                }
            """.trimIndent()
            val homeLayout = """
                {
                  "dslVersion": 2,
                  "target": "home.recommend",
                  "root": {
                    "type": "column",
                    "width": "match",
                    "height": "match",
                    "children": [
                      { "type": "text", "text": "赛博首页", "bold": true, "paddingDp": 6, "textColor": "${'$'}primary" },
                      { "type": "slot", "slot": "feed_list", "width": "match", "height": "0dp", "weight": 1 },
                      {
                        "type": "row",
                        "width": "match",
                        "paddingDp": 4,
                        "gapDp": 4,
                        "children": [
                          { "type": "button", "text": "菜单", "action": "@action/open_menu", "width": "0dp", "weight": 1, "paddingVDp": 5 },
                          { "type": "button", "text": "搜索", "action": "@action/open_search", "width": "0dp", "weight": 1, "paddingVDp": 5 }
                        ]
                      }
                    ]
                  }
                }
            """.trimIndent()
            val genericPrimaryLayout = """
                {
                  "dslVersion": 2,
                  "target": "page.primary",
                  "root": {
                    "type": "column",
                    "width": "match",
                    "height": "match",
                    "children": [
                      { "type": "text", "bind": "page.title", "bold": true, "paddingDp": 6, "textColor": "${'$'}primary" },
                      { "type": "slot", "slot": "page_body", "width": "match", "height": "0dp", "weight": 1 },
                      { "type": "button", "text": "菜单", "action": "@action/open_menu", "width": "match", "paddingVDp": 4 }
                    ]
                  }
                }
            """.trimIndent()
            val genericSecondaryLayout = """
                {
                  "dslVersion": 2,
                  "target": "page.secondary",
                  "root": {
                    "type": "column",
                    "width": "match",
                    "height": "match",
                    "children": [
                      { "type": "text", "bind": "page.title", "bold": true, "paddingDp": 6, "textColor": "${'$'}secondary" },
                      { "type": "slot", "slot": "page_body", "width": "match", "height": "0dp", "weight": 1 },
                      { "type": "button", "text": "返回", "action": "@action/back", "width": "match", "paddingVDp": 4 }
                    ]
                  }
                }
            """.trimIndent()
            val settingsMainLayout = """
                {
                  "dslVersion": 2,
                  "target": "settings.main",
                  "root": {
                    "type": "column",
                    "width": "match",
                    "height": "match",
                    "children": [
                      { "type": "text", "text": "控制中心", "bold": true, "paddingDp": 6, "textColor": "${'$'}primary" },
                      { "type": "slot", "slot": "page_body", "width": "match", "height": "0dp", "weight": 1 }
                    ]
                  }
                }
            """.trimIndent()

            val baos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(baos).use { zos ->
                mapOf(
                    "manifest.json" to manifestJson,
                    "theme.json" to themeJson,
                    "assets/icons/star.svg" to svgText,
                    "layouts/video_card.json" to videoCardLayout,
                    "layouts/menu.main.json" to menuLayout,
                    "layouts/downloads.list.json" to cacheLayout,
                    "layouts/search.main.json" to searchLayout,
                    "layouts/home.recommend.json" to homeLayout,
                    "layouts/settings.main.json" to settingsMainLayout,
                    "layouts/page.primary.json" to genericPrimaryLayout,
                    "layouts/page.secondary.json" to genericSecondaryLayout
                ).forEach { (name, content) ->
                    zos.putNextEntry(java.util.zip.ZipEntry(name))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            val imp = AppThemeStore.importAndPersist(filesDir, baos.toByteArray())
            assertTrue("DSL 主题包导入应成功: ${imp.validation.errors}", imp.isSuccess)
            val store = AppThemeStore.get(filesDir)
            assertTrue(store.startTrial(themeId, nowMs = 1_000L))
            assertTrue(store.confirmTrial(2_000L))
            AppThemeStore.persistCurrent(filesDir)

            // 1. 菜单页整页重建 + 必留 menu_scroll 存活
            ActivityScenario.launch(com.RobinNotBad.BiliClient.activity.MenuActivity::class.java).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertEquals("dsl_page_root:menu.main", content.getChildAt(0)?.tag)
                    assertTrue(act.findViewById<android.view.View?>(com.RobinNotBad.BiliClient.R.id.menu_scroll) != null)
                }
            }

            // 2. 缓存页整页重建 + 必留 swipeRefreshLayout 存活
            ActivityScenario.launch(com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity::class.java).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertEquals("dsl_page_root:downloads.list", content.getChildAt(0)?.tag)
                    assertTrue(act.findViewById<android.view.View?>(com.RobinNotBad.BiliClient.R.id.swipeRefreshLayout) != null)
                }
            }

            // 3. 搜索页整页重建（底部搜索条）+ 输入框与 ViewPager 存活
            ActivityScenario.launch(com.RobinNotBad.BiliClient.activity.search.SearchActivity::class.java).use { sc ->
                SystemClock.sleep(700)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertEquals("dsl_page_root:search.main", content.getChildAt(0)?.tag)
                    assertTrue(act.findViewById<android.view.View?>(com.RobinNotBad.BiliClient.R.id.keywordInput) != null)
                    assertTrue(act.findViewById<android.view.View?>(com.RobinNotBad.BiliClient.R.id.viewPager) != null)
                }
            }

            // 4. 推荐页整页重建 + 视频卡片整卡重画与 VideoCardHolder 零崩溃绑定（含省略 video.viewCount 自动兜底）
            ActivityScenario.launch(com.RobinNotBad.BiliClient.activity.video.RecommendActivity::class.java).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertEquals("dsl_page_root:home.recommend", content.getChildAt(0)?.tag)
                    val card = com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts.inflateCard(
                        act.layoutInflater,
                        null,
                        false,
                        com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts.Variant.GRID
                    )
                    assertEquals(true, card.getTag(com.RobinNotBad.BiliClient.R.id.tag_dsl_owned_view))
                    // 刻意未绑定的 video.viewCount 必须自动补齐隐藏占位，VideoCardHolder 构造零崩溃
                    val holder = com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder(card)
                    assertTrue(holder.title != null && holder.cover != null && holder.viewCount != null)
                }
            }

            // 5. 一级页通用回落（PopularActivity -> page.primary）+ 隐藏原顶栏
            ActivityScenario.launch(com.RobinNotBad.BiliClient.activity.video.PopularActivity::class.java).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertEquals("dsl_page_root:page.primary", content.getChildAt(0)?.tag)
                    assertEquals(android.view.View.GONE, act.findViewById<android.view.View?>(com.RobinNotBad.BiliClient.R.id.top)?.visibility)
                }
            }

            // 6. 二级页通用回落（AboutActivity -> page.secondary）+ 保留主体内容
            ActivityScenario.launch(com.RobinNotBad.BiliClient.activity.settings.AboutActivity::class.java).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertEquals("dsl_page_root:page.secondary", content.getChildAt(0)?.tag)
                    assertEquals(android.view.View.GONE, act.findViewById<android.view.View?>(com.RobinNotBad.BiliClient.R.id.top)?.visibility)
                }
            }

            // 7. 异步页面自动重建（SettingMainActivity -> settings.main）+ search_input 存活
            ActivityScenario.launch(com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity::class.java).use { sc ->
                SystemClock.sleep(700)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    assertEquals("dsl_page_root:settings.main", content.getChildAt(0)?.tag)
                    assertTrue(act.findViewById<android.view.View?>(com.RobinNotBad.BiliClient.R.id.search_input) != null)
                }
            }

            // 8. 安全豁免页（ThemeManagerActivity）绝不被外部 DSL 改写，防自锁
            ActivityScenario.launch(ThemeManagerActivity::class.java).use { sc ->
                SystemClock.sleep(400)
                sc.onActivity { act ->
                    val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
                    val tagStr = content.getChildAt(0)?.tag?.toString().orEmpty()
                    assertFalse("ThemeManagerActivity 必须豁免 DSL 重写防自锁", tagStr.startsWith("dsl_page_root:"))
                }
            }
        } finally {
            AppThemeStore.uninstallAndPersist(filesDir, themeId)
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
