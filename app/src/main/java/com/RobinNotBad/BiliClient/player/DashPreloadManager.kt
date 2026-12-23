package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 预热结果：DASH 取流元数据 + 首片（Init Segment + 首秒媒体）内存数据。
 *
 * 播放器点开时直接拿它：不再请求 playurl，代理前 [videoPrefix] 字节直接从内存吐出，
 * 首帧只等解码不等网络。
 */
class DashPreload(
    val aid: Long,
    val cid: Long,
    val qn: Int,
    val videos: List<String>,
    val audios: List<String>,
    val label: String,
    val durationMs: Long,
    val videoPrefix: ByteArray?,
    val videoTotal: Long,
    val audioPrefix: ByteArray?,
    val audioTotal: Long,
    val supportedQn: List<Int> = emptyList(),
    val qnHeights: Map<Int, Int> = emptyMap(),
    /** 实际预热到的档位（可能低于请求 qn）；低于 DASH 门槛的结果不会入队。 */
    val servedQn: Int = 0,
    val videoCodecId: Int = 0
)

/**
 * DASH 预热管理器（推荐流 / 短视频滚动停顿 300ms 时异步调用）。
 *
 * - 只保留最近 3 条，超出的直接丢（内存环形缓冲的口径）；
 * - 同一条视频重复请求会去重（正在预热的跳过）；
 * - 预热失败静默吞掉：这只是优化，不影响正常播放。
 */
object DashPreloadManager {
    private const val MAX_ENTRIES = 3
    private const val FETCH_TIMEOUT_MS = 4000

