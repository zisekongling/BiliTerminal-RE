package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.applySpeed
import com.RobinNotBad.BiliClient.activity.player.endLongPressBoost
import com.RobinNotBad.BiliClient.player.activateSpeedLock
import com.RobinNotBad.BiliClient.player.markLongPressBoostStarted
import com.RobinNotBad.BiliClient.player.shouldDeferLongPressSwitchForSpeedLock
import com.RobinNotBad.BiliClient.player.speedLockState
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PlayerSpeedLockDeviceTest {
    @Test fun disableWhileLockedRestoresSpeedAndBlocksRelock() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val key = SettingsKeys.PLAYER_SPEED_LOCK
        val warn = SettingsKeys.PLAYER_SPEAKER_WARN
        val saved = prefs.all.filterKeys { it == key || it == warn }
        val video = File.createTempFile("speed-lock-", ".mp4", inst.targetContext.cacheDir)
        try {
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { input ->
                video.outputStream().use { input.copyTo(it) }
            }
            assertTrue(prefs.edit().remove(key).putBoolean(warn, false).commit())
            val intent = Intent(inst.targetContext, PlayerActivity::class.java)
                .putExtra("url", video.path).putExtra("external_read_only", true)
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                val deadline = SystemClock.uptimeMillis() + 10000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) {
                    scene.onActivity { ready = it.isPrepared && it.video_all > 0 }
                    if (!ready) SystemClock.sleep(50)
                }
                assertTrue("离线播放器未就绪", ready)
                scene.onActivity { a ->
                    a.applySpeed(1.25f)
                    a.onLongClick = true
                    a.markLongPressBoostStarted(3f)
                    assertEquals(View.VISIBLE, a.findViewById<View>(R.id.speed_lock_hint).visibility)
                    a.activateSpeedLock()
                    a.endLongPressBoost()
                    assertTrue(a.speedLockState.active)
                    assertEquals(3f, a.currentSpeed, 0.001f)
                }
                scene.moveToState(Lifecycle.State.STARTED)
                assertTrue(prefs.edit().putBoolean(key, false).commit())
                scene.moveToState(Lifecycle.State.RESUMED)
                scene.onActivity { a ->
                    assertFalse(a.speedLockState.active)
                    assertEquals(1.25f, a.currentSpeed, 0.001f)
                    a.onLongClick = true
                    a.markLongPressBoostStarted(3f)
                    assertEquals(View.GONE, a.findViewById<View>(R.id.speed_lock_hint).visibility)
                    assertFalse(a.shouldDeferLongPressSwitchForSpeedLock(100f, 100f, 10f))
                    a.activateSpeedLock()
                    assertFalse(a.speedLockState.active)
                    a.endLongPressBoost()
                    assertEquals(1.25f, a.currentSpeed, 0.001f)
                }
            }
        } finally {
            prefs.edit().remove(key).remove(warn).apply {
                saved.forEach { (k, v) -> putBoolean(k, v as Boolean) }
            }.commit()
            video.delete()
        }
    }
}
