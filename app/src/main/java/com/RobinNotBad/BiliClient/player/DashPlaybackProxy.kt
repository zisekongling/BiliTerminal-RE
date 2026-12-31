package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.ByteString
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
    preload: DashPreload? = null,
    val muxed: Boolean = false,
    client: OkHttpClient? = null,
    private val resumeMs: Long = 0L,
    cacheDir: File? = null,
    private val liveFlv: Boolean = false
) : Closeable {
    /** 保留既有点播 Java 调用签名，直播模式只能通过新增参数显式开启。 */
    constructor(video: List<String>, audio: List<String>, durationMs: Long, cookies: String?,
                preload: DashPreload?, muxed: Boolean, client: OkHttpClient?, resumeMs: Long, cacheDir: File?) :
        this(video, audio, durationMs, cookies, preload, muxed, client, resumeMs, cacheDir, false)

    private val http = client ?: sharedMediaClient()
    private val ownsPool = false
    private val activeCalls = mutableSetOf<Call>()
    private val server: ServerSocket
    private val path = "/" + UUID.randomUUID() + "/"
    private val base: String
    /** 下载状态按音视频隔离，选中节点、竞速和首片都跟着同一条轨道。 */
    private inner class Track(
        val type: String,
        urls: List<String>,
        initialLength: Long,
        initialPrefix: ByteArray?
    ) {
        val sources = candidates(urls)
        val connected = AtomicBoolean()
        val raced = AtomicBoolean()
        @Volatile var preferred = -1
        @Volatile var length = initialLength
        @Volatile var prefix = initialPrefix
        val racers = Executors.newFixedThreadPool(3) { task ->
            Thread(task, "ijk-race-$type").apply { isDaemon = true }
        }

        fun snapshot(): TrackPrefix? {
            val bytes = prefix ?: return null
            val total = length
            return if (total >= bytes.size && bytes.isNotEmpty()) TrackPrefix(bytes, total) else null
        }

        fun ordered(): List<Pair<Int, HttpUrl>> = orderCandidates(sources, preferred)

        override fun toString() = type
    }

    private val video = Track(if (liveFlv) "live-flv" else "video", video, preload?.videoTotal ?: -1L, preload?.videoPrefix)
    private val audio = Track("audio", audio, preload?.audioTotal ?: -1L, preload?.audioPrefix)
    private val readAhead = cacheDir?.takeUnless { liveFlv }?.let { DashReadAheadCache(it) }

    private val demand = DashDemandGaps()
    internal fun demandInFlight(): Boolean = demand.inFlight()
    internal fun demandInterrupted(): Boolean = demand.interrupted()

    internal fun discardDemandBeforeSeek() = demand.invalidate()

    /** 只交接已完整读入的首片，连接、播放器和后台预读仍归旧代理。 */
    internal fun snapshot() = DashPreload(video.snapshot(), audio.snapshot())

    @Volatile var timelineStartMs = 0L
        private set
    // IJK 可能先请求音轨。两份清单共用视频分片起点，解析只在代理工作线程进行。
    private val videoWindow by lazy {
        val target = if (durationMs > 0 && resumeMs >= durationMs) 0L else resumeMs
        trackPlaylist(this.video, "video.mp4", target)?.also { timelineStartMs = it.startMs }
    }
    private val workers: ExecutorService = Executors.newFixedThreadPool(4)
    private val audioWindow by lazy {
        val start = if (resumeMs > 0) videoWindow?.startMs ?: 0L else 0L
        trackPlaylist(this.audio, "audio.m4a", start)
    }
    private val sockets: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap())
    /** 音视频轨共享换线冷却，避免弱网下两路轮番重连。 */
    @Volatile private var lastCdnSwitchMs = 0L


    init {
        server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        base = "http://127.0.0.1:" + server.localPort + path
        startBoundListener(server) {
            Thread({ accept() }, "ijk-dash").apply { isDaemon = true }.start()
        }
    }

    fun url(compat: Boolean = false): String = base + when {
        liveFlv -> "video.flv"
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
            if (liveFlv && !canRelayLiveFlv(raw)) continue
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
                // 工作池排队也可能跨一次用户 seek，不能等读到请求头才取代次。
                val epoch = demand.epoch
                workers.execute { serve(socket, epoch) }
            }
        } catch (_: Exception) {
            // Closing the listener wakes accept(); unexpected socket/dispatch failures also tear down.
        } finally {
            close()
            releaseSession()
        }
    }

    private fun serve(socket: Socket, epoch: Long) {
        try {
            socket.soTimeout = 12_000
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
                    liveFlv -> if (resource == "video.flv") forwardLiveFlv(range, out)
                    resource == "video.mp4" -> forward(video, range, out, socket, input, epoch)
                    muxed -> return
                    resource == "audio.m4a" -> forward(audio, range, out, socket, input, epoch)
                    resource == "manifest.mpd" -> sendManifest(out, manifest(base, durationMs), "application/dash+xml")
                    resource == "index.m3u8" -> sendManifest(out, DashHlsPlaylist.MASTER)
                    resource == "video.m3u8" -> sendManifest(out, videoWindow?.text)
                    resource == "audio.m3u8" -> sendManifest(out, audioWindow?.text)
                }
            }
        } catch (ignored: IOException) {
            // IJK 在 seek 或 release 时会直接断开旧的 range 请求，不算错误。
        } catch (e: Exception) {
            // 代理线程里的任何意外都不能漏给线程池：未捕获异常会走默认处理器，直接把 App 带崩。
            if (!server.isClosed) Logu.w("ijk-proxy", "代理请求异常 ${e.javaClass.simpleName}")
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
    private fun trackPlaylist(track: Track, file: String, start: Long): DashHlsPlaylist.Window? {
        val started = System.nanoTime()
        fun parse(bytes: ByteArray) = DashHlsPlaylist.window(
            bytes, track.length, file, start, alignAudio = track === audio
        )
        var header = track.prefix ?: ByteArray(0)
        if (track.length > 0 && header.isNotEmpty()) parse(header)?.let { return it }
        // 首个有界请求同时取得总长和索引。对拒绝超出文件长度的短片补一次单字节探测。
        val limit = DashHlsPlaylist.MAX_HEADER
        while (header.size < limit && (track.length <= 0 || header.size < track.length)) {
            val target = if (header.size < 16 * 1024) 16 * 1024 else limit
            val end = if (track.length > 0) minOf(track.length, target.toLong()) else target.toLong()
            val range = "bytes=${header.size}-${end - 1}"
            val opened = openWithRace(range, track, started)
            if (opened == null) {
                if (track.length > 0 || header.isNotEmpty()) return null
                val length = openSequential("bytes=0-0", track, started)?.use { it.total } ?: return null
                if (length <= 0 || length >= target) return null
                track.length = length
                continue
            }
            opened.use {
                if (it.total <= 0 || (track.length > 0 && it.total != track.length)) return null
                val input = it.response.body()?.byteStream() ?: return null
                val size = minOf(it.total, end).toInt()
                if (size <= header.size) return null
                skipFully(input, header.size - it.bodyStart)
                val next = header.copyOf(size)
                java.io.DataInputStream(input).readFully(next, header.size, size - header.size)
                track.length = it.total
                track.prefix = next
                header = next
            }
            parse(header)?.let { return it }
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
                                   var bodyStart: Long, val total: Long) : Closeable {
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

    /** 打开一个候选地址（含最多 3 跳同域 https 重定向）。 */
    private fun openOne(url: HttpUrl, range: String?, track: Track,
                        onCall: ((Call) -> Unit)? = null): OpenResult? {
        var u = url
        var hop = 0
        while (hop <= 3) {
            if (server.isClosed || (liveFlv && !liveFlvHopAllowed(u))) return null
            val call = http.newCall(mediaRequest(u, range, cookies))
            synchronized(activeCalls) {
                if (server.isClosed) return null
                activeCalls.add(call)
            }
            var response: Response? = null
            var transferred = false
            try {
                onCall?.invoke(call)
                response = call.execute()
                if ((response.code() == 200 || (!liveFlv && response.code() == 206)) && hasMediaBytes(response)) {
                    val opened = if (response.code() == 200) {
                        OpenResult(response, call, u, url.host(), 0L, response.body()?.contentLength() ?: -1L)
                    } else {
                        val start = MediaRange.parse(range)?.start ?: return null
                        val total = MediaRange.responseTotal(
                            response.header("Content-Range"), start, response.body()?.contentLength() ?: -1L
                        )
                        if (total != null) OpenResult(response, call, u, url.host(), start, total) else null
                    }
                    if (opened != null) {
                        transferred = true // 由使用响应体的调用方负责关闭。
                        return opened
                    }
                }
                val location = response.header("Location")
                val next = if (response.isRedirect && location != null) u.resolve(location) else null
                if (next == null || !next.isHttps || !NetWorkUtil.isBilibiliHost(next.host()) ||
                    (liveFlv && !liveFlvHopAllowed(next))) {
                    Logu.w("ijk-proxy", "$track HTTP ${response.code()}")
                    return null
                }
                u = next
            } catch (e: IOException) {
                if (!server.isClosed) Logu.w("ijk-proxy", "$track ${e.javaClass.simpleName}")
                return null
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

    private fun select(track: Track, index: Int, result: OpenResult, started: Long): OpenResult {
        track.preferred = index
        if (track.connected.compareAndSet(false, true) || index > 0) {
            val elapsed = (System.nanoTime() - started) / 1_000_000
            Logu.i("ijk-proxy", "$track #$index HTTP ${result.response.code()} ms=$elapsed")
        }
        return result
    }

    private fun openSequential(range: String?, track: Track, started: Long): OpenResult? {
        for ((index, url) in track.ordered()) {
            val result = openOne(url, range, track) ?: continue
            return select(track, index, result, started)
        }
        return null
    }

    /** 首次为每条轨道独立竞速。成功、全部结束、超时和释放都只能移交一个响应。 */
    private fun openWithRace(range: String?, track: Track, started: Long): OpenResult? {
        if (!DashSettings.cdnRace() || track.sources.size <= 1 || !track.raced.compareAndSet(false, true)) {
            return openSequential(range, track, started)
        }
        val ordered = track.ordered()
        val candidates = ordered.filterNot { isBlacklisted(it.second.host()) }.ifEmpty { ordered }.take(3)
        if (candidates.size <= 1) return openSequential(range, track, started)
        val ready = CountDownLatch(1)
        val calls = ArrayList<Pair<Int, Call>>()
        var selected: Pair<Int, OpenResult>? = null
        var finished = false
        var remaining = candidates.size
        for ((index, url) in candidates) {
            track.racers.execute {
                try {
                    val result = openOne(url, range, track) { call ->
                        val cancel = synchronized(calls) {
                            if (!finished) calls.add(index to call)
                            finished
                        }
                        if (cancel) call.cancel()
                    } ?: return@execute
                    val keep = synchronized(calls) {
                        if (finished || selected != null) false else {
                            selected = index to result
                            ready.countDown()
                            true
                        }
                    }
                    if (!keep) result.close()
                } catch (e: Exception) {
                    if (!server.isClosed) Logu.w("ijk-proxy", "$track 竞速异常 ${e.javaClass.simpleName}")
                } finally {
                    synchronized(calls) {
                        remaining--
                        if (remaining == 0) ready.countDown()
                    }
                }
            }
        }
        try {
            ready.await(3, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        val winner = synchronized(calls) {
            finished = true
            selected
        }
        val stopping = server.isClosed || Thread.currentThread().isInterrupted
        for ((index, call) in calls) {
            if (stopping || index != winner?.first) runCatching { call.cancel() }
        }
        if (stopping) {
            winner?.second?.close()
            return null
        }
        if (winner == null) return openSequential(range, track, started)
        return select(track, winner.first, winner.second, started)
    }

    /**
     * 直播是实时、不可定位的长流。IJK 可能附带 bytes=0-，但 CDN 不接受静态首字节探测，
     * 因此只做一次不带 Range 的 GET，保留原 URL 签名。不同 CDN 由播放器既有错误预算切换，
     * 不把另一场/另一时刻的流拼在此连接内。监听和上游 Call 仍由本实例负责释放。
     */
    private fun forwardLiveFlv(range: String?, out: OutputStream) {
        if (MediaRange.parse(range)?.start != 0L) {
            write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nConnection: close\r\n\r\n")
            return
        }
        val origin = video.sources.firstOrNull()
        val opened = origin?.let { openOne(it, null, video) }
        if (opened == null) {
            write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
            return
        }
        opened.use {
            val body = it.response.body()
            // 检查真实 FLV 文件头而不是信任 Content-Type：拦截防盗链 HTML、HLS 等错误载体。
            val valid = try {
                body?.source()?.rangeEquals(0, ByteString.encodeUtf8("FLV")) == true
            } catch (_: IOException) { false }
            if (!valid) {
                Logu.w("ijk-proxy", "live FLV 响应不是 FLV")
                write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                return
            }
            Logu.i("ijk-proxy", "live FLV HTTP 200")
            write(out, "HTTP/1.1 200 OK\r\nContent-Type: video/x-flv\r\nConnection: close\r\nAccept-Ranges: none\r\n\r\n")
            // 不伪造总长度、不预读、不写盘、不用 Range。在 EOF/网络错误时让既有播放器恢复策略处理。
            copyPlain(body!!.byteStream(), out)
        }
    }

    private fun forward(track: Track, range: String?, out: OutputStream, peer: Socket, input: InputStream, generation: Long) {
        val started = System.nanoTime()
        val requested = MediaRange.parse(range)
        if (requested == null) {
            write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nConnection: close\r\n\r\n")
            return
        }
        val start = requested.start
        val endReq = requested.end
        var total = track.length
        var reused: OpenResult? = null
        if (total <= 0 && readAhead != null && track === video) {
            // 磁盘预读要独占生产者连接，仍先探 1 字节拿总长。探测只走单线（1 字节不值得多线竞速），
            // 读完那 1 字节再关，让 OkHttp 把连接放回池里给后续拉流复用，不再重新握手。
            val probe = openSequential("bytes=0-0", track, started)
            if (probe == null) {
                write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                return
            }
            total = probe.total
            track.length = total
            if (probe.response.code() == 200) reused = probe else {
                runCatching { probe.response.body()?.byteStream()?.read() }
                probe.close()
            }
        } else if (total <= 0) {
            // 未知总长时首个请求直接用客户端起点和有界终点打开上游：206 的 Content-Range 同时给出总长，
            // 响应体就是要发给播放器的正式数据，直接接着读即可，
            // 不再「1 字节探测 → 关连接 → 重新握手」白等一轮 RTT。
            val span = firstFetchSpan()
            val spanEnd = endReq ?: (if (start > Long.MAX_VALUE - span) Long.MAX_VALUE
            else start + span - 1)
            val opened = openWithRace("bytes=$start-$spanEnd", track, started)
            if (opened == null) {
                write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                return
            }
            total = opened.total
            track.length = total
            reused = opened
        }
        try {
            if (total <= 0) {
                // Origin ignores ranges and streams without a length. A normal 200 is readable
                // sequentially; don't fabricate a 206 or a Content-Length for a seek.
                val response = reused?.response ?: return
                write(out, "HTTP/1.1 200 OK\r\nConnection: close\r\nAccept-Ranges: none\r\n\r\n")
                response.body()?.byteStream()?.let { copyPlain(it, out) }
                return
            }
            if (start >= total) {
                write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nConnection: close\r\n\r\n")
                return
            }
            val end = minOf(endReq ?: (total - 1), total - 1)
            val prefix = track.prefix
            val prefixEnd = minOf(end + 1, prefix?.size?.toLong() ?: 0)
            val upstreamStart = maxOf(start, prefixEnd)
            // 首字节探测也可能来自 IJK，等它真正开始读媒体再启动后台预读。
            val cache = readAhead?.takeIf { track === video && reused == null && upstreamStart < end }
            val first = when {
                reused != null -> reused
                upstreamStart > end || cache != null -> null
                else -> openWithRace("bytes=$upstreamStart-$end", track, started) ?: run {
                    write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                    return
                }
            }
            var ticket: DashDemandGaps.Request? = null
            try {
                if (first != null && first.total > 0 && first.total != total) {
                    write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                    return
                }
                val status = if (range == null) "200 OK" else "206 Partial Content"
                val ct = if (track === video) "video/mp4" else "audio/mp4"
                write(out, "HTTP/1.1 $status\r\nConnection: close\r\nContent-Type: $ct\r\nAccept-Ranges: bytes\r\n")
                if (range != null) write(out, "Content-Range: bytes $start-$end/$total\r\n")
                write(out, "Content-Length: ${end - start + 1}\r\n\r\n")
                if (!muxed) ticket = demand.begin(generation,
                    if (track === video) DashDemandGaps.Track.VIDEO else DashDemandGaps.Track.AUDIO, start..end)
                if (prefix != null && start < prefixEnd) out.write(prefix, start.toInt(), (prefixEnd - start).toInt())
                var next = upstreamStart
                if (cache != null) {
                    next = cache.transfer(upstreamStart, end, total, out) { from, to, sink ->
                        // 这里的 sink 是磁盘生产者。取消/写盘失败不属于解码器的缺口。
                        streamRange(sink, track, from, to, total)
                    }
                } else if (first != null) {
                    next = pumpWithBackup(out, track, upstreamStart, end, total, first)
                }
                if (!server.isClosed && next <= end) next = streamRange(out, track, next, end, total)
                out.flush()
                // 完整的 Range 才能补账；断流只在消费者还等着响应时生效。
                if (!server.isClosed && (next > end || ticket != null && waitingForBody(peer, input))) {
                    demand.finish(ticket, next)
                }
            } finally {
                demand.cancel(ticket)
                if (first !== reused) first?.close()
            }
        } finally {
            reused?.close()
        }
    }

    // 请求是一次性 GET（已声明 Connection: close），读侧暂无后续数据才仍视作活跃消费者。
    // 只在真正的上游截断后探测一次；对已送完的响应与正常流量无额外等待。
    private fun waitingForBody(peer: Socket, input: InputStream): Boolean = try {
        peer.soTimeout = 2
        input.read()
        false
    } catch (_: java.net.SocketTimeoutException) { true } catch (_: IOException) { false }

    /**
     * 从 [startPos] 开始把剩下的字节（到 [endInc]）发给播放器，中途可换 CDN 续传。
     *
     * [pumpWithBackup] 管理同一条连续响应内的慢速交接；提前 EOF 或读失败才需要重新打开 Range。
     */
    private fun streamRange(out: OutputStream, track: Track, startPos: Long, endInc: Long, total: Long): Long {
        var pos = startPos
        var attempts = 0
        while (pos <= endInc && attempts < 8 && !server.isClosed) {
            attempts++
            val pool = track.ordered()
            var r: OpenResult? = null
            var idx = -1
            for ((i, u) in pool) {
                val range = "bytes=$pos-$endInc"
                r = openOne(u, range, track)
                if (r != null && r.total == total) { idx = i; break }
                r?.close()
                r = null
            }
            if (r == null) break
            track.preferred = idx
            try {
                pos = pumpWithBackup(out, track, pos, endInc, total, r)
            } finally {
                runCatching { r.close() }
            }
            if (pos > endInc) break
        }
        return pos
    }

    /** 备线实测吞吐探针：已读字节在交接时直接写给播放器，不交接就随连接一起丢弃。 */
    private class SpeedProbe(val result: OpenResult, val index: Int,
                             val bytes: ByteArray, val count: Int, val kbps: Long)

    /**
     * 低速不是断线。只有备线实测吞吐**明显高于当前线**才交接连接并拉黑旧节点；
     * 整体弱网下所有线路都慢时保留当前仍在出数据的响应，避免每秒掐断重连反而更卡。
     * 真正提前 EOF 仍走外层有界重试。
     */
    private fun pumpWithBackup(out: OutputStream, track: Track, start: Long,
                               end: Long, total: Long, first: OpenResult): Long {
        var current = first
        var pos = start
        val tried = mutableSetOf<String>()
        try {
            while (!server.isClosed) {
                tried.add(current.candidateHost)
                tried.add(current.url.host())
                val alternatives = track.ordered().filter { (_, url) ->
                    url.host() !in tried && !isBlacklisted(url.host())
                }
                val body = current.response.body()?.byteStream() ?: return pos
                try { skipFully(body, pos - current.bodyStart) } catch (_: IOException) { return pos }
                val result = pump(out, track, body, pos, end, current.url, alternatives.isNotEmpty())
                pos = result.first
                if (!result.second || server.isClosed) return pos

                val currentKbps = result.third
                if (System.currentTimeMillis() - lastCdnSwitchMs < 3000L) {
                    Logu.w("ijk-proxy", "$track 换线冷却中，保留当前连接继续出数据")
                    return pump(out, track, body, pos, end, current.url, false).first
                }
                val thresholdKbps = DashSettings.switchKbps().toLong()
                // 几十 KB/s 下不要求绝对达到 200KB/s，否则永远换不到更快的备线；
                // 下限取 min(配置阈值, max(60KB/s, 当前*2))，且备线至少比当前快 50%。
                val minAcceptableKbps = minOf(
                    thresholdKbps,
                    maxOf(WeakNetworkPolicy.CRITICAL_MEDIA_KBPS, currentKbps * 2)
                )
                var next: SpeedProbe? = null
                for ((index, candidate) in alternatives) {
                    if (server.isClosed) return pos
                    if (!tried.add(candidate.host())) continue
                    val opened = openOne(candidate, "bytes=$pos-$end", track) ?: continue
                    val actualHost = opened.url.host()
                    if (!((actualHost == candidate.host() || actualHost !in tried) && opened.total == total &&
                            opened.bodyStart == pos && opened.response.code() == 206 &&
                            MediaRange.covers(opened.response.header("Content-Range"), pos, end, total) &&
                            !isBlacklisted(actualHost))) {
                        opened.close()
                        continue
                    }
                    val probe = probeSpeed(opened, pos, end, index)
                    // 备线须读到足够样本、满足绝对吞吐下限且比当前快至少 50%，才值得付断连重连代价。
                    if (probe != null && probe.count >= 2048 &&
                        probe.kbps >= minAcceptableKbps &&
                        probe.kbps >= currentKbps * 3 / 2) {
                        next = probe
                        break
                    }
                    opened.close()
                }
                if (next == null) {
                    Logu.w("ijk-proxy", "$track 备线均不更快，保留当前连接继续出数据")
                    return pump(out, track, body, pos, end, current.url, false).first
                }
                out.write(next.bytes, 0, next.count)
                pos += next.count
                lastCdnSwitchMs = System.currentTimeMillis()
                Logu.w("ijk-proxy", "$track 备线 ${next.kbps}KB/s 胜出（当前 ${currentKbps}KB/s），交接并拉黑 ${current.url.host()}")
                val old = current
                current = next.result
                // 测速已消费 probe.count 字节，响应体起点随之推进，避免下轮重复 skip 丢数据。
                current.bodyStart = pos
                track.preferred = next.index
                old.close()
                blacklist(old.url)
                if (pos > end) return pos
            }
            return pos
        } finally {
            if (current !== first) current.close()
        }
    }

    /** 从备线同一偏移读一小段测速，最多 8 KiB；不写 out，由调用方决定是否交接。 */
    private fun probeSpeed(opened: OpenResult, pos: Long, end: Long, index: Int): SpeedProbe? {
        val input = opened.response.body()?.byteStream() ?: return null
        val max = minOf(8 * 1024L, end - pos + 1).toInt()
        val buf = ByteArray(max)
        val startNs = System.nanoTime()
        var count = 0
        while (count < max && !server.isClosed) {
            val n = try { input.read(buf, count, max - count) } catch (_: IOException) { -1 }
            if (n <= 0) break
            count += n
        }
        if (server.isClosed) return null
        val elapsedMs = maxOf(1L, (System.nanoTime() - startNs) / 1_000_000L)
        val kbps = count * 1000L / elapsedMs / 1024L
        return SpeedProbe(opened, index, buf, count, kbps)
    }

    /**
     * 把 [body] 的字节写到 [out]，直到写满到 [endInc] 或上游提前结束。
     *
     * 每 500ms 算一次吞吐；连续两个窗口低于阈值就返回 (pos, true, 最近窗口 kbps) 交给调用方评估换 CDN。
     */
    private fun pump(out: OutputStream, track: Track, body: InputStream,
                     startPos: Long, endInc: Long, url: HttpUrl, checkSpeed: Boolean): Triple<Long, Boolean, Long> {
        var pos = startPos
        val buffer = ByteArray(32768)
        val thresholdKbps = if (checkSpeed) DashSettings.switchKbps().toLong() else 0L
        var readTimeNs = 0L
        var windowBytes = 0L
        var slowStreak = 0
        var lastKbps = 0L
        while (pos <= endInc) {
            val toRead = minOf(buffer.size.toLong(), endInc - pos + 1).toInt()
            val readStart = System.nanoTime()
            val n = try {
                body.read(buffer, 0, toRead)
            } catch (e: IOException) {
                -1
            }
            if (n <= 0) break
            // 只计上游读取耗时，out.write 的回环阻塞与 CDN 速度无关。
            readTimeNs += System.nanoTime() - readStart
            out.write(buffer, 0, n)
            pos += n
            windowBytes += n
            if (readTimeNs >= 500_000_000L) {
                val kbps = windowBytes * 1000L / (readTimeNs / 1_000_000L) / 1024L
                lastKbps = kbps
                // 持续回报真实吞吐，即使已关闭换线测速，弱网判定仍能反映限速链路。
                WeakNetworkMonitor.recordMediaKbps(kbps)
                if (checkSpeed) {
                    if (kbps < thresholdKbps) slowStreak++ else slowStreak = 0
                    if (slowStreak >= 2 && pos <= endInc) {
                        Logu.w("ijk-proxy", "$track 吞吐 ${kbps}KB/s 低于 ${thresholdKbps}KB/s（${url.host()}），评估换 CDN")
                        return Triple(pos, true, kbps)
                    }
                }
                readTimeNs = 0L
                windowBytes = 0L
            }
        }
        return Triple(pos, false, lastKbps)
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
        demand.invalidate()
    }

    /** Runs exactly once, on the listener thread. Never cancel other sessions sharing an injected client. */
    private fun releaseSession() {
        val remaining = synchronized(activeCalls) { activeCalls.toList() }
        for (call in remaining) runCatching { call.cancel() }
        for (socket in sockets) runCatching { socket.close() }
        sockets.clear()
        workers.shutdownNow()
        video.racers.shutdownNow()
        audio.racers.shutdownNow()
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

        @Volatile
        private var sharedMediaClientField: OkHttpClient? = null

        internal fun sharedMediaClient(): OkHttpClient {
            sharedMediaClientField?.let { return it }
            synchronized(this) {
                return sharedMediaClientField ?: mediaClient().also { sharedMediaClientField = it }
            }
        }

        private fun mediaClient(): OkHttpClient = NetWorkUtil.setOkHttpSsl(OkHttpClient.Builder())
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(NetWorkUtil.Inet4Selector())
            // 媒体流断连也要计入弱网监控；成功样本由 pump 按真实吞吐回报，
            // 不把整段下载时长当 RTT 污染 API 的延迟统计。
            .addInterceptor(NetWorkUtil.NetworkTelemetryInterceptor(true))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()

        private val blacklist = ConcurrentHashMap<String, Long>()
        private const val MAX_BLACKLIST = 64

        /**
         * 未知总长时首次请求一次向上游要的字节上限：常见短视频整条落在这一段内，
         * 一次请求就播完；更长的文件在这段送完后由 streamRange 续传剩余部分。
         */
        private const val FIRST_FETCH_SPAN = 4 * 1024 * 1024L

        /** 按实测带宽决定单次 Range 上限：几十 KB/s 下 4MB 要下两分钟，缩短分段以控制重连损失。 */
        private fun firstFetchSpan(): Long = when {
            WeakNetworkMonitor.recentMediaKbps() in 0..WeakNetworkPolicy.CRITICAL_MEDIA_KBPS ->
                512 * 1024L
            WeakNetworkMonitor.currentQuality() == WeakNetworkPolicy.NetworkQuality.SLOW ->
                1024 * 1024L
            else -> FIRST_FETCH_SPAN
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
