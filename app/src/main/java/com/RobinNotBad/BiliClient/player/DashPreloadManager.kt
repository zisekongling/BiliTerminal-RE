package com.RobinNotBad.BiliClient.player

import android.os.SystemClock
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import okhttp3.HttpUrl
import java.io.IOException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

internal class TrackPrefix(val bytes: ByteArray, val total: Long)

/** 两路的首片和长度必须来自同一对已选轨道。 */
class DashPreload internal constructor(video: TrackPrefix?, audio: TrackPrefix?) {
    val videoPrefix = video?.bytes
    val videoTotal = video?.total ?: -1L
    val audioPrefix = audio?.bytes
    val audioTotal = audio?.total ?: -1L
}

internal class DashSelection(val catalog: DashCatalog, val preload: DashPreload?)

internal object DashPreloadManager {
    private val requests = DashRequests(SystemClock::elapsedRealtime, DashRequest::fetch)
    private val prefixSlots = Semaphore(4)
    private val client by lazy {
        // 复用播放代理的 ConnectionPool 与 Dispatcher，首片预热建立的 TCP/TLS 连接可直接给播放代理复用。
        DashPlaybackProxy.sharedMediaClient().newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    /** 后台线程调用。已在执行的预取与正式播放共用同一次结果。 */
    fun resolve(request: DashRequest): DashSelection {
        val entry = requests.take(request)
        val catalog = entry.resolve()
        val preload = if (entry.video != null || entry.audio != null) DashPreload(entry.video, entry.audio) else null
        return DashSelection(catalog, preload)
    }

    /** 跳转页并发准备清单。只有开启列表预热时才额外下载首片；maxChunkBytes > 0 时用于蜂窝等场景限流。 */
    fun prepare(request: DashRequest, warmPrefixes: Boolean = false, maxChunkBytes: Int = -1) {
        if (request.source.aid <= 0 || request.source.cid <= 0) return
        val entry = requests.reserve(request) ?: return
        CenterThreadPool.run {
            if (!requests.owns(entry)) return@run
            try {
                val tracks = entry.resolve().selected
                if (tracks != null && warmPrefixes && requests.owns(entry) && DashSettings.preloadEnabled()) {
                    val defaultChunk = DashSettings.preloadChunkBytes()
                    val chunk = if (maxChunkBytes > 0) minOf(defaultChunk, maxChunkBytes) else defaultChunk
                    if (chunk > 0) {
                        warm(entry, tracks.videos.first(), chunk) { entry.video = it }
                        warm(entry, tracks.audios.first(), chunk) { entry.audio = it }
                    }
                }
            } catch (e: Exception) {
                requests.discard(entry)
                Logu.w("dash-preload", "预取清单失败 ${e.cause?.javaClass?.simpleName ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun warm(entry: DashRequests.Entry, url: String, chunk: Int, publish: (TrackPrefix) -> Unit) {
        if (!prefixSlots.tryAcquire()) return
        CenterThreadPool.run {
            try {
                if (!requests.owns(entry) || !DashSettings.preloadEnabled()) return@run
                val prefix = fetchPrefix(url, chunk) ?: return@run
                if (requests.owns(entry)) publish(prefix)
            } catch (_: IOException) {
                // 按需从其他候选地址读取。
            } finally {
                prefixSlots.release()
            }
        }
    }

    private fun fetchPrefix(url: String, chunk: Int): TrackPrefix? {
        val u = HttpUrl.parse(url) ?: return null
        val cookies = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
        val request = mediaRequest(u, "bytes=0-${chunk - 1}", cookies)
        client.newCall(request).execute().use { response ->
            val body = response.body() ?: return null
            val total = when (response.code()) {
                200 -> body.contentLength()
                206 -> MediaRange.responseTotal(response.header("Content-Range"), 0L, body.contentLength())
                    ?: return null
                else -> return null
            }
            if (total <= 0) return null
            // 有的节点忽略 Range 返回整条视频，绝不缓冲超过预热上限的内容。
            val src = body.source()
            val size = minOf(total, chunk.toLong())
            src.request(size)
            val available = minOf(size, src.buffer().size())
            if (available <= 0) return null
            return TrackPrefix(src.readByteArray(available), total)
        }
    }
}
