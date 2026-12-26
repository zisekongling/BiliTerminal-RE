package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.playerPause
import com.RobinNotBad.BiliClient.activity.player.seekToPosition
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 无声 H.264，0/3/5/9 秒起依次红、蓝、绿、黄，每半秒一个关键帧。 */
class PlayerFrameDeviceTest {
    @Test fun lastSeekAndPausedResumeShowGreenFrame() {
        assumeTrue(Build.VERSION.SDK_INT >= 24)
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val file = File.createTempFile("seek-colors", ".mp4", inst.targetContext.cacheDir)
        try {
            inst.context.assets.open("seek_colors.mp4").use { src ->
                file.outputStream().use { src.copyTo(it) }
            }
            val intent = Intent(inst.targetContext, PlayerActivity::class.java)
                .putExtra("url", file.path).putExtra("external_read_only", true)
                .putExtra("title", "离线画面验证")
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                awaitFrame(scene, false, 12000)
                scene.onActivity {
                    it.seekToPosition(3200)
                    it.seekToPosition(6000)
                }
                // 窗口短于红段自然播放至绿段的最短时间，不能靠等待播放蒙混过关。
                awaitFrame(scene, true, 2500)
                scene.onActivity { it.playerPause() }
                scene.moveToState(Lifecycle.State.CREATED)
                scene.moveToState(Lifecycle.State.RESUMED)
                awaitFrame(scene, true, 6000)
                scene.onActivity { assertFalse(it.isPlaying) }
            }
        } finally {
            file.delete()
        }
    }

    @android.annotation.TargetApi(24)
    private fun awaitFrame(scene: ActivityScenario<PlayerActivity>, green: Boolean, timeout: Long) {
        val until = SystemClock.uptimeMillis() + timeout
        var position = -1L
        var color = 0
        do {
            val copied = CountDownLatch(1)
            scene.onActivity { a ->
                val mp = a.ijkPlayer
                if (mp == null || !a.isPrepared) {
                    copied.countDown()
                    return@onActivity
                }
                position = mp.currentPosition
                val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                fun finish(ok: Boolean) {
                    color = if (ok) bitmap.getPixel(4, 4) else 0
                    bitmap.recycle()
                    copied.countDown()
                }
                val surface = a.surfaceView
                if (surface != null && surface.holder.surface.isValid) {
                    PixelCopy.request(surface, bitmap, { finish(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
                } else {
                    finish(a.textureView?.getBitmap(bitmap) != null)
                }
            }
            check(copied.await(2, TimeUnit.SECONDS)) { "取帧超时" }
            val r = Color.red(color)
            val g = Color.green(color)
            if (Color.blue(color) < 70 && SystemClock.uptimeMillis() < until) {
                if (green && position in 5850L..8700L && g > 180 && r < 70) return
                if (!green && position in 1L..1800L && r > 180 && g < 70) return
            }
            SystemClock.sleep(40)
        } while (SystemClock.uptimeMillis() < until)
        throw AssertionError("画面或原生时钟不符 green=$green position=$position color=${Integer.toHexString(color)}")
    }
}
