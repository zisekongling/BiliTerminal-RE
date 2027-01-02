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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException

/**
 * 双轨回环代理：由同一 IJK 实例读取 MPD 或兼容 HLS 清单，复用两路 DASH 媒体文件。
 *
 * 网络层（TLS 证书、重定向、UA、Cookie 门控、备用 CDN 回退）全部交给 App 里现成的 OkHttp；
 * 播放器的 FFmpeg 只跟 127.0.0.1 的明文 http 说话，不再自己走 TLS。
 * 签名 URL 与 Cookie 都不写进 MPD（MPD 里只有本地地址），也不接受客户端传来的地址。
 *
 * CDN 按上次同网络实际播放结果，建立本次固定优先顺序。
 * 不并发探测备线；只有真正 HTTP/读失败才按顺序回退。
 * 仍保持现有范围、长度、重叠字节与强标签校验，以及已有预读/两轨索引。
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
    private val liveFlv: Boolean = false,
    historyProfile: String? = null,
    preferHistoricalCdn: Boolean = runCatching { DashSettings.cdnPreference() }.getOrDefault(true)
) : Closeable {
    /** 保留既有点播 Java 调用签名，直播模式只能通过新增参数显式开启。 */
    constructor(video: List<String>, audio: List<String>, durationMs: Long, cookies: String?,
                preload: DashPreload?, muxed: Boolean, client: OkHttpClient?, resumeMs: Long, cacheDir: File?) :
        this(video, audio, durationMs, cookies, preload, muxed, client, resumeMs, cacheDir, false)

    constructor(video: List<String>, audio: List<String>, durationMs: Long, cookies: String?,
                preload: DashPreload?, muxed: Boolean, client: OkHttpClient?, resumeMs: Long, cacheDir: File?,
                liveFlv: Boolean) : this(video, audio, durationMs, cookies, preload, muxed, client, resumeMs, cacheDir,
                    liveFlv, null)

    private val injectedProfile = historyProfile != null
    private val cdnProfile = if (preferHistoricalCdn && !liveFlv) historyProfile ?: PlaybackNetworkProfile.current() else null
    private fun historyEligible(url: HttpUrl): Boolean = NetWorkUtil.isBilibiliHost(url.host()) &&
        url.username().isEmpty() && url.password().isEmpty() && url.fragment() == null

    private fun ranked(sources: List<HttpUrl>): List<HttpUrl> {
        if (cdnProfile == null) return sources
        // Unknown/custom origins remain in their original slots and never receive CDN
        // history. A mixed list must not prevent learning/prioritizing its trusted candidates.
        val trusted = sources.filter(::historyEligible)
        val sorted = if (injectedProfile) PlaybackCdnHistory.order(trusted, cdnProfile)
        else PlaybackNetworkProfile.rank(trusted, cdnProfile)
        val next = sorted.iterator()
        return sources.map { if (historyEligible(it)) next.next() else it }
    }

    private val http = client ?: sharedMediaClient()
    private val ownsPool = false
    // 只记拒绝类型，不留跳转目标或签名；同一会话不能把拒绝过的地址交给 native 绕行。
    @Volatile internal var muxedRedirectRejected: Boolean = false
        private set
    // A TLS verification failure is not an unsupported byte range. Never hand the
    // failed original URL to native TLS just because Java did not obtain bytes.
    @Volatile internal var muxedTlsFailed: Boolean = false
        private set
    internal val canFallbackMuxedDirect: Boolean get() = !muxedRedirectRejected && !muxedTlsFailed

    private fun noteMuxedTlsFailure(failure: IOException, call: Call) {
        if (!muxed || readAhead == null || closing || call.isCanceled() ||
            Thread.currentThread().isInterrupted) return
        // Wrapped handshake/protocol verification failures are still TLS failures.
        var cause: Throwable? = failure
        repeat(8) {
            if (cause is SSLException) {
                muxedTlsFailed = true
                return
            }
            cause = cause?.cause
        }
    }
    // The ordinary MP4 start consumes the same length probe as forward(), before IJK
    // can observe a local 502. A real 200 / bounded first block is transferred exactly once.
    private val startLock = Any()
    @Volatile private var startupCheck: MuxedStartupResult? = null
    private var startupResponse: OpenResult? = null

    private val activeCalls = mutableSetOf<Call>()
    @Volatile private var closing = false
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
        // Ranking is a session snapshot. An observation made by another session must
        // never switch the current healthy stream or resurrect an old signed URL.
        private val rankedSources = ranked(sources)
        private val stableOrder = rankedSources.map { sources.indexOf(it) to it }
        val evidence = cdnProfile?.let { profile ->
            // Canonical endpoint eligibility is resolved once per playback track,
            // not every accepted range or cached response.
            val allowed = sources.filter(::historyEligible).toHashSet()
            if (allowed.isEmpty()) null else CdnPlaybackEvidence(profile, allowed::contains)
        }
        val connected = AtomicBoolean()
        @Volatile private var preferred = -1
        @Volatile private var preferredOrder = stableOrder

        fun prefer(index: Int) {
            if (preferred == index) return
            synchronized(this) {
                if (preferred == index) return
                // Usual healthy ranges return the existing immutable list; rebuild
                // only on an actual selected-node change (including cold selection).
                preferredOrder = if (stableOrder.firstOrNull()?.first == index) stableOrder
                    else stableOrder.filter { it.first == index } + stableOrder.filter { it.first != index }
                preferred = index
            }
        }
        // 缓存了跨窗口索引时，不能先把旧前缀/长度交出去：先核对其表示身份。
        val inheritedIndex = initial?.hls?.takeIf {
            !muxed && !liveFlv && it.usable(sources, initial.total, durationMs, type == "audio", System.nanoTime())
        }
        @Volatile var length = if (initial?.hls != null) -1L else initial?.total ?: -1L
        @Volatile var prefix = if (initial?.hls != null) null else initial?.bytes
        @Volatile var indexSnapshot: HlsIndexSnapshot? = null
        // 只允许初次完整而且每次都用同一确切 URL + 明确强 ETag 的索引数据形成计划。
        private var indexProvenance = sources.size == 1 && (initial == null || initial.hls != null) && !muxed && !liveFlv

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

        @Volatile private var pinnedOrder: List<Pair<Int, HttpUrl>>? = null

        // 合流文件在一个会话内始终读同一份实体；只在首个有效响应前接力，不跨镜像拼字节。
        fun acceptStartMirror(candidate: HttpUrl): Boolean {
            if (!startupMirrorsOnly) return true
            pinnedOrder?.let { return it[0].second == candidate }
            return synchronized(this) {
                if (pinnedOrder == null) pinnedOrder = listOf(sources.indexOf(candidate) to candidate)
                pinnedOrder!![0].second == candidate
            }
        }

        fun ordered(): List<Pair<Int, HttpUrl>> = pinnedOrder ?: preferredOrder

        override fun toString() = type
    }

    // 仅带磁盘预读的合流点播使用冷备；DASH、直播和竖屏播放器仍保持原有策略。
    private val startupMirrorsOnly = muxed && cacheDir != null && video.size > 1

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
                val response = openOne(saved.source, "bytes=0-0", track, onCall = deadline::attach) ?: return null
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
            val opened = openOne(candidate, "bytes=$offset-$end", track, onCall = deadline::attach) ?: continue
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
                                   var bodyStart: Long, val bodyLast: Long, val total: Long, val strongTag: String?,
                                    val firstByteMs: Long) : Closeable {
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

    private fun hasMediaBytes(response: Response, call: Call? = null): Boolean {
        val body = response.body() ?: return false
        return try {
            body.source().request(1)
        } catch (e: IOException) {
            if (call != null) noteMuxedTlsFailure(e, call)
            false
        }
    }

    /** 打开一个候选地址（含最多 3 跳同域 https 重定向）。 */
    private fun openOne(url: HttpUrl, range: String?, track: Track, metadataOnly: Boolean = false,
                        onUnsupportedProbe: (() -> Unit)? = null, onCall: ((Call) -> Unit)? = null,
                         onActualFailure: ((HttpUrl) -> Unit)? = null): OpenResult? {
        val started = System.nanoTime()
        fun failed() {
            if (!server.isClosed && !Thread.currentThread().isInterrupted) onActualFailure?.invoke(url)
        }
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
                if (metadataOnly && (response.code() == 400 || response.code() == 416)) onUnsupportedProbe?.invoke()
                if ((response.code() == 200 || (!liveFlv && response.code() == 206)) && hasMediaBytes(response, call)) {
                    val rawTag = response.header("ETag")
                    val tag = strongETag(rawTag) ?: expectedTag?.takeIf { rawTag == null && response.code() == 206 }
                    val firstByteMs = (System.nanoTime() - started) / 1_000_000L
                    val opened = if (response.code() == 200) {
                        val total = response.body()?.contentLength() ?: -1L
                        OpenResult(response, call, u, url, 0L, if (total > 0) total - 1 else -1, total, tag, firstByteMs)
                    } else {
                        val request = MediaRange.parse(range) ?: return null
                        val bounds = MediaRange.responseBounds(
                            response.header("Content-Range"), request.start, response.body()?.contentLength() ?: -1L
                        )
                        if (bounds != null && (request.end == null || bounds.last <= request.end))
                            OpenResult(response, call, u, url, request.start, bounds.last, bounds.total, tag, firstByteMs) else null
                    }
                    if (opened != null && (track.length <= 0 || opened.total == track.length) &&
                        (liveFlv || track.acceptsTag(u, tag, rawTag, expectedTag, response.code())) &&
                        (metadataOnly && response.code() == 206 || track.acceptStartMirror(url))) {
                        track.recordIndexProvenance(u, rawTag)
                        transferred = true // 由使用响应体的调用方负责关闭。
                        return opened
                    }
                }
                val location = response.header("Location")
                val next = if (response.isRedirect && location != null) u.resolve(location) else null
                if (next == null || !next.isHttps || !NetWorkUtil.isBilibiliHost(next.host()) ||
                    (liveFlv && !liveFlvHopAllowed(next))) {
                    if (muxed && response.isRedirect) {
                        muxedRedirectRejected = true
                        // Do not try this denied candidate again inside a fallback probe,
                        // a seek, or a real Range in the same ordinary MP4 session.
                        if (readAhead != null) track.rejectRepresentation(url)
                    }
                    Logu.w("ijk-proxy", "$track HTTP ${response.code()}")
                    // A one-byte probe may be unsupported; that is not evidence a real
                    // media route is bad until its actual bounded request also fails.
                    if (!call.isCanceled() && !(metadataOnly && response.code() in listOf(400, 416))) failed()
                    return null
                }
                u = next
            } catch (e: IOException) {
                if (!server.isClosed) Logu.w("ijk-proxy", "$track ${e.javaClass.simpleName}")
                if (!call.isCanceled()) {
                    noteMuxedTlsFailure(e, call)
                    failed()
                }
                return null
            } finally {
                if (!transferred) {
                    try { response?.close() } finally { forget(call) }
                }
            }
            hop++
        }
        if (muxed) {
            muxedRedirectRejected = true
            if (readAhead != null) track.rejectRepresentation(url)
        }
        failed()
        return null
    }

    private fun select(track: Track, index: Int, result: OpenResult, started: Long): OpenResult {
        track.prefer(index)
        if (track.connected.compareAndSet(false, true) || index > 0) {
            val elapsed = (System.nanoTime() - started) / 1_000_000
            Logu.i("ijk-proxy", "$track #$index HTTP ${result.response.code()} ms=$elapsed")
        }
        return result
    }

    private fun openSequential(range: String?, track: Track, started: Long, metadataOnly: Boolean = false,
                               onUnsupportedProbe: (() -> Unit)? = null,
                               deadline: ProbeDeadline? = null,
                               onActualFailure: ((HttpUrl) -> Unit)? = null): OpenResult? {
        for ((index, url) in track.ordered()) {
            if (server.isClosed || deadline?.expired == true) break
            val result = openOne(url, range, track, metadataOnly, onUnsupportedProbe,
                onCall = deadline?.let { it::attach }, onActualFailure = onActualFailure) ?: continue
            return select(track, index, result, started)
        }
        return null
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

    private inner class StartupMetadata(val total: Long, val retained: OpenResult?)
    private fun loadStartupMetadata(track: Track, start: Long, endReq: Long?, started: Long,
                                    deadline: ProbeDeadline? = null,
                                    onActualFailure: ((HttpUrl) -> Unit)? = null): StartupMetadata? {
        var tinyRangeRejected = false
        val probe = openSequential("bytes=0-0", track, started, metadataOnly = true,
            onUnsupportedProbe = { tinyRangeRejected = true }, deadline = deadline,
            onActualFailure = onActualFailure)
        val first = probe ?: if (tinyRangeRejected && muxed && start == 0L && endReq != 0L) {
            val bound = minOf(endReq ?: Long.MAX_VALUE, firstFetchSpan() - 1L)
            openSequential("bytes=0-$bound", track, started, deadline = deadline,
                onActualFailure = onActualFailure)
        } else return null
        first ?: return null
        val total = first.total
        if (probe == null || first.response.code() == 200) return StartupMetadata(total, first)
        try {
            // The byte was already requested by hasMediaBytes; consume it to return the socket
            // to the shared pool. Do not pin the representation until real media is opened.
            runCatching { first.response.body()?.byteStream()?.read() }
        } finally { first.close() }
        return StartupMetadata(total, null)
    }

    internal enum class MuxedStartupResult {
        READY, REJECTED, TLS_FAILED, UNAVAILABLE, CANCELLED;
        // The legacy direct compatibility path is only for non-security, non-TLS
        // unavailability. Cancellation or a ready relay must not start it.
        val allowsDirectFallback: Boolean get() = this == UNAVAILABLE
    }

    /** IO thread only; the caller must not call prepareAsync until READY.
     * This is the existing initial Range probe moved earlier, not a second probe.
     * A single budget applies to all mirrors and their redirects. close() cancels
     * exactly this session's calls, including a probe blocked waiting for bytes.
     */
    @Synchronized internal fun prepareMuxedStartup(): MuxedStartupResult {
        check(muxed && readAhead != null && !liveFlv)
        if (server.isClosed) return MuxedStartupResult.CANCELLED
        synchronized(startLock) { startupCheck?.let { return it } }
        val deadline = ProbeDeadline()
        deadline.timeout(18_000L, TimeUnit.MILLISECONDS)
        deadline.enter()
        var metadata: StartupMetadata? = null
        try {
            metadata = loadStartupMetadata(video, 0L, null, System.nanoTime(), deadline,
                onActualFailure = video.evidence?.let { evidence ->
                    { url -> if (!deadline.expired && !closing) evidence.failed(url) }
                })
        } catch (e: Exception) {
            if (!server.isClosed) Logu.w("ijk-proxy", "MP4 startup probe: " + e.javaClass.simpleName)
            // No verified HTTP bytes; this is a source/network error, not a decoder error.
        } finally {
            if (deadline.exit()) {
                runCatching { metadata?.retained?.close() }
                metadata = null
            }
        }
        val outcome = synchronized(startLock) {
            if (server.isClosed) MuxedStartupResult.CANCELLED
            else if (metadata != null) {
                video.length = metadata!!.total
                startupResponse = metadata!!.retained
                MuxedStartupResult.READY
            } else if (muxedRedirectRejected) MuxedStartupResult.REJECTED
            else if (muxedTlsFailed) MuxedStartupResult.TLS_FAILED
            else MuxedStartupResult.UNAVAILABLE
        }.also { startupCheck = it }
        if (outcome == MuxedStartupResult.CANCELLED) runCatching { metadata?.retained?.close() }
        return outcome
    }

    private fun takeStartupResponse(): OpenResult? = synchronized(startLock) {
        startupResponse.also { startupResponse = null }
    }

    private fun forward(track: Track, range: String?, out: OutputStream, peer: Socket, input: InputStream, generation: Long) {
        val started = System.nanoTime()
        val failed: ((HttpUrl) -> Unit)? = track.evidence?.let { evidence ->
            { url ->
                if (!closing && generation == demand.epoch &&
                    !Thread.currentThread().isInterrupted && waitingForBody(peer, input)) evidence.failed(url)
            }
        }
        val requested = MediaRange.parse(range)
        if (requested == null) {
            write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nConnection: close\r\n\r\n")
            return
        }
        val start = requested.start
        val endReq = requested.end
        var total = track.length
        // If the first request seeks elsewhere, don't run a retained bounded first-block
        // response down to EOF just to skip megabytes. The known length is still valid.
        var reused: OpenResult? = if (track === video && muxed) takeStartupResponse() else null
        if (reused != null && start > 0L && total > 0L) {
            reused.close()
            reused = null
        }
        if (total <= 0 && reused == null && readAhead != null && track === video) {
            val first = loadStartupMetadata(track, start, endReq, started, onActualFailure = failed)
            if (first == null) {
                write(out, "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n")
                return
            }
            total = first.total
            track.length = total
            reused = first.retained
        } else if (total <= 0 && reused == null) {
            // 未知总长时首个请求直接用客户端起点和有界终点打开上游：206 的 Content-Range 同时给出总长，
            // 响应体就是要发给播放器的正式数据，直接接着读即可，
            // 不再「1 字节探测 → 关连接 → 重新握手」白等一轮 RTT。
            val span = firstFetchSpan()
            val spanEnd = endReq ?: (if (start > Long.MAX_VALUE - span) Long.MAX_VALUE
            else start + span - 1)
            val opened = openSequential("bytes=$start-$spanEnd", track, started, onActualFailure = failed)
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
                val opened = reused ?: return
                val response = opened.response
                write(out, "HTTP/1.1 200 OK\r\nConnection: close\r\nAccept-Ranges: none\r\n\r\n")
                response.body()?.byteStream()?.let { body ->
                    val accepted: ((Long, Long) -> Unit)? = track.evidence?.let { evidence ->
                        { bytes, readNs -> evidence.accepted(opened.candidate, 0L, bytes, readNs,
                            opened.firstByteMs, false, generation) }
                    }
                    copyPlain(body, out, accepted)
                }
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
                else -> openInitial(upstreamStart, end, track, seam, started, failed) ?: run {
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
                    try {
                        next = cache.transfer(upstreamStart, end, total, consumer) { from, to, sink ->
                            // 预读只记经后续真实消费者确认的字节，不给探测/未消费预读打分。
                            streamRange(sink, track, from, to, total, seam = producerSeam,
                                observation = Observation.CACHE, generation = generation)
                        }
                    } finally {
                        track.evidence?.deliveredFromCache(generation, upstreamStart, consumerPos)
                    }
                } else if (first != null) {
                    next = pumpWithBackup(out, track, upstreamStart, end, total, first, retry, seam,
                        Observation.DEMAND, generation, failed)
                }
                if (!server.isClosed && next <= end) next = streamRange(out, track, next, end, total, retry, seam,
                    Observation.DEMAND, generation, failed)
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
                               onCall: ((Call) -> Unit)? = null,
                               onActualFailure: ((HttpUrl) -> Unit)? = null): OpenResult? {
        if (track.inconsistent(candidate)) return null
        val overlap = seam.overlap(start)
        var exact = overlap == 0 || seam.canUseExact(candidate, start)
        repeat(2) {
            val requestStart = if (exact) start else start - overlap
            val opened = openOne(candidate, "bytes=$requestStart-$end", track, onCall = onCall,
                onActualFailure = onActualFailure) ?: return null
            var accepted = false
            try {
                if (opened.bodyLast < start) return null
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

    private fun openInitial(start: Long, end: Long, track: Track, seam: StreamSeam, started: Long,
                            onActualFailure: ((HttpUrl) -> Unit)? = null): OpenResult? {
        if (!seam.hasBytesAt(start)) return openSequential("bytes=$start-$end", track, started, onActualFailure = onActualFailure)
        for ((index, candidate) in track.ordered()) {
            val opened = openContinuous(candidate, start, end, track, seam, onActualFailure = onActualFailure) ?: continue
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
                            total: Long, retry: RetryOrder = RetryOrder(), seam: StreamSeam = StreamSeam(),
                            observation: Observation = Observation.NONE, generation: Long = -1L,
                            onActualFailure: ((HttpUrl) -> Unit)? = null): Long {
        var pos = startPos
        var attempts = 0
        while (pos <= endInc && attempts < 8 && !server.isClosed) {
            attempts++
            val pool = retry.order(track.ordered())
            var r: OpenResult? = null
            var idx = -1
            for ((i, u) in pool) {
                r = openContinuous(u, pos, endInc, track, seam, onActualFailure = onActualFailure)
                if (r != null && r.total == total) { idx = i; break }
                r?.close()
                r = null
            }
            if (r == null) break
            track.prefer(idx)
            try {
                pos = pumpWithBackup(out, track, pos, endInc, total, r, retry, seam,
                    observation, generation, onActualFailure)
            } finally {
                runCatching { r.close() }
            }
            if (pos > endInc) break
        }
        return pos
    }

    private enum class Observation { NONE, DEMAND, CACHE }

    /**
     * A healthy stream stays on its existing connection even if it is slow.
     * Only a genuine short read/IO failure enables the existing bounded sequential
     * continuation. Each alternate still has to prove representation continuity.
     */
    private fun pumpWithBackup(out: OutputStream, track: Track, start: Long,
                               end: Long, total: Long, first: OpenResult, retry: RetryOrder, seam: StreamSeam,
                               observation: Observation = Observation.NONE, generation: Long = -1L,
                               onActualFailure: ((HttpUrl) -> Unit)? = null): Long {
        if (server.isClosed) return start
        val last = minOf(end, first.bodyLast)
        val body = first.response.body()?.byteStream() ?: return start
        try { skipFully(body, start - first.bodyStart) } catch (_: IOException) {
            if (!server.isClosed) {
                retry.cut(first.candidate)
                onActualFailure?.invoke(first.candidate)
            }
            return start
        }
        val next = pump(out, track, body, start, last, seam, first, observation, generation)
        if (!server.isClosed && next <= last) {
            retry.cut(first.candidate)
            onActualFailure?.invoke(first.candidate)
        }
        return next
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

    /**
     * Collect only bytes successfully accepted by the current sink. Index/prefix
     * reads and unconsumed pre-read do not improve the history score. Local
     * write delays are excluded from the upstream active read timing.
     */
    private fun pump(out: OutputStream, track: Track, body: InputStream,
                     startPos: Long, endInc: Long, seam: StreamSeam, origin: OpenResult,
                     observation: Observation, generation: Long): Long {
        var pos = startPos
        val buffer = ByteArray(32768)
        val evidence = track.evidence.takeIf { observation != Observation.NONE }
        var readTimeNs = 0L
        var completedReadNs = 0L
        var windowBytes = 0L
        try {
            // Existing Call/sockets are still cancelled by close; a volatile session
            // flag avoids taking ServerSocket's close monitor on every media block.
            while (pos <= endInc && !closing) {
                val toRead = minOf(buffer.size.toLong(), endInc - pos + 1).toInt()
                val readStart = System.nanoTime()
                val n = try { body.read(buffer, 0, toRead) } catch (_: IOException) { -1 }
                if (n <= 0) break
                val cost = System.nanoTime() - readStart
                out.write(buffer, 0, n)
                seam.recordFrom(origin, pos, buffer, 0, n)
                pos += n
                readTimeNs += cost
                windowBytes += n
                if (readTimeNs >= 500_000_000L) {
                    WeakNetworkMonitor.recordMediaKbps(windowBytes * 1000L / (readTimeNs / 1_000_000L) / 1024L)
                    // Accumulate actual read time only when the existing telemetry
                    // window ends. Identical total time, no second per-block add.
                    if (evidence != null) completedReadNs += readTimeNs
                    readTimeNs = 0L
                    windowBytes = 0L
                }
            }
        } finally {
            evidence?.accepted(origin.candidate, startPos, pos,
                completedReadNs + readTimeNs, origin.firstByteMs, observation == Observation.CACHE, generation)
        }
        return pos
    }

    private fun copyPlain(body: InputStream, out: OutputStream,
                          accepted: ((Long, Long) -> Unit)? = null) {
        val buffer = ByteArray(32768)
        if (accepted == null) {
            // Live, disabled history or unknown network preserve the old non-metered loop.
            while (true) {
                val n = try { body.read(buffer) } catch (_: IOException) { -1 }
                if (n <= 0) return
                out.write(buffer, 0, n)
            }
        }
        var bytes = 0L
        var readNs = 0L
        try {
            while (true) {
                val started = System.nanoTime()
                val n = try { body.read(buffer) } catch (e: IOException) { -1 }
                if (n <= 0) break
                val cost = System.nanoTime() - started
                out.write(buffer, 0, n)
                bytes += n
                readNs += cost
            }
        } finally { accepted?.invoke(bytes, readNs) }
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
        closing = true
        runCatching { server.close() }
        demand.invalidate()
        // Scores are process memory only; close does not perform disk or network I/O.
        video.evidence?.seal()
        audio.evidence?.seal()
    }

    /** Runs exactly once, on the listener thread. Never cancel other sessions sharing an injected client. */
    private fun releaseSession() {
        val remaining = synchronized(activeCalls) { activeCalls.toList() }
        for (call in remaining) runCatching { call.cancel() }
        runCatching { takeStartupResponse()?.close() }
        for (socket in sockets) runCatching { socket.close() }
        sockets.clear()
        workers.shutdownNow()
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
