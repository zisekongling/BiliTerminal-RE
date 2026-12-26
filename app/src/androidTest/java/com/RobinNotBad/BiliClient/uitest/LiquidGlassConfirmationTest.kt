package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.view.inspector.WindowInspectorCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.AppearanceTree
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 走「视觉效果」页真实的开关、确认框和重建路径，只在隔离设备上写入临时偏好。 */
class LiquidGlassConfirmationTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val key = SettingsKeys.UI_LIQUID_GLASS

    private fun waitFor(action: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 8000
        do {
            inst.waitForIdleSync()
            if (action()) return
            SystemClock.sleep(30)
        } while (SystemClock.uptimeMillis() < end)
        fail("没有等到预期的液态玻璃开关或确认框")
    }

    private fun withSwitch(page: ActivityScenario<SettingGroupActivity>, action: (SwitchCompat) -> Unit) {
        waitFor {
            var found = false
            page.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
                val pos = (list.adapter as SettingsAdapter).list.indexOfFirst { it.id == key }
                assertTrue("视觉效果页应提供液态玻璃开关", pos >= 0)
                val holder = list.findViewHolderForAdapterPosition(pos)
                if (holder == null) list.scrollToPosition(pos)
                else {
                    action(holder.itemView.findViewById(R.id.setting_switch))
                    found = true
                }
            }
            found
        }
    }

    private fun label(root: View, value: String): TextView? {
        if (root is TextView && root.text.toString() == value) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) {
            label(root.getChildAt(i), value)?.let { return it }
        }
        return null
    }

    private fun withWarning(action: (View) -> Unit) = waitFor {
        var found = false
        inst.runOnMainSync {
            val warning = inst.targetContext.getString(R.string.liquid_glass_performance_warning)
            WindowInspectorCompat.getGlobalWindowViews().firstOrNull { label(it, warning) != null }?.let {
                action(it)
                found = true
            }
        }
        found
    }

    @Test fun confirmBeforeWritingCancelBackAndDisableWithoutPrompt() {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val versionKey = AppearanceManager.PREF_KEY_VERSION
        val saved = prefs.all
        val ctx = inst.targetContext
        val intent = Intent(ctx, SettingGroupActivity::class.java)
            .putExtra("group_type", AppearanceTree.GROUP_VISUAL)
        try {
            assertTrue(prefs.edit().remove(key).commit())
            val initial = AppearanceManager.version()
            val theme = prefs.all[SettingsKeys.THEME]
            val style = prefs.all[SettingsKeys.UI_STYLE]
            ActivityScenario.launch<SettingGroupActivity>(intent).use { page ->
                repeat(3) { attempt ->
                    withSwitch(page) { switch ->
                        assertFalse(switch.isChecked)
                        switch.performClick()
                        assertFalse("确认前开关必须显示关闭", switch.isChecked)
                    }
                    assertFalse("确认前连默认值也不能写", prefs.contains(key))
                    assertEquals(initial, AppearanceManager.version())
                    withWarning { root ->
                        when (attempt) {
                            0 -> assertTrue(checkNotNull(label(root, "取消")).performClick())
                            1 -> {
                                root.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
                                root.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
                            }
                            2 -> assertTrue(checkNotNull(label(root, ctx.getString(R.string.liquid_glass_enable_anyway))).performClick())
                        }
                    }
                    if (attempt < 2) {
                        assertFalse(prefs.contains(key))
                        assertEquals(initial, AppearanceManager.version())
                        withSwitch(page) { assertFalse(it.isChecked) }
                    }
                }
                assertTrue(prefs.getBoolean(key, false))
                assertEquals(initial + 1, AppearanceManager.version())
            }
            // 退出重进后仍然开启，且关闭时无需再确认。
            ActivityScenario.launch<SettingGroupActivity>(intent).use { reopened ->
                withSwitch(reopened) { assertTrue(it.isChecked); it.performClick() }
                assertFalse(prefs.getBoolean(key, true))
                assertEquals(initial + 2, AppearanceManager.version())
                assertEquals(theme, prefs.all[SettingsKeys.THEME])
                assertEquals(style, prefs.all[SettingsKeys.UI_STYLE])
            }
        } finally {
            val edit = prefs.edit()
            (saved[key] as? Boolean)?.let { edit.putBoolean(key, it) } ?: edit.remove(key)
            (saved[versionKey] as? Int)?.let { edit.putInt(versionKey, it) } ?: edit.remove(versionKey)
            assertTrue(edit.commit())
        }
    }
}
