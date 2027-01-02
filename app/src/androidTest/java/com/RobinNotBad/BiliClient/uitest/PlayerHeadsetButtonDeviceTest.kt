package com.RobinNotBad.BiliClient.uitest

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.applyVolumeGain
import com.RobinNotBad.BiliClient.activity.player.playerPause
import com.RobinNotBad.BiliClient.activity.player.playerResume
import com.RobinNotBad.BiliClient.activity.player.probeAudioFocusForAutoResume
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.AudioOutputPolicy
import com.RobinNotBad.BiliClient.player.SilentPlayPolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** #755/#760：同一个普通视频，分别从前台键分发和系统媒体会话操作，不依赖蓝牙硬件。 */
class PlayerHeadsetButtonDeviceTest {
    @Test fun foregroundFallbackConsumesClickRepeatAndRelease() = withVideo(false) { scene ->
        scene.onActivity { a ->
            fun send(key: Int, repeat: Boolean = false) {
                val t = SystemClock.uptimeMillis()
                assertTrue(a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0)))
                if (repeat) assertTrue(a.dispatchKeyEvent(KeyEvent(t, t + 5, KeyEvent.ACTION_DOWN, key, 1)))
                assertTrue(a.dispatchKeyEvent(KeyEvent(t, t + 10, KeyEvent.ACTION_UP, key, 0)))
            }
            send(KeyEvent.KEYCODE_HEADSETHOOK, repeat = true)
            assertFalse(a.isPlaying)
            send(KeyEvent.KEYCODE_MEDIA_PAUSE)
            assertFalse(a.isPlaying)
            send(KeyEvent.KEYCODE_MEDIA_PLAY); send(KeyEvent.KEYCODE_MEDIA_PLAY)
            assertTrue(a.isPlaying)
            send(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            assertFalse(a.isPlaying)
        }
        awaitNativeState(scene, false)
    }

    @Test fun systemHeadsetSingleClickPausesWithMediaControlsEnabled() {
        assumeTrue(Build.VERSION.SDK_INT >= 21)
        withVideo(true) { scene ->
            val audio = InstrumentationRegistry.getInstrumentation().targetContext
                .getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val t = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(t, t + 10, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_HEADSETHOOK, 0))
            awaitNativeState(scene, false)
            scene.onActivity { assertTrue(it.autoResumeVetoed) }
        }
    }

    /** 真实离线播放器：静音准备/重建、暂停续播、调回有声、重新静音；不改变整机媒体音量。 */
    @Test fun silentPlaybackDoesNotRequestFocusUntilUnmuted() = withVideo(false, muted = true) { scene ->
        repeat(2) { round ->
            awaitNativeState(scene, true)
            scene.onActivity { a ->
                assertEquals(0, a.volumeGainPercent)
                assertNull(a.audioFocusListener)
                assertFalse(a.hasAudioFocus)
                a.playerPause()
                assertTrue(a.probeAudioFocusForAutoResume())
                a.playerResume()
                assertNull(a.audioFocusListener)

                a.volumeGainPercent = 30
                a.applyVolumeGain()
                val old = requireNotNull(a.audioFocusListener)
                a.applyVolumeGain()
                assertSame(old, a.audioFocusListener)
                a.volumeGainPercent = 0
                a.applyVolumeGain()
                assertNull(a.audioFocusListener)
                old.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
                old.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
                assertFalse(a.hasAudioFocus)
                assertTrue(a.isPlaying)
            }
            if (round == 0) scene.recreate()
        }
    }

    private fun awaitNativeState(scene: ActivityScenario<PlayerActivity>, playing: Boolean) {
        val end = SystemClock.uptimeMillis() + if (playing) 12_000L else 2_000L
        do {
            var reached = false
            scene.onActivity {
                reached = it.isPrepared && it.isPlaying == playing && it.ijkPlayer?.isPlaying == playing
            }
            if (reached) return
            SystemClock.sleep(30)
        } while (SystemClock.uptimeMillis() < end)
        fail("普通播放器与实际解码状态未到 playing=$playing")
    }

    private fun withVideo(session: Boolean, muted: Boolean = false, check: (ActivityScenario<PlayerActivity>) -> Unit) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val keys = mapOf(SharedPreferencesUtil.PLAYER_MEDIA_SESSION_ENABLE to session,
            SettingsKeys.KEY_BINDING_ENABLE to false, SettingsKeys.PLAYER_SPEAKER_WARN to false)
        val stringKeys = if (muted) mapOf(SettingsKeys.PLAYER_MUTE_MODE to SilentPlayPolicy.MODE_GAIN,
            SettingsKeys.AUDIO_OUTPUT to AudioOutputPolicy.MODE_NORMAL) else emptyMap()
        val old = prefs.all.filterKeys { it in keys || it in stringKeys }
        val file = File.createTempFile("bt-755-", ".mp4", inst.targetContext.cacheDir)
        try {
            assertTrue(prefs.edit().apply {
                keys.forEach { (k, v) -> putBoolean(k, v) }
                stringKeys.forEach { (k, v) -> putString(k, v) }
            }.commit())
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { src -> file.outputStream().use { src.copyTo(it) } }
            val intent = Intent(inst.targetContext, PlayerActivity::class.java).putExtra("url", file.path)
                .putExtra(PlayerData.EXTRA_START_MUTED, muted)
                .putExtra("title", "耳机播放暂停测试").putExtra("external_read_only", true)
            val scene = ActivityScenario.launch<PlayerActivity>(intent)
            try {
                awaitNativeState(scene, true)
                scene.onActivity { assertEquals(session, it.mediaControls.hasSession) }
                check(scene)
            } finally {
                scene.close()
            }
        } finally {
            assertTrue(prefs.edit().apply {
                keys.keys.forEach { k -> (old[k] as? Boolean)?.let { putBoolean(k, it) } ?: remove(k) }
                stringKeys.keys.forEach { k -> (old[k] as? String)?.let { putString(k, it) } ?: remove(k) }
            }.commit())
            file.delete()
        }
    }
}
