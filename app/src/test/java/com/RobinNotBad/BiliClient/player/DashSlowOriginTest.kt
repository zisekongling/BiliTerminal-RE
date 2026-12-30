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
import java.nio.ByteBuffer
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

    private class Origin(val name: String, @Volatile var mode: String, size: Int = 49152) : Closeable {
        val data = ByteArray(size) { ((it * 37 + it / 257) % 251).toByte() }
        val ranges = CopyOnWriteArrayList<IntRange>()
        val secondRequest = java.util.concurrent.CountDownLatch(1)
        val allowSecondResponse = java.util.concurrent.CountDownLatch(1)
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
                val mode = this.mode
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
                if (mode !in setOf("slow", "cut", "stall", "plain", "hole", "closedPeer", "drip") && (lo <= 1 || mode == "refuse")) {
                    headers("503 Unavailable", "Content-Length: 0\r\n")
                    return
                }
                if (mode == "closedPeer" && lo >= 1024) {
                    secondRequest.countDown()
                    allowSecondResponse.await(5, TimeUnit.SECONDS)
                }
                if ((mode == "hole" || mode == "closedPeer") && lo >= 1024 || mode == "tailHole" && lo >= 24576) {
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
                val stop = if (mode == "drip") minOf(lo + 15, reportedHi) else if (mode == "tailHole") minOf(24575, reportedHi) else if (mode == "hole" || mode == "closedPeer" || mode in setOf("cut", "stall") && lo == 0 && hi > 0) minOf(1023, reportedHi) else reportedHi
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

    private fun readRange(url: String, start: Int, end: Int): ByteArray {
        val u = URL(url)
        Socket(u.host, u.port).use { socket ->
            socket.soTimeout = 8000
            socket.getOutputStream().write(("GET ${u.file} HTTP/1.1\r\nHost: localhost\r\n" +
                "Range: bytes=$start-$end\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
            val input = socket.getInputStream().buffered()
            fun line(): String {
                val text = StringBuilder()
                while (true) {
                    val b = input.read()
                    if (b < 0 || b == 10) break
                    if (b != 13) text.append(b.toChar())
                }
                return text.toString()
            }
            assertTrue(line().startsWith("HTTP/1.1 206"))
            val headers = generateSequence { line().takeIf(String::isNotEmpty) }.toList()
            assertTrue(headers.contains("Content-Length: ${end - start + 1}"))
            // 不在 HTTP 宣告的长度处自行返回；等代理真关闭 socket 再验需求是否清账。
            return input.readBytes()
        }
    }

    private fun dualTrack(video: Origin, audio: Origin, cacheDir: File? = null,
                          test: (DashPlaybackProxy, String) -> Unit) {
        val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
            .dns { listOf(InetAddress.getByName("127.0.0.1")) }.readTimeout(400, TimeUnit.MILLISECONDS).build()
        try {
            DashPlaybackProxy(listOf(video.url), listOf(audio.url), 0, null, client = client, cacheDir = cacheDir).use {
                test(it, it.url().substringBeforeLast('/') + "/video.mp4")
            }
        } finally { client.connectionPool().evictAll() }
    }

    /** 真实 206 宣告完整区间，只交付前缀；IJK 可把随后的回环 EOF 当正常完播。 */
    @Test fun exhaustedMediaDemandIsRememberedEvenWithUnknownDuration() {
        Origin("missing.invalid", "stall").use { broken ->
            Origin("healthy.invalid", "plain").use { audio -> dualTrack(broken, audio) { relay, video ->
                assertArrayEquals(broken.data.copyOf(1024), readRange(video, 0, broken.data.lastIndex))
                assertArrayEquals(audio.data, readRange(relay.audioUrl(), 0, audio.data.lastIndex))
                assertTrue("另一轨的成功不能把已证实的视频需求缺口抹掉", relay.demandInterrupted())
                relay.discardDemandBeforeSeek()
                assertFalse("显式定位（包括 0）必须退休旧需求", relay.demandInterrupted())
            } }
        }
    }

    @Test fun audioHoleIsNotClearedByUnrelatedRangeAndCanBeHealedInPieces() {
        Origin("healthy-video.invalid", "plain").use { v -> Origin("audio-hole.invalid", "hole").use { a ->
            dualTrack(v, a) { relay, _ ->
                assertEquals(1024, readRange(relay.audioUrl(), 0, 2047).size)
                assertTrue(relay.demandInterrupted())
                a.mode = "plain"
                for (range in listOf(0..31, 1600..2047)) {
                    assertArrayEquals(a.data.sliceArray(range), readRange(relay.audioUrl(), range.first, range.last))
                    assertTrue(relay.demandInterrupted())
                }
                assertArrayEquals(a.data.sliceArray(1024..1599), readRange(relay.audioUrl(), 1024, 1599))
                assertFalse(relay.demandInterrupted())
            }
        } }
    }

    @Test fun failedPrefetchBeyondDemandDoesNotCountButFailedSupplementDoes() {
        val dir = Files.createTempDirectory("partial-read-ahead").toFile()
        try {
            Origin("cache-hole.invalid", "hole").use { v -> dualTrack(v, v, dir) { relay, video ->
                assertArrayEquals(v.data.copyOf(100), readRange(video, 0, 99))
                assertFalse(relay.demandInterrupted())
                assertArrayEquals(v.data.copyOf(1024), readRange(video, 0, 2047))
                assertTrue(relay.demandInterrupted())
                assertTrue("读者最终按自己的边界直补，不拿生产者 EOF 冒充", v.ranges.contains(1024..2047))
            } }
        } finally { dir.deleteRecursively() }
    }

    @Test fun localNonDirectoryFallsBackToCompleteDirectResponse() {
        val bad = Files.createTempFile("not-a-directory", ".bin").toFile()
        try {
            Origin("good-disk-fallback.invalid", "plain").use { v -> dualTrack(v, v, bad) { relay, video ->
                assertArrayEquals(v.data, readRange(video, 0, v.data.lastIndex))
                assertFalse(relay.demandInterrupted())
            } }
        } finally { bad.delete() }
    }

    @Test fun cancelledOldPeerCannotReportOriginGapToNewConsumer() {
        Origin("retired.invalid", "closedPeer").use { v -> dualTrack(v, v) { relay, video ->
            val u = URL(video)
            Socket(u.host, u.port).use { socket ->
                socket.getOutputStream().write(("GET ${u.path} HTTP/1.1\r\nHost: localhost\r\n" +
                    "Range: bytes=0-4095\r\nConnection: close\r\n\r\n").toByteArray())
                assertTrue(v.secondRequest.await(5, TimeUnit.SECONDS))
                socket.setSoLinger(true, 0)
            }
            v.allowSecondResponse.countDown()
            // 被弃的真实 TCP 请求必须先退出（不是立即读取一个还未来得及写入的状态）。
            val timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (relay.demandInFlight() && System.nanoTime() < timeout) Thread.sleep(5)
            assertFalse(relay.demandInFlight())
            // 不重叠的小区间成功也不能把真正的缺口抹掉。
            v.mode = "plain"
            assertArrayEquals(v.data.copyOfRange(0, 31), readRange(video, 0, 30))
            assertFalse(relay.demandInterrupted())
        } }
    }

    @Test fun realHlsAndMpdUseSameConfirmedByteGapNotPlaylistEof() {
        for (compat in listOf(true, false)) {
            Origin("manifest-gap.invalid", "plain", 32768).use { v ->
                // 合成 ftyp/moov/sidx；两片各 1 秒，第二片位于索引预热前缀之外。
                ByteBuffer.wrap(v.data).apply {
                    putInt(8); putInt(0x66747970); putInt(8); putInt(0x6d6f6f76)
                    putInt(56); putInt(0x73696478); putInt(0); putInt(1); putInt(1000)
                    putInt(0); putInt(0); putInt(2)
                    putInt(16312); putInt(1000); putInt(0)
                    putInt(16384); putInt(1000); putInt(0)
                }
                dualTrack(v, v) { relay, video ->
                    fun manifest(url: String): String =
                        URL(url).openConnection(Proxy.NO_PROXY).getInputStream().bufferedReader().use { it.readText() }
                    val root = manifest(relay.url(compat))
                    if (compat) {
                        assertTrue(root.contains("video.m3u8"))
                        assertTrue(manifest(video.substringBeforeLast('/') + "/video.m3u8")
                            .contains("#EXT-X-BYTERANGE:16384@16384"))
                    } else assertTrue(root.contains("video.mp4"))
                    assertFalse(relay.demandInterrupted())
                    // 先拿有数据的第一片，再使后续有效 206 只发送一半而恢复请求被拒绝。
                    assertArrayEquals(v.data.copyOfRange(72, 16384), readRange(video, 72, 16383))
                    v.mode = "tailHole"
                    assertArrayEquals(v.data.copyOfRange(16384, 24576), readRange(video, 16384, 32767))
                    assertTrue(relay.demandInterrupted())
                }
            }
        }
    }

    @Test fun eightPartial206RetriesStopAtExactUnsatisfiedByte() {
        Origin("drip.invalid", "drip").use { v -> dualTrack(v, v) { relay, video ->
            val read = readRange(video, 0, 4095)
            assertArrayEquals(v.data.copyOf(9 * 16), read)
            assertEquals((0..8).map { (it * 16)..4095 }, v.ranges.toList())
            assertTrue(relay.demandInterrupted())
            v.mode = "plain"
            assertArrayEquals(v.data.copyOfRange(read.size, 4096), readRange(video, read.size, 4095))
            assertFalse(relay.demandInterrupted())
        } }
    }

    @Test fun prematureUpstreamEndStillReopensAtFirstMissingByte() {
        Origin("broken.invalid", "cut").use { o ->
            assertArrayEquals(o.data, readThrough(o))
            assertTrue(o.ranges.contains(1024..o.data.lastIndex))
        }
    }
}
