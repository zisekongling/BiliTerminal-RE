package com.RobinNotBad.BiliClient.player

import org.junit.Assert.*
import org.junit.Test
import java.io.Closeable
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.io.ByteArrayOutputStream

/** FFmpeg opens with no Range or bytes=N-. This origin accepts only closed ranges inside its file. */
class VodLoopbackRangeTest {
    private class Origin(private val ignoreRange: Boolean = false, size: Int = 3079) : Closeable {
        val media = ByteArray(size) { (it * 17 + it / 256).toByte() }
        val ranges: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val url = "https://fixture.invalid/sample.mp4"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range").orEmpty()
            ranges.add(range)
            val m = Regex("bytes=([0-9]+)-([0-9]+)").matchEntire(range)
            val lo = m?.groupValues?.get(1)?.toInt() ?: -1
            val hi = m?.groupValues?.get(2)?.toInt() ?: -1
            val builder = Response.Builder().protocol(Protocol.HTTP_1_1).request(request)
            val body = when {
                ignoreRange -> { builder.code(200).message("OK"); media }
                lo < 0 || hi !in lo until media.size -> { builder.code(403).message("Forbidden"); byteArrayOf() }
                else -> {
                    builder.code(206).message("Partial Content").header("Content-Range", "bytes $lo-$hi/${media.size}")
                    media.copyOfRange(lo, hi + 1)
                }
            }
            builder.header("Content-Length", body.size.toString()).body(ResponseBody.create(null, body)).build()
        }.build()
        override fun close() { client.dispatcher().cancelAll() }
    }

    // IJK speaks ordinary HTTP directly on the loopback socket. Do likewise without
    // weakening the application's cleartext policy for Android platform HTTP clients.
    private fun get(address: String, range: String? = null): Pair<Int, ByteArray> {
        val url = URL(address)
        return Socket(url.host, url.port).use { socket ->
            socket.soTimeout = 5000
            val out = socket.getOutputStream()
            val headers = "GET ${url.file} HTTP/1.1\r\nHost: 127.0.0.1\r\n" +
                    (range?.let { "Range: $it\r\n" } ?: "") + "Connection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.US_ASCII))
            val input = socket.getInputStream().buffered()
            fun line(): String {
                val result = ByteArrayOutputStream()
                while (true) {
                    val ch = input.read()
                    if (ch < 0 || ch == 10) return result.toString("US-ASCII").trimEnd('\r')
                    result.write(ch)
                }
            }
            val code = line().split(" ")[1].toInt()
            while (line().isNotEmpty()) { /* consume headers before reading the binary body */ }
            code to input.readBytes()
        }
    }

    @Test fun muxedFullFileAndBothSeekFormsRemainByteExact() = Origin().use { origin ->
        val direct = okhttp3.Request.Builder().url(origin.url).header("Range", "bytes=0-").build()
        origin.client.newCall(direct).execute().use { assertEquals(403, it.code()) } // old direct native path
        DashPlaybackProxy(listOf(origin.url), emptyList(), 0, null, muxed = true, client = origin.client).use { p ->
            val full = get(p.url())
            assertEquals(200, full.first)
            assertArrayEquals(origin.media, full.second)
            val seek = get(p.url(), "bytes=101-")
            assertEquals(206, seek.first)
            assertArrayEquals(origin.media.copyOfRange(101, origin.media.size), seek.second)
            assertArrayEquals(origin.media.copyOfRange(41, 81), get(p.url(), "bytes=41-80").second)
            assertEquals(416, get(p.url(), "bytes=${origin.media.size}-").first)
            assertEquals(416, get(p.url(), "bytes=100-50").first)
            assertEquals(listOf("bytes=0-", "bytes=0-0", "bytes=0-3078", "bytes=101-3078", "bytes=41-80"), origin.ranges.toList())
        }
    }

    @Test fun dashManifestServesBothMediaFilesWithoutForwardingOpenRanges() = Origin().use { origin ->
        DashPlaybackProxy(listOf(origin.url + "?video"), listOf(origin.url + "?audio"), 3000, null, client = origin.client).use { p ->
            val base = p.url().substringBeforeLast('/') + "/"
            val manifest = get(p.url()).second.toString(Charsets.UTF_8)
            for (resource in listOf("video.mp4", "audio.m4a")) {
                assertTrue(manifest.contains(base + resource))
                assertArrayEquals(origin.media.copyOfRange(0, 1), get(base + resource, "bytes=0-0").second)
                assertArrayEquals(origin.media.copyOfRange(70, origin.media.size), get(base + resource, "bytes=70-").second)
            }
            val expected = listOf("bytes=0-0", "bytes=0-0", "bytes=70-3078")
            assertEquals(expected + expected, origin.ranges.toList())
        }
    }

    @Test fun compatibilityWindowsReuseBothHeadersAcrossSeeks() = Origin(size = 32 * 1024).use { origin ->
        java.nio.ByteBuffer.wrap(origin.media).apply {
            putInt(8).putInt(0x66747970)
            putInt(8).putInt(0x6d6f6f76)
            putInt(56).putInt(0x73696478)
            putInt(0).putInt(1).putInt(1000).putInt(0).putInt(0)
            putInt(2).putInt(100).putInt(1200).putInt(0)
            putInt(70).putInt(800).putInt(0)
        }
        val urls = listOf(origin.url)
        fun checkWindow(proxy: DashPlaybackProxy, expectedStart: Long) {
            val base = proxy.url(compat = true).substringBeforeLast('/')
            for (track in listOf("audio", "video")) {
                val playlist = get("$base/$track.m3u8")
                assertEquals(200, playlist.first)
                assertTrue(playlist.second.toString(Charsets.UTF_8).contains("#EXT-X-BYTERANGE"))
            }
            assertEquals(expectedStart, proxy.timelineStartMs)
        }
        val headers = DashPlaybackProxy(urls, urls, 2000, null, client = origin.client).use {
            checkWindow(it, 0L)
            it.snapshot()
        }
        DashPlaybackProxy(urls, urls, 2000, null, headers, client = origin.client, resumeMs = 1400).use {
            checkWindow(it, 1200L)
        }
        assertEquals(listOf("bytes=0-16383", "bytes=0-16383"), origin.ranges.toList())
    }

    @Test fun rangeIgnoringOriginDoesNotShiftSeekedBytes() = Origin(ignoreRange = true).use { origin ->
        DashPlaybackProxy(listOf(origin.url), emptyList(), 0, null, muxed = true, client = origin.client).use { p ->
            val (code, bytes) = get(p.url(), "bytes=255-999")
            assertEquals(206, code)
            assertArrayEquals(origin.media.copyOfRange(255, 1000), bytes)
        }
    }
}
