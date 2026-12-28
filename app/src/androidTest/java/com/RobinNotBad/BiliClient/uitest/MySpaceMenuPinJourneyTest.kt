package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.SettingMenuActivity
import com.RobinNotBad.BiliClient.activity.user.MySpaceActivity
import com.RobinNotBad.BiliClient.activity.user.MySpaceMenu
import com.RobinNotBad.BiliClient.adapter.MenuSettingAdapter
import com.RobinNotBad.BiliClient.util.MenuConfig
import com.RobinNotBad.BiliClient.util.MySpaceConfig
import com.RobinNotBad.BiliClient.util.MySpacePins
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 只在干净测试设备运行；不伪造登录，也不点击任何账号操作。 */
@SdkSuppress(minSdkVersion = 21)
class MySpaceMenuPinJourneyTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun waitFor(action: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 6000
        do {
            inst.waitForIdleSync()
            if (action()) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < end)
        fail("在页面或弹窗中未找到目标控件")
    }

    @Test fun longPressPinReorderAndRemoveThroughActualPages() {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        assertEquals(0L, SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0))
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val previous = prefs.all.filterKeys { it.startsWith("menu_") || it.startsWith("myspace_") }
        val key = MySpacePins.menuKey("favorite")
        val fixed = listOf("settings", "recommend", "local", "search")
        try {
            SharedPreferencesUtil.saveMenuEnabled(fixed)
            SharedPreferencesUtil.saveMySpaceLayout(MySpaceConfig.Layout(listOf("favorite"),
                MySpaceConfig.allItems().filterNot { it == "favorite" }))
            ActivityScenario.launch(MySpaceActivity::class.java).use { page ->
                waitFor {
                    var clicked = false
                    page.onActivity { a ->
                        val cells = a.findViewById<LinearLayout>(R.id.menuContainer) ?: return@onActivity
                        val row = cells.getChildAt(cells.indexOfChild(a.findViewById(R.id.myinfo)) + 1) ?: return@onActivity
                        assertEquals(MySpaceMenu.labelOf(a, "favorite"), row.findViewById<TextView>(R.id.item_label).text)
                        clicked = row.performLongClick()
                    }
                    clicked
                }
                assertEquals(fixed, SharedPreferencesUtil.loadMenuEnabled())
                val add = inst.targetContext.getString(R.string.myspace_pin_add)
                waitFor {
                    val node = inst.uiAutomation.rootInActiveWindow
                        ?.findAccessibilityNodeInfosByText(add)?.firstOrNull { it.text == add }
                    var hit = node
                    while (hit != null && !hit.isClickable) hit = hit.parent
                    hit?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                }
                waitFor { SharedPreferencesUtil.loadMenuEnabled() == fixed + key }
            }
            ActivityScenario.launch(SettingMenuActivity::class.java).use { page ->
                // 让 RecyclerView 的实际拖动回调把最后一项移到前一位，随后重建验证已落盘。
                waitFor {
                    var moved = false
                    page.onActivity { a ->
                        val rv = a.findViewById<RecyclerView>(R.id.recyclerView)
                        val from = rv.findViewHolderForAdapterPosition(6)
                        val to = rv.findViewHolderForAdapterPosition(5)
                        if (from == null || to == null) {
                            (rv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(5, 0)
                        } else {
                            moved = (rv.adapter as MenuSettingAdapter).dragCallback.onMove(rv, from, to)
                        }
                    }
                    moved
                }
                assertEquals(fixed.dropLast(1) + key + fixed.last(), SharedPreferencesUtil.loadMenuEnabled())
                page.recreate()
                waitFor {
                    var removed = false
                    page.onActivity { a ->
                        val rv = a.findViewById<RecyclerView>(R.id.recyclerView)
                        val holder = rv.findViewHolderForAdapterPosition(5)
                        if (holder == null) rv.scrollToPosition(5) else {
                            val remove = holder.itemView.findViewById<View>(R.id.myspace_pin_remove)
                            if (remove.visibility == View.VISIBLE) removed = remove.performClick()
                        }
                    }
                    removed
                }
            }
            assertEquals(fixed, SharedPreferencesUtil.loadMenuEnabled())
            assertEquals(listOf("favorite"), SharedPreferencesUtil.loadMySpaceLayout().main)
        } finally {
            val edit = prefs.edit()
            for (k in prefs.all.keys) if (k.startsWith("menu_") || k.startsWith("myspace_")) edit.remove(k)
            for ((k, v) in previous) when (v) {
                is String -> edit.putString(k, v)
                is Boolean -> edit.putBoolean(k, v)
                is Int -> edit.putInt(k, v)
                is Long -> edit.putLong(k, v)
                is Float -> edit.putFloat(k, v)
                is Set<*> -> edit.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
            assertTrue(edit.commit())
        }
    }
}