    private val entries = ConcurrentHashMap<String, DashPreload>()
    private val pending = ConcurrentHashMap<String, Boolean>()
    private val executor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "dash-preload").apply { isDaemon = true }
    }
    private val client: OkHttpClient = NetWorkUtil.setOkHttpSsl(OkHttpClient.Builder())
        .followRedirects(true)
        .followSslRedirects(true)
        .dns(NetWorkUtil.Inet4Selector())
        .connectTimeout(FETCH_TIMEOUT_MS.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(FETCH_TIMEOUT_MS.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
        .build()

    private fun key(aid: Long, cid: Long) = "$aid:$cid"

    fun peek(aid: Long, cid: Long): DashPreload? = entries[key(aid, cid)]

    /** 播放器取走预热结果（一次性：取完即删）。 */
    fun take(aid: Long, cid: Long): DashPreload? = entries.remove(key(aid, cid))

    fun clear() {
        entries.clear()
        pending.clear()
    }

    /**
     * 请求预热一条视频。
     *
     * @param qn 目标清晰度；不在 DASH 档（低于阈值）或总开关关闭时直接跳过。
     */
    fun request(aid: Long, cid: Long, mid: Long, qn: Int) {
        if (aid <= 0 || cid <= 0) return
        if (!DashSettings.enabled() || !DashRoutingPolicy.useDash(qn, true, DashSettings.thresholdQn())) return
        val k = key(aid, cid)
        if (entries.containsKey(k) || pending.putIfAbsent(k, true) != null) return
        executor.execute {
            try {
                val entry = build(aid, cid, mid, qn)
                if (entry != null) {
                    entries[k] = entry
                    while (entries.size > MAX_ENTRIES) {
                        val oldest = entries.keys.firstOrNull { it != k } ?: break
                        entries.remove(oldest)
                    }
                    Logu.i("dash-preload", "预热完成 aid=$aid cid=$cid $qn ${entry.label} V${entry.videoPrefix?.size ?: 0} A${entry.audioPrefix?.size ?: 0}")
                } else {
                    Logu.w("dash-preload", "预热无可用轨道 aid=$aid cid=$cid qn=$qn")
                }
            } catch (e: Exception) {
                Logu.w("dash-preload", "预热失败 aid=$aid cid=$cid ${e.javaClass.simpleName}")
            } finally {
                pending.remove(k)
            }
        }
    }

    private fun build(aid: Long, cid: Long, mid: Long, qn: Int): DashPreload? {
        val data = PlayerData()
        data.aid = aid
        data.cid = cid
        data.mid = mid
        data.qn = qn
        PlayerApi.getVideoDash(data, false)
        val dash = data.dashData ?: return null
        // 请求 1080P 但实际只命中 720P 及以下时不预热：这些档位必须走合流 MP4。
        val video = DashRoutingPolicy.pickDashVideo(
            dash, qn, DashSettings.preferHevc(), DashSettings.enabled(), DashSettings.thresholdQn()
        ) ?: return null
        val audio = DashRoutingPolicy.pickAudio(dash) ?: return null
        val videos = DashRoutingPolicy.candidates(video.baseUrl, video.backupUrl)
        val audios = DashRoutingPolicy.candidates(audio.baseUrl, audio.backupUrl)
        if (videos.isEmpty() || audios.isEmpty()) return null
        val chunk = DashSettings.preloadChunkBytes()
        // 音视频首片并发拉：串行时预热耗时是两者之和，并发后只等较慢的那一路。
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
            Thread(r, "dash-preload-prefix").apply { isDaemon = true }
        }
        val vFuture = pool.submit(java.util.concurrent.Callable { fetchPrefix(videos.first(), chunk) })
        val aFuture = pool.submit(java.util.concurrent.Callable { fetchPrefix(audios.first(), chunk) })
        val v = runCatching { vFuture.get() }.getOrNull()
        val a = runCatching { aFuture.get() }.getOrNull()
        pool.shutdown()
        val playable = dash.videoStreams.orEmpty().filter(DashRoutingPolicy::playableVideo)
        val codec = if (video.codecid == 12) "HEVC" else "AVC"
        val label = DashRoutingPolicy.qnName(video.id, video.height) + " " + codec
        return DashPreload(
            aid, cid, qn, videos, audios, label, dash.duration * 1000L,
            v?.first, v?.second ?: -1L, a?.first, a?.second ?: -1L,
            playable.map { it.id }.distinct().sortedDescending(),
            playable.associate { it.id to it.height },
            servedQn = video.id,
            videoCodecId = video.codecid
        )
    }

    /** 拉取首片：Range bytes=0-(chunk-1)。返回（字节，文件总长）。 */
    private fun fetchPrefix(url: String, chunk: Int): Pair<ByteArray, Long>? {
        return try {
            val u = okhttp3.HttpUrl.parse(url) ?: return null
            val builder = Request.Builder().url(u)
                .header("Range", "bytes=0-${chunk - 1}")
                .header("Accept-Encoding", "identity")
                .header("User-Agent", NetWorkUtil.USER_AGENT_WEB)
            val headers = PlayerRequestPolicy.buildHeaders(
                thirdParty = false,
                bilibiliHost = NetWorkUtil.isBilibiliHost(u.host()),
                secure = u.isHttps,
                cookies = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""),
                thirdPartyReferer = null,
                thirdPartyUserAgent = null
            )
            for ((name, value) in headers) builder.header(name, value)
            client.newCall(builder.build()).execute().use { r ->
                if (r.code() != 200 && r.code() != 206) return null
                val body = r.body() ?: return null
                val total = if (r.code() == 206) parseTotal(r.header("Content-Range")) ?: return null else body.contentLength()
                if (total <= 0 || chunk <= 0) return null
                val len = minOf(total, chunk.toLong()).toInt()
                val src = body.source()
                src.request(len.toLong()) // 200 may be the *whole* video. Never buffer it all on a watch.
                val n = minOf(len.toLong(), src.buffer().size())
                if (n <= 0L) return null
                Pair(src.readByteArray(n), total)
            }
        } catch (e: IOException) {
            null
        }
    }

    private fun parseTotal(contentRange: String?): Long? {
        if (contentRange.isNullOrBlank()) return null
        val slash = contentRange.lastIndexOf('/')
        if (slash < 0) return null
        return contentRange.substring(slash + 1).trim().toLongOrNull()
    }
}
