package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.Proxy
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 真实本机 HTTP 上游 + 真实播放器回环端点；只传合成字节，不依赖外部 CDN。 */
class DashSlowOriginTest {
    @Before
    @After
    fun resetWeakNetworkState() {
        // 代理 pump 会把合成慢速流的吞吐写进全局监控，测试间必须隔离。
        WeakNetworkMonitor.reset()
    }

    private class Origin(val name: String, val mode: String, size: Int = 49152) : Closeable {
        val data = ByteArray(size) { ((it * 37 + it / 257) % 251).toByte() }
        val ranges = CopyOnWriteArrayList<IntRange>()
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val pool = Executors.newCachedThreadPool { r -> Thread(r, "slow-fixture").apply { isDaemon = true } }
        init {
            pool.execute {
                while (!server.isClosed) {
                    val peer = try { server.accept() } catch (_: IOException) { break }
                    try { pool.execute { peer.use(::serve) } }
                    catch (_: java.util.concurrent.RejectedExecutionException) { peer.close(); break }
                }
            }
        }
        private fun serve(peer: Socket) {
            try {
                peer.soTimeout = 3000
                val lines = peer.getInputStream().bufferedReader(Charsets.US_ASCII)
                val range = lines.lineSequence().takeWhile { it.isNotEmpty() }
                    .firstOrNull { it.startsWith("Range:", true) } ?: return
                val (loRaw, hiRaw) = range.substringAfter("bytes=").split('-').map(String::toLong)
                val lo = loRaw.toInt()
                // 真实 CDN 会把超出文件长度的末字节收到 total-1；代理首个请求可能带很大的上界
                val hi = minOf(hiRaw, (data.size - 1).toLong()).toInt()
                ranges.add(lo..hi)
                val out = peer.getOutputStream()
                fun headers(status: String, fields: String) {
                    out.write(("HTTP/1.1 $status\r\nConnection: close\r\n$fields\r\n")
                        .toByteArray(Charsets.US_ASCII))
                }
                // 首包竞速一定由主线胜出；备线只可在后续非零偏移接手。
                if (mode !in setOf("slow", "cut", "stall", "plain") && (lo <= 1 || mode == "refuse")) {
                    headers("503 Unavailable", "Content-Length: 0\r\n")
                    return
                }
                val reportedLo = if (mode == "shift") lo - 1 else lo
                val total = data.size + if (mode == "wrongSize") 1 else 0
                val reportedHi = if (mode == "shortSpan") lo else hi
                headers("206 Partial Content", "Content-Range: bytes $reportedLo-$reportedHi/$total\r\n" +
                    "Content-Length: ${reportedHi - lo + 1}\r\n")
                // 真正停滞：首响应有前缀，续传连一个字节都拿不到。
                if (mode == "stall" && lo > 0) { Thread.sleep(1500); return }
                val stop = if (mode in setOf("cut", "stall") && lo == 0 && hi > 0) 1023 else reportedHi
                var pos = lo
                val step = if (mode == "plain") 65536 else 2048
                while (pos <= stop) {
                    val n = minOf(step, stop - pos + 1)
                    out.write(data, pos, n)
                    out.flush()
                    pos += n
                    if (pos <= stop && (mode == "slow" || (mode == "probeFastThenSlow" && pos - lo >= 8192))) {
                        Thread.sleep(85)
                    }
                }
                if (mode == "stall" && hi > 0) Thread.sleep(1500)
            } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            catch (_: IOException) { /* 正常交接会关闭旧连接 */ }
        }
        val url get() = "http://$name:${server.localPort}/fixture"
        override fun close() { server.close(); pool.shutdownNow() }
    }

    private fun readThrough(primary: Origin, vararg extra: String, cacheDir: File? = null,
                            clientRange: String? = null): ByteArray {
        val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
            .dns { listOf(InetAddress.getByName("127.0.0.1")) }.readTimeout(if (primary.mode == "stall") 400L else 3000L, TimeUnit.MILLISECONDS).build()
        try {
            // 经过短视频实际创建/关闭转发器的入口；唯一替代是测试源仅使用本机 HTTP。
            FeedMediaRelay { urls, cookie ->
                DashPlaybackProxy(urls.map { it.replaceFirst("https://", "http://") }, emptyList(), 0,
                    cookie, muxed = true, client = client, cacheDir = cacheDir)
            }.use { feed ->
                val c = URL(feed.open(listOf(primary.url, *extra), null)).openConnection(Proxy.NO_PROXY) as HttpURLConnection
                c.connectTimeout = 3000
                c.readTimeout = 8000
                c.setRequestProperty("Range", clientRange ?: "bytes=0-${primary.data.lastIndex}")
                try {
                    assertEquals(206, c.responseCode)
                    assertEquals(primary.data.size, c.contentLength)
                    return c.inputStream.use { input -> input.readBytes() }
                } finally { c.disconnect() }
            }
        } finally { client.connectionPool().evictAll() }
    }

    @Test fun slowOnlyHostNeverCutsProgressOrBlacklistsItself() {
        Origin("only.invalid", "slow").use { o ->
            assertArrayEquals(o.data, readThrough(o))
            // 首次请求即取正式数据，不再先发 0-0 探测再关连接重连
            assertEquals(listOf(o.data.indices), o.ranges.toList())
            assertFalse(DashPlaybackProxy.isBlacklisted(o.name))
        }
    }

    @Test fun openEndedClientRangeUsesSingleBoundedUpstreamFetch() {
        Origin("open.invalid", "plain").use { o ->
            // FFmpeg 首请求常见形态是 bytes=0-：代理用有界 Range 一次打开，不额外探测
            assertArrayEquals(o.data, readThrough(o, clientRange = "bytes=0-"))
            assertEquals(listOf(o.data.indices), o.ranges.toList())
            assertFalse(DashPlaybackProxy.isBlacklisted(o.name))
        }
    }

