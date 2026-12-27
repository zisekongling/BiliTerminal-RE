package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.AppearanceTree
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingsIndex
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

/** 干净模拟器上重放带旧档的升级；通过设置首页、布局分组以及真实搜索索引验证。 */
class ScreenSettingsUpgradeDeviceTest {
    @Test fun retiredCalibrationIsAbsentAndOldDataUntouched() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assertEquals("仅在干净测试包运行", "yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val ctx = inst.targetContext
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.SCREEN_PROFILE, SettingsKeys.SCREEN_PROFILE_BACKUP,
            SettingsKeys.SCREEN_PROFILE_NOTICE, SettingsKeys.SCREEN_PROFILE_PENDING)
        assertTrue("仅在干净测试包运行", keys.none { prefs.contains(it) })
        val raw = "旧版损坏的档案，普通设置不应修复或删除"
        try {
            assertTrue(prefs.edit().putString(keys[0], raw).putString(keys[1], "备份")
                .putString(keys[2], "旧提示").putBoolean(keys[3], true).commit())
            ActivityScenario.launch<SettingMainActivity>(Intent(ctx, SettingMainActivity::class.java)).use { scene ->
                val limit = SystemClock.elapsedRealtime() + 10000L
                var ready = false
                while (!ready && SystemClock.elapsedRealtime() < limit) {
                    inst.waitForIdleSync()
                    scene.onActivity { page -> ready = page.findViewById<View>(R.id.search_input)?.isShown == true }
                    if (!ready) SystemClock.sleep(40)
                }
                assertTrue("设置首页实际显示", ready)
            }
            val layout = Intent(ctx, SettingGroupActivity::class.java)
                .putExtra("group_type", AppearanceTree.GROUP_LAYOUT)
                .putExtra("group_title", ctx.getString(R.string.setting_group_layout_size))
            ActivityScenario.launch<SettingGroupActivity>(layout).use { scene ->
                inst.waitForIdleSync()
                scene.onActivity { page ->
                    assertTrue("布局设置可用", page.findViewById<RecyclerView>(R.id.recyclerView).adapter!!.itemCount > 0)
                    val entries = SettingsIndex.build()
                    assertFalse(entries.any { it.targetId.contains("screen_calibration") })
                    assertTrue(SettingsIndex.search(entries, "圆屏适配").isNotEmpty())
                }
            }
            assertEquals(raw, prefs.getString(keys[0], null))
            assertEquals("备份", prefs.getString(keys[1], null))
            assertEquals("旧提示", prefs.getString(keys[2], null))
            assertTrue(prefs.getBoolean(keys[3], false))
        } finally {
            val edit = prefs.edit()
            keys.forEach { edit.remove(it) }
            edit.commit()
        }
    }
}
