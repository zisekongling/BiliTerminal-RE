package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.applySpeed
import com.RobinNotBad.BiliClient.activity.player.endLongPressBoost
import com.RobinNotBad.BiliClient.activity.player.showconImpl
import com.RobinNotBad.BiliClient.player.activateSpeedLock
import com.RobinNotBad.BiliClient.player.handleLongPressSpeedLockTouch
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
    @Test fun subtitleClearsOfferAndLockedCapsuleThenReturnsToOriginalPosition() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        val key = SettingsKeys.PLAYER_SPEED_LOCK
        val warn = SettingsKeys.PLAYER_SPEAKER_WARN
        // 建立无障碍观察连接，使真实控件能分发播报事件。
        inst.uiAutomation.serviceInfo
        val roundKey = SettingsKeys.UI_ROUND
        val saved = prefs.all.filterKeys { it == key || it == warn || it == roundKey }
        val video = File.createTempFile("speed-lock-subtitle-", ".mp4", inst.targetContext.cacheDir)
        try {
            inst.context.assets.open("fixture_watch_bars_silent.mp4").use { input ->
                video.outputStream().use { input.copyTo(it) }
            }
            for (round in listOf(false, true)) {
                assertTrue(prefs.edit().putBoolean(key, true).putBoolean(warn, false)
                    .putBoolean(roundKey, round).commit())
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
                        val subtitle = a.findViewById<TextView>(R.id.text_subtitle)
                        val capsule = a.findViewById<TextView>(R.id.speed_lock_hint)
                        val controls = capsule.parent as View
                        val root = subtitle.parent as View
                        fun layout() {
                            assertTrue(root.width > 0 && root.height > 0)
                            root.measure(
                                View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY)
                            )
                            root.layout(root.left, root.top, root.right, root.bottom)
                        }
                        fun assertSeparated() {
                            layout()
                            assertEquals(View.VISIBLE, capsule.visibility)
                            assertTrue("字幕被 3X 胶囊遮挡（圆屏=$round）",
                                subtitle.y >= controls.top + capsule.bottom)
                        }

                        a.newPlayerUi?.requestManualHide()
                        a.hidecon.run()
                        subtitle.text = "离线字幕测试"
                        subtitle.visibility = View.VISIBLE
                        layout()
                        val originalBottom = subtitle.bottom
                        assertEquals(0f, subtitle.translationY, 0f)
                        a.applySpeed(1.25f)
                        a.onLongClick = true
                        a.markLongPressBoostStarted(3f)
                        assertSeparated()
                        assertTrue(capsule.bottom < controls.height / 2)
                        assertEquals(0f, subtitle.translationY, 0f)
                        val dragWidth = capsule.width
                        val dragTop = capsule.top
                        val centerX = capsule.left + dragWidth / 2f
                        val below = capsule.bottom + 10f
                        assertTrue(a.shouldDeferLongPressSwitchForSpeedLock(centerX, below, -10f))
                        assertFalse(a.shouldDeferLongPressSwitchForSpeedLock(centerX, below, 10f))
                        assertEquals(a.getString(R.string.player_speed_lock_offer), capsule.text.toString())
                        assertEquals(0.6f, capsule.alpha, 0f)
                        // 用真实坐标拖入并抬手，拖动中命中区不应收窄。
                        val position = IntArray(2)
                        capsule.getLocationOnScreen(position)
                        val x = position[0] + capsule.width / 2f
                        val y = position[1] + capsule.height / 2f
                        fun send(action: Int) {
                            val now = SystemClock.uptimeMillis()
                            val event = MotionEvent.obtain(now, now, action, x, y, 0)
                            try {
                                assertTrue(a.handleLongPressSpeedLockTouch(event))
                            } finally {
                                event.recycle()
                            }
                        }
                        send(MotionEvent.ACTION_MOVE)
                        assertSeparated()
                        assertEquals(dragWidth, capsule.width)
                        assertEquals(a.getString(R.string.player_speed_lock_release), capsule.text.toString())
                        assertEquals(1f, capsule.alpha, 0f)
                        send(MotionEvent.ACTION_UP)
                        assertTrue(a.speedLockState.active)
                        assertEquals(3f, a.currentSpeed, 0.001f)
                        a.newPlayerUi?.requestManualHide()
                        a.hidecon.run()
                        assertSeparated()

                        assertEquals("解锁", capsule.text.toString())
                        assertEquals(0.6f, capsule.alpha, 0f)
                        assertTrue(capsule.width < dragWidth)
                        assertEquals(dragTop, capsule.top)

                        // 字幕暂时消失又出现、连续多行/较大字号，不改变胶囊且不会积累偏移。
                        val capsuleTop = capsule.top
                        subtitle.visibility = View.GONE
                        layout()
                        subtitle.text = "离线字幕测试\n第二行"
                        subtitle.textSize = 18f
                        subtitle.visibility = View.VISIBLE
                        assertSeparated()
                        assertEquals(capsuleTop, capsule.top)
                        val translation = subtitle.translationY
                        a.showconImpl()
                        assertSeparated()
                        a.newPlayerUi?.requestManualHide()
                        a.hidecon.run()
                        assertSeparated()
                        assertEquals(translation, subtitle.translationY, 0f)
                        // 软件旋屏共同旋转根布局，不应重复累计偏移。
                        val originalRotation = root.rotation
                        root.rotation = originalRotation + 90f
                        assertSeparated()
                        assertEquals(translation, subtitle.translationY, 0f)
                        root.rotation = originalRotation
                        // 观察真实手动解锁入口：只从现有控制层播报一次，不靠遮住视频的消息浮层。
                        val messages = mutableListOf<String>()
                        val host = controls.parent as ViewGroup
                        host.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
                            override fun onRequestSendAccessibilityEvent(
                                parent: ViewGroup, child: View, event: AccessibilityEvent,
                            ): Boolean {
                                if (child === controls && event.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT) {
                                    messages.addAll(event.text.map { it.toString() })
                                }
                                return super.onRequestSendAccessibilityEvent(parent, child, event)
                            }
                        })
                        try {
                            assertTrue(capsule.performClick())
                            // 重复触发已隐藏胶囊的监听器，不应重复播报。
                            assertTrue(capsule.performClick())
                            assertEquals(listOf(a.getString(R.string.player_speed_lock_cancelled)), messages)
                        } finally {
                            host.setAccessibilityDelegate(null)
                        }
                        layout()
                        assertFalse(a.speedLockState.active)
                        assertEquals(1.25f, a.currentSpeed, 0.001f)
                        assertEquals(View.GONE, capsule.visibility)
                        assertEquals(originalBottom, subtitle.bottom)
                        assertEquals(0f, subtitle.translationY, 0f)
                    }
                }
            }
        } finally {
            prefs.edit().remove(key).remove(warn).remove(roundKey).apply {
                saved.forEach { (k, v) -> putBoolean(k, v as Boolean) }
            }.commit()
            video.delete()
        }
    }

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
                    assertFalse(a.shouldDeferLongPressSwitchForSpeedLock(100f, 100f, -10f))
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
