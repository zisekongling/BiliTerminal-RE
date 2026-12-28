package com.RobinNotBad.BiliClient.uitest

import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.settings.TodoListActivity
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.google.android.material.snackbar.Snackbar
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/** 走真实 MsgUtil.createSnack/show()，不下载文件、不注入站内数据。 */
class RoundSnackbarDeviceTest {
    @Test fun messageAndLongActionStayInsideRoundDial() {
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val key = SettingsKeys.UI_ROUND
        val old = prefs.all[key]
        prefs.edit().putBoolean(key, true).commit()
        try {
            ActivityScenario.launch(TodoListActivity::class.java).use { scenario ->
                fun check(long: Boolean) {
                    lateinit var snack: Snackbar
                    var clicked = false
                    scenario.onActivity { activity ->
                        val action = if (long) MsgUtil.Action("撤回", View.OnClickListener { clicked = true }) else null
                        val text = if (long) "下载完成，请在缓存页面查看。".repeat(20) else "下载完成"
                        snack = MsgUtil.createSnack(activity.window.decorView.rootView, text, 4000, action)
                        snack.show()
                    }
                    val deadline = SystemClock.uptimeMillis() + 3000
                    var ready = false
                    while (!ready && SystemClock.uptimeMillis() < deadline) {
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                        scenario.onActivity {
                            ready = snack.view.isShown && snack.view.width > 0 && abs(snack.view.translationY) < .5f
                        }
                        if (!ready) SystemClock.sleep(60)
                    }
                    assertTrue("Snackbar 未完成显示", ready)
                    scenario.onActivity { activity ->
                        val display = DisplayMetrics()
                        @Suppress("DEPRECATION")
                        activity.windowManager.defaultDisplay.getRealMetrics(display)
                        val radius = minOf(display.widthPixels, display.heightPixels) / 2.0
                        fun inside(view: View) {
                            assertTrue(view.width > 0 && view.height > 0)
                            val xy = IntArray(2)
                            view.getLocationOnScreen(xy)
                            for (x in listOf(xy[0], xy[0] + view.width)) {
                                for (y in listOf(xy[1], xy[1] + view.height)) {
                                    val dx = x - display.widthPixels / 2.0
                                    val dy = y - display.heightPixels / 2.0
                                    assertTrue("超出物理圆：($x,$y)", dx * dx + dy * dy <= radius * radius)
                                }
                            }
                        }
                        inside(snack.view)
                        val message = snack.view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
                        inside(message)
                        assertTrue("正文显示高度不足",
                            message.layout.height + message.compoundPaddingTop + message.compoundPaddingBottom <= message.height + 1)
                        if (long) {
                            val button = snack.view.findViewById<Button>(com.google.android.material.R.id.snackbar_action)
                            inside(button)
                            assertTrue(button.performClick())
                            assertTrue(clicked)
                        } else snack.dismiss()
                    }
                    // 给普通 Snackbar 的退场动画留出时间，避免下一条提示被队列延后。
                    SystemClock.sleep(350)
                }
                check(false)
                check(true)
            }
        } finally {
            prefs.edit().apply {
                if (old is Boolean) putBoolean(key, old) else remove(key)
            }.commit()
        }
    }
}
