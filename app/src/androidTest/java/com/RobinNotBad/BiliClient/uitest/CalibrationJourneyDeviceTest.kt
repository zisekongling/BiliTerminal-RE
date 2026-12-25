package com.RobinNotBad.BiliClient.uitest

import android.app.Dialog
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity
import com.RobinNotBad.BiliClient.activity.settings.UIPreviewActivity
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceApplier
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import com.google.android.material.button.MaterialButton
import org.junit.Assert.*
import org.junit.Test

/** 只在干净模拟器运行；通过真实设置行打开弹窗，再向按钮可见范围的中心注入点击。 */
class CalibrationJourneyDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val ctx = inst.targetContext
    private fun str(id: Int) = ctx.getString(id)
    private fun waitFor(label: String, test: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 7000
        do {
            inst.waitForIdleSync()
            if (test()) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < until)
        fail("等待失败：$label")
    }
    private fun texts(v: View): Sequence<TextView> = sequence {
        if (v is TextView) yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(texts(v.getChildAt(i)))
    }
    private fun open(page: ActivityScenario<SettingGroupActivity>): Dialog {
        var result: Dialog? = null
        var snapshot = "尚未取得布局页"
        val until = SystemClock.elapsedRealtime() + 20000
        var tapped = false
        val field = SettingGroupActivity::class.java.getDeclaredField("calibrationDialog").apply { isAccessible = true }
        do {
            inst.waitForIdleSync()
            page.onActivity { a ->
                val d = field.get(a) as? Dialog
                if (d != null) {
                    snapshot = "已点击；dialog showing=${d.isShowing} focus=${d.window?.decorView?.hasWindowFocus()} " +
                            "pixels=${d.window?.decorView?.width}x${d.window?.decorView?.height}"
                    result = d.takeIf { it.isShowing && it.window?.decorView?.hasWindowFocus() == true }
                    return@onActivity
                }
                val list = a.findViewById<RecyclerView>(R.id.recyclerView)
                val adapter = list.adapter as? SettingsAdapter ?: return@onActivity
                val label = a.getString(R.string.setting_screen_calibration)
                val index = adapter.list.indexOfFirst { it.name == label && it.type == "nav" }
                val row = list.findViewHolderForAdapterPosition(index)?.itemView
                val visible = (0 until list.childCount).mapNotNull {
                    list.getChildAt(it).findViewById<TextView>(R.id.nav_title)?.text
                }
                val rect = Rect()
                snapshot = "hostFocus=${a.hasWindowFocus()}; rows=${adapter.itemCount}; target=$index; " +
                        "visible=$visible; bound=${row != null}; tapped=$tapped"
                if (index < 0 || !a.hasWindowFocus() || tapped) return@onActivity
                if (row == null || row.findViewById<TextView>(R.id.nav_title)?.text != label ||
                    !row.getGlobalVisibleRect(rect) || rect.height() < 2) {
                    (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(index,0)
                    return@onActivity
                }
                // 从前台窗口走命中测试，不调用业务回调也不构造替身弹窗。
                val now = SystemClock.uptimeMillis()
                val root = a.window.decorView
                for (action in intArrayOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
                    val e = MotionEvent.obtain(now,now+action,action,rect.exactCenterX(),rect.exactCenterY(),0)
                    try { root.dispatchTouchEvent(e) } finally { e.recycle() }
                }
                tapped = true
            }
            if (result != null) break
            SystemClock.sleep(80)
        } while (SystemClock.elapsedRealtime() < until)
        assertNotNull("未能从布局设置点击并打开校准：$snapshot", result)
        return result!!
    }
    private fun tap(dialog: Dialog, label: String, prefix: Boolean = false) {
        val pt = IntArray(2)
        waitFor("可见并能点击的材料按钮：$label") {
            var ready = false
            inst.runOnMainSync {
                val button = texts(dialog.window!!.decorView).filterIsInstance<MaterialButton>().firstOrNull {
                    it.isShown && (if (prefix) it.text.toString().startsWith(label) else it.text.toString() == label)
                } ?: return@runOnMainSync
                button.requestRectangleOnScreen(Rect(0,0,button.width,button.height), true)
                val r = Rect()
                if (button.isClickable && button.getLocalVisibleRect(r) && r.width() > 1 && r.height() > 1) {
                    button.getLocationOnScreen(pt)
                    pt[0] += r.centerX(); pt[1] += r.centerY()
                    ready = true
                }
            }
            ready
        }
        inst.sendStatus(2, Bundle().apply { putString("stream", "校准触点 $label: ${pt[0]},${pt[1]}\n") })
        val now = SystemClock.uptimeMillis()
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(now,SystemClock.uptimeMillis(),a,pt[0].toFloat(),pt[1].toFloat(),0)
            try { inst.sendPointerSync(e) } finally { e.recycle() }
        }
        inst.waitForIdleSync()
    }
    private fun visible(d: Dialog, label: String): Boolean {
        var found = false
        inst.runOnMainSync { found = texts(d.window!!.decorView).any { it.isShown && it.text.toString() == label } }
        return found
    }
    private fun edit(page: ActivityScenario<SettingGroupActivity>): Dialog {
        val d = open(page)
        // 等过旧版会误退的 500ms，再重新检查实际窗口。
        SystemClock.sleep(650)
        assertTrue("校准入口不能自行退出", d.isShowing)
        if (visible(d,str(R.string.cal_use_fitted))) tap(d,str(R.string.cal_use_fitted))
        val square = ctx.resources.getStringArray(R.array.cal_shapes)[0]
        repeat(4) { if (!visible(d,square)) tap(d,"+") }
        assertTrue(visible(d,square))
        tap(d,str(R.string.cal_next))
        tap(d,"+")
        assertTrue("左边距应为一个物理像素", visible(d,"1 px"))
        repeat(3) { tap(d,str(R.string.cal_next)) }
        tap(d,str(R.string.cal_preview))
        return d
    }
    private fun layoutIntent() = Intent(ctx, SettingGroupActivity::class.java)
        .putExtra("group_type", "layout_size").putExtra("group_title", str(R.string.setting_group_layout_size))
        .putExtra("highlight", str(R.string.setting_screen_calibration))

    @Test fun controlsFollowHostAcrossFourStyles() {
        assertEquals("仅限隔离测试设备","yes",args.getString("cleanTestDevice"))
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val old = prefs.getString(UiStyle.KEY, null)
        try {
            for (style in UiStyle.VALUES) {
                assertTrue(prefs.edit().putString(UiStyle.KEY, style).commit())
                ActivityScenario.launch<SettingGroupActivity>(layoutIntent()).use { page ->
                    val dialog = open(page)
                    page.onActivity { activity ->
                        val expected = MaterialButton(activity)
                        AppearanceApplier.applyToRoot(activity, expected)
                        val buttons = texts(dialog.window!!.decorView).filterIsInstance<MaterialButton>().toList()
                        assertTrue("$style: 没有校准按钮", buttons.size >= 5)
                        buttons.forEach { b ->
                            assertEquals(style, expected.currentTextColor, b.currentTextColor)
                            assertEquals(style, expected.backgroundTintList?.defaultColor, b.backgroundTintList?.defaultColor)
                            assertEquals(style, expected.cornerRadius, b.cornerRadius)
                        }
                        dialog.dismiss()
                    }
                }
            }
        } finally {
            assertTrue(prefs.edit().apply { if (old == null) remove(UiStyle.KEY) else putString(UiStyle.KEY, old) }.commit())
        }
    }

    @Test fun editPreviewCancelSaveAndReopen() {
        assertEquals("仅限隔离测试设备","yes",args.getString("cleanTestDevice"))
        val launch = layoutIntent()
        // CI 将一次旅程拆成两个真实进程：第一个保存，force-stop 后第二个只读回并清除。
        val phase = args.getString("calibrationPhase") ?: "all"
        if (phase != "reopen") ScreenCalibration.clear()
        ActivityScenario.launch<SettingGroupActivity>(launch).use { page ->
            if (phase != "reopen") {
                val d = edit(page)
                val monitor = inst.addMonitor(UIPreviewActivity::class.java.name,null,false)
                try {
                    tap(d,str(R.string.cal_page_preview))
                    assertNotNull(inst.waitForMonitorWithTimeout(monitor,5000))
                    assertEquals("",ScreenCalibration.raw)
                    assertEquals(1,ScreenCalibration.current(ctx)?.left)
                    inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    waitFor("返回校准窗口") { d.window?.decorView?.hasWindowFocus() == true }
                } finally { inst.removeMonitor(monitor) }
                tap(d,str(R.string.cal_cancel))
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                waitFor("取消草稿") { !d.isShowing }
                assertEquals("",ScreenCalibration.raw)
                assertNull(ScreenCalibration.current(ctx))
                val savedDialog = edit(page)
                tap(savedDialog,str(R.string.cal_save_now),prefix=true)
                waitFor("保存后重建") { ScreenProfile.parse(ScreenCalibration.raw).profile?.left == 1 }
            }
            if (phase != "save") {
                val saved = ScreenCalibration.state(ctx).profile
                assertEquals(1,saved?.left)
                assertEquals(ScreenCalibration.screen(ctx).width,saved?.width)
                val d = open(page)
                tap(d,str(R.string.cal_reset))
                tap(d,str(R.string.cal_clear))
                waitFor("清除已保存区域") { ScreenCalibration.raw.isEmpty() }
            }
        }
    }
}
