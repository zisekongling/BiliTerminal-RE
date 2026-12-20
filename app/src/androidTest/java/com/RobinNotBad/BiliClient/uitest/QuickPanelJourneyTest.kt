package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.*
import org.junit.Assert.*
import org.junit.Test

/** 在空白测试设备上使用真实页面窗口、主题导入和触摸分发；原生内容探针记录是否转发了完整手势。 */
class QuickPanelJourneyTest {
    private fun finger(a: Activity, action: Int, x: Float, y: Float, start: Long, offset: Long, flags: Int = 0) {
        val p = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val c = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
        val e = MotionEvent.obtain(start, start + offset, action, 1, arrayOf(p), arrayOf(c), 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, flags)
        try { a.dispatchTouchEvent(e) } finally { e.recycle() }
    }

    private fun gesture(a: Activity) {
        val v = a.window.decorView
        val step = 24 * a.resources.displayMetrics.density
        val w = v.width; val h = v.height
        val x = w * .82f; val y = h * .17f
        val t = SystemClock.uptimeMillis()
        finger(a, MotionEvent.ACTION_DOWN,x,y,t,0)
        finger(a, MotionEvent.ACTION_MOVE,x-step,y+step,t,45)
        finger(a, MotionEvent.ACTION_UP,x-step,y+step,t,70)
    }

    private fun button(root: View, title: String): View? {
        if (root.visibility != View.VISIBLE) return null
        if (root.contentDescription == title && root.isClickable) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) button(root.getChildAt(i), title)?.let { return it }
        return null
    }

    @Test fun defaultOffThenCornerShowsPanelBackAndOutsideDoNotNavigateMenuClickDoes() {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val inst = InstrumentationRegistry.getInstrumentation(); val ctx = inst.targetContext
        val files = ctx.filesDir; val store = AppThemeStore.get(files)
        val page = "downloads.list"; val previous = store.currentConfig().pageThemeOverrides[page]
        val id = "org.test.quickpanel.lifecycle"; assertNull(store.registry.get(id))
        val opt = ThemeSettingDef("allowArc", "角滑面板", ThemeSettingType.SWITCH, "false")
        val def = ThemeDefinition(
            manifest = ThemeManifest(id=id, name="角滑测试", author="测试", version="1",
                requires=listOf(NativeThemeModules.QUICK_PANEL), supportedScopes=setOf("page"), source=ThemeSource.IMPORTED),
            settings=listOf(opt), nativeModules=NativeThemeModules(quickPanel=QuickPanelV1("allowArc", corner="both",
                distanceDp=20, actions=listOf("@shortcut/menu"))))
        val title = ctx.getString(R.string.corner_shortcut_menu)
        val monitor = inst.addMonitor(MenuActivity::class.java.name, null, true)
        try {
            assertTrue(AppThemeStore.importAndPersist(files, ThemePackageCodec.encodeZip(def)).isSuccess)
            assertTrue(store.setPageTheme(page,id)); AppThemeStore.persistCurrent(files)
            for (enabled in listOf(false,true)) {
                if (enabled) {
                    assertNull(store.settingsStore.write(id,opt,"true")); AppThemeStore.persistCurrent(files)
                }
                val events = ArrayList<Int>()
                ActivityScenario.launch(DownloadListActivity::class.java).use { s ->
                    s.onActivity { a ->
                        a.setContentView(View(a).apply { setOnTouchListener { _, e -> events += e.actionMasked; true } })
                    }
                    inst.waitForIdleSync()
                    fun open() { s.onActivity { a -> events.clear(); gesture(a) }; inst.waitForIdleSync() }
                    open()
                    s.onActivity { a ->
                        val b = button(a.window.decorView, title)
                        if (enabled) {
                            assertNotNull(b); assertEquals(listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_CANCEL),events)
                        } else {
                            assertNull(b); assertEquals(listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP),events)
                        }
                    }
                    if (enabled) {
                        s.onActivity { a ->
                            // AndroidX 平台返回路径只关面板，不退出当前页。
                            a.onBackPressedDispatcher.onBackPressed()
                            assertNull(button(a.window.decorView,title)); assertFalse(a.isFinishing)
                        }
                        open()
                        s.onActivity { a ->
                            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
                            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
                            assertNull(button(a.window.decorView,title)); assertFalse(a.isFinishing)
                        }
                        open()
                        s.onActivity { a ->
                            events.clear()
                            val v = a.window.decorView; val t = SystemClock.uptimeMillis()
                            val x = v.width * .20f; val y = v.height / 2f
                            finger(a,MotionEvent.ACTION_DOWN,x,y,t,0); finger(a,MotionEvent.ACTION_UP,x,y,t,40)
                            assertNull(button(v,title)); assertEquals(listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP),events)
                        }
                        open()
                        s.onActivity { a ->
                            val b = checkNotNull(button(a.window.decorView,title))
                            val loc = IntArray(2).also(b::getLocationInWindow); val t = SystemClock.uptimeMillis()
                            val x = loc[0] + b.width / 2f; val y = loc[1] + b.height / 2f
                            finger(a,MotionEvent.ACTION_DOWN,x,y,t,0)
                            finger(a,MotionEvent.ACTION_UP,x,y,t,40,MotionEvent.FLAG_WINDOW_IS_OBSCURED)
                            assertNull(button(a.window.decorView,title)); assertEquals(0,monitor.hits)
                        }
                        open()
                        s.onActivity { a ->
                            val b = checkNotNull(button(a.window.decorView,title))
                            val loc = IntArray(2).also(b::getLocationInWindow); val t = SystemClock.uptimeMillis()
                            val x = loc[0] + b.width / 2f; val y = loc[1] + b.height / 2f
                            finger(a,MotionEvent.ACTION_DOWN,x,y,t,0); finger(a,MotionEvent.ACTION_UP,x,y,t,40)
                            assertNull(button(a.window.decorView,title)); assertEquals(1,monitor.hits)
                        }
                    }
                }
            }
        } finally {
            inst.removeMonitor(monitor); store.setPageTheme(page,previous); AppThemeStore.persistCurrent(files)
            AppThemeStore.uninstallAndPersist(files,id)
        }
    }
}
