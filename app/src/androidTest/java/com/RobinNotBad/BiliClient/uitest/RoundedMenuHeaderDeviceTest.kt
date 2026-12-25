package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerUiActivity
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.PaddingSettings
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import org.junit.Assert.*
import org.junit.Test

class RoundedMenuHeaderDeviceTest {
    /** 仅在隔离测试进程临时打开圆屏布局、按带适配；不靠 AVD 默认方屏布局误过。 */
    private fun withRoundedProfile(makeProfile: (ScreenProfile) -> ScreenProfile, customHeightDp: Int = 0, run: (ScreenProfile) -> Unit) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        assertEquals("只在隔离的模拟器上运行", "yes", args.getString("cleanTestDevice"))
        val display = ScreenCalibration.screen(inst.targetContext)
        args.getString("watchShape")?.let { assertEquals("square", it) }
        args.getString("watchWidthPx")?.let { assertEquals(display.width.toString(), it) }
        args.getString("watchHeightPx")?.let { assertEquals(display.height.toString(), it) }
        if (Build.VERSION.SDK_INT >= 23)
            assertFalse("圆角矩形校准应在非完整圆形模拟屏上验证", inst.targetContext.resources.configuration.isScreenRound)
        val p = makeProfile(display)
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.UI_ROUND, SettingsKeys.UI_ROUND_BAND,
            SettingsKeys.PADDING_H, SettingsKeys.PADDING_TOP, SettingsKeys.PADDING_BOTTOM, SettingsKeys.TOPBAR_HEIGHT)
        val old = prefs.all.filterKeys { it in keys }
        try {
            check(prefs.edit().putBoolean(SettingsKeys.UI_ROUND, true)
                .putBoolean(SettingsKeys.UI_ROUND_BAND, true)
                .putInt(SettingsKeys.PADDING_H, 0).putInt(SettingsKeys.PADDING_TOP, 0)
                .putInt(SettingsKeys.PADDING_BOTTOM, 0).putInt(SettingsKeys.TOPBAR_HEIGHT, customHeightDp).commit())
            assertTrue("必须启用圆屏布局才能排除默认方屏路径", RoundScreenCompat.isRoundModeEnabled(inst.targetContext))
            ScreenCalibration.previewWith(p)
            run(p)
        } finally {
            ScreenCalibration.previewWith(null)
            val editor = prefs.edit()
            for (key in keys) when (val value = old[key]) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is String -> editor.putString(key, value)
                null -> editor.remove(key)
                else -> error("unexpected preference type: $key")
            }
            check(editor.commit())
        }
    }

    @Test fun menuTitleAndClockAvoidCornersWithoutAnEmptyHeaderStrip() {
        verifyMenuHeader(0)
        verifyMenuHeader(1)
    }

    private fun verifyMenuHeader(customHeightDp: Int) {
        val inst = InstrumentationRegistry.getInstrumentation()
        withRoundedProfile({ display ->
            val r = display.maxRadius
            display.copy(shape = ScreenProfile.Shape.ROUNDED,
                radii = if (customHeightDp > 0) listOf(r - 4, r - 4, r / 3, r / 3)
                else listOf(r * 2 / 3, r / 2, r / 3, r * 2 / 3))
        }, customHeightDp) { p ->
            val intent = Intent(inst.targetContext, MenuActivity::class.java)
            ActivityScenario.launchActivityForResult<MenuActivity>(intent).use { scene ->
                repeat(5) { inst.waitForIdleSync(); SystemClock.sleep(50) }
                scene.onActivity { a ->
                    val top = a.findViewById<View>(R.id.top)
                    val content = a.findViewById<View>(android.R.id.content)
                    val title = a.findViewById<TextView>(R.id.pageName)
                    val clock = a.findViewById<TextView>(R.id.timeText)
                    val floor = p.height * PaddingSettings.readPercents().top / 100
                    assertEquals("根布局仅保留用户/物理上沿", maxOf(floor, p.top), content.paddingTop)
                    assertTrue("必须实际释放旧内接框顶部的空间", content.paddingTop < p.safe(PaddingSettings.readPercents()).top)
                    // 顶栏仍铺满，两个标签各按自己的文字高度避让，不能重叠。
                    assertEquals(0, top.paddingLeft); assertEquals(0, top.paddingRight)
                    assertTrue("同一行左右排列", title.right <= clock.left || clock.right <= title.left)
                    assertTrue("标题和时钟应处于同一行，不能仍按真圆屏上下堆叠",
                        maxOf(title.top, clock.top) < minOf(title.bottom, clock.bottom))
                    assertEquals("时钟要完整显示在一行", 1, clock.layout.lineCount)
                    assertEquals("菜单标题不能只剩省略号", 0, title.layout.getEllipsisCount(0))
                    val xy = IntArray(2)
                    for (label in listOf(title, clock)) {
                        label.getLocationOnScreen(xy)
                        val b = p.band(xy[1], xy[1] + label.height)
                        assertTrue("标签宽度无效", label.width > 0)
                        assertEquals("标题和时间不得被省略", 0, label.layout.getEllipsisCount(0))
                        assertTrue("标签越过弧边", xy[0] >= b.left && xy[0] + label.width <= p.width - b.right)
                    }
                    assertTrue("菜单顶栏应保留正常的返回点击", top.isClickable)
                    val x = (clock.left + clock.right) / 2f
                    val y = (clock.top + clock.bottom) / 2f
                    val t = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val ev = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, x, y, 0)
                        try { assertTrue(top.dispatchTouchEvent(ev)) } finally { ev.recycle() }
                    }
                }
                // View.performClick 可能被框架 post 到下一帧，等待真实 finish 的结果。
                assertEquals(android.app.Activity.RESULT_CANCELED, scene.result.resultCode)
            }
        }
    }

    @Test fun asyncBarWithActionInsteadOfClockKeepsItsOriginalInsets() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        withRoundedProfile({ display ->
            display.copy(shape = ScreenProfile.Shape.ROUNDED, radii = List(4) { display.maxRadius / 2 })
        }) { p ->
            ActivityScenario.launch<SettingPlayerUiActivity>(Intent(ctx, SettingPlayerUiActivity::class.java)).use { scene ->
                var inflated = false
                val until = SystemClock.elapsedRealtime() + 10000
                while (!inflated && SystemClock.elapsedRealtime() < until) {
                    scene.onActivity { inflated = it.findViewById<View>(R.id.btnFull)?.isLaidOut == true }
                    if (!inflated) SystemClock.sleep(40)
                }
                assertTrue("必须是实际页面，不能把异步加载占位页当作结果", inflated)
                scene.onActivity {
                    val top = it.findViewById<View>(R.id.top)
                    assertNull(top.findViewById<View>(R.id.timeText))
                    val content = it.findViewById<View>(android.R.id.content)
                    assertEquals(p.safe(PaddingSettings.readPercents()).top, content.paddingTop)
                }
            }
        }
    }
}
