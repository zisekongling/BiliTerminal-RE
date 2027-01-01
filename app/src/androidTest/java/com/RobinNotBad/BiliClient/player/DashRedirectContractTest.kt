package com.RobinNotBad.BiliClient.player

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.net.URL

/**
 * 回环代理的上游重定向契约：CDN 302 跳转是线上反馈 #911 / #889 里最常见的现场
 * （`ijk-proxy>video HTTP 302` 之后播放器 -10000）。
 * 只接受跳往 B 站自有域名的 https 302，并跟随它取回字节；跨到外域必须拒绝。
 */
class DashRedirectContractTest {
    private class FakeCdn(private val redirectLocation: String) {
        val media = ByteArray(4096) { (it * 17 + it / 256).toByte() }
        val requestedHosts: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        private val originHost = "upos-sz-mirrorhw.bilivideo.com"
        private val targetHost = java.net.URI(redirectLocation).host

        val client: OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val request = chain.request()
                val host = request.url.host
                requestedHosts.add(host)
                val builder = Response.Builder().protocol(Protocol.HTTP_1_1).request(request)
                return@addInterceptor when (host) {
                    originHost -> builder.code(302).message("Found")
                        .header("Location", redirectLocation)
                        .header("Content-Length", "0")
                        .body(ResponseBody.create(null, ByteArray(0))).build()
                    targetHost -> serveRange(builder, request.header("Range"))
                    else -> builder.code(403).message("Forbidden")
                        .header("Content-Length", "0")
                        .body(ResponseBody.create(null, ByteArray(0))).build()
                }
            }.build()

        private fun serveRange(builder: Response.Builder, range: String?): Response {
            val match = range?.let { Regex("bytes=([0-9]+)-([0-9]*)").matchEntire(it) }
            if (match == null) {
                builder.code(200).message("OK").header("Content-Length", media.size.toString())
                return builder.body(ResponseBody.create(null, media)).build()
            }
            val lo = match.groupValues[1].toLong()
            val requestedHi = match.groupValues[2].toLongOrNull() ?: (media.size - 1L)
            val hi = minOf(requestedHi, media.size - 1L)
            if (lo > hi) {
                builder.code(416).message("Range Not Satisfiable")
                    .header("Content-Range", "bytes */${media.size}")
                    .header("Content-Length", "0")
                    .body(ResponseBody.create(null, ByteArray(0)))
                return builder.build()
            }
            val body = media.copyOfRange(lo.toInt(), hi.toInt() + 1)
            builder.code(206).message("Partial Content")
                .header("Content-Range", "bytes $lo-$hi/${media.size}")
                .header("Content-Length", body.size.toString())
            return builder.body(ResponseBody.create(null, body)).build()
        }
    }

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

    @Test fun redirectToBilibiliCdnIsFollowedAndServesBytes() {
        val cdn = FakeCdn("https://xy111x2x3x4xy.mcdn.bilivideo.cn/video.mp4")
        DashPlaybackProxy(listOf("https://upos-sz-mirrorhw.bilivideo.com/video.mp4"), emptyList(),
            0, null, muxed = true, client = cdn.client).use { proxy ->
            val (code, bytes) = get(proxy.url())
            assertEquals("B 站自有 CDN 的 https 302 应当被跟随", 200, code)
            assertArrayEquals(cdn.media, bytes)
            assertTrue("应跟随到 mcdn 跳转目标", cdn.requestedHosts.contains("xy111x2x3x4xy.mcdn.bilivideo.cn"))
        }
    }

    @Test fun redirectToForeignHostIsRejected() {
        val cdn = FakeCdn("https://evil.example/steal.mp4")
        DashPlaybackProxy(listOf("https://upos-sz-mirrorhw.bilivideo.com/video.mp4"), emptyList(),
            0, null, muxed = true, client = cdn.client).use { proxy ->
            val (code, _) = get(proxy.url())
            assertEquals("跳往外域的 302 必须拒绝", 502, code)
            assertFalse("不得请求外域", cdn.requestedHosts.contains("evil.example"))
        }
    }
}