    @Test fun openEndedClientRangeLargerThanFirstSpanContinuesCleanly() {
        val span = 4 * 1024 * 1024
        val total = span + 65536
        Origin("open-large.invalid", "plain", size = total).use { o ->
            assertArrayEquals(o.data, readThrough(o, clientRange = "bytes=0-"))
            assertEquals(listOf(0 until span, span until total), o.ranges.toList())
            assertFalse(DashPlaybackProxy.isBlacklisted(o.name))
        }
    }

    @Test fun multipleUrlsOnTheSameHostAreNotABackupHost() {
        Origin("alias.invalid", "slow").use { o ->
            assertArrayEquals(o.data, readThrough(o, o.url + "?mirror=1"))
            assertFalse(o.ranges.any { it.first > 0 })
            assertFalse(DashPlaybackProxy.isBlacklisted(o.name))
        }
    }

    @Test fun realBackupResumesAtExactOffsetAfterSlowWindows() {
        Origin("primary.invalid", "slow").use { o -> Origin("backup.invalid", "fast").use { b ->
            assertArrayEquals(o.data, readThrough(o, b.url))
            assertTrue(b.ranges.any { it.first > 0 && it.last == o.data.lastIndex })
            assertTrue(DashPlaybackProxy.isBlacklisted(o.name))
        } }
    }

    @Test fun cooldownSkipsBackupProbing() {
        // 首次切到 backup1（探针快、随后降速）后进入 3s 冷却期，backup2 不应被非零偏移探测
        Origin("primary-cd.invalid", "slow", size = 65536).use { o ->
            Origin("backup1-cd.invalid", "probeFastThenSlow", size = 65536).use { b1 ->
                Origin("backup2-cd.invalid", "fast", size = 65536).use { b2 ->
                    assertArrayEquals(o.data, readThrough(o, b1.url, b2.url))
                    assertTrue(b1.ranges.any { it.first > 0 && it.last == o.data.lastIndex })
                    assertFalse("冷却期内不应再探测备线", b2.ranges.any { it.first > 0 })
                }
            }
        }
    }

    @Test fun badBackupsCannotTruncateAProgressingPrimary() {
        Origin("keep.invalid", "slow").use { o ->
            Origin("refuse.invalid", "refuse").use { refuse ->
                Origin("shift.invalid", "shift").use { shift ->
                    Origin("size.invalid", "wrongSize").use { size ->
                        Origin("short.invalid", "shortSpan").use { short ->
                            assertArrayEquals(o.data, readThrough(o, refuse.url, shift.url, size.url, short.url))
                            for (b in listOf(refuse, shift, size, short)) assertTrue(b.ranges.any { it.first > 0 })
                        }
                        assertFalse(o.ranges.any { it.first > 0 })
                        assertFalse(DashPlaybackProxy.isBlacklisted(o.name))
                    }
                }
            }
        }
    }

    @Test fun slowReadAheadWritesExactlyOneBodyBeforeServingIt() {
        val dir = Files.createTempDirectory("slow-vod-cache").toFile()
        try {
            Origin("cached.invalid", "slow").use { o ->
                assertArrayEquals(o.data, readThrough(o, cacheDir = dir))
                assertEquals(listOf(0..0, o.data.indices), o.ranges.toList())
                assertFalse(DashPlaybackProxy.isBlacklisted(o.name))
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun trueReadTimeoutWithNoMoreBytesStillStopsAtBoundedRetry() {
        Origin("silent.invalid", "stall").use { o ->
            assertArrayEquals(o.data.copyOf(1024), readThrough(o))
            assertEquals(listOf(o.data.indices, 1024..o.data.lastIndex), o.ranges.toList())
            assertFalse(DashPlaybackProxy.isBlacklisted(o.name))
        }
    }

    /** 真实 206 宣告完整区间，只交付前缀；IJK 可把随后的回环 EOF 当正常完播。 */
    @Test fun exhaustedMediaDemandIsRememberedEvenWithUnknownDuration() {
        Origin("missing.invalid", "stall").use { broken ->
            Origin("healthy.invalid", "plain").use { audio ->
                val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
                    .dns { listOf(InetAddress.getByName("127.0.0.1")) }
                    .readTimeout(400, TimeUnit.MILLISECONDS).build()
                try {
                    DashPlaybackProxy(listOf(broken.url), listOf(audio.url), 0, null, client = client).use { relay ->
                        fun read(url: String, end: Int): ByteArray {
                            val c = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
                            c.readTimeout = 8000
                            c.setRequestProperty("Range", "bytes=0-$end")
                            try {
                                assertEquals(206, c.responseCode)
                                return c.inputStream.use { it.readBytes() }
                            } finally { c.disconnect() }
                        }
                        val video = relay.url().substringBeforeLast('/') + "/video.mp4"
                        assertArrayEquals(broken.data.copyOf(1024), read(video, broken.data.lastIndex))
                        assertArrayEquals(audio.data, read(relay.audioUrl(), audio.data.lastIndex))
                        assertTrue("另一轨的成功不能把已证实的视频需求缺口抹掉", relay.demandInterrupted())
                        relay.discardDemandBeforeSeek()
                        assertFalse("显式定位（包括 0）必须退休旧需求", relay.demandInterrupted())
                    }
                } finally { client.connectionPool().evictAll() }
            }
        }
    }

    @Test fun prematureUpstreamEndStillReopensAtFirstMissingByte() {
        Origin("broken.invalid", "cut").use { o ->
            assertArrayEquals(o.data, readThrough(o))
            assertTrue(o.ranges.contains(1024..o.data.lastIndex))
        }
    }
}
