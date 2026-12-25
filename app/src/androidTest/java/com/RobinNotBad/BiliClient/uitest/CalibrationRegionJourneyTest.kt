package com.RobinNotBad.BiliClient.uitest

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ShowTextActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import org.junit.Assert.*
import org.junit.Test

/** Isolated device only. Uses the production settings row and the public announcement reader. */
class CalibrationRegionJourneyTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    private fun eventually(test: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 8_000
        do {
            inst.waitForIdleSync()
            if (test()) return
            SystemClock.sleep(75)
        } while (SystemClock.elapsedRealtime() < end)
        fail("Timed out waiting for the foreground screen")
    }

    private fun restore(prefs: SharedPreferences, old: Map<String, *>, keys: List<String>) {
        val e = prefs.edit()
        keys.forEach { k -> when (val v = old[k]) {
            null -> e.remove(k)
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            else -> error("Unexpected setting type")
        } }
        assertTrue(e.commit())
    }

    private fun withProfile(raw: String, block: () -> Unit) {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
        val p = SharedPreferencesUtil.getSharedPreferences()
        val old = p.all
        val keys = listOf(SettingsKeys.SCREEN_PROFILE, SettingsKeys.SCREEN_PROFILE_BACKUP,
            SettingsKeys.SCREEN_PROFILE_NOTICE, SettingsKeys.SCREEN_PROFILE_PENDING)
        try {
            val edit = p.edit()
            keys.forEach { edit.remove(it) }
            assertTrue(edit.putString(SettingsKeys.SCREEN_PROFILE, raw).commit())
            block()
            assertEquals(raw, ScreenCalibration.raw)
            assertFalse(ScreenCalibration.pending)
            assertEquals("", ScreenCalibration.backup)
        } finally { restore(p, old, keys) }
    }

    @Test fun skipIsOptionalAndDoesNotRepeatAfterRecreation() = withProfile("") {
        val local = ctx.getSharedPreferences("screen_calibration_discovery", Context.MODE_PRIVATE)
        val key = "screen_calibration_guide_seen_v1"
        val previous = local.all
        try {
            assertTrue(local.edit().remove(key).commit())
            ActivityScenario.launch(SettingMainActivity::class.java).use { scene ->
                eventually {
                    var ready = false
                    scene.onActivity { ready = it.findViewById<View>(R.id.cal_guide_skip)?.isShown == true }
                    ready
                }
                scene.onActivity { assertTrue(it.findViewById<View>(R.id.cal_guide_skip).performClick()) }
                scene.recreate()
                eventually {
                    var ready = false
                    scene.onActivity { ready = it.findViewById<View>(R.id.search_input)?.isShown == true }
                    ready
                }
                scene.onActivity { assertNull(it.findViewById<View>(R.id.cal_guide_card)) }
                assertTrue(local.getBoolean(key, false))
            }
        } finally { restore(local, previous, listOf(key)) }
    }

    /** Count the distinctive dashed stroke in an ephemeral test screenshot, never exported. */
    private fun dashPixels(): Int {
        val b = requireNotNull(inst.uiAutomation.takeScreenshot())
        return try {
            val pixels = IntArray(b.width * b.height)
            b.getPixels(pixels, 0, b.width, 0, 0, b.width, b.height)
            pixels.count { (it and 0xffffff) == 0xffdb71 }
        } finally { b.recycle() }
    }

    @Test fun realSettingsButtonShowsOnAnnouncementAndTapsPassThroughToClose() {
        val screen = ScreenCalibration.screen(ctx)
        val p = screen.copy(shape = ScreenProfile.Shape.ELLIPSE,
            left = screen.width/16, top = screen.height/16, right = screen.width/16, bottom = screen.height/16)
        withProfile(p.encode()) {
            // Match SettingsIndex.openGroup: NAV rows do not have a setting key, so the
            // localized title is the real search/scroll target (not the AppearanceTree id).
            val intent = Intent(ctx, SettingGroupActivity::class.java)
                .putExtra("group_type", "layout_size")
                .putExtra("group_title", ctx.getString(R.string.setting_group_layout_size))
                .putExtra("highlight", ctx.getString(R.string.cal_region_title))
            ActivityScenario.launch<SettingGroupActivity>(intent).use { scene ->
                fun targetRow(a: SettingGroupActivity): View? {
                    val list = a.findViewById<RecyclerView>(R.id.recyclerView)
                    return (0 until list.childCount).map(list::getChildAt).firstOrNull {
                        it.findViewById<TextView>(R.id.nav_title)?.text == ctx.getString(R.string.cal_region_title)
                    }
                }
                eventually {
                    var ready = false
                    scene.onActivity { ready = targetRow(it)?.isShown == true }
                    ready
                }
                val before = dashPixels()
                scene.onActivity { assertTrue(requireNotNull(targetRow(it)).performClick()) }
                eventually { dashPixels() > before + 10 }
                scene.onActivity {
                    it.startActivity(Intent(it, ShowTextActivity::class.java)
                        .putExtra("title", "测试公告").putExtra("content", "校准区域跨页验证"))
                }
                var reader: ShowTextActivity? = null
                eventually {
                    inst.runOnMainSync { reader = ActivityLifecycleMonitorRegistry.getInstance()
                        .getActivitiesInStage(Stage.RESUMED).filterIsInstance<ShowTextActivity>().firstOrNull() }
                    reader != null && dashPixels() > before + 10
                }
                inst.runOnMainSync { reader!!.finish() }
                eventually {
                    var ready = false
                    scene.onActivity { ready = it.hasWindowFocus() && targetRow(it)?.isShown == true }
                    ready && dashPixels() > before + 10
                }
                scene.onActivity { a ->
                    val decor = a.window.decorView
                    val row = requireNotNull(targetRow(a))
                    val r = Rect()
                    assertTrue(row.getGlobalVisibleRect(r))
                    // Global visible rect is in the root View's coordinate system.
                    val now = SystemClock.uptimeMillis()
                    for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val e = MotionEvent.obtain(now, now + action, action, r.exactCenterX(), r.exactCenterY(), 0)
                        try { decor.dispatchTouchEvent(e) } finally { e.recycle() }
                    }
                }
                eventually { dashPixels() <= before + 2 }
            }
        }
    }
}
