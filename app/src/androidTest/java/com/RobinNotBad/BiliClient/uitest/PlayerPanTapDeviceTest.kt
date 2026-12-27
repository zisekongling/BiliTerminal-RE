package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.playerPause
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class PlayerPanTapDeviceTest {
    /** 在真实播放触摸层做两次带微抖的点击，既不挪动画面，也不吞掉播放切换。 */
    @Test fun doubleTapOnZoomedVideoKeepsOffset() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val flags = mapOf(
            SettingsKeys.PLAYER_SCALE to true, SettingsKeys.PLAYER_DOUBLEMOVE to true,
            SettingsKeys.PLAYER_DOUBLETAP_RESTORE_SCREEN to false, "player_doubletap_seek" to false,
            SettingsKeys.PLAYER_UI_NEW to false, SettingsKeys.PLAYER_SPEAKER_WARN to false,
        )
        val original = prefs.all.filterKeys { it in flags }
        val file = File.createTempFile("player-pan-", ".mp4", inst.targetContext.cacheDir)
        try {
            val editor = prefs.edit()
            flags.forEach { (key, value) -> editor.putBoolean(key, value) }
            assertTrue(editor.commit())
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { src ->
                file.outputStream().use { src.copyTo(it) }
            }
            val intent = Intent(inst.targetContext, PlayerActivity::class.java)
                .putExtra("url", file.path).putExtra("external_read_only", true)
            val scene = ActivityScenario.launch<PlayerActivity>(intent)
            try {
                fun await(label: String, check: (PlayerActivity) -> Boolean) {
                    val end = SystemClock.uptimeMillis() + 10_000L
                    do {
                        var ok = false
                        scene.onActivity { ok = check(it) }
                        if (ok) return
                        SystemClock.sleep(40L)
                    } while (SystemClock.uptimeMillis() < end)
                    fail(label)
                }
                await("离线播放未就绪") { it.isPrepared && it.video_width > 64 && it.layout_control.width > 0 }
                scene.onActivity { a ->
                    a.playerPause()
                    a.hidecon.run()
                    a.layout_video.scaleX = 2f
                    a.layout_video.scaleY = 2f
                    val offset = a.video_origX + 12f
                    a.layout_video.x = offset
                    val view = a.layout_control
                    val x = view.width * .48f
                    val y = view.height * .39f
                    val t = SystemClock.uptimeMillis() - 150L
                    fun send(down: Long, delay: Long, action: Int, dx: Float) {
                        val e = MotionEvent.obtain(down, down + delay, action, x + dx, y, 0)
                        try { assertTrue(view.dispatchTouchEvent(e)) } finally { e.recycle() }
                    }
                    for (down in listOf(t, t + 100L)) {
                        send(down, 0, MotionEvent.ACTION_DOWN, 0f)
                        send(down, 10, MotionEvent.ACTION_MOVE, 1f)
                        assertEquals(offset, a.layout_video.x, .001f)
                        assertFalse(a.gesture_moved)
                        send(down, 20, MotionEvent.ACTION_UP, 1f)
                    }
                    assertNotNull("真双击应保留待执行动作", a.pendingDoubleTap)
                }
                await("双击未恢复播放") { it.isPlaying }
            } finally {
                scene.close()
            }
        } finally {
            val editor = prefs.edit()
            for (key in flags.keys) {
                val value = original[key] as? Boolean
                if (value == null) editor.remove(key) else editor.putBoolean(key, value)
            }
            assertTrue(editor.commit())
            file.delete()
        }
    }
}
