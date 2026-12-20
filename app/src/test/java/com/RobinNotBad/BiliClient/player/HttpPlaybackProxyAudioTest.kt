package com.RobinNotBad.BiliClient.player

import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** 音频在线流的回环转发：验证 Range、请求头与音频扩展名不会在本地跳丢失。 */
class HttpPlaybackProxyAudioTest {
    @Test
    fun forwardsAudioRangeAndCallerHeadersThroughLoopback() {
        val payload = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x00, 0x00, 0x00)
        val origin = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val upstreamRequest = CompletableFuture<String>()
        val worker = thread(isDaemon = true, name = "audio-proxy-test-origin") {
            origin.accept().use { socket ->
                val input = socket.getInputStream().bufferedReader(StandardCharsets.ISO_8859_1)
                val lines = ArrayList<String>()
                while (true) {
                    val line = input.readLine() ?: break
                    lines += line
                    if (line.isEmpty()) break
                }
                upstreamRequest.complete(lines.joinToString("\r\n"))
                val headers = "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Type: audio/mpeg\r\n" +
                        "Content-Length: ${payload.size}\r\n" +
                        "Content-Range: bytes 0-${payload.lastIndex}/${payload.size + 16}\r\n" +
                        "Accept-Ranges: bytes\r\n" +
                        "Connection: close\r\n\r\n"
                socket.getOutputStream().apply {
                    write(headers.toByteArray(StandardCharsets.US_ASCII))
                    write(payload)
                    flush()
                }
            }
        }
        val proxy = HttpPlaybackProxy(
            "http://127.0.0.1:${origin.localPort}/play/song.m4a?token=private",
            mapOf(
                "User-Agent" to "BiliTerminal AudioTest",
                "Referer" to "https://www.bilibili.com/audio/",
                "Cookie" to "SESSDATA=must-not-leak"
            ),
            OkHttpClient()
        )
        try {
            val localUrl = proxy.url()
            assertTrue(localUrl.startsWith("http://127.0.0.1:"))
            assertTrue(localUrl.endsWith("/media.m4a"))
            assertFalse(localUrl.contains("private"))

            val connection = URL(localUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 3_000
            connection.readTimeout = 5_000
            connection.setRequestProperty("Range", "bytes=0-7")
            try {
                assertEquals(206, connection.responseCode)
                assertEquals("audio/mpeg", connection.contentType)
                assertEquals("bytes 0-7/${payload.size + 16}", connection.getHeaderField("Content-Range"))
                assertArrayEquals(payload, connection.inputStream.readBytes())
            } finally {
                connection.disconnect()
            }

            val seen = upstreamRequest.get(5, TimeUnit.SECONDS)
            assertTrue(seen.startsWith("GET /play/song.m4a?token=private HTTP/1.1"))
            assertTrue(seen.contains("\r\nRange: bytes=0-7\r\n"))
            assertTrue(seen.contains("\r\nUser-Agent: BiliTerminal AudioTest\r\n"))
            assertTrue(seen.contains("\r\nReferer: https://www.bilibili.com/audio/\r\n"))
            assertFalse(seen.contains("SESSDATA"))
            assertFalse(seen.contains("\r\nCookie:"))
        } finally {
            proxy.close()
            origin.close()
            worker.join(3_000)
        }
    }
}
