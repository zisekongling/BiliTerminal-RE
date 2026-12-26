package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsCatalog
import com.RobinNotBad.BiliClient.activity.settings.SettingTerminalPlayerActivity
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter
import com.RobinNotBad.BiliClient.util.SettingsKeys as K
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 本地视频 + Android 原生事件识别器；按真实播放页的 layout_control 投喂，非伪造 onScale 回调。 */
class PlayerQuickScaleDeviceTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()

    @Test fun settingsPageOffersSwitchAndMillisecondChoices() {
        val intent = Intent(inst.targetContext, SettingTerminalPlayerActivity::class.java)
            .putExtra(PlayerSettingsCatalog.EXTRA_PAGE, "picture")
        ActivityScenario.launch<SettingTerminalPlayerActivity>(intent).use { scene ->
            scene.onActivity { activity ->
                val list = activity.recyclerView
                val rows = (list.adapter as SettingsAdapter).list
                val toggle = rows.single { it.id == K.PLAYER_QUICK_SCALE }
                val hold = rows.single { it.id == K.PLAYER_QUICK_SCALE_HOLD_MS }
                assertEquals("switch", toggle.type)
                assertEquals("true", toggle.defaultValue)
                assertEquals("list_choose", hold.type)
                assertEquals("0", hold.defaultValue)
                val choices = hold.extra as SettingsAdapter.ListChooseHolder.ListChooseExtra
                assertEquals(listOf("0", "100", "200", "300", "500", "750", "1000"), choices.actualValues)
            }
        }
    }

    @Test fun defaultQuickDragWorksImmediately() = playback(true, null)
    @Test fun disablingOnlyQuickDragRetainsPinch() = playback(false, null)
    @Test fun customHoldAndPinchHandoff() = playback(true, "300")

    private fun playback(enabled: Boolean, hold: String?) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val flags = mapOf(K.PLAYER_SCALE to true, K.PLAYER_QUICK_SCALE to enabled, K.PLAYER_DOUBLEMOVE to true,
            K.PLAYER_SWIPE_LEVELS to false, K.PLAYER_SWIPE_SEEK to false, K.PLAYER_DOUBLETAP_SEEK to false,
            K.PLAYER_DOUBLETAP_RESTORE_SCREEN to false, K.PLAYER_UI_NEW to false, K.PLAYER_SPEAKER_WARN to false)
        val old = prefs.all.filterKeys { it in flags || it == K.PLAYER_QUICK_SCALE_HOLD_MS }
        val file = File.createTempFile("quick-scale-", ".mp4", inst.targetContext.cacheDir)
        try {
            val edit = prefs.edit()
            for ((k, v) in flags) edit.putBoolean(k, v)
            if (enabled && hold == null) edit.remove(K.PLAYER_QUICK_SCALE) // 测存档无新键的旧用户
            edit.putString(K.PLAYER_QUICK_SCALE_HOLD_MS, hold)
            assertTrue(edit.commit())
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { src -> file.outputStream().use { src.copyTo(it) } }
            val intent = Intent(inst.targetContext, PlayerActivity::class.java)
                .putExtra("url", file.path).putExtra("external_read_only", true)
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                val deadline = SystemClock.uptimeMillis() + 15000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) {
                    scene.onActivity { ready = it.isPrepared && it.layout_control.width > 0 && it.video_width > 64 }
                    if (!ready) SystemClock.sleep(50)
                }
                assertTrue("离线视频未就绪", ready)
                scene.onActivity { player ->
                    player.hidecon.run()
                    val v = player.layout_control
                    val x = v.width * .48f
                    val y = v.height * .40f
                    val step = android.view.ViewConfiguration.get(player).scaledTouchSlop * 2f + 3f
                    var start = SystemClock.uptimeMillis() - 5000
                    fun single(down: Long, dt: Long, action: Int, dy: Float = 0f) {
                        val e = MotionEvent.obtain(down, down + dt, action, x, y + dy, 0)
                        try { v.dispatchTouchEvent(e) } finally { e.recycle() }
                    }
                    fun begin(): Long {
                        single(start, 0, MotionEvent.ACTION_DOWN)
                        single(start, 25, MotionEvent.ACTION_UP)
                        val second = start + 105
                        single(second, 0, MotionEvent.ACTION_DOWN)
                        start += 1050
                        return second
                    }
                    val ms = hold?.toLong() ?: 0L
                    fun checkQuick(early: Boolean) {
                        player.layout_video.scaleX = 1f; player.layout_video.scaleY = 1f
                        val second = begin()
                        single(second, 1, MotionEvent.ACTION_MOVE, 1f)
                        assertEquals(1f, player.layout_video.scaleX, .001f)
                        assertFalse(player.gesture_moved)
                        assertNotNull("双击微抖应保留普通双击动作", player.pendingDoubleTap)
                        if (early) single(second, ms - 1, MotionEvent.ACTION_MOVE, step)
                        single(second, maxOf(2, ms), MotionEvent.ACTION_MOVE, step * 2)
                        single(second, maxOf(3, ms + 1), MotionEvent.ACTION_MOVE, step * 3)
                        val zoomed = player.layout_video.scaleX > 1.001f
                        assertEquals("开关=$enabled 等待=$hold 提前移动=$early", enabled && !early, zoomed)
                        if (zoomed || early || !enabled) assertNull("缩放或真实提前拖动不能再触发暂停", player.pendingDoubleTap)
                        single(second, ms + 20, MotionEvent.ACTION_CANCEL)
                    }
                    if (ms > 0) checkQuick(early = true)
                    checkQuick(early = false)
                    // 第二次落指后不等计时，直接加第二指。关闭单指快捷缩放也必须保留双指。
                    player.layout_video.scaleX = 1f; player.layout_video.scaleY = 1f
                    val second = if (enabled && ms == 0L) start.also { single(it, 0, MotionEvent.ACTION_DOWN) } else begin()
                    two(v, second, 8, MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), x, y, step)
                    two(v, second, 12, MotionEvent.ACTION_MOVE, x, y, step * 2)
                    two(v, second, 18, MotionEvent.ACTION_MOVE, x, y, step * 3)
                    assertTrue("双指应立即接管", player.layout_video.scaleX > 1.001f)
                    two(v, second, 23, MotionEvent.ACTION_CANCEL, x, y, step * 3)
                }
            }
        } finally {
            val edit = prefs.edit()
            for (k in flags.keys + K.PLAYER_QUICK_SCALE_HOLD_MS) when (val value = old[k]) {
                is Boolean -> edit.putBoolean(k, value)
                is String -> edit.putString(k, value)
                else -> edit.remove(k)
            }
            assertTrue(edit.commit())
            file.delete()
        }
    }

    private fun two(v: View, down: Long, dt: Long, action: Int, x: Float, y: Float, spread: Float) {
        val pp = Array(2) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val pc = Array(2) { i -> MotionEvent.PointerCoords().apply {
            this.x = x + if (i == 0) -spread else spread; this.y = y; pressure = 1f; size = 1f
        } }
        val e = MotionEvent.obtain(down, down + dt, action, 2, pp, pc, 0, 0, 1f, 1f, 0, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { v.dispatchTouchEvent(e) } finally { e.recycle() }
    }
}
