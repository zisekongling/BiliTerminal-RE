package com.RobinNotBad.BiliClient.uitest

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.junit.Assert.*
import org.junit.Test

/** 空白测试设备：真实页面连入主题，不依赖网络或账号，退出后恢复原单页指派。 */
class ScrollOverlayJourneyTest {
    @Test fun activePageGetsOneOverlayAfterRecreation() {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val files = ctx.filesDir
        val store = AppThemeStore.get(files)
        val page = "downloads.list"
        val previous = store.currentConfig().pageThemeOverrides[page]
        val id = "org.test.overlay_lifecycle_v1"
        assertNull("不能覆盖已安装主题", store.registry.get(id))
        val def = ThemeDefinition(
            manifest = ThemeManifest(id = id, name = "浮层测试", author = "测试", version = "1", requires = listOf(ScrollOverlaySpec.CAP), supportedScopes = setOf("page"), source = ThemeSource.IMPORTED),
            scrollOverlay = ScrollOverlaySpec(actions = listOf("menu", "top"))
        )
        fun countButtons(v: View): Int {
            var n = if (v is Button && v.contentDescription == ctx.getString(R.string.scroll_overlay_actions)) 1 else 0
            if (v is ViewGroup) for (i in 0 until v.childCount) n += countButtons(v.getChildAt(i))
            return n
        }
        try {
            assertTrue(AppThemeStore.importAndPersist(files, ThemePackageCodec.encodeZip(def)).isSuccess)
            assertTrue(store.setPageTheme(page, id))
            AppThemeStore.persistCurrent(files)
            ActivityScenario.launch(DownloadListActivity::class.java).use { scenario ->
                scenario.onActivity { assertEquals(1, countButtons(it.window.decorView)) }
                scenario.recreate()
                scenario.onActivity { assertEquals(1, countButtons(it.window.decorView)) }
            }
            assertTrue(store.setPageTheme(page, previous))
            AppThemeStore.persistCurrent(files)
            ActivityScenario.launch(DownloadListActivity::class.java).use { scenario ->
                scenario.onActivity { assertEquals(0, countButtons(it.window.decorView)) }
            }
        } finally {
            store.setPageTheme(page, previous)
            AppThemeStore.persistCurrent(files)
            AppThemeStore.uninstallAndPersist(files, id)
        }
    }
}
