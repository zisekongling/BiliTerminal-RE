package com.RobinNotBad.BiliClient.uitest

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.activity.player.handlePlayerError
import com.RobinNotBad.BiliClient.player.PlayerErrorPolicy
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** 只在隔离测试机重放 IJK 错误；拦截测试房间的 API、只给回环候选，不接真实账号或直播。 */
class LiveErrorRetryDeviceTest {
    @Test fun ioErrorGuideRetriesWithOriginalLiveQuality() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cleanTestDevice") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val requests = CopyOnWriteArrayList<Pair<String?, String?>>()
        val newUrl = "http://127.0.0.1:9/new.flv"
        val reply = """{"code":0,"data":{"room_id":803,"uid":0,"playurl_info":{"playurl":{"stream":[
            {"protocol_name":"http_stream","format":[{"format_name":"flv","codec":[
            {"codec_name":"avc","current_qn":150,"base_url":"/new.flv","url_info":[{"host":"http://127.0.0.1:9"}]}
            ]}]}]}}}}"""
        val field = NetWorkUtil::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val previous = NetWorkUtil.getOkHttpInstance()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            if (req.url().encodedPath() != "/xlive/web-room/v2/index/getRoomPlayInfo")
                throw IOException("未配置的离线测试请求")
            requests += req.url().queryParameter("room_id") to req.url().queryParameter("qn")
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(ResponseBody.create(MediaType.parse("application/json"), reply)).build()
        }.build()
        val fixture = File.createTempFile("live-error-guide", ".mp4", ctx.cacheDir)
        try {
            field.set(null, client)
            inst.context.assets.open("seek_colors.mp4").use { src -> fixture.outputStream().use { src.copyTo(it) } }
            val intent = Intent(ctx, PlayerActivity::class.java)
                .putExtra("url", fixture.path).putExtra("external_read_only", true).putExtra("title", "重试回归")
                .putExtra("requestedQuality", 150)
                .putExtra("live_route_profile", arrayOf("150", "avc", "-1", "-1", ""))
            ActivityScenario.launch<PlayerActivity>(intent).use { scene ->
                await("本地夹具未就绪") {
                    var ready = false
                    scene.onActivity { ready = it.isPrepared }
                    ready
                }
                scene.onActivity { a ->
                    a.isOnlineVideo = true
                    a.isLiveMode = true
                    a.aid = 803L
                    a.video_url = "http://127.0.0.1:9/old.flv"
                    a.autoRetryUsed = PlayerErrorPolicy.MAX_AUTO_RETRY
                    a.handlePlayerError(-10000, -5)
                }
                val message = ctx.getString(R.string.player_port_err_msg_network)
                val retry = ctx.getString(R.string.player_port_err_action_retry)
                await("未显示 I/O 错误说明") {
                    inst.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(message)
                        ?.any { it.text?.contains(message) == true } == true
                }
                await("真实错误弹窗没有可点的重试") {
                    val entry = inst.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(retry)
                        ?.firstOrNull { it.text?.toString() == retry }
                    var node = entry
                    while (node != null && !node.isClickable) node = node.parent
                    node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                }
                await("未采用接口重取的新线路") {
                    var url: String? = null
                    scene.onActivity { url = it.video_url }
                    url == newUrl
                }
                assertEquals("803" to "150", requests.first())
            }
        } finally {
            field.set(null, previous)
            fixture.delete()
        }
    }

    private inline fun await(message: String, predicate: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 45000
        do {
            if (predicate()) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < end)
        throw AssertionError(message)
    }
}
