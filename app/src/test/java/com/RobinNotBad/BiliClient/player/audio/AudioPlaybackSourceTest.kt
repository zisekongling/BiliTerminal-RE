package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.player.DashPlaybackProxy
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.Collections

class AudioPlaybackSourceTest {
    @Test fun relayOpenFailureProducesNoAddressOrCookieInDiagnostic() {
        val src = AudioPlaybackSource { url, cookie ->
            throw IOException("open $url; Cookie: $cookie")
        }
        src.use {
            val error = assertThrows(IOException::class.java) {
                it.open("https://unit.invalid/signed-path?fixture=opaque", false) { "fake-session" }
            }
            assertEquals("IO", AudioSourceFailure.from(error).name)
        }
    }

    // 用内存响应代替上游，不连 B 站；IJK 将看到的本地 HTTP 地址仍通过真实套接字读取。
    private val media = ByteArray(2048) { (it % 251).toByte() }
    private val requests = Collections.synchronizedList(mutableListOf<okhttp3.Request>())
    private fun source(status: Int = 206) = AudioPlaybackSource { url, cookies ->
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val req = chain.request()
            requests.add(req)
            val span = req.header("Range")!!.removePrefix("bytes=").split("-")
            val start = span[0].toInt()
            val end = minOf(span[1].ifEmpty { media.lastIndex.toString() }.toLong(), media.lastIndex.toLong()).toInt()
            Response.Builder().protocol(Protocol.HTTP_1_1).request(req).code(status).message("fixture")
                .header("Content-Range", "bytes $start-$end/${media.size}")
                .body(ResponseBody.create(MediaType.parse("audio/mp4"), media.copyOfRange(start, end + 1)))
                .build()
        }.build()
        DashPlaybackProxy(emptyList(), listOf(url), 0L, cookies, client = client)
    }

    private fun conn(local: String) =
        (URL(local).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 6000
        }

    @Test fun onlineStartsAndSeeksThroughLoopbackOnly() {
        source().use { relay ->
            val local = relay.open("https://cdn.bilivideo.com/a.m4a?ticket=test-only", false) { "testSession=fake" }
            assertEquals("127.0.0.1", URL(local).host)
            assertFalse(local.contains("ticket"))
            val c = conn(local)
            try {
                assertEquals(200, c.responseCode)
                assertArrayEquals(media, c.inputStream.use { it.readBytes() })
            } finally { c.disconnect() }
            val seek = conn(local)
            try {
                seek.setRequestProperty("Range", "bytes=12-20")
                assertEquals(206, seek.responseCode)
                assertEquals("bytes 12-20/2048", seek.getHeaderField("Content-Range"))
                assertArrayEquals(media.copyOfRange(12, 21), seek.inputStream.use { it.readBytes() })
            } finally { seek.disconnect() }
            assertTrue(requests.all { it.url().isHttps && it.url().host() == "cdn.bilivideo.com" })
        }
    }

    @Test fun otherHostGetsNoCookieAndDeniedResponseCannotPlay() {
        source(403).use { relay ->
            val local = relay.open("https://media.example/a.m4a", false) { "testSession=fake" }
            val c = conn(local)
            try { assertEquals(502, c.responseCode) } finally { c.disconnect() }
            assertTrue(requests.isNotEmpty())
            assertTrue(requests.all { it.url().isHttps && it.header("Cookie") == null })
        }
    }

    @Test fun switchingToLocalClosesOldRelayWithoutReadingCookies() {
        source().use { relay ->
            val local = relay.open("http://cdn.bilivideo.com/a.m4a", false) { null }
            val file = "/cache/audio/song.m4a"
            assertEquals(file, relay.open(file, true) { error("本地曲目不需要登录态") })
            try {
                conn(local).apply { useCaches = false }.inputStream.use { it.read() }
                fail("换歌后上一条线路还没关闭")
            } catch (_: IOException) { }
        }
    }

    @Test fun badNetworkSourceDoesNotCreateARelayOrReadCookies() {
        source().use { relay ->
            try { relay.open("file:///tmp/a.m4a", false) { error("无效地址不应读取登录态") }; fail() }
            catch (_: IOException) { }
            assertTrue(requests.isEmpty())
        }
    }
}
