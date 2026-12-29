package com.RobinNotBad.BiliClient.player

import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** 不连真实直播或账号：在 IJK 同样的回环 HTTP 入口上验证直播 GET、跳转与关闭。 */
class LiveFlvRelayTest {
    private val origin = "https://a.bilivideo.com/live/test.flv?signed=fixture"
    private val bytes = "FLV\u0001\u0005\u0000\u0000\u0000\u0009media-fixture".toByteArray()
    private val requests = Collections.synchronizedList(mutableListOf<Request>())

    private fun response(request: Request, code: Int, data: ByteArray, location: String? = null): Response {
        val body = object : ResponseBody() {
            private val buffer = Buffer().write(data)
            override fun contentType(): MediaType? = MediaType.parse("application/octet-stream")
            override fun contentLength(): Long = -1
            override fun source(): BufferedSource = buffer
        }
        val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message("fixture").body(body)
        location?.let { builder.header("Location", it) }
        return builder.build()
    }

    private fun client(handler: (Request) -> Response): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).addInterceptor { chain ->
            val req = chain.request()
            requests += req
            handler(req)
        }.build()

    private fun proxy(client: OkHttpClient, url: String = origin, live: Boolean = true) =
        DashPlaybackProxy(listOf(url), emptyList(), 0, "fixture=1", muxed = !live, client = client, liveFlv = live)

    private fun <T> withConnection(url: String, range: String? = null, action: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        connection.connectTimeout = 2000
        connection.readTimeout = 4000
        range?.let { connection.setRequestProperty("Range", it) }
        return try { action(connection) } finally { connection.disconnect() }
    }

    @Test fun onlyExactOfficialHttpsFlvUsesLiveRelay() {
        assertTrue(canRelayLiveFlv(origin))
        assertTrue(canRelayLiveFlv("https://b.bilivideo.com:443/live/ABC.FLV?fixture"))
        for (url in listOf("http://a.bilivideo.com/test.flv", "https://a.bilivideo.com/test.m3u8?file=.flv",
            "https://a.bilivideo.com:8443/test.flv", "https://a.bilivideo.com.example.org/test.flv",
            "https://evilbilivideo.com/test.flv", "https://user@a.bilivideo.com/test.flv",
            "https://www.bilibili.com/test.flv", "file:///test.flv", "https://127.0.0.1/test.flv")) {
            assertFalse(url, canRelayLiveFlv(url))
        }
    }

    @Test fun noStaticRangeProbeAndUnknownLengthFlvStreamsThroughLoopback() {
        val http = client { req -> response(req, if (req.header("Range") == null) 200 else 403, bytes) }
        // 点播代理会用 Range 探测长度，不能直接套这条实时源。
        proxy(http, live = false).use { old -> withConnection(old.url(), "bytes=0-") { assertEquals(502, it.responseCode) } }
        assertTrue(requests.any { it.header("Range")?.startsWith("bytes=0-") == true })
        requests.clear()
        proxy(http).use { live ->
            val local = live.url()
            assertEquals("127.0.0.1", URL(local).host)
            assertTrue(local.endsWith("/video.flv"))
            assertFalse(local.contains("signed"))
            withConnection(local, "bytes=0-") { c ->
                assertEquals(200, c.responseCode)
                assertNull(c.getHeaderField("Content-Length"))
                assertEquals("none", c.getHeaderField("Accept-Ranges"))
                assertArrayEquals(bytes, c.inputStream.use { it.readBytes() })
            }
            assertEquals(1, requests.size)
            assertEquals(origin, requests.single().url().toString())
            assertNull(requests.single().header("Range"))
            assertEquals("fixture=1", requests.single().header("Cookie"))
            assertEquals(PlayerRequestPolicy.BILIBILI_REFERER, requests.single().header("Referer"))
            withConnection(local, "bytes=1-") { assertEquals(416, it.responseCode) }
            assertEquals(1, requests.size)
        }
    }

    @Test fun allowedHttpsRedirectRechecksEachHopWithoutRewritingSignature() {
        val next = "https://b.bilivideo.com/live/next?signed=other"
        val http = client { req -> if (req.url().host() == "a.bilivideo.com") response(req, 302, byteArrayOf(), next)
            else response(req, 200, bytes) }
        proxy(http).use { live -> withConnection(live.url()) { assertArrayEquals(bytes, it.inputStream.use { i -> i.readBytes() }) } }
        assertEquals(listOf(origin, next), requests.map { it.url().toString() })
        assertTrue(requests.all { it.url().isHttps && it.header("Range") == null })
    }

    @Test fun rejectedRedirectNeverRequestsOutsideOfficialHttpsBoundary() {
        for (location in listOf("http://b.bilivideo.com/next.flv", "https://unknown.example/next.flv",
            "https://b.bilivideo.com:8443/next.flv", "https://www.bilibili.com/next.flv")) {
            requests.clear()
            val http = client { req -> response(req, 302, byteArrayOf(), location) }
            proxy(http).use { live -> withConnection(live.url()) { assertEquals(502, it.responseCode) } }
            assertEquals(location, listOf(origin), requests.map { it.url().toString() })
        }
    }

    @Test fun redirectBudgetRemainsAtMostThreeHops() {
        val http = client { req -> response(req, 302, byteArrayOf(), "https://a.bilivideo.com/next${requests.size}") }
        proxy(http).use { live -> withConnection(live.url()) { assertEquals(502, it.responseCode) } }
        assertEquals(4, requests.size) // 初始请求 + 允许的三跳
    }

    @Test fun nonFlvSuccessBodyAndPartialResponseNotAdvertisedAsLive() {
        for ((code, data) in listOf(200 to "<html>bad</html>".toByteArray(), 200 to "#EXTM3U".toByteArray(), 206 to bytes)) {
            val http = client { req -> response(req, code, data) }
            proxy(http).use { live -> withConnection(live.url()) { assertEquals(502, it.responseCode) } }
        }
    }

    @Test fun closeStopsListenerAndCancelsActiveLiveUpstream(): Unit = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { fixture ->
        val closed = FutureTask(Callable {
            fixture.accept().use { socket ->
                socket.soTimeout = 5000
                val lines = socket.getInputStream().bufferedReader()
                check(lines.readLine()?.startsWith("GET ") == true)
                while (!lines.readLine().isNullOrEmpty()) { }
                val out = socket.getOutputStream()
                out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(bytes)
                out.flush()
                // 不主动结束长流；等待代理 close 取消在读的上游 Call。
                lines.read()
            }
        })
        Thread(closed, "live-fixture").apply { isDaemon = true }.start()
        // 测试专用拦截器改写到离线本地源；生产客户端始终使用验证后的原 HTTPS 地址。
        val http = OkHttpClient.Builder().readTimeout(10, TimeUnit.SECONDS).addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().url("http://127.0.0.1:${fixture.localPort}/live").build())
        }.build()
        val live = proxy(http)
        val local = live.url()
        try {
            withConnection(local) { c ->
                assertEquals(200, c.responseCode)
                assertEquals('F'.code, c.inputStream.read())
                live.close()
                assertEquals(-1, closed.get(3, TimeUnit.SECONDS))
            }
            try { withConnection(local) { it.responseCode }; fail("旧直播代理仍在监听") } catch (_: IOException) { }
        } finally { live.close(); http.connectionPool().evictAll() }
    }
}
