package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.model.DashAudioStream
import com.RobinNotBad.BiliClient.model.DashData
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class DownloadAudioSelectionTest {
    private fun track(id: Int, url: String, vararg backups: String, codec: String = "mp4a", rate: Long = 100) =
        DashAudioStream().also {
            it.id = id; it.baseUrl = url; it.backupUrl = backups.toList()
            it.codecs = codec; it.bandwidth = rate
        }
    private fun data(vararg tracks: DashAudioStream) = DashData().also { it.audioStreams = tracks.toList() }

    @Test fun 排队时选择的音轨刷新后仍取同轨新主备地址() {
        val old = track(30232, "https://old.test/a?expires=1")
        val chosen = track(30232, "https://new.test/b", "https://backup.test/c", "https://new.test/b")
        val higher = track(30280, "https://new.test/high", rate = 200)
        val otherCodec = track(30232, "https://new.test/other-codec", codec = "ec-3")
        val key = DownloadAudioSelection.reference(old)
        val result = DownloadAudioSelection.resolve(key, data(higher, otherCodec, chosen))!!
        assertEquals(listOf(chosen.baseUrl, chosen.backupUrl.first()), result.urls)
        assertEquals(key, result.identity)
    }

    @Test fun 旧队列只用旧地址识别轨道而不会请求过期签名() {
        val chosen = track(30232, "https://a.test/audio/file.m4s?expires=9", "https://b.test/audio/file.m4s")
        val high = track(30280, "https://a.test/high.m4s", rate = 300)
        val d = data(high, chosen)
        val result = DownloadAudioSelection.resolve("https://old.test/audio/file.m4s?expires=1", d)!!
        assertEquals(listOf(chosen.baseUrl, chosen.backupUrl.first()), result.urls)
        // 老入口只记录“自动最佳”的当时地址；实在认不回路径时也不复用这个过期 URL。
        assertEquals(listOf(high.baseUrl), DownloadAudioSelection.resolve("https://old.test/gone", d)!!.urls)
        assertEquals(listOf(high.baseUrl), DownloadAudioSelection.resolve("", d)!!.urls)
    }

    @Test fun 过期地址永不访问当新主线故障时从同轨备线获取字节() {
        val server = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
        val pool = Executors.newSingleThreadExecutor()
        try {
            val base = "http://127.0.0.1:${server.localPort}"
            val seen = pool.submit(Callable {
                val paths = mutableListOf<String>()
                repeat(2) {
                    server.accept().use { socket ->
                        socket.soTimeout = 3000
                        val reader = socket.getInputStream().bufferedReader()
                        val path = reader.readLine().split(" ")[1]
                        paths += path
                        while (!reader.readLine().isNullOrEmpty()) { }
                        val status = when (path) {
                            "/new" -> "503 Service Unavailable"
                            "/backup" -> "200 OK"
                            else -> "403 Forbidden"
                        }
                        socket.getOutputStream().write(("HTTP/1.1 $status\r\nConnection: close\r\n" +
                                "Content-Length: 3\r\n\r\nABC").toByteArray())
                    }
                }
                paths
            })
            val old = track(30232, "$base/expired")
            val fresh = track(30232, "$base/new", "$base/backup")
            val selected = DownloadAudioSelection.resolve(DownloadAudioSelection.reference(old), data(fresh))!!
            val bytes = selected.urls.firstNotNullOfOrNull { candidate ->
                val conn = URL(candidate).openConnection(Proxy.NO_PROXY) as HttpURLConnection
                try {
                    conn.connectTimeout = 3000; conn.readTimeout = 3000
                    if (conn.responseCode == 200) conn.inputStream.use { it.readBytes() } else null
                } finally { conn.disconnect() }
            }
            assertArrayEquals("ABC".toByteArray(), bytes)
            assertEquals(listOf("/new", "/backup"), seen.get(4, TimeUnit.SECONDS))
        } finally { server.close(); pool.shutdownNow() }
    }

    @Test fun 同质量不同编码或音轨消失不会错误拼接() {
        val old = track(30232, "https://a.test/A")
        val changed = track(30232, "https://a.test/B", codec = "ec-3")
        assertNull(DownloadAudioSelection.resolve(DownloadAudioSelection.reference(old), data(changed)))
        assertNotEquals(DownloadAudioSelection.reference(old), DownloadAudioSelection.reference(changed))
        assertNull(DownloadAudioSelection.resolve("", data()))
        assertNull(DownloadAudioSelection.resolve("https://old.test/gone", null))
        assertNull(DownloadAudioSelection.resolve("", data(track(30232, ""))))
        assertNull(DownloadAudioSelection.resolve("", data(track(0, "https://a.test/x")))!!.identity)
    }

    @Test fun 只有备用地址和杜比或无损音轨也能识别() {
        val dolby = track(30250, "", "https://a.test/dolby", codec = "ec-3")
        val flac = track(30251, "", "https://a.test/flac", codec = "flac")
        val d = data().also { it.dolbyAudio = dolby; it.flacAudio = flac }
        for (t in listOf(dolby, flac)) {
            assertEquals(t.backupUrl, DownloadAudioSelection.resolve(DownloadAudioSelection.reference(t), d)!!.urls)
        }
    }
}
