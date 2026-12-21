package com.RobinNotBad.BiliClient.player

import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.player.audio.AudioPlaybackSource
import okhttp3.*
import org.junit.Assert.*
import org.junit.Test
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** 合成 AAC + 可控上游，仅验证 App 网络层 → 回环 → 实际随包 IJK，不使用任何账号或真歌。 */
class AudioStartDeviceTest {
    @Test fun nativeIjkPreparesAndAdvancesWithAudioOnlyRelay() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val media = instrumentation.context.assets.open("fixture_audio_start.m4a").use { it.readBytes() }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val range = Regex("bytes=(\\d+)-(\\d+)").matchEntire(req.header("Range").orEmpty())
            val start = range?.groupValues?.get(1)?.toInt()
            val end = range?.groupValues?.get(2)?.toInt()
            val ok = start != null && end != null && start in media.indices && end in start until media.size
            val builder = Response.Builder().protocol(Protocol.HTTP_1_1).request(req)
            if (!ok) builder.code(416).message("Range Not Satisfiable").body(ResponseBody.create(null, byteArrayOf())).build()
            else builder.code(206).message("Partial Content")
                .header("Content-Range", "bytes $start-$end/${media.size}")
                .body(ResponseBody.create(MediaType.parse("audio/mp4"), media.copyOfRange(start!!, end!! + 1))).build()
        }.build()
        AudioPlaybackSource { url, cookies ->
            DashPlaybackProxy(emptyList(), listOf(url), 0, cookies, client = client)
        }.use { source ->
            val url = source.open("https://test.invalid/fixture.m4a", false) { null }
            val result = AtomicReference("")
            val done = CountDownLatch(1)
            val mp = AtomicReference<IjkMediaPlayer>()
            try {
                instrumentation.runOnMainSync {
                    assertTrue(IjkNativeLibs.ensureLoaded(instrumentation.targetContext))
                    val p = IjkMediaPlayer()
                    mp.set(p)
                    IjkAudioOptions.applyTo(p, false)
                    p.setOnPreparedListener { it.start() }
                    p.setOnCompletionListener { result.set("播完"); done.countDown() }
                    p.setOnErrorListener { _, what, extra ->
                        result.set("错误码 $what/$extra"); done.countDown(); true
                    }
                    p.dataSource = url
                    p.prepareAsync()
                }
                assertTrue("未收到真实 IJK 的播放结果", done.await(25, TimeUnit.SECONDS))
                assertEquals("播完", result.get())
            } finally {
                instrumentation.runOnMainSync { mp.get()?.release() }
            }
        }
    }
}
