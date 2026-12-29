package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.player.DashPlaybackProxy
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.Collections

/** 通过真实播放器与 IJK 播离线生成的 FLV，确认生产入口采用回环且退出页释放监听。 */
class LiveFlvRelayDeviceTest {
    @Test fun livePlayerUsesNonRangeFlvRelayAndClosesItOnExit() {
        val inst = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val ctx = inst.targetContext
        val data = inst.context.assets.open("fixture_live_flv_silent.flv").use { it.readBytes() }
        val origin = "https://fixture-live-does-not-exist.bilivideo.com/offline.flv?signed=fixture"
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val media = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val req = chain.request()
            requests += req
            check(req.url().toString() == origin)
            // 模拟直播源拒绝 Range；不会接真实 CDN 或账号。
            val accepted = req.header("Range") == null
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("fixture")
                .code(if (accepted) 200 else 403).body(ResponseBody.create(MediaType.parse("video/x-flv"),
                    if (accepted) data else byteArrayOf())).build()
        }.build()
        val field = DashPlaybackProxy::class.java.getDeclaredField("sharedMediaClientField").apply { isAccessible = true }
        val previous = field.get(null)
        val apiField = NetWorkUtil::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val previousApi = NetWorkUtil.getOkHttpInstance()
        var local: String? = null
        try {
            field.set(null, media)
            apiField.set(null, OkHttpClient.Builder().addInterceptor { throw IOException("离线设备测试禁用 API 请求") }.build())
            // aid=0 禁止实际直播弹幕连接，也不涉及真实账户与房间。
            val intent = Intent(ctx, PlayerActivity::class.java).putExtra("url", origin)
                .putExtra("title", "离线直播回环测试").putExtra("live_mode", true)
                .putExtra("requestedQuality", 80).putExtra("aid", 0L).putExtra("mid", 0L)
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                val end = SystemClock.uptimeMillis() + 45000
                var prepared = false
                do {
                    scene.onActivity { player ->
                        local = player.ijkPlayer?.dataSource
                        prepared = player.isPrepared
                    }
                    if (prepared && local?.startsWith("http://127.0.0.1:") == true) break
                    SystemClock.sleep(100)
                } while (SystemClock.uptimeMillis() < end)
                assertTrue("IJK 未完成 FLV 准备", prepared)
                assertTrue("玩家入口没有接回环", local?.startsWith("http://127.0.0.1:") == true)
                assertTrue(local?.endsWith("/video.flv") == true)
                assertFalse(local!!.contains("signed"))
                assertTrue(requests.isNotEmpty())
                assertTrue(requests.all { it.url().toString() == origin && it.header("Range") == null })
            }
            val connection = URL(local!!).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            connection.connectTimeout = 1500
            connection.readTimeout = 1500
            try {
                connection.responseCode
                fail("播放器退出后直播回环仍在监听")
            } catch (_: IOException) { } finally { connection.disconnect() }
        } finally {
            field.set(null, previous)
            apiField.set(null, previousApi)
            media.connectionPool().evictAll()
        }
    }
}
