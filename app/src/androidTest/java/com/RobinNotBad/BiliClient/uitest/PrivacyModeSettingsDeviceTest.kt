package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.widget.CompoundButton
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.GROUP_DISGUISE
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingsIndex
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 设置首页搜索跳转至真实分组，并验证开关能读写原有隐私模式存档。 */
class PrivacyModeSettingsDeviceTest {
    @Test fun searchOpensPrivacySwitchAndUsesExistingPreference() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("仅在干净测试包运行", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val key = SharedPreferencesUtil.PRIVACY_MODE
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val hadKey = prefs.contains(key)
        val original = prefs.getBoolean(key, false)
        val monitor = inst.addMonitor(SettingGroupActivity::class.java.name, null, false)
        var target: SettingGroupActivity? = null
        try {
            assertTrue(prefs.edit().remove(key).commit())
            val ctx = inst.targetContext
            ActivityScenario.launch<SettingMainActivity>(Intent(ctx, SettingMainActivity::class.java)).use { scene ->
                scene.onActivity { page ->
                    val entry = SettingsIndex.search(SettingsIndex.build(), page.getString(R.string.settingtext_settingprefactivity_007))
                        .single { it.highlightId == key }
                    assertEquals("host.moved.$key", entry.targetId)
                    assertTrue(SettingsIndex.openCurrent(page, entry))
                }
                val group = inst.waitForMonitorWithTimeout(monitor, 5000) as? SettingGroupActivity
                assertNotNull("实际搜索跳转未打开设置分组", group)
                target = group!!
                inst.waitForIdleSync()
                inst.runOnMainSync {
                    assertEquals(GROUP_DISGUISE, group.intent.getStringExtra("group_type"))
                    assertEquals(key, group.intent.getStringExtra("highlight_id"))
                    val rv = group.findViewById<RecyclerView>(R.id.recyclerView)
                    val rows = (rv.adapter as SettingsAdapter).list
                    val row = rows.single { it.id == key }
                    assertEquals("switch", row.type)
                    assertEquals("false", row.defaultValue)
                    assertEquals(group.getString(R.string.settingtext_settingprefactivity_007), row.name)
                    rv.scrollToPosition(rows.indexOf(row))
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
                        assertFalse(button.isChecked)
                        button.performClick()
                        assertTrue(button.isChecked)
                        assertTrue(prefs.getBoolean(key, false))
                        button.performClick()
                        assertFalse(button.isChecked)
                        assertFalse(prefs.getBoolean(key, true))
                        clicked = true
                    }
                    if (!clicked) SystemClock.sleep(30)
                }
                assertTrue("未找到隐私模式真实开关", clicked)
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
