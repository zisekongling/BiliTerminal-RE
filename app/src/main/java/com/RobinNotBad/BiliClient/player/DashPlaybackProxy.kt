package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 双轨回环代理：由同一 IJK 实例读取 MPD 或兼容 HLS 清单，复用两路 DASH 媒体文件。
 *
 * 网络层（TLS 证书、重定向、UA、Cookie 门控、备用 CDN 回退）全部交给 App 里现成的 OkHttp；
 * 播放器的 FFmpeg 只跟 127.0.0.1 的明文 http 说话，不再自己走 TLS。
 * 签名 URL 与 Cookie 都不写进 MPD（MPD 里只有本地地址），也不接受客户端传来的地址。
 *
 * 26.12.16 增强（用户要求的「本地流媒体代理」）：
 * - 起播时对主/备 CDN 做首包 TTFB 竞速，选最快的那个；
 * - PCDN 节点（*.mcdn.bilivideo.cn 这类）排到普通 CDN 之后；
 * - 某节点失败 / 太慢就临时拉黑（默认 5 分钟，跨视频共享）；
 * - 播放中途当前节点吞吐掉到阈值以下时，把下一段 Byte Range 切到备用 CDN 续传，播放器无感；
 * - 若带了预热前缀（[DashPreload]），首段字节直接从内存吐出，首帧只等解码不等网络。
 *
 * 参考 cyq114514/Re-BiliTerminal 的 DashPlaybackProxy 思路改写：请求头改走本仓的 PlayerRequestPolicy，
 * 候选地址由调用方传入（主地址 + backupUrl 列表）。
 */
