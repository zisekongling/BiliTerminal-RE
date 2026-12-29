package com.RobinNotBad.BiliClient.player

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.Collections

class NativeVodRelayTest {
    private val bytes = ByteArray(2500) { (it % 251).toByte() }
    private val requests = Collections.synchronizedList(mutableListOf<Request>())
    private var opened = 0

    // 不访问任何真实 CDN；下游使用和播放器相同的回环端点，真正读取字节。
    private fun owner(denied: Boolean = false, deniedHost: String? = null) = FeedMediaRelay { urls, cookie ->
        opened++
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val span = request.header("Range")!!.removePrefix("bytes=").split("-")
            val lo = span[0].toInt()
            val hi = minOf(span[1].toLong(), bytes.lastIndex.toLong()).toInt()
            val rejected = denied || request.url().host() == deniedHost
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .message("fixture").code(if (rejected) 403 else 206)
                .header("Content-Range", "bytes $lo-$hi/${bytes.size}")
                .body(ResponseBody.create(null, if (rejected) byteArrayOf() else bytes.copyOfRange(lo, hi + 1))).build()
        }.build()
        DashPlaybackProxy(urls, emptyList(), 0L, cookie, muxed = true, client = client)
    }

    private fun read(url: String, range: String? = null): Pair<Int, ByteArray> {
        val c = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        c.connectTimeout = 2000
        c.readTimeout = 6000
        return try {
            if (range != null) c.setRequestProperty("Range", range)
            val status = c.responseCode
            status to (if (status in 200..299) c.inputStream.use { it.readBytes() } else byteArrayOf())
        } finally { c.disconnect() }
    }
    private fun closed(url: String) {
        try { read(url); fail("旧转发器仍在监听") } catch (_: IOException) {}
    }

    @Test fun ordinaryAndAudioOnlyModesKeepDistinctFallbackRules() {
        assertEquals(MuxedRoute.RELAY_WITH_FALLBACK, muxedRoute(true, false, false))
        assertEquals(MuxedRoute.DIRECT, muxedRoute(true, false, true))
        assertEquals(MuxedRoute.RELAY_ONLY, muxedRoute(true, true, false))
        assertEquals(MuxedRoute.RELAY_ONLY, muxedRoute(true, true, true))
    }
    @Test fun localLiveAndThirdPartyDoNotEnterNativeVodRelay() {
        assertTrue(nativeVodEligible(true, false, false, false, false, 1, 2))
        val excluded = listOf(
            nativeVodEligible(false,false,false,false,false,1,2),
            nativeVodEligible(true,true,false,false,false,1,2),
            nativeVodEligible(true,false,true,false,false,1,2),
            nativeVodEligible(true,false,false,true,false,1,2),
            nativeVodEligible(true,false,false,false,true,1,2),
            nativeVodEligible(true,false,false,false,false,0,0))
        for (eligible in excluded) {
            assertFalse(eligible)
            assertEquals(MuxedRoute.DIRECT, muxedRoute(eligible, true, false))
        }
    }
    @Test fun fullStartAndSeekUseLoopbackWithoutLeakingOrigin() {
        owner().use { r ->
            val local = r.open("http://cdn.bilivideo.com/video.mp4?fixture=signed", "fixture=1")
            assertEquals("127.0.0.1", URL(local).host)
            assertFalse(local.contains("signed"))
            assertArrayEquals(bytes, read(local).second)
            val (status, data) = read(local, "bytes=111-150")
            assertEquals(206, status)
            assertArrayEquals(bytes.copyOfRange(111,151), data)
            assertTrue(requests.all { it.url().isHttps && it.header("Cookie") == "fixture=1" })
        }
    }
    @Test fun switchAndRecycleReleaseOldConnectionsAndInvalidateLatePreparation() {
        val r = owner()
        val oldGeneration = r.generation
        r.advance()
        assertNotEquals(r.generation, oldGeneration)
        assertEquals(0, opened) // 预取和换档本身不创建回环端点。
        val old = r.open("https://cdn.bilivideo.com/one.mp4", null)
        val next = r.open("https://cdn.bilivideo.com/two.mp4", null)
        assertNotEquals(old, next)
        closed(old)
        val beforeRecycle = r.generation
        r.close()
        assertNotEquals(beforeRecycle, r.generation)
        closed(next)
        assertTrue(requests.isEmpty())
    }
    @Test fun shortVideoRelayReadsTheSameFileFromBackupAfterPrimary403() {
        owner(deniedHost = "main.bilivideo.com").use { relay ->
            val local = relay.open(listOf("https://main.bilivideo.com/v.mp4",
                "https://backup.bilivideo.com/v.mp4"), null)
            assertArrayEquals(bytes, read(local).second)
            val (status, data) = read(local, "bytes=111-150")
            assertEquals(206, status)
            assertArrayEquals(bytes.copyOfRange(111,151), data)
            assertTrue(requests.any { it.url().host() == "main.bilivideo.com" })
            assertTrue(requests.any { it.url().host() == "backup.bilivideo.com" })
        }
    }
    @Test fun deniedOriginIsNotRetriedInCleartextAndGetsNoExternalCookie() {
        owner(true).use { r ->
            val local = r.open("//edge.example/movie.mp4", "fixture=1")
            assertEquals(502, read(local).first)
            assertTrue(requests.isNotEmpty())
            assertTrue(requests.all { it.url().isHttps && it.header("Cookie") == null })
        }
    }
    @Test fun nonNetworkSourcesCannotBeOpenedByFeedRelay() {
        owner().use { r ->
            for (u in listOf("file:///cache/movie.mp4", "content://media/a", "/cache/video.mp4", "")) {
                try { r.open(u, null); fail("非网络地址不应转发") } catch (_: IOException) {}
            }
            assertEquals(0, opened)
        }
    }
}
