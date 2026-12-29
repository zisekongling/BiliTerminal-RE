package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.CompoundButton
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.ShortLinkActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingsIndex
import com.RobinNotBad.BiliClient.activity.video.local.LocalFolderActivity
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.util.MenuConfig
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 只在干净测试包中验证实际任务栈，无需登录。 */
class MainBackMenuDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val key = SettingsKeys.BACK_TO_MENU

    private inline fun <reified T : Activity> awaitPage(stage: Stage = Stage.RESUMED, action: () -> Unit): T {
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val ready = CountDownLatch(1)
        var result: T? = null
        val listener = ActivityLifecycleCallback { page, current ->
            if (current == stage && page is T) {
                result = page
                ready.countDown()
            }
        }
        monitor.addLifecycleCallback(listener)
        try {
            action()
            assertTrue("未等到 ${T::class.java.simpleName} 进入 $stage", ready.await(8, TimeUnit.SECONDS))
            val page = checkNotNull(result)
            if (stage == Stage.RESUMED) awaitFocus(page)
            inst.waitForIdleSync()
            return page
        } finally {
            monitor.removeLifecycleCallback(listener)
        }
    }

    // onResume 先于窗口获焦。等新页面能接收按键再发下一次返回。
    private fun awaitFocus(page: Activity) {
        val focused = CountDownLatch(1)
        inst.runOnMainSync {
            val decor = page.window.decorView
            if (decor.hasWindowFocus()) focused.countDown()
            else decor.viewTreeObserver.addOnWindowFocusChangeListener(object : ViewTreeObserver.OnWindowFocusChangeListener {
                override fun onWindowFocusChanged(hasFocus: Boolean) {
                    if (!hasFocus) return
                    decor.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                    focused.countDown()
                }
            })
        }
        assertTrue("页面未获焦 ${page.localClassName}", focused.await(5, TimeUnit.SECONDS))
    }

    private fun withPreferences(enabled: Boolean, test: () -> Unit) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(key, SettingsKeys.BACK_DISABLE, SettingsKeys.BACK_DOUBLE_EXIT, SettingsKeys.EXIT_TO_BACKGROUND)
        val saved = keys.filter { prefs.contains(it) }.associateWith { prefs.getBoolean(it, false) }
        try {
            val edit = prefs.edit()
            keys.forEach { edit.remove(it) }
            if (enabled) edit.putBoolean(key, true)
            assertTrue(edit.commit())
            test()
        } finally {
            val edit = prefs.edit()
            keys.forEach { edit.remove(it) }
            saved.forEach { (name, value) -> edit.putBoolean(name, value) }
            assertTrue(edit.commit())
        }
    }

    @Test fun searchSwitchAndBackTwiceExitTask() = withPreferences(enabled = false) {
        val start = Intent(inst.targetContext, SettingMainActivity::class.java)
            .putExtra("from", "settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<SettingMainActivity>(start).use { scene ->
            val group = awaitPage<SettingGroupActivity> {
                scene.onActivity { home ->
                    val row = SettingsIndex.search(SettingsIndex.build(), "返回菜单").first()
                    assertEquals(key, row.highlightId)
                    assertTrue(SettingsIndex.openCurrent(home, row))
                }
            }
            assertEquals("watch_back", group.intent.getStringExtra("group_type"))
            assertEquals(key, group.intent.getStringExtra("highlight_id"))
            inst.runOnMainSync {
                val list = group.findViewById<RecyclerView>(R.id.recyclerView)
                val index = (list.adapter as SettingsAdapter).list.indexOfFirst { it.id == key }
                val row = checkNotNull(list.findViewHolderForAdapterPosition(index))
                val toggle = row.itemView.findViewById<CompoundButton>(R.id.setting_switch)
                assertFalse(toggle.isChecked)
                toggle.performClick()
                assertTrue(SharedPreferencesUtil.getBoolean(key, false))
            }
            val home = awaitPage<SettingMainActivity> { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK) }
            scene.onActivity {
                assertTrue(SharedPreferencesUtil.getBoolean(key, false))
                if (android.os.Build.VERSION.SDK_INT >= 33) assertTrue(it.onBackPressedDispatcher.hasEnabledCallbacks())
            }
            val menu = awaitPage<MenuActivity> { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK) }
            assertEquals("settings", menu.intent.getStringExtra("from"))
            assertSame(home, awaitPage<SettingMainActivity>(Stage.DESTROYED) {
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            })
            assertTrue(menu.isFinishing || menu.isDestroyed)
        }
    }

    @Test fun folderReturnsToCacheBeforeOpeningMenu() = withPreferences(enabled = true) {
        val start = Intent(inst.targetContext, LocalListActivity::class.java)
            .putExtra("from", "local").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<LocalListActivity>(start).use { scene ->
            awaitPage<LocalFolderActivity> {
                scene.onActivity { cache ->
                    cache.startActivity(Intent(cache, LocalFolderActivity::class.java)
                        .putExtra("from", "local").putExtra(LocalFolderActivity.EXTRA_FOLDER_NAME, "返回测试"))
                }
            }
            val cache = awaitPage<LocalListActivity> { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK) }
            scene.onActivity { assertSame(it, cache) }
            val menu = awaitPage<MenuActivity> { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK) }
            assertEquals("local", menu.intent.getStringExtra("from"))
            assertSame(cache, awaitPage<LocalListActivity> {
                inst.runOnMainSync { menu.findViewById<View>(R.id.top).performClick() }
            })
        }
    }

    @Test fun nonRootPageOnlyOpensMenuWhenLaunchedAsColumn() = withPreferences(enabled = true) {
        val start = Intent(inst.targetContext, SettingMainActivity::class.java)
            .putExtra("from", "settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ActivityScenario.launch<SettingMainActivity>(start).use { scene ->
            // 短链工具保留下层主页。直接向页面派发返回，避免输入法先吃掉按键。
            val intent = Intent(inst.targetContext, ShortLinkActivity::class.java)
            val child = awaitPage<ShortLinkActivity> { scene.onActivity { it.startActivity(intent) } }
            val home = awaitPage<SettingMainActivity> { inst.runOnMainSync { child.onBackPressed() } }
            val column = awaitPage<ShortLinkActivity> {
                scene.onActivity { it.startActivity(intent.putExtra("from", MenuConfig.SHORT_LINK)) }
            }
            assertFalse(column.isTaskRoot)
            val menu = awaitPage<MenuActivity> { inst.runOnMainSync { column.onBackPressed() } }
            assertEquals(MenuConfig.SHORT_LINK, menu.intent.getStringExtra("from"))
            assertSame(home, awaitPage<SettingMainActivity>(Stage.DESTROYED) {
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            })
        }
    }
}
