package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.widget.CompoundButton
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.SettingPrefActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingsIndex
import com.RobinNotBad.BiliClient.activity.settings.SettingText
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 设置首页搜索跳转至现有通用偏好页，并验证开关能读写原有夜间提醒存档。 */
class NightReminderSettingsDeviceTest {
    @Test fun searchOpensNightReminderSwitchAndUsesExistingPreference() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("仅在干净测试包运行", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val key = SharedPreferencesUtil.NIGHT_REMINDER_ENABLE
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val hadKey = prefs.contains(key)
        val original = prefs.getBoolean(key, true)
        val monitor = inst.addMonitor(SettingPrefActivity::class.java.name, null, false)
        var target: SettingPrefActivity? = null
        try {
            assertTrue(prefs.edit().remove(key).commit())
            val ctx = inst.targetContext
            ActivityScenario.launch<SettingMainActivity>(Intent(ctx, SettingMainActivity::class.java)).use { scene ->
                scene.onActivity { page ->
                    val entry = SettingsIndex.search(SettingsIndex.build(), page.getString(R.string.settingtext_settingprefactivity_013))
                        .single { it.highlightId == key }
                    assertEquals("host.moved.$key", entry.targetId)
                    assertEquals(listOf(R.string.reorganize_content, R.string.settingtext_settinggroupactivity_046).joinToString(" › ") { page.getString(it) }, entry.path)
                    assertTrue(SettingsIndex.openCurrent(page, entry))
                }
                val group = inst.waitForMonitorWithTimeout(monitor, 5000) as? SettingPrefActivity
                assertNotNull("实际搜索跳转未打开通用偏好页", group)
                target = group!!
                inst.waitForIdleSync()
                inst.runOnMainSync {
                    assertEquals(group.getString(R.string.settingtext_settingprefactivity_013), group.intent.getStringExtra("highlight"))
                    assertEquals(key, group.intent.getStringExtra("highlight_id"))
                    val rv = group.findViewById<RecyclerView>(R.id.recyclerView)
                    val rows = (rv.adapter as SettingsAdapter).list
                    val row = rows.single { it.id == key }
                    assertEquals("switch", row.type)
                    assertEquals("true", row.defaultValue)
                    assertEquals(group.getString(R.string.settingtext_settingprefactivity_013), SettingText.resolve(group, row.name))
                    // 不手动滚动；验证搜索高亮自身将目标行带到可点击区域。
                }
                val limit = SystemClock.elapsedRealtime() + 5000L
                var clicked = false
                while (!clicked && SystemClock.elapsedRealtime() < limit) {
                    inst.waitForIdleSync()
                    inst.runOnMainSync {
                        val rv = group.findViewById<RecyclerView>(R.id.recyclerView)
                        val pos = (rv.adapter as SettingsAdapter).list.indexOfFirst { it.id == key }
                        val holder = rv.findViewHolderForAdapterPosition(pos) ?: return@runOnMainSync
                        val button = holder.itemView.findViewById<CompoundButton>(R.id.setting_switch)
                        assertTrue(button.isChecked)
                        button.performClick()
                        assertFalse(button.isChecked)
                        assertFalse(prefs.getBoolean(key, true))
                        button.performClick()
                        assertTrue(button.isChecked)
                        assertTrue(prefs.getBoolean(key, false))
                        clicked = true
                    }
                    if (!clicked) SystemClock.sleep(30)
                }
                assertTrue("未找到夜间提醒真实开关", clicked)
                inst.runOnMainSync { group.finish() }
                target = null
            }
        } finally {
            target?.let { group -> inst.runOnMainSync { group.finish() } }
            inst.removeMonitor(monitor)
            val edit = prefs.edit()
            if (hadKey) edit.putBoolean(key, original) else edit.remove(key)
            assertTrue(edit.commit())
        }
    }
}
