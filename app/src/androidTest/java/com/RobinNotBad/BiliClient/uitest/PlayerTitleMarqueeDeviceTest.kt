package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.playerPause
import com.RobinNotBad.BiliClient.activity.player.showconImpl
import com.RobinNotBad.BiliClient.ui.widget.MarqueeTextView
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PlayerTitleMarqueeDeviceTest {
    /** 实际播放页：焦点交给别的控件后，长标题仍有文本滚动；不抢回焦点。 */
    @Test fun playerTitleContinuesAfterFocusMoves() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val flags = mapOf(
            SettingsKeys.MARQUEE_ENABLE to true,
            SettingsKeys.POWER_SAVE_MODE to false,
            SettingsKeys.PLAYER_UI_NEW to false,
            SettingsKeys.PLAYER_SPEAKER_WARN to false,
        )
        val original = prefs.all.filterKeys { it in flags }
        val file = File.createTempFile("player-marquee-", ".mp4", inst.targetContext.cacheDir)
        try {
            assertTrue(prefs.edit().apply { flags.forEach { (key, value) -> putBoolean(key, value) } }.commit())
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { src ->
                file.outputStream().use { src.copyTo(it) }
            }
            val intent = Intent(inst.targetContext, PlayerActivity::class.java)
                .putExtra("url", file.path).putExtra("external_read_only", true)
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                val deadline = SystemClock.uptimeMillis() + 10_000
                var ready = false
                while (SystemClock.uptimeMillis() < deadline) {
                    scene.onActivity { ready = it.isPrepared && (it.text_title?.width ?: 0) > 0 }
                    if (ready) break
                    SystemClock.sleep(40)
                }
                assertTrue("离线播放器未就绪", ready)
                scene.onActivity { a ->
                    a.playerPause()
                    a.showconImpl()
                    a.layout_control.removeCallbacks(a.hidecon)
                    val title = a.text_title as MarqueeTextView
                    title.text = "Long player title 123 ABC 987 XYZ ".repeat(20)
                    assertTrue(title.requestFocus())
                    assertTrue(title.isSelected)
                }
                fun capture(): Bitmap {
                    lateinit var pixels: Bitmap
                    scene.onActivity { a ->
                        val title = a.text_title!!
                        assertTrue(title.isShown)
                        pixels = Bitmap.createBitmap(title.width, title.height, Bitmap.Config.ARGB_8888)
                        title.draw(Canvas(pixels))
                    }
                    return pixels
                }
                fun assertScrolling() {
                    val first = capture()
                    try {
                        val until = SystemClock.uptimeMillis() + 4_000
                        while (SystemClock.uptimeMillis() < until) {
                            SystemClock.sleep(120)
                            val frame = capture()
                            val moved = !first.sameAs(frame)
                            frame.recycle()
                            if (moved) return
                        }
                        fail("标题在连续采样中没有滚动")
                    } finally {
                        first.recycle()
                    }
                }
                assertScrolling()
                scene.onActivity { a ->
                    val title = a.text_title!!
                    val other = a.findViewById<View>(R.id.button_video)
                    other.isFocusableInTouchMode = true
                    assertTrue(other.requestFocus())
                    assertFalse(title.isFocused)
                    assertTrue(title.isSelected)
                    assertTrue(other.isFocused)
                }
                assertScrolling()
                scene.onActivity { a ->
                    assertFalse(a.text_title!!.isFocused)
                    assertTrue(a.findViewById<View>(R.id.button_video).isFocused)
                }
            }
        } finally {
            val restore = prefs.edit()
            flags.keys.forEach { key ->
                val old = original[key] as? Boolean
                if (old == null) restore.remove(key) else restore.putBoolean(key, old)
            }
            assertTrue(restore.commit())
            file.delete()
        }
    }
}
