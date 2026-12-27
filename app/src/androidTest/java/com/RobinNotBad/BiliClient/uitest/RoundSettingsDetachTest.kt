package com.RobinNotBad.BiliClient.uitest

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.GROUP_NOTIFY
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Test

class RoundSettingsDetachTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun <T : Activity> checkWindow(scene: ActivityScenario<T>, id: Int) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        var ready = false
        while (!ready && SystemClock.uptimeMillis() < deadline) {
            inst.waitForIdleSync()
            scene.onActivity { activity ->
                val owner = activity.findViewById<View>(id) ?: return@onActivity
                ready = owner.isAttachedToWindow && RoundChoiceListOverlay.owns(owner)
                if (!ready) return@onActivity
                val root = activity.window.decorView as ViewGroup
                val parent = owner.parent as ViewGroup
                val index = parent.indexOfChild(owner)
                val count = root.childCount
                parent.removeView(owner)
                assertEquals("分离回调期间不能修改窗口子视图", count, root.childCount)
                parent.addView(owner, index)
                assertTrue(RoundChoiceListOverlay.owns(owner))
                assertEquals(count, root.childCount)
            }
            if (!ready) SystemClock.sleep(40)
        }
        assertTrue("圆屏滚动条未安装", ready)
        inst.waitForIdleSync()
    }

    @Test fun closingGroupAndSettingsKeepsWindowTraversalIntact() {
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val key = SettingsKeys.UI_ROUND
        val old = prefs.all[key] as? Boolean
        try {
            assertTrue(prefs.edit().putBoolean(key, true).commit())
            ActivityScenario.launch(SettingMainActivity::class.java).use { main ->
                checkWindow(main, R.id.scrollView)
                val intent = Intent(inst.targetContext, SettingGroupActivity::class.java)
                    .putExtra("group_type", GROUP_NOTIFY)
                ActivityScenario.launch<SettingGroupActivity>(intent).use { group ->
                    checkWindow(group, R.id.recyclerView)
                }
                inst.waitForIdleSync()
            }
        } finally {
            val edit = prefs.edit()
            if (old == null) edit.remove(key) else edit.putBoolean(key, old)
            edit.commit()
        }
    }
}
