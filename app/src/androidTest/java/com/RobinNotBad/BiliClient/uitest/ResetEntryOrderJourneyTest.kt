package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.SettingMenuActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMySpaceActivity
import com.RobinNotBad.BiliClient.util.MySpaceConfig
import com.RobinNotBad.BiliClient.util.MySpacePins
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 从两个原生排序页点末行；取消不写入，确认后重建仍能读到新顺序。 */
@SdkSuppress(minSdkVersion = 21)
class ResetEntryOrderJourneyTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun waitUntil(action: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 6000
        do {
            inst.waitForIdleSync()
            if (action()) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < until)
        fail("没有等到预期的排序页状态")
    }

    private fun <A : Activity> openReset(page: ActivityScenario<A>) {
        waitUntil {
            var clicked = false
            page.onActivity {
                val list = it.findViewById<RecyclerView>(R.id.recyclerView)
                val last = (list.adapter?.itemCount ?: 0) - 1
                if (last < 0) return@onActivity
                val button = list.findViewHolderForAdapterPosition(last)?.itemView
                if (button == null) (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(last, 0)
                else if (button.id == R.id.reset_entry_order) clicked = button.performClick()
            }
            clicked
        }
    }

    private fun choose(label: String) = waitUntil {
        inst.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)?.any { node ->
            node.text == label && node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } == true
    }

    @Test fun resetRealMenusWithoutDeletingAnything() {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val saved = prefs.all.filterKeys { it.startsWith("menu_") || it.startsWith("myspace_") }
        val pin = MySpacePins.menuKey("favorite")
        val shuffled = listOf(pin, "settings", "search", "local", "recommend")
        val expected = listOf("recommend", "search", "local", "settings", pin)
        val oldMain = listOf("history", "follow")
        val all = MySpaceConfig.allItems()
        val oldMore = all.filterNot { it in oldMain }.reversed()
        val old = MySpaceConfig.Layout(oldMain, oldMore)
        val restored = MySpaceConfig.Layout(oldMain.reversed(), oldMore.reversed())
        val confirm = inst.targetContext.getString(R.string.settings_reset_order_confirm)
        try {
            SharedPreferencesUtil.saveMenuEnabled(shuffled)
            SharedPreferencesUtil.saveMenuStart("search")
            SharedPreferencesUtil.saveMenuMoreButton(false)
            SharedPreferencesUtil.saveMySpaceLayout(old)
            ActivityScenario.launch(SettingMenuActivity::class.java).use { page ->
                openReset(page)
                choose("取消")
                assertEquals(shuffled, SharedPreferencesUtil.loadMenuEnabled())
                openReset(page)
                choose(confirm)
                waitUntil { SharedPreferencesUtil.loadMenuEnabled() == expected }
                page.recreate()
                assertEquals("search", SharedPreferencesUtil.loadMenuStart(expected))
                assertFalse(SharedPreferencesUtil.loadMenuMoreButton())
                assertEquals(old, SharedPreferencesUtil.loadMySpaceLayout())
            }
            ActivityScenario.launch(SettingMySpaceActivity::class.java).use { page ->
                openReset(page)
                choose(confirm)
                waitUntil { SharedPreferencesUtil.loadMySpaceLayout() == restored }
                page.recreate()
                assertEquals(expected, SharedPreferencesUtil.loadMenuEnabled())
                assertEquals(restored, SharedPreferencesUtil.loadMySpaceLayout())
            }
        } finally {
            val edit = prefs.edit()
            for (k in prefs.all.keys) if (k.startsWith("menu_") || k.startsWith("myspace_")) edit.remove(k)
            for ((k,v) in saved) when (v) {
                is Boolean -> edit.putBoolean(k,v)
                is String -> edit.putString(k,v)
                is Int -> edit.putInt(k,v)
                is Long -> edit.putLong(k,v)
                is Float -> edit.putFloat(k,v)
                is Set<*> -> edit.putStringSet(k,v.filterIsInstance<String>().toSet())
            }
            assertTrue(edit.commit())
        }
    }
}
