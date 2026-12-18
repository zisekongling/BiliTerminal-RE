package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 驱动与管理页按钮相同的控制器、真实主题包与状态文件。只替换系统时钟、调度和偏好后端。 */
class ThemeTrialControllerTest {
    @get:Rule val temp = TemporaryFolder()
    private val prefs = FakeSharedPreferences()
    private var clock = 1000L
    private val pending = mutableMapOf<Runnable, Long>()
    private val ui = ThemeTrialController({ clock }, { r, ms -> pending[r] = clock + ms }, { pending.remove(it) })
    private val blue = ColorScheme.THEME_ZHIHU_BLUE
    private val green = ColorScheme.THEME_IQIYI_GREEN
    private val greenId = BuiltinThemeCatalog.schemeThemeId(green)
    private lateinit var files: File

    @Before fun before() {
        AppThemeStore.resetForTest()
        files = temp.newFolder("files")
        SharedPreferencesUtil.sharedPreferences = prefs
        AppearanceManager.setTheme(blue)
    }
    @After fun after() {
        AppThemeStore.resetForTest()
        SharedPreferencesUtil.sharedPreferences = null
    }

    private fun start(id: String): TrialState {
        assertTrue(ui.start(files, id))
        return AppThemeStore.currentTrial()!!
    }
    private fun at(ms: Long) {
        clock = ms
        pending.filterValues { it <= clock }.keys.toList().forEach { pending.remove(it); it.run() }
    }

    @Test fun builtInSchemeChangesPixelsButDoesNotWriteUntilConfirmed() {
        val prefsBefore = prefs.all.toMap()
        val bluePrimary = ColorScheme.PRIMARY
        val trial = start(greenId)
        assertEquals(green, ColorScheme.getCurrentThemeName())
        assertEquals(ColorScheme.paletteOf(green, false).PRIMARY, ColorScheme.PRIMARY)
        assertEquals(prefsBefore, prefs.all)
        assertFalse(File(files, "rebili_themes/state.json").exists())
        assertTrue(ui.cancel(trial))
        assertEquals(bluePrimary, ColorScheme.PRIMARY)
        assertEquals(blue, ColorScheme.getCurrentThemeName())
        assertEquals(prefsBefore, prefs.all)
        assertTrue(ui.confirm(files, start(greenId)))
        assertEquals(green, prefs.getString(ColorScheme.PREF_KEY_THEME, null))
        AppThemeStore.resetForTest()
        assertEquals(greenId, AppThemeStore.get(files).currentConfig().activeThemeId)
        assertEquals(green, ColorScheme.getCurrentThemeName())
    }

    @Test fun leavingManagerDoesNotStopDeadlineOrUndoConcurrentPreferenceEdits() {
        val managerEvents = mutableListOf<Boolean>()
        val manager: (Boolean) -> Unit = { managerEvents.add(it) }
        ui.observe(manager)
        start(BuiltinThemeCatalog.STYLE_CLASSIC_ID)
        assertEquals(UiStyle.CLASSIC, UiStyle.current())
        assertFalse(prefs.contains(UiStyle.KEY))
        ui.stopObserving(manager)
        val otherEvents = mutableListOf<Boolean>()
        ui.observe { otherEvents.add(it) }
        AppearanceManager.setTheme(green)
        at(15_999L)
        assertEquals(UiStyle.CLASSIC, UiStyle.current())
        at(16_000L)
        assertNull(AppThemeStore.currentTrial())
        assertFalse(prefs.contains(UiStyle.KEY))
        assertEquals(UiStyle.M3, UiStyle.current())
        assertEquals(green, ColorScheme.getCurrentThemeName())
        assertEquals(listOf(false), managerEvents)
        assertEquals(listOf(true), otherEvents)
    }

    @Test fun timeoutWithNoObserversExposesLatestEditToTheSameLegacyKey() {
        start(greenId)
        val pink = ColorScheme.THEME_BILIBILI_PINK
        AppearanceManager.setTheme(pink)
        assertEquals(green, ColorScheme.getCurrentThemeName())
        at(16_000L)
        assertNull(AppThemeStore.currentTrial())
        assertEquals(pink, ColorScheme.getCurrentThemeName())
        assertEquals(pink, prefs.getString(ColorScheme.PREF_KEY_THEME, null))
        assertEquals(ColorScheme.paletteOf(pink, false).PRIMARY, ColorScheme.PRIMARY)
    }

    @Test fun staleButtonsAndDelayedDeadlineCannotCommitOrUndoLaterSelection() {
        val first = start(greenId)
        val firstDeadline = pending.keys.single()
        clock += 100L
        val second = start(BuiltinThemeCatalog.STYLE_CLASSIC_ID)
        assertFalse(ui.cancel(first))
        assertFalse(ui.confirm(files, first))
        at(first.expiresAtMs)
        firstDeadline.run() // 即使已撤销的旧任务迟到，也不能撤销新试用。
        assertSame(second, AppThemeStore.currentTrial())
        clock = second.expiresAtMs  // 截止但主线程定时回调还在排队。
        assertFalse(ui.confirm(files, second))
        assertFalse(prefs.contains(UiStyle.KEY))
        assertTrue(pending.isEmpty())
        val third = start(BuiltinThemeCatalog.STYLE_CLASSIC_ID)
        assertTrue(ui.confirm(files, third))
        assertFalse(ui.cancel(third))
        at(third.expiresAtMs)
        assertEquals(UiStyle.CLASSIC, prefs.getString(UiStyle.KEY, null))
        assertEquals(blue, ColorScheme.getCurrentThemeName())
    }

    @Test fun killedProcessKeepsConfirmedPluginAndUnrelatedPageChangeNotBuiltinCandidate() {
        val plugin = ThemeDefinition(manifest = ThemeManifest(
            id = "org.test.trial", name = "插件", author = "test", version = "1", source = ThemeSource.IMPORTED
        ))
        assertTrue(AppThemeStore.importAndPersist(files, ThemePackageCodec.encodeZip(plugin)).isSuccess)
        val oldPrefs = prefs.all.toMap()
        val preview = start(plugin.manifest.id)
        assertTrue(AppThemeStore.hasActivePluginOverrides(files))
        assertTrue(ui.cancel(preview))
        assertFalse(AppThemeStore.hasActivePluginOverrides(files))
        assertTrue(ui.confirm(files, start(plugin.manifest.id)))
        start(greenId)
        assertEquals(green, ColorScheme.getCurrentThemeName())
        val store = AppThemeStore.get(files)
        assertTrue(store.setPageTheme("video.detail", greenId))
        AppThemeStore.persistCurrent(files)
        AppThemeStore.resetForTest()
        AppThemeStore.recoverOnColdStart(files)
        val cfg = AppThemeStore.get(files).currentConfig()
        assertNull(cfg.trial)
        assertTrue(AppThemeStore.hasActivePluginOverrides(files))
        assertEquals(plugin.manifest.id, cfg.effectiveThemeId)
        assertEquals(greenId, cfg.pageThemeOverrides["video.detail"])
        assertEquals(blue, ColorScheme.getCurrentThemeName())
        assertEquals(oldPrefs, prefs.all)
    }
}