class DashPlaybackProxy(
    video: List<String>,
    audio: List<String>,
    private val durationMs: Long,
    private val cookies: String?,
    private val preload: DashPreload? = null,
    val muxed: Boolean = false,
    client: OkHttpClient? = null,
    private val resumeMs: Long = 0L,
    cacheDir: File? = null
) : Closeable {
    private val http = client ?: mediaClient()
    private val ownsPool = client == null
    private val activeCalls = mutableSetOf<Call>()
    private val server: ServerSocket
    private val path = "/" + UUID.randomUUID() + "/"
    private val base: String
    private val video = candidates(video)
    private val audio = candidates(audio)
    private val readAhead = cacheDir?.let { DashReadAheadCache(it) }
    private val videoConnected = AtomicBoolean(false)
    private val audioConnected = AtomicBoolean(false)
    @Volatile private var videoPreferred = -1
    @Volatile private var audioPreferred = -1
    @Volatile private var videoRaced = false
    @Volatile private var audioRaced = false
    @Volatile private var videoLength = preload?.videoTotal ?: -1L
    @Volatile private var audioLength = preload?.audioTotal ?: -1L
    @Volatile private var videoPrefix = preload?.videoPrefix
    @Volatile private var audioPrefix = preload?.audioPrefix
    @Volatile var timelineStartMs = 0L
        private set
    // IJK 可能先请求音轨。两份清单共用视频分片起点，解析只在代理工作线程进行。
    private val videoWindow by lazy {
        val target = if (durationMs > 0 && resumeMs >= durationMs) 0L else resumeMs
        trackPlaylist("video", this.video, "video.mp4", target)?.also { timelineStartMs = it.startMs }
    }
    private val workers: ExecutorService = Executors.newFixedThreadPool(4)
    /**
     * 视频 / 音频各自一个竞速池（26.12.17）：共用一个 3 线程池时，一路的慢候选（连不上、
     * 迟迟不回响应头）会把另一路的竞速压在队列里，首帧要等它先让出线程。
     */
    private fun newRacePool(tag: String): ExecutorService = Executors.newFixedThreadPool(3) { r ->
        Thread(r, "ijk-race-$tag").apply { isDaemon = true }
    }
    private val videoRacers: ExecutorService = newRacePool("v")
    private val audioRacers: ExecutorService = newRacePool("a")
    private val sockets: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap())


    init {
        server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        base = "http://127.0.0.1:" + server.localPort + path
        startBoundListener(server) {
            Thread({ accept() }, "ijk-dash").apply { isDaemon = true }.start()
        }
    }

    fun url(compat: Boolean = false): String = base + when {
        muxed -> "video.mp4"
        compat -> "index.m3u8"
        else -> "manifest.mpd"
    }

    /** 独立听歌只读原始音频字节，不需要 MPD 或伪视频轨。 */
    internal fun audioUrl(): String = base + "audio.m4a"

    private fun candidates(urls: List<String>): List<HttpUrl> {
        val result = ArrayList<HttpUrl>()
        for (raw in urls) {
            var url: HttpUrl = HttpUrl.parse(raw) ?: continue
            // 与单文件链路一致：B 站自有域上的明文地址升到 https，Cookie 只发 secure 地址。
            if (!url.isHttps && NetWorkUtil.isBilibiliHost(url.host())) {
                url = url.newBuilder().scheme("https").build()
            }
            if (!result.contains(url)) result.add(url)
        }
        return result
    }

    private fun accept() {
        try {
            while (!server.isClosed) {
                val socket = server.accept()
                if (sockets.size >= 8) {
                    runCatching { socket.close() }
                    continue
                }
                sockets.add(socket)
                if (server.isClosed) {
                    runCatching { socket.close() }
                    break
                }
                workers.execute { serve(socket) }
            }
        } catch (_: Exception) {
            // Closing the listener wakes accept(); unexpected socket/dispatch failures also tear down.
        } finally {
            close()
            releaseSession()
        }
    }

    private fun serve(socket: Socket) {
        try {
            BufferedInputStream(socket.getInputStream()).use { input ->
                val out = socket.getOutputStream()
                var line = readLine(input)
                if (!line.startsWith("GET " + path)) return
                val resource = line.split(" ", limit = 3)[1].substring(path.length)
                var range: String? = null
                var i = 0
                while (i < 64) {
                    line = readLine(input)
                    if (line.isEmpty()) break
                    if (line.regionMatches(0, "Range:", 0, 6, ignoreCase = true)) {
                        range = line.substring(6).trim()
                    }
                    i++
                }
                when {
                    resource == "video.mp4" -> forward(video, range, out, "video")
                    muxed -> return
                    resource == "audio.m4a" -> forward(audio, range, out, "audio")
                    resource == "manifest.mpd" -> sendManifest(out, manifest(base, durationMs), "application/dash+xml")
                    resource == "index.m3u8" -> sendManifest(out, DashHlsPlaylist.MASTER)
                    resource == "video.m3u8" -> sendManifest(out, videoWindow?.text)
                    resource == "audio.m3u8" -> {
                        val start = if (resumeMs > 0) videoWindow?.startMs ?: 0L else 0L
                        sendManifest(out, trackPlaylist("audio", audio, "audio.m4a", start)?.text)
                    }
                }
            }
        } catch (ignored: IOException) {
            // IJK 在 seek 或 release 时会直接断开旧的 range 请求，不算错误。
        } catch (e: Exception) {
            // 代理线程里的任何意外都不能漏给线程池：未捕获异常会走默认处理器，直接把 App 带崩。
            if (!server.isClosed) Logu.w("ijk-proxy", "代理请求异常 ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            sockets.remove(socket)
            runCatching { socket.close() }
        }
    }

    private fun sendManifest(out: OutputStream, text: String?, type: String = "application/vnd.apple.mpegurl") {
        if (text == null) {
            write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
            return
        }
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        write(out, "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
        out.write(bytes)
        out.flush()
    }

    /** 在代理线程取索引，先复用预热首片。未知长度时先探一字节，避免短音轨范围越界。 */
    private fun trackPlaylist(track: String, urls: List<HttpUrl>, file: String, start: Long): DashHlsPlaylist.Window? {
        val started = System.nanoTime()
        val isVideo = track == "video"
        var total = if (isVideo) videoLength else audioLength
        val prefix = if (isVideo) videoPrefix else audioPrefix
        if (total <= 0) {
            val probe = openWithRace(urls, "bytes=0-0", track, started) ?: return null
            probe.close()
            total = probe.total
            if (total <= 0) return null
            if (isVideo) videoLength = total else audioLength = total
        }
        if (prefix != null) {
            DashHlsPlaylist.window(prefix, total, file, start, alignAudio = !isVideo)?.let { return it }
        }
        // 普通短视频的索引只占几 KiB，长片才补读到上限。读到的字节也用于随后播放。
        val limit = minOf(total, DashHlsPlaylist.MAX_HEADER.toLong()).toInt()
        var header = prefix ?: ByteArray(0)
        while (header.size < limit) {
            val length = if (header.size < 16384) minOf(16384, limit) else limit
            val range = "bytes=${header.size}-${length - 1}"
            val result = openWithRace(urls, range, track, started) ?: return null
            result.use { opened ->
                val response = opened.response
                if (result.total != total) return null
                val body = response.body()?.byteStream() ?: return null
                skipFully(body, header.size - result.bodyStart)
                val next = header.copyOf(length)
                java.io.DataInputStream(body).readFully(next, header.size, length - header.size)
                header = next
            }
            if (isVideo) videoPrefix = header else audioPrefix = header
            DashHlsPlaylist.window(header, total, file, start, alignAudio = !isVideo)?.let { return it }
        }
        return null
    }

    private fun readLine(input: InputStream): String {
        val sb = StringBuilder()
        while (sb.length < 4096) {
            val c = input.read()
            if (c == -1) throw IOException("Incomplete HTTP header")
            if (c == '\n'.code) return sb.toString()
            if (c != '\r'.code) sb.append(c.toChar())
        }
        throw IOException("HTTP header too long")
    }

    /** 一次成功打开的上游响应：响应体从 [bodyStart] 这个绝对偏移开始（服务端可能忽略 Range 返回 200）。 */
    private inner class OpenResult(val response: Response, private val call: Call, val url: HttpUrl, val candidateHost: String,
                                   val bodyStart: Long, val total: Long) : Closeable {
        private val closed = AtomicBoolean()
        override fun close() {
            if (closed.compareAndSet(false, true)) {
                try { response.close() } finally { forget(call) }
            }
        }
    }

    private fun forget(call: Call) {
        val lastAfterClose = synchronized(activeCalls) {
            activeCalls.remove(call)
            server.isClosed && activeCalls.isEmpty()
        }
        // A late response may return its connection to the pool after releaseSession's first sweep.
        if (ownsPool && lastAfterClose) http.connectionPool().evictAll()
    }

    private fun hasMediaBytes(response: Response): Boolean {
        val body = response.body() ?: return false
        return try {
            body.source().request(1)
        } catch (e: IOException) {
            false
        }
    }

    private fun buildRequest(url: HttpUrl, range: String?): Request {
        val builder = Request.Builder().url(url).header("Accept-Encoding", "identity")
        val headers = PlayerRequestPolicy.buildHeaders(
            thirdParty = false,
            bilibiliHost = NetWorkUtil.isBilibiliHost(url.host()),
            secure = url.isHttps,
            cookies = cookies,
            thirdPartyReferer = null,
            thirdPartyUserAgent = null
        )
        builder.header("User-Agent", NetWorkUtil.USER_AGENT_WEB)
        for ((name, value) in headers) builder.header(name, value)
        if (range != null && RANGE_RE.matches(range)) {
            builder.header("Range", range)
        }
        return builder.build()
    }

    /** 打开一个候选地址（含最多 3 跳同域 https 重定向）。 */
    private fun openOne(url: HttpUrl, range: String?, track: String, started: Long,
                        onCall: ((Call) -> Unit)? = null): OpenResult? {
        var u = url
        var hop = 0
        while (hop <= 3) {
            if (server.isClosed) return null
            val call = http.newCall(buildRequest(u, range))
            synchronized(activeCalls) {
                if (server.isClosed) return null
                activeCalls.add(call)
            }
            var response: Response? = null
            var transferred = false
            try {
                onCall?.invoke(call)
                response = call.execute()
                if ((response.code() == 200 || response.code() == 206) && hasMediaBytes(response)) {
                    val opened = if (response.code() == 200) {
                        OpenResult(response, call, u, url.host(), 0L, response.body()?.contentLength() ?: -1L)
                    } else {
                        val cr = parseContentRange(response.header("Content-Range"))
                        if (cr != null && cr.first == rangeStart(range) && cr.second in cr.first until cr.third)
                            OpenResult(response, call, u, url.host(), cr.first, cr.third) else null
                    }
                    if (opened != null) {
                        transferred = true // the caller may still block reading the body long after execute()
                        return opened
                    }
                }
                val location = response.header("Location")
                val next = if (response.isRedirect && location != null) u.resolve(location) else null
                if (next == null || !next.isHttps || !NetWorkUtil.isBilibiliHost(next.host())) {
                    Logu.w("ijk-proxy", "$track HTTP ${response.code()}")
                    return null
                }
                u = next
            } catch (e: IOException) {
                if (!server.isClosed) Logu.w("ijk-proxy", "$track ${e.javaClass.simpleName}")
            } finally {
                if (!transferred) {
                    try { response?.close() } finally { forget(call) }
                }
            }
            hop++
        }
        return null
    }

    /** 候选排序：非黑名单、非 PCDN 的普通 CDN 在前；上次命中的优先；黑名单排最后。 */
    private fun orderCandidates(urls: List<HttpUrl>, preferred: Int): List<Pair<Int, HttpUrl>> {
        val ordered = ArrayList<Pair<Int, HttpUrl>>()
        if (preferred in urls.indices) ordered.add(preferred to urls[preferred])
        for (i in urls.indices) if (i != preferred) ordered.add(i to urls[i])
        return ordered.sortedBy { (i, u) ->
            val host = u.host()
            when {
                isBlacklisted(host) -> 3
                isPcdn(host) -> 2
                i == preferred -> 0
                else -> 1
            }
        }
    }

    private fun preferred(track: String): Int = if (track == "video") videoPreferred else audioPreferred

    private fun setPreferred(track: String, index: Int) {
        if (track == "video") videoPreferred = index else audioPreferred = index
    }

    private fun openSequential(urls: List<HttpUrl>, range: String?, track: String, started: Long): OpenResult? {
        val ordered = orderCandidates(urls, preferred(track))
        for ((idx, u) in ordered) {
            val r = openOne(u, range, track, started) ?: continue
            setPreferred(track, idx)
            val connected = if (track == "video") videoConnected else audioConnected
            if (connected.compareAndSet(false, true) || idx > 0) {
                Logu.i("ijk-proxy", "$track #$idx HTTP ${r.response.code()} ms=${(System.nanoTime() - started) / 1_000_000}")
            }
            return r
        }
        return null
    }

    /**
     * 起播（range 从 0 开始）时对主/备 CDN 做首包竞速：并发发最多 3 个请求，
     * 谁先拿到响应头 + 首字节就用谁，其余丢掉。
     */
    private fun openWithRace(urls: List<HttpUrl>, range: String?, track: String, started: Long): OpenResult? {
        val ordered = orderCandidates(urls, preferred(track))
        val pool = ordered.filter { !isBlacklisted(it.second.host()) }.ifEmpty { ordered }
        if (!DashSettings.cdnRace() || pool.size <= 1) return openSequential(urls, range, track, started)
        val raced = if (track == "video") videoRaced else audioRaced
        if (raced) return openSequential(urls, range, track, started)
        if (track == "video") videoRaced = true else audioRaced = true

        val latch = CountDownLatch(1)
        val winner = AtomicReference<Pair<Int, OpenResult>?>(null)
        val abandoned = AtomicBoolean(false)
        val decided = AtomicBoolean(false)
        val calls = Collections.synchronizedList(ArrayList<Pair<Int, Call>>())
        val racers = if (track == "video") videoRacers else audioRacers
        for ((idx, u) in pool.take(3)) {
            racers.execute {
                try {
                    val r = openOne(u, range, track, started) { call ->
                        calls.add(idx to call)
                        if (abandoned.get()) {
                            runCatching { call.cancel() }
                        } else if (decided.get()) {
                            val w = winner.get()
                            if (w != null && w.first != idx) runCatching { call.cancel() }
                        }
                    }
                    if (r == null) return@execute
                    if (winner.compareAndSet(null, idx to r)) {
                        if (abandoned.get()) {
                            // 调用方已经放弃这轮竞速：迟到的响应关掉，别泄漏连接。
                            runCatching { r.close() }
                        } else {
                            latch.countDown()
                        }
                    } else {
                        runCatching { r.close() }
                    }
                } catch (e: IOException) {
                    // 竞速落败者被取消 / 连接被掐，忽略
                } catch (e: Exception) {
                    if (!server.isClosed) Logu.w("ijk-proxy", "$track 竞速异常 ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }
        var interrupted = false
        try {
            latch.await(3000, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            // close() 的 shutdownNow() 会中断还在等竞速的代理线程（切清晰度、回退合流、退出播放都会发生）。
            // 这是正常收尾，不是播放错误。Kotlin 不强制受检异常，若直接往外抛，会被线程池包成
            // java.lang.Error 交给默认处理器，用户看到的就是整个 App 崩溃。
            interrupted = true
            Thread.currentThread().interrupt()
        }
        if (interrupted || server.isClosed) {
            // 已经关停：不转顺序直连（连接池也停了），把还在路上的候选全部收回。
            abandoned.set(true)
            val closing = synchronized(calls) { calls.toList() }
            for ((_, c) in closing) runCatching { c.cancel() }
            val late = winner.getAndSet(null)
            if (late != null) runCatching { late.second.close() }
            return null
        }
        val win = winner.get()
        if (win == null || abandoned.get()) {
            // 3 秒内没人拿到首包：这轮作废，取消还在路上的候选（它们迟到的响应会被上面关掉），
            // 转顺序直连，不让首帧一直吊在竞速上。
            abandoned.set(true)
            val snapshot = synchronized(calls) { calls.toList() }
            for ((_, c) in snapshot) runCatching { c.cancel() }
            winner.getAndSet(null)?.second?.close()
            return openSequential(urls, range, track, started)
        }
        decided.set(true)
        // 胜者已定：取消其余还在连 / 等首字节的候选，别占着连接和线程。
        val snapshot = synchronized(calls) { calls.toList() }
        for ((idx, c) in snapshot) if (idx != win.first) runCatching { c.cancel() }
        setPreferred(track, win.first)
        val r = win.second
        val connected = if (track == "video") videoConnected else audioConnected
        if (connected.compareAndSet(false, true) || win.first > 0) {
            Logu.i("ijk-proxy", "$track #${win.first} 竞速胜出 HTTP ${r.response.code()} ms=${(System.nanoTime() - started) / 1_000_000}")
        }
        return r
    }

    private fun forward(urls: List<HttpUrl>, range: String?, out: OutputStream, track: String) {
        val started = System.nanoTime()
        val start = rangeStart(range)
        val endReq = rangeEnd(range)
        val syntax = range?.let { RANGE_RE.matchEntire(it) }
        if (range != null && (syntax == null || syntax.groupValues[1].toLongOrNull() == null ||
                (syntax.groupValues[2].isNotEmpty() && endReq == null) || (endReq != null && endReq < start))) {
            write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nConnection: close\r\n\r\n")
            return
        }
        var total = if (track == "video") videoLength else audioLength
        var whole: OpenResult? = null
        if (total <= 0) {
            // FFmpeg normally opens with bytes=0- (sometimes no Range). Some media nodes
            // return 403 for both. Learn the size with the same 1-byte probe as the downloader.
            val probe = openWithRace(urls, "bytes=0-0", track, started)
            if (probe == null) {
                write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                return
            }
            total = probe.total
            if (track == "video") videoLength = total else audioLength = total
            if (probe.response.code() == 200) whole = probe else probe.close()
        }
        try {
            if (total <= 0) {
                // Origin ignores ranges and streams without a length. A normal 200 is readable
                // sequentially; don't fabricate a 206 or a Content-Length for a seek.
                val response = whole?.response ?: return
                write(out, "HTTP/1.1 200 OK\r\nConnection: close\r\nAccept-Ranges: none\r\n\r\n")
                response.body()?.byteStream()?.let { copyPlain(it, out) }
                return
            }
            if (start >= total) {
                write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nConnection: close\r\n\r\n")
                return
            }
            val end = minOf(endReq ?: (total - 1), total - 1)
            val prefix = if (track == "video") videoPrefix else audioPrefix
            val prefixEnd = minOf(end + 1, prefix?.size?.toLong() ?: 0)
            val upstreamStart = maxOf(start, prefixEnd)
            // 首字节探测也可能来自 IJK，等它真正开始读媒体再启动后台预读。
            val cache = readAhead?.takeIf { track == "video" && whole == null && upstreamStart < end }
            val first = if (upstreamStart <= end && cache == null) {
                whole ?: openWithRace(urls, "bytes=$upstreamStart-$end", track, started) ?: run {
                    write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                    return
                }
            } else null
            try {
                if (first != null && first.total > 0 && first.total != total) {
                    write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                    return
                }
                val status = if (range == null) "200 OK" else "206 Partial Content"
                val ct = if (track == "video") "video/mp4" else "audio/mp4"
                write(out, "HTTP/1.1 $status\r\nConnection: close\r\nContent-Type: $ct\r\nAccept-Ranges: bytes\r\n")
                if (range != null) write(out, "Content-Range: bytes $start-$end/$total\r\n")
                write(out, "Content-Length: ${end - start + 1}\r\n\r\n")
                if (prefix != null && start < prefixEnd) out.write(prefix, start.toInt(), (prefixEnd - start).toInt())
                if (cache != null) {
                    val next = cache.transfer(upstreamStart, end, total, out) { from, to, sink ->
                        streamRange(urls, sink, track, from, to, total, System.nanoTime())
                    }
                    if (!server.isClosed && next <= end) streamRange(urls, out, track, next, end, total, started)
                } else if (first != null) {
                    val pos = pumpWithBackup(urls, out, track, upstreamStart, end, total, started, first)
                    if (pos <= end) streamRange(urls, out, track, pos, end, total, started)
                }
                out.flush()
            } finally {
                if (first !== whole) first?.close()
            }
        } finally {
            whole?.close()
        }
    }

    /**
     * 从 [startPos] 开始把剩下的字节（到 [endInc]）发给播放器，中途可换 CDN 续传。
     *
     * [pumpWithBackup] 管理同一条连续响应内的慢速交接；提前 EOF 或读失败才需要重新打开 Range。
     */
    private fun streamRange(urls: List<HttpUrl>, out: OutputStream, track: String,
                            startPos: Long, endInc: Long, total: Long, started: Long) {
        var pos = startPos
        var attempts = 0
        while (pos <= endInc && attempts < 8 && !server.isClosed) {
            attempts++
            val ordered = orderCandidates(urls, preferred(track))
            val pool = ordered.filter { !isBlacklisted(it.second.host()) }.ifEmpty { ordered }
            var r: OpenResult? = null
            var idx = -1
            for ((i, u) in pool) {
                val range = "bytes=$pos-$endInc"
                r = openOne(u, range, track, started)
                if (r != null && r.total == total) { idx = i; break }
                r?.close()
                r = null
            }
            if (r == null) break
            setPreferred(track, idx)
            r.use { pos = pumpWithBackup(urls, out, track, pos, endInc, total, started, it) }
            if (pos > endInc) break
        }
    }

    /**
     * 低速不是断线。只有不同主机已经为同一文件、同一偏移返回可读字节，才交接连接；
     * 备线拒绝、忽略 Range、长度不符或重定向回原节点时，原响应仍从原位置继续读。
     * 每个候选只试一次；没有新候选时不再测速重连。真正提前 EOF 仍走外层有界重试。
     */
    private fun pumpWithBackup(urls: List<HttpUrl>, out: OutputStream, track: String, start: Long,
                               end: Long, total: Long, started: Long, first: OpenResult): Long {
        var current = first
        var pos = start
        val tried = mutableSetOf<String>()
        try {
            while (!server.isClosed) {
                tried.add(current.candidateHost)
                tried.add(current.url.host())
                val alternatives = orderCandidates(urls, preferred(track)).filter { (_, url) ->
                    url.host() !in tried && !isBlacklisted(url.host())
                }
                val body = current.response.body()?.byteStream() ?: return pos
                skipFully(body, pos - current.bodyStart)
                val result = pump(out, body, pos, end, alternatives.isNotEmpty())
                pos = result.first
                if (!result.second || server.isClosed) return pos

                var next: OpenResult? = null
                for ((index, candidate) in alternatives) {
                    if (!tried.add(candidate.host())) continue
                    val opened = openOne(candidate, "bytes=$pos-$end", track, started) ?: continue
                    val actualHost = opened.url.host()
                    if ((actualHost == candidate.host() || actualHost !in tried) && opened.total == total &&
                        opened.bodyStart == pos && opened.response.code() == 206 &&
                        parseContentRange(opened.response.header("Content-Range"))?.second == end &&
                        !isBlacklisted(actualHost)) {
                        next = opened
                        setPreferred(track, index)
                        break
                    }
                    opened.close()
                }
                if (next == null) return pump(out, body, pos, end, false).first
                val old = current
                current = next
                old.close()
                blacklist(old.url)
            }
            return pos
        } finally {
            if (current !== first) current.close()
        }
    }

    /**
     * 把 [body] 的字节写到 [out]，直到写满到 [endInc] 或上游提前结束。
     *
     * 每 500ms 算一次吞吐；连续两个窗口低于阈值就返回 (pos, true) 交给调用方换 CDN。
     */
    private fun pump(out: OutputStream, body: InputStream,
                     startPos: Long, endInc: Long, checkSpeed: Boolean): Pair<Long, Boolean> {
        var pos = startPos
        val buffer = ByteArray(32768)
        val thresholdKbps = if (checkSpeed) DashSettings.switchKbps().toLong() else 0L
        var readTimeNs = 0L
        var windowBytes = 0L
        var slowStreak = 0
        while (pos <= endInc) {
            val toRead = minOf(buffer.size.toLong(), endInc - pos + 1).toInt()
            val readStart = if (checkSpeed) System.nanoTime() else 0L
            val n = try {
                body.read(buffer, 0, toRead)
            } catch (e: IOException) {
                -1
            }
            if (n <= 0) break
            // 磁盘写入和播放器暂停导致的回环阻塞都与 CDN 速度无关。
            if (checkSpeed) readTimeNs += System.nanoTime() - readStart
            out.write(buffer, 0, n)
            pos += n
            if (!checkSpeed) continue
            windowBytes += n
            if (readTimeNs >= 500_000_000L) {
                val kbps = windowBytes * 1000L / (readTimeNs / 1_000_000L) / 1024L
                if (kbps < thresholdKbps) slowStreak++ else slowStreak = 0
                if (slowStreak >= 2 && pos <= endInc) {
                    return Pair(pos, true)
                }
                readTimeNs = 0L
                windowBytes = 0L
            }
        }
        return Pair(pos, false)
    }

    private fun copyPlain(body: InputStream, out: OutputStream) {
        val buffer = ByteArray(32768)
        while (true) {
            val n = try { body.read(buffer) } catch (e: IOException) { -1 }
            if (n <= 0) break
            out.write(buffer, 0, n)
        }
    }

    private fun skipFully(body: InputStream, count: Long) {
        var left = count
        val scratch = ByteArray(8192)
        while (left > 0) {
            val n = try { body.read(scratch, 0, minOf(scratch.size.toLong(), left).toInt()) } catch (e: IOException) { -1 }
            if (n <= 0) throw IOException("Incomplete media range")
            left -= n
        }
    }

    private fun write(out: OutputStream, value: String) {
        out.write(value.toByteArray(StandardCharsets.US_ASCII))
    }

    override fun close() {
        // Synchronously stop accepting consumers, but don't do upstream socket/disk I/O on the caller.
        runCatching { server.close() }
    }

    /** Runs exactly once, on the listener thread. Never cancel other sessions sharing an injected client. */
    private fun releaseSession() {
        val remaining = synchronized(activeCalls) { activeCalls.toList() }
        for (call in remaining) runCatching { call.cancel() }
        for (socket in sockets) runCatching { socket.close() }
        sockets.clear()
        workers.shutdownNow()
        videoRacers.shutdownNow()
        audioRacers.shutdownNow()
        readAhead?.close()
        if (ownsPool) http.connectionPool().evictAll()
    }

    companion object {
        internal inline fun startBoundListener(server: ServerSocket, start: () -> Unit) {
            try {
                start()
            } catch (failure: Throwable) {
                // Before start succeeds, the bound socket is the only live resource.
                runCatching { server.close() }
                throw failure
            }
        }

        /** 随包的 32 位内核缺少 MPD 解复用器。看当前进程，兼顾 64 位设备安装 32 位包。 */
        @Suppress("DEPRECATION")
        fun needsCompat(): Boolean = if (android.os.Build.VERSION.SDK_INT >= 23) {
            !android.os.Process.is64Bit()
        } else {
            android.os.Build.CPU_ABI != "arm64-v8a"
        }

        private fun mediaClient(): OkHttpClient = NetWorkUtil.setOkHttpSsl(OkHttpClient.Builder())
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(NetWorkUtil.Inet4Selector())
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()

        private val RANGE_RE = Regex("bytes=(\\d+)-(\\d*)")
        private val blacklist = ConcurrentHashMap<String, Long>()
        private const val MAX_BLACKLIST = 64

        private fun rangeStart(range: String?): Long =
            RANGE_RE.find(range.orEmpty())?.groupValues?.get(1)?.toLongOrNull() ?: 0L

        private fun rangeEnd(range: String?): Long? =
            RANGE_RE.find(range.orEmpty())?.groupValues?.get(2)?.toLongOrNull()

        private fun parseContentRange(value: String?): Triple<Long, Long, Long>? {
            if (value.isNullOrBlank()) return null
            val m = Regex("bytes (\\d+)-(\\d+)/(\\d+)").find(value) ?: return null
            val g = m.groupValues
            return Triple(g[1].toLongOrNull() ?: return null, g[2].toLongOrNull() ?: return null, g[3].toLongOrNull() ?: return null)
        }

        /** PCDN 节点（B 站 backup_url 里常见 *.mcdn.bilivideo.cn）：排到普通 CDN 后面。 */
        fun isPcdn(host: String): Boolean =
            host.contains(".mcdn.") || host.startsWith("mcdn.") || host.endsWith(".mountaintoys.cn")

        fun isBlacklisted(host: String): Boolean {
            val until = blacklist[host] ?: return false
            if (until <= System.currentTimeMillis()) {
                blacklist.remove(host)
                return false
            }
            return true
        }

        fun blacklistHost(host: String, seconds: Int) {
            if (seconds <= 0) return
            if (blacklist.size >= MAX_BLACKLIST) blacklist.clear()
            blacklist[host] = System.currentTimeMillis() + seconds * 1000L
            Logu.w("ijk-proxy", "拉黑 $host ${seconds}s")
        }

        private fun blacklist(url: HttpUrl) {
            blacklistHost(url.host(), DashSettings.blacklistSeconds())
        }

        /** 单段静态 MPD：两路 Representation 的 BaseURL 都指向本地回环。 */
        fun manifest(base: String, durationMs: Long): String {
            val xml = StringBuilder()
            xml.append("<?xml version='1.0' encoding='UTF-8'?>")
            xml.append("<MPD xmlns='urn:mpeg:dash:schema:mpd:2011' type='static' minBufferTime='PT1S'")
            xml.append(" profiles='urn:mpeg:dash:profile:isoff-on-demand:2011'")
            if (durationMs > 0) xml.append(" mediaPresentationDuration='PT").append(durationMs / 1000.0).append("S'")
            xml.append("><Period id='0'>")
            xml.append(track("video", base + "video.mp4"))
            xml.append(track("audio", base + "audio.m4a"))
            xml.append("</Period></MPD>")
            return xml.toString()
        }

        private fun track(type: String, url: String): String =
            "<AdaptationSet contentType='$type' mimeType='$type/mp4'>" +
                "<Representation id='$type' bandwidth='1000000'><BaseURL>$url</BaseURL></Representation></AdaptationSet>"
    }
}
