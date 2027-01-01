package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.AsyncTimeout
import okio.ByteString
import java.io.ByteArrayOutputStream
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
        val initial: TrackPrefix?
    ) {
        val sources = candidates(urls)
        val connected = AtomicBoolean()
        val raced = AtomicBoolean()
        @Volatile var preferred = -1
        // 缓存了跨窗口索引时，不能先把旧前缀/长度交出去：先核对其表示身份。
        val inheritedIndex = initial?.hls?.takeIf {
            !muxed && !liveFlv && it.usable(sources, initial.total, durationMs, type == "audio", System.nanoTime())
        }
        @Volatile var length = if (initial?.hls != null) -1L else initial?.total ?: -1L
        @Volatile var prefix = if (initial?.hls != null) null else initial?.bytes
        @Volatile var indexSnapshot: HlsIndexSnapshot? = null
        // 只允许初次完整而且每次都用同一确切 URL + 明确强 ETag 的索引数据形成计划。
        private var indexProvenance = sources.size == 1 && (initial == null || initial.hls != null) && !muxed && !liveFlv
        val racers = Executors.newFixedThreadPool(3) { task ->
            Thread(task, "ijk-race-$type").apply { isDaemon = true }
        }

        private val strongTags = HashMap<HttpUrl, String>()
        private val mismatchedSources = HashSet<HttpUrl>()
        @Synchronized fun inconsistent(candidate: HttpUrl): Boolean = candidate in mismatchedSources
        @Synchronized fun rejectRepresentation(candidate: HttpUrl) { mismatchedSources.add(candidate) }
        @Synchronized fun tagFor(url: HttpUrl): String? = strongTags[url]
        @Synchronized fun acceptsTag(url: HttpUrl, tag: String?, raw: String?, sent: String?, code: Int): Boolean {
            val expected = strongTags[url]
            if (expected != null && (if (raw != null) tag != expected else code != 206 || sent != expected)) {
                return false
            }
            if (tag != null && expected == null && strongTags.size < 32) strongTags[url] = tag
            return true
        }

        @Synchronized fun recordIndexProvenance(url: HttpUrl, rawTag: String?) {
            if (indexProvenance && (sources.singleOrNull() != url || strongETag(rawTag) == null)) indexProvenance = false
        }
        @Synchronized fun seedIndexTag(saved: HlsIndexSnapshot) {
            strongTags[saved.source] = saved.tag
        }
        @Synchronized fun rememberIndex(plan: DashHlsPlaylist.Plan) {
            if (!indexProvenance || !plan.reusable(durationMs)) return
            val source = sources.singleOrNull() ?: return
            val tag = strongTags[source] ?: return
            indexSnapshot = HlsIndexSnapshot(source, tag, length, durationMs, type == "audio", System.nanoTime(), plan)
        }

        fun snapshot(): TrackPrefix? {
            val bytes = prefix ?: return null
            val total = length
            return if (total >= bytes.size && bytes.isNotEmpty()) TrackPrefix(bytes, total, indexSnapshot) else null
        }

        fun ordered(): List<Pair<Int, HttpUrl>> = orderCandidates(sources, preferred)

        override fun toString() = type
    }

    private val video = Track(if (liveFlv) "live-flv" else "video", video, preload?.video)
    private val audio = Track("audio", audio, preload?.audio)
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
    @Volatile private var lastCdnSwitchNs: Long? = null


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
        // 强标签的同 URI 一字节条件请求确认旧索引仍属于当前表示。
        // 失败不滥用旧偏移量，不额外延长既有2.5秒预算；交回现有兼容降级。
        track.inheritedIndex?.takeIf {
            it.usable(track.sources, track.initial?.total ?: -1L, durationMs,
                track === audio, System.nanoTime())
        }?.let { saved ->
            track.seedIndexTag(saved)
            val deadline = ProbeDeadline().apply { timeout(2500, TimeUnit.MILLISECONDS); enter() }
            try {
                val response = openOne(saved.source, "bytes=0-0", track, deadline::attach) ?: return null
                response.use {
                    if (deadline.expired || it.url != saved.source || it.response.code() != 206 ||
                        it.bodyStart != 0L || it.bodyLast != 0L || it.total != saved.total ||
                        strongETag(it.response.header("ETag")) != saved.tag) return null
                    val prefix = track.initial?.bytes ?: return null
                    val first = try { it.response.body()?.byteStream()?.read() } catch (_: IOException) { null }
                    if (deadline.expired || prefix.isEmpty() || first != (prefix[0].toInt() and 0xff)) return null
                    track.length = saved.total
                    track.prefix = prefix
                    // TTL 固定：重复寻位不会不断延长旧元数据寿命。
                    track.indexSnapshot = saved
                    return saved.plan.window(file, start, track === audio)
                }
            } finally { deadline.exit() }
        }
        var foundIndex = false
        fun parse(bytes: ByteArray): DashHlsPlaylist.Window? {
            val index = DashHlsPlaylist.firstIndex(bytes, track.length) ?: return null
            foundIndex = true
            var deadline: ProbeDeadline? = null
            try {
                val plan = DashHlsPlaylist.completePlan(index, bytes, track.length, durationMs,
                    alignAudio = track === audio) { offset ->
                    // 只沿真实索引给出的相邻偏移读取；全部后续索引共用小预算。
                    val limit = deadline ?: ProbeDeadline().also {
                        it.timeout(2500, TimeUnit.MILLISECONDS)
                        it.enter()
                        deadline = it
                    }
                    nextIndexBytes(track, offset, limit)
                } ?: return null
                track.rememberIndex(plan)
                return plan.window(file, start, track === audio)
            } finally { deadline?.exit() }
        }
        var header = track.prefix ?: ByteArray(0)
        val seam = StreamSeam()
        if (header.isNotEmpty()) seam.record(0, header, 0, header.size)
        if (track.length > 0 && header.isNotEmpty()) {
            val result = parse(header)
            if (foundIndex) return result
        }
        // 首个有界请求同时取得总长和索引。对拒绝超出文件长度的短片补一次单字节探测。
        val limit = DashHlsPlaylist.MAX_HEADER
        while (header.size < limit && (track.length <= 0 || header.size < track.length)) {
            val target = if (header.size < 16 * 1024) 16 * 1024 else limit
            val end = if (track.length > 0) minOf(track.length, target.toLong()) else target.toLong()
            val opened = openInitial(header.size.toLong(), end - 1, track, seam, started)
            if (opened == null) {
                if (track.length > 0 || header.isNotEmpty()) return null
                val length = openSequential("bytes=0-0", track, started)?.use { it.total } ?: return null
                if (length <= 0 || length >= target) return null
                track.length = length
                continue
            }
            opened.use {
                if (it.total <= 0 || (track.length > 0 && it.total != track.length)) return null
                val size = minOf(it.total, end).toInt()
                if (size <= header.size) return null
                val buffer = ByteArrayOutputStream(size)
                buffer.write(header)
                val retry = RetryOrder()
                val last = size - 1L
                var pos = pumpWithBackup(buffer, track, header.size.toLong(), last, it.total, it, retry, seam)
                if (pos <= last && !server.isClosed) {
                    // 旧解码器先读 HLS 索引；其 206 也可能短读。只补索引的缺口，不记作播放需求。
                    pos = streamRange(buffer, track, pos, last, it.total, retry, seam)
                }
                if (pos <= last) return null
                header = buffer.toByteArray()
                track.length = it.total
                track.prefix = header
            }
            val result = parse(header)
            if (foundIndex) return result
        }
        return null
    }

    private fun nextIndexBytes(track: Track, offset: Long, deadline: ProbeDeadline): ByteArray? {
        if (offset < 0L || offset >= track.length) return null
        val end = offset + minOf(DashHlsPlaylist.NEXT_HEADER.toLong(), track.length - offset) - 1L
        for ((_, candidate) in track.ordered()) {
            if (server.isClosed || deadline.expired) return null
            val opened = openOne(candidate, "bytes=$offset-$end", track, deadline::attach) ?: continue
            opened.use {
                if (it.response.code() != 206 || it.bodyStart != offset || it.total != track.length) return@use
                val input = it.response.body()?.byteStream() ?: return@use
                val data = ByteArray((minOf(it.bodyLast, end) - offset + 1).toInt())
                var count = 0
                while (count < data.size && !server.isClosed && !deadline.expired) {
                    val n = try { input.read(data, count, data.size - count) } catch (_: IOException) { -1 }
                    if (n <= 0) break
                    count += n
                }
                if (count >= 8 && !deadline.expired) return if (count == data.size) data else data.copyOf(count)
            }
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
    private inner class OpenResult(val response: Response, private val call: Call, val url: HttpUrl, val candidate: HttpUrl,
                                   var bodyStart: Long, val bodyLast: Long, val total: Long, val strongTag: String?) : Closeable {
        private val closed = AtomicBoolean()
        val seamToken = Any()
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
            if (server.isClosed || track.inconsistent(url) || (liveFlv && !liveFlvHopAllowed(u))) return null
            val expectedTag = if (liveFlv || range == null) null else track.tagFor(u)
            val request = mediaRequest(u, range, cookies)
            val call = http.newCall(if (expectedTag == null) request else
                request.newBuilder().header("If-Range", expectedTag).build())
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
                    val rawTag = response.header("ETag")
                    val tag = strongETag(rawTag) ?: expectedTag?.takeIf { rawTag == null && response.code() == 206 }
                    val opened = if (response.code() == 200) {
                        val total = response.body()?.contentLength() ?: -1L
                        OpenResult(response, call, u, url, 0L, if (total > 0) total - 1 else -1, total, tag)
                    } else {
                        val request = MediaRange.parse(range) ?: return null
                        val bounds = MediaRange.responseBounds(
                            response.header("Content-Range"), request.start, response.body()?.contentLength() ?: -1L
                        )
                        if (bounds != null && (request.end == null || bounds.last <= request.end))
                            OpenResult(response, call, u, url, request.start, bounds.last, bounds.total, tag) else null
                    }
                    if (opened != null && (track.length <= 0 || opened.total == track.length) &&
                        (liveFlv || track.acceptsTag(u, tag, rawTag, expectedTag, response.code()))) {
                        track.recordIndexProvenance(u, rawTag)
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
            val seam = StreamSeam()
            if (prefix != null && prefixEnd > 0 && upstreamStart == prefixEnd) {
                seam.record(0, prefix, 0, prefixEnd.toInt())
            }
            // 首字节探测也可能来自 IJK，等它真正开始读媒体再启动后台预读。
            val cache = readAhead?.takeIf { track === video && reused == null && upstreamStart < end }
            val first = when {
                reused != null -> reused
                upstreamStart > end || cache != null -> null
                else -> openInitial(upstreamStart, end, track, seam, started) ?: run {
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
                val retry = RetryOrder()
                var next = upstreamStart
                if (cache != null) {
                    val producerSeam = seam.fork()
                    var consumerPos = upstreamStart
                    val consumer = object : OutputStream() {
                        override fun write(value: Int) = write(byteArrayOf(value.toByte()))
                        override fun write(bytes: ByteArray, off: Int, len: Int) {
                            out.write(bytes, off, len)
                            seam.recordFrom(null, consumerPos, bytes, off, len)
                            consumerPos += len
                        }
                    }
                    next = cache.transfer(upstreamStart, end, total, consumer) { from, to, sink ->
                        // 磁盘生产者跨批次相邻时同样检查边界；不把预读失败当解码器缺口。
                        streamRange(sink, track, from, to, total, seam = producerSeam)
                    }
                } else if (first != null) {
                    next = pumpWithBackup(out, track, upstreamStart, end, total, first, retry, seam)
                }
                if (!server.isClosed && next <= end) next = streamRange(out, track, next, end, total, retry, seam)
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

    private fun strongETag(value: String?): String? = value?.takeIf {
        it.length in 2..256 && it.first() == '"' && it.last() == '"' &&
            it.substring(1, it.length - 1).all { c -> c == '!' || c in '#'..'~' || c in '\u0080'..'\u00ff' }
    }

    /** 拼接边界的有限校验窗口；不是整轨哈希，也不把不同 URI 的 ETag 当同一对象证明。 */
    private class StreamSeam {
        private val tail = ByteArray(1024)
        private var count = 0
        private var next = -1L
        private var sinceOpened = 0L
        private var lastUrl: HttpUrl? = null
        private var lastTag: String? = null
        private var lastToken: Any? = null

        fun hasBytesAt(pos: Long) = count > 0 && next == pos
        fun canUseExact(candidate: HttpUrl, pos: Long): Boolean =
            hasBytesAt(pos) && lastUrl == candidate && lastTag != null

        fun verifiesExact(result: OpenResult, pos: Long): Boolean =
            canUseExact(result.url, pos) && result.strongTag == lastTag

        fun overlap(pos: Long): Int = if (!hasBytesAt(pos)) 0 else
            minOf(count.toLong(), maxOf(1L, sinceOpened / 2)).toInt()

        /** 只采用真正写出的字节所属响应；没有新字节的失败不能偷换证明来源。 */
        fun recordFrom(result: OpenResult?, pos: Long, bytes: ByteArray, off: Int, length: Int) {
            if (lastToken !== result?.seamToken) {
                sinceOpened = 0
                lastUrl = result?.url
                lastTag = result?.strongTag
                lastToken = result?.seamToken
            }
            record(pos, bytes, off, length)
        }

        fun record(pos: Long, bytes: ByteArray, off: Int, length: Int) {
            if (pos != next) { count = 0; sinceOpened = 0 }
            if (length >= tail.size) {
                System.arraycopy(bytes, off + length - tail.size, tail, 0, tail.size)
                count = tail.size
            } else {
                val retain = minOf(count, tail.size - length)
                System.arraycopy(tail, count - retain, tail, 0, retain)
                System.arraycopy(bytes, off, tail, retain, length)
                count = retain + length
            }
            next = pos + length
            sinceOpened += length
        }

        fun matches(bytes: ByteArray, length: Int): Boolean =
            (0 until length).all { bytes[it] == tail[count - length + it] }

        fun fork(): StreamSeam = StreamSeam().also { copy ->
            copy.count = count
            copy.next = next
            copy.sinceOpened = sinceOpened
            copy.lastUrl = lastUrl
            copy.lastTag = lastTag
            copy.lastToken = lastToken
            System.arraycopy(tail, 0, copy.tail, 0, count)
        }
    }

    /** 只在实际接续时把请求起点往前挪至已知边界；不新增一个独立探测请求。 */
    private fun openContinuous(candidate: HttpUrl, start: Long, end: Long, track: Track, seam: StreamSeam,
                               onCall: ((Call) -> Unit)? = null, probe: Boolean = false): OpenResult? {
        if (track.inconsistent(candidate)) return null
        val overlap = seam.overlap(start)
        var exact = overlap == 0 || seam.canUseExact(candidate, start)
        repeat(2) {
            val requestStart = if (exact) start else start - overlap
            val opened = openOne(candidate, "bytes=$requestStart-$end", track, onCall) ?: return null
            var accepted = false
            try {
                if (opened.bodyLast < start) return null
                if (probe && opened.response.code() != 206) return null
                // 转向新 URI 时旧强标签失效；仅这类定位变化才可能补发一次带重叠的请求。
                if (exact && overlap > 0 && !seam.verifiesExact(opened, start)) {
                    exact = false
                    return@repeat
                }
                if (!exact) {
                    val input = opened.response.body()?.byteStream() ?: return null
                    // 忽略 Range 的 200 只能有限跳过，避免为检查边界从开头盲读整个视频。
                    if (requestStart - opened.bodyStart > 64 * 1024) return null
                    skipFully(input, requestStart - opened.bodyStart)
                    val check = ByteArray(overlap)
                    java.io.DataInputStream(input).readFully(check)
                    if (!seam.matches(check, overlap)) {
                        track.rejectRepresentation(candidate)
                        if (!server.isClosed) Logu.w("ijk-proxy", "$track 续传边界不一致，拒绝拼接")
                        return null
                    }
                    // 只有重叠、没有一个新字节的响应不能消耗八次恢复预算。
                    if (!hasMediaBytes(opened.response)) return null
                    opened.bodyStart = start
                }
                accepted = true
                return opened
            } catch (_: IOException) {
                return null
            } finally { if (!accepted) opened.close() }
        }
        return null
    }

    private fun openInitial(start: Long, end: Long, track: Track, seam: StreamSeam, started: Long): OpenResult? {
        if (!seam.hasBytesAt(start)) return openWithRace("bytes=$start-$end", track, started)
        for ((index, candidate) in track.ordered()) {
            val opened = openContinuous(candidate, start, end, track, seam) ?: continue
            return select(track, index, opened, started)
        }
        return null
    }

    /** 一次需求内部的断流记账：只降权真正少交了约定字节的 URL，不改全局黑名单。 */
    private class RetryOrder {
        private val cuts = HashMap<HttpUrl, Int>()
        fun cut(url: HttpUrl) { cuts[url] = (cuts[url] ?: 0) + 1 }
        fun order(pool: List<Pair<Int, HttpUrl>>) = if (cuts.isEmpty()) pool
            else pool.sortedBy { cuts[it.second] ?: 0 }
    }

    /**
     * 从 [startPos] 开始把剩下的字节（到 [endInc]）发给播放器，中途可换 CDN 续传。
     *
     * [pumpWithBackup] 管理同一条连续响应内的慢速交接；提前 EOF 或读失败才需要重新打开 Range。
     */
    private fun streamRange(out: OutputStream, track: Track, startPos: Long, endInc: Long,
                            total: Long, retry: RetryOrder = RetryOrder(), seam: StreamSeam = StreamSeam()): Long {
        var pos = startPos
        var attempts = 0
        while (pos <= endInc && attempts < 8 && !server.isClosed) {
            attempts++
            val pool = retry.order(track.ordered())
            var r: OpenResult? = null
            var idx = -1
            for ((i, u) in pool) {
                r = openContinuous(u, pos, endInc, track, seam)
                if (r != null && r.total == total) { idx = i; break }
                r?.close()
                r = null
            }
            if (r == null) break
            track.preferred = idx
            try {
                pos = pumpWithBackup(out, track, pos, endInc, total, r, retry, seam)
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
                               end: Long, total: Long, first: OpenResult, retry: RetryOrder, seam: StreamSeam): Long {
        var current = first
        var pos = start
        val tried = mutableSetOf<String>()
        var failures = 0
        var retryAfterNs: Long? = null
        try {
            while (!server.isClosed) {
                tried.add(current.candidate.host())
                tried.add(current.url.host())
                val alternatives = track.ordered().filter { (_, url) ->
                    url.host() !in tried && !isBlacklisted(url.host())
                }
                val last = minOf(end, current.bodyLast)
                // 206 可能合法地只覆盖首段；也不能把 chunked 响应中超出所声明区间的字节交给播放器。
                fun finished(next: Long): Long {
                    if (!server.isClosed && next <= last) retry.cut(current.candidate)
                    return next
                }
                val body = current.response.body()?.byteStream() ?: return finished(pos)
                try { skipFully(body, pos - current.bodyStart) } catch (_: IOException) { return finished(pos) }
                val result = pump(out, track, body, pos, last, current.url, alternatives.isNotEmpty() && failures < 3, seam, current)
                pos = result.first
                if (!result.second || server.isClosed) return finished(pos)

                val currentKbps = result.third
                // 返回测速窗口时原响应已经读到 pos。继续同一流时不可再次跳过已交付字节。
                current.bodyStart = pos
                val now = System.nanoTime()
                if (lastCdnSwitchNs?.let { now - it < TimeUnit.SECONDS.toNanos(3) } == true ||
                    retryAfterNs?.let { now - it < 0 } == true) continue
                val thresholdKbps = DashSettings.switchKbps().toLong()
                // 几十 KB/s 下不要求绝对达到 200KB/s，否则永远换不到更快的备线；
                // 下限取 min(配置阈值, max(60KB/s, 当前*2))，且备线至少比当前快 50%。
                val minAcceptableKbps = minOf(
                    thresholdKbps,
                    maxOf(WeakNetworkPolicy.CRITICAL_MEDIA_KBPS, currentKbps * 2)
                )
                // 每轮独立去重，静默节点耗尽预算后下一轮先试其他节点。
                val offset = failures % alternatives.size
                val ordered = alternatives.drop(offset) + alternatives.take(offset)
                val next = boundedProbe(track, ordered, tried.toMutableSet(), pos, end, total, minAcceptableKbps, currentKbps, seam)
                if (next == null) {
                    Logu.w("ijk-proxy", "$track 备线均不更快，保留当前连接继续出数据")
                    // 每条连接最多三轮，间隔至少 2s、4s，期间仍向播放器交付原流。
                    failures++
                    retryAfterNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(1L shl failures)
                    continue
                }
                failures = 0
                retryAfterNs = null
                val old = current
                current = next.result
                // 先接管新响应的关闭责任，消费者恰好退出也不能泄漏已打开的备线。
                try { out.write(next.bytes, 0, next.count) } finally { old.close() }
                seam.recordFrom(current, pos, next.bytes, 0, next.count)
                pos += next.count
                lastCdnSwitchNs = System.nanoTime()
                Logu.w("ijk-proxy", "$track 备线 ${next.kbps}KB/s 胜出（当前 ${currentKbps}KB/s），交接并拉黑 ${old.url.host()}")
                // 测速已消费 probe.count 字节，响应体起点随之推进，避免下轮重复 skip 丢数据。
                current.bodyStart = pos
                track.preferred = next.index
                blacklist(old.url)
                if (pos > end) return pos
            }
            return pos
        } finally {
            if (current !== first) current.close()
        }
    }

    /**
     * 主线仍在出数时，所有备线的建连、重定向、等首字节和采样共享一个小预算。
     * 只取消当前的试探 Call；成功交接后撤销试探期限，让长流继续使用正常的读超时。
     * 借用 Okio 共用计时器，不在手表上另起池/定时线程。
     */
    private class ProbeDeadline : AsyncTimeout() {
        @Volatile var expired = false
            private set
        @Volatile private var pending: Call? = null
        fun attach(call: Call) {
            pending = call
            if (expired) call.cancel()
        }
        override fun timedOut() {
            expired = true
            pending?.cancel()
        }
    }

    private fun boundedProbe(track: Track, alternatives: List<Pair<Int, HttpUrl>>, tried: MutableSet<String>,
                             pos: Long, end: Long, total: Long, floorKbps: Long, currentKbps: Long, seam: StreamSeam): SpeedProbe? {
        val deadline = ProbeDeadline()
        // 极慢主线给高延迟备线留出首响和采样时间；全轮上限 900ms，普通链路仍为 450ms。
        val budgetMs = if (currentKbps <= WeakNetworkPolicy.CRITICAL_MEDIA_KBPS) 900L else 450L
        deadline.timeout(budgetMs, TimeUnit.MILLISECONDS)
        deadline.enter()
        var chosen: SpeedProbe? = null
        try {
            for ((index, candidate) in alternatives) {
                if (server.isClosed || deadline.expired) break
                if (!tried.add(candidate.host())) continue
                val opened = openContinuous(candidate, pos, end, track, seam, deadline::attach, probe = true) ?: continue
                try {
                    val actualHost = opened.url.host()
                    if (!((actualHost == candidate.host() || actualHost !in tried) && opened.total == total &&
                            opened.bodyStart == pos && opened.response.code() == 206 &&
                            opened.bodyLast == end &&
                            !isBlacklisted(actualHost))) continue
                    val probe = probeSpeed(opened, pos, end, index)
                    if (probe != null && probe.count >= 2048 && probe.kbps >= floorKbps &&
                        probe.kbps >= currentKbps * 3 / 2) {
                        chosen = probe
                        break
                    }
                } finally { if (chosen == null) opened.close() }
            }
        } finally {
            if (deadline.exit()) {
                // 即使测速线程才刚读够 8KiB，已经被超时回调领走的连接也不能移交。
                chosen?.result?.close()
                chosen = null
            }
        }
        return chosen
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
                     startPos: Long, endInc: Long, url: HttpUrl, checkSpeed: Boolean, seam: StreamSeam, origin: OpenResult): Triple<Long, Boolean, Long> {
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
            seam.recordFrom(origin, pos, buffer, 0, n)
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
