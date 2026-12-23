package com.RobinNotBad.BiliClient.uitest

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.SeekBar
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.playerPause
import com.RobinNotBad.BiliClient.activity.player.showconImpl
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import com.RobinNotBad.BiliClient.player.PlayerArcProgressView
import com.RobinNotBad.BiliClient.player.PlayerTimelineTouch
import com.RobinNotBad.BiliClient.player.PlayerSpeedLockPolicy
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import kotlin.math.cos
import kotlin.math.sin

/** 真实 View 事件分发：有窗口内缩、横竖不同宽度，也覆盖最后一个 UP 并非最后一个 MOVE。 */
class PlayerTimelineTouchDeviceTest {
    @Test fun directTracksAndRoundArc() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync { verify(inst.targetContext) }
    }

    /** 真机入口：用已有的离线无声视频，直接向播放器的两个实际接收层发送手势。 */
    @Test fun offlinePlayerSeparatesSurfaceAndTimeline() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = listOf(SettingsKeys.PLAYER_SWIPE_SEEK, SettingsKeys.PLAYER_SEEK_DAMPING,
            SettingsKeys.PLAYER_SWIPE_SEEK_SCALE, SettingsKeys.PLAYER_UI_NEW, SettingsKeys.PLAYER_SPEAKER_WARN)
        val original = prefs.all.filterKeys { it in keys }
        val file = File.createTempFile("seek-449-", ".mp4", inst.targetContext.cacheDir)
        try {
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { src ->
                file.outputStream().use { src.copyTo(it) }
            }
            assertTrue(prefs.edit().putBoolean(keys[0], true).putBoolean(keys[1], true)
                .putString(keys[2], "1.0").putBoolean(keys[3], false).putBoolean(keys[4], false).commit())
            val intent = Intent(inst.targetContext, PlayerActivity::class.java).putExtra("url", file.path)
                .putExtra("title", "离线触摸测试").putExtra("external_read_only", true)
            val scene = ActivityScenario.launch<PlayerActivity>(intent)
            try {
                fun await(condition: (PlayerActivity) -> Boolean) {
                    val end = SystemClock.uptimeMillis() + 10_000L
                    do {
                        var ready = false
                        scene.onActivity { ready = condition(it) }
                        if (ready) return
                        SystemClock.sleep(50)
                    } while (SystemClock.uptimeMillis() < end)
                    fail("离线视频或控制层未就绪")
                }
                await { it.isPrepared && it.video_all > 0 }
                scene.onActivity { it.playerPause(); it.showconImpl() }
                await { it.seekbar_progress.isShown && it.seekbar_progress.isEnabled && it.seekbar_progress.width > 0 }
                scene.onActivity { a ->
                    val bar = a.seekbar_progress
                    val max = bar.max
                    fun barX(f: Float) = bar.paddingLeft + f * (bar.width - bar.paddingLeft - bar.paddingRight)
                    val y = bar.height / 2f
                    event(bar, MotionEvent.ACTION_DOWN, barX(.75f), y)
                    assertEquals((max * .75f).roundToInt(), bar.progress)
                    event(bar, MotionEvent.ACTION_MOVE, barX(.5f), y)
                    assertEquals((max * .5f).roundToInt(), bar.progress)
                    event(bar, MotionEvent.ACTION_UP, barX(.25f), y)
                    assertEquals((max * .25f).roundToInt(), a.video_now)
                    val surface = a.layout_control
                    for ((index, damping) in listOf(true, false).withIndex()) {
                        assertTrue(prefs.edit().putBoolean(SettingsKeys.PLAYER_SEEK_DAMPING, damping).commit())
                        val before = a.video_now
                        val first = if (damping) .2f else .5f
                        val w = surface.width.toFloat()
                        val sy = surface.height * .39f
                        val t = SystemClock.uptimeMillis() + index * 1_000L
                        event(surface, MotionEvent.ACTION_DOWN, w * first, sy, t, t)
                        event(surface, MotionEvent.ACTION_MOVE, w * (first + .2f), sy, t, t + 30L)
                        assertEquals(View.VISIBLE, a.seek_cancel_hint.visibility)
                        assertEquals(PlayerSpeedLockPolicy.CapsuleMode.LOCKED.hintAlpha, a.seek_cancel_hint.alpha, 0f)
                        assertEquals(before, a.video_now) // 预览不能提前提交
                        event(surface, MotionEvent.ACTION_UP, w * (first + .25f), sy, t, t + 60L)
                        val expected = before + (max * if (damping) .0625f else .25f).toInt()
                        assertTrue("damping=$damping expected=$expected actual=${a.video_now}",
                            abs(expected - a.video_now) <= 2)
                        assertEquals(a.video_now, bar.progress)
                    }
                }
                // 上一次展示留下的收起回调恰好即将执行。两种实际按钮即使点到边界也应续时。
                for (forward in listOf(false, true)) {
                    scene.onActivity { a ->
                        a.showconImpl()
                        a.layout_control.removeCallbacks(a.hidecon)
                        a.layout_control.post(a.hidecon)
                        val button = if (forward) a.seek_forward_btn else a.seek_back_btn
                        assertTrue(button.performClick())
                        assertTrue(button.performClick())
                    }
                    inst.waitForIdleSync()
                    scene.onActivity { a ->
                        assertTrue("连续点快进/快退不应被旧定时器收起", a.seekbar_progress.isShown)
                    }
                }
            } finally {
                scene.close()
            }
        } finally {
            val restore = prefs.edit()
            for (key in keys) when (val value = original[key]) {
                is Boolean -> restore.putBoolean(key, value)
                is String -> restore.putString(key, value)
                else -> restore.remove(key)
            }
            assertTrue(restore.commit())
            assertTrue(file.delete())
        }
    }

    companion object {
        fun verify(context: Context) {
            for ((w, l, r) in listOf(Triple(240, 11, 29), Triple(240, 0, 0), Triple(440, 20, 20))) {
                val group = FrameLayout(context)
                val bar = SeekBar(context).apply {
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    setPadding(l, 0, r, 0)
                    thumb = GradientDrawable().apply { setSize(16, 16) }
                    thumbOffset = 8
                    max = 100_000
                    progress = 10_000
                }
                group.addView(bar, FrameLayout.LayoutParams(w, 60).apply { leftMargin = 23; topMargin = 12 })
                fun exact(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
                group.measure(exact(w + 80), exact(100))
                group.layout(0, 0, w + 80, 100)
                var starts = 0
                var cancels = 0
                val commits = mutableListOf<Pair<Int, Boolean>>()
                var canSeek = true
                PlayerTimelineTouch.bind(bar, { starts++ }, { v, drag -> commits.add(v to drag) }, {
                    cancels++; bar.progress = 10_000
                }, canSeek = { canSeek })
                fun touch(action: Int, fraction: Float) {
                    val local = l + (w - l - r) * fraction
                    event(group, action, local.coerceAtMost(w - 1f) + 23, 42f)
                }
                fun thumbAt(fraction: Float) {
                    // 原生 SeekBar 绘制时平移 paddingLeft - thumbOffset。
                    val drawn = bar.thumb.bounds.exactCenterX() + bar.paddingLeft - bar.thumbOffset
                    assertEquals(l + (w - l - r) * fraction, drawn, 1f)
                }

                touch(MotionEvent.ACTION_DOWN, 0.75f)
                assertEquals(75_000, bar.progress)
                thumbAt(.75f)
                touch(MotionEvent.ACTION_MOVE, .5f)
                assertEquals(50_000, bar.progress)
                thumbAt(.5f)
                touch(MotionEvent.ACTION_UP, .25f)
                assertEquals(listOf(25_000 to true), commits)
                thumbAt(.25f)
                for (edge in listOf(0f, 1f)) {
                    touch(MotionEvent.ACTION_DOWN, edge)
                    touch(MotionEvent.ACTION_UP, edge)
                    assertEquals((edge * bar.max).toInt() to false, commits.last())
                    thumbAt(edge)
                }
                touch(MotionEvent.ACTION_DOWN, .5f)
                touch(MotionEvent.ACTION_MOVE, .2f)
                touch(MotionEvent.ACTION_CANCEL, .2f)
                assertEquals(4, starts)
                assertEquals(1, cancels)
                assertEquals(3, commits.size)
                assertEquals(10_000, bar.progress)
                canSeek = false
                touch(MotionEvent.ACTION_DOWN, .5f)
                touch(MotionEvent.ACTION_UP, .5f)
                assertEquals(4, starts)
                assertEquals(3, commits.size)
                assertEquals(10_000, bar.progress)
            }

            val arc = PlayerArcProgressView(context)
            arc.layout(0, 0, 466, 466)
            arc.setIdle(false)
            arc.setProgress(10_000, 100_000)
            var last = 0f
            var cancels = 0
            var commits = 0
            arc.bind({ cancels++ }) { fraction, finished -> last = fraction; if (finished) commits++ }
            fun arcEvent(action: Int, degrees: Int) {
                val a = Math.toRadians(degrees.toDouble())
                event(arc, action, (233 + 216 * cos(a)).toFloat(), (233 - 216 * sin(a)).toFloat())
            }
            arcEvent(MotionEvent.ACTION_DOWN, 200)
            assertEquals(0f, last, .001f)
            arcEvent(MotionEvent.ACTION_MOVE, 270)
            assertEquals(.5f, last, .001f)
            arcEvent(MotionEvent.ACTION_UP, 340)
            assertEquals(1f, last, .001f)
            assertEquals(1, commits)
            arcEvent(MotionEvent.ACTION_DOWN, 270)
            arcEvent(MotionEvent.ACTION_CANCEL, 270)
            assertEquals(1, cancels)
            assertEquals(1, commits)
        }

        private fun event(view: View, action: Int, x: Float, y: Float,
                          down: Long = SystemClock.uptimeMillis(), time: Long = down) {
            val event = MotionEvent.obtain(down, time, action, x, y, 0)
            try { assertTrue(view.dispatchTouchEvent(event)) } finally { event.recycle() }
        }
    }
}
