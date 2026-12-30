package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.widget.CompoundButton
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.GROUP_NOTIFY
import com.RobinNotBad.BiliClient.activity.settings.NonPlayerSettings
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingsIndex
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 验证实际分组和开关，不把能搜到条目当成目标页已经渲染。 */
class NotifyMovedSettingsDeviceTest {
    @Test fun searchPrivateAutoRead() = checkSwitch(SharedPreferencesUtil.PRIVATE_MSG_AUTO_READ_ENABLE)
    @Test fun searchInterceptTip() = checkSwitch(SettingsKeys.PRIVATE_MSG_INTERCEPT_TIP_ENABLE)
    @Test fun searchUnreadBadge() = checkSwitch(SharedPreferencesUtil.PRIVATE_MSG_UNREAD_BADGE_ENABLE)

    private fun checkSwitch(key: String) {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("仅在干净测试包运行", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val hadKey = prefs.contains(key)
        val original = prefs.getBoolean(key, true)
        val monitor = inst.addMonitor(SettingGroupActivity::class.java.name, null, false)
        var target: SettingGroupActivity? = null
        try {
            assertTrue(prefs.edit().putBoolean(key, false).commit())
            ActivityScenario.launch(SettingMainActivity::class.java).use { scene ->
                scene.onActivity { page ->
                    val name = page.getString(NonPlayerSettings.row(key).title)
                    val entry = SettingsIndex.search(SettingsIndex.build(), name).single { it.highlightId == key }
                    assertTrue(SettingsIndex.openCurrent(page, entry))
                }
                val group = inst.waitForMonitorWithTimeout(monitor, 5000) as? SettingGroupActivity
                    ?: throw AssertionError("搜索未打开设置分组")
                target = group
                var pos = -1
                inst.runOnMainSync {
                    assertEquals(GROUP_NOTIFY, group.intent.getStringExtra("group_type"))
                    assertEquals(key, group.intent.getStringExtra("highlight_id"))
                    val rv = group.findViewById<RecyclerView>(R.id.recyclerView)
                    val rows = (rv.adapter as SettingsAdapter).list
                    for (meta in NonPlayerSettings.visibleRows().filter { it.group == GROUP_NOTIFY }) {
                        val row = rows.single { it.id == meta.key }
                        assertEquals("switch", row.type)
                        assertEquals(meta.default.toString(), row.defaultValue)
                        assertEquals(group.getString(meta.title), row.name)
                    }
                    pos = rows.indexOfFirst { it.id == key }
                    assertTrue(pos >= 0)
                }
                val end = SystemClock.elapsedRealtime() + 5000
                var clicked = false
                while (!clicked && SystemClock.elapsedRealtime() < end) {
                    inst.runOnMainSync {
                        // 不手动滚动，必须由搜索定位把目标行带到屏幕上。
                        val rv = group.findViewById<RecyclerView>(R.id.recyclerView)
                        val holder = rv.findViewHolderForAdapterPosition(pos) ?: return@runOnMainSync
                        val button = holder.itemView.findViewById<CompoundButton>(R.id.setting_switch)
                        assertFalse("应读取旧键保存的关闭值", button.isChecked)
                        button.performClick()
                        assertTrue(button.isChecked)
                        assertTrue("应写回同一个键", prefs.getBoolean(key, false))
                        clicked = true
                    }
                    if (!clicked) SystemClock.sleep(30)
                }
                assertTrue("目标开关未自动定位", clicked)
                inst.runOnMainSync { group.finish() }
                target = null
            }
        } finally {
            target?.let { inst.runOnMainSync { it.finish() } }
            inst.removeMonitor(monitor)
            val edit = prefs.edit()
            if (hadKey) edit.putBoolean(key, original) else edit.remove(key)
            assertTrue(edit.commit())
        }
    }
}
