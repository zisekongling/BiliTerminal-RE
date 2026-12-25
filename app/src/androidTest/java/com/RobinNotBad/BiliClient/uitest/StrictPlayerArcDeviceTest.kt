package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.showconImpl
import com.RobinNotBad.BiliClient.activity.player.refreshScreenMetrics
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.player.StrictPlayerArcRow
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 清洁模拟器，用实际离线 PlayerActivity 的原生事件链验证弧形按钮，而非 performClick。 */
class StrictPlayerArcDeviceTest {
    @Test fun scrollShowsCurvedEndButtonAndTapOpensItsCard() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(UiStyle.KEY, SettingsKeys.UI_ROUND_BAND, SettingsKeys.PLAYER_SPEAKER_WARN, PlayerUiLayout.KEY, SettingsKeys.UI_ROUND)
        val old = prefs.all.filterKeys { it in keys }
        val shape = ScreenCalibration.screen(inst.targetContext).copy(shape = ScreenProfile.Shape.ELLIPSE)
        val base = PlayerUiLayout.DEFAULT
        val slots = base.copy(bottomLeft = listOf(PlayerButtons.SEEK_BACK, PlayerButtons.SOUND_CUT, PlayerButtons.SEEK_FORWARD)
            .map { PlayerUiLayout.Slot.Button(it) }, bottomRight = listOf(PlayerButtons.SOUND_ADD,
            PlayerButtons.SLEEP_TIMER, PlayerButtons.JUMP_TIME).map { PlayerUiLayout.Slot.Button(it) })
        val file = File.createTempFile("arc-ctrl-", ".mp4", inst.targetContext.cacheDir)
        try {
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { src ->
                file.outputStream().use { src.copyTo(it) }
            }
            check(prefs.edit().putString(keys[0], UiStyle.STRICT).putBoolean(keys[1], true)
                .putBoolean(keys[2], false).putString(keys[3], PlayerUiLayout.encode(slots))
                .putBoolean(SettingsKeys.UI_ROUND, true).commit())
            ScreenCalibration.previewWith(shape)
            val launch = Intent(inst.targetContext, PlayerActivity::class.java).putExtra("url", file.path)
                .putExtra("title", "离线弧形测试").putExtra("external_read_only", true)
            ActivityScenario.launch<PlayerActivity>(launch).use { scene ->
                fun await(check: (PlayerActivity) -> Boolean) {
                    val end = SystemClock.uptimeMillis() + 10000
                    do {
                        var ok = false
                        scene.onActivity { ok = check(it) }
                        if (ok) return
                        SystemClock.sleep(40)
                    } while (SystemClock.uptimeMillis() < end)
                    fail("播放器/弧形槽位未就绪")
                }
                await { it.isPrepared }
                scene.onActivity { a -> a.hidecon.run(); a.showconImpl(); a.layout_control.removeCallbacks(a.hidecon) }
                await { a -> a.findViewById<View>(R.id.bottom_scroll).isShown && a.jump_time_btn.width > 0 }
                scene.onActivity { a ->
                    val rail = a.findViewById<HorizontalScrollView>(R.id.bottom_scroll)
                    rail.scrollTo(rail.getChildAt(0).width, 0)
                }
                inst.waitForIdleSync()
                scene.onActivity { a ->
                    val rail = a.findViewById<HorizontalScrollView>(R.id.bottom_scroll)
                    val button = a.jump_time_btn
                    fun bounds(v: View): Rect {
                        val xy = IntArray(2)
                        v.getLocationOnScreen(xy)
                        return Rect(xy[0], xy[1], xy[0]+v.width, xy[1]+v.height)
                    }
                    val b = bounds(button)
                    assertTrue("末项热区未全部进入横滑视口: $b", bounds(rail).contains(b))
                    val inset = shape.band(b.top, b.bottom)
                    assertTrue("末项压住了弧边: $b", b.left >= inset.left && b.right <= shape.width - inset.right)
                    val plus = a.findViewById<View>(R.id.button_sound_add)
                    assertTrue("外侧按钮应抬高，不是直线布局", b.bottom < bounds(plus).bottom)
                    assertTrue("进度条不应与弧形槽位重叠", bounds(a.seekbar_progress).bottom <= bounds(rail).top)
                    val root = a.findViewById<View>(R.id.root_layout)
                    val origin = bounds(root)
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val ev = MotionEvent.obtain(now, now + action, action, b.exactCenterX() - origin.left,
                            b.exactCenterY() - origin.top, 0)
                        try { assertTrue(root.dispatchTouchEvent(ev)) } finally { ev.recycle() }
                    }
                }
                await { it.card_jump_time.isShown }
                fun padding(a: PlayerActivity): List<Int> = a.findViewById<View>(android.R.id.content).let {
                    listOf(it.paddingLeft, it.paddingTop, it.paddingRight, it.paddingBottom)
                }
                scene.onActivity { a ->
                    val insets = padding(a)
                    assertTrue(a.findViewById<StrictPlayerArcRow>(R.id.bottom_row).rise > 0)
                    check(prefs.edit().putBoolean(SettingsKeys.UI_ROUND, false).commit())
                    a.refreshScreenMetrics(swapIfSoftwareLandscape = true)
                    assertNull(a.findViewById<StrictPlayerArcRow>(R.id.bottom_row).arc)
                    assertEquals("关闭排版不能丢掉校准留白", insets, padding(a))
                }
            }
        } finally {
            ScreenCalibration.previewWith(null)
            val restore = prefs.edit()
            for (key in keys) when (val v = old[key]) {
                is Boolean -> restore.putBoolean(key, v)
                is String -> restore.putString(key, v)
                else -> restore.remove(key)
            }
            check(restore.commit())
            file.delete()
        }
    }
}
