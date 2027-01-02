package com.RobinNotBad.BiliClient.player

import android.os.SystemClock
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu

/** 只存活于同一播放路由的内存快照；非持久缓存。强标签不能跨 URL 作为证明。 */
internal class HlsIndexSnapshot(
    val source: okhttp3.HttpUrl, val tag: String, val total: Long,
    val durationMs: Long, val audio: Boolean, val createdNs: Long, val plan: DashHlsPlaylist.Plan
) {
    fun usable(sources: List<okhttp3.HttpUrl>, length: Long, duration: Long, isAudio: Boolean, nowNs: Long): Boolean =
        sources.size == 1 && sources[0] == source && total == length && duration == durationMs &&
            audio == isAudio && nowNs - createdNs in 0L..120_000_000_000L
}
internal class TrackPrefix(val bytes: ByteArray, val total: Long, val hls: HlsIndexSnapshot? = null)

/** 两路的首片和长度必须来自同一对已选轨道。 */
class DashPreload internal constructor(internal val video: TrackPrefix?, internal val audio: TrackPrefix?) {
    val videoPrefix = video?.bytes
    val videoTotal = video?.total ?: -1L
    val audioPrefix = audio?.bytes
    val audioTotal = audio?.total ?: -1L
}

internal class DashSelection(val catalog: DashCatalog, val preload: DashPreload?)

internal object DashPreloadManager {
    private val requests = DashRequests(SystemClock::elapsedRealtime, DashRequest::fetch)

    /** 后台线程调用。已在执行的清单请求与正式播放共用同一次结果。 */
    fun resolve(request: DashRequest): DashSelection {
        val catalog = requests.take(request).resolve()
        return DashSelection(catalog, null)
    }

    /** 跳转页并发准备清单，点开播放时不必再等解析。 */
    fun prepare(request: DashRequest) {
        if (!request.speculative || request.source.aid <= 0 || request.source.cid <= 0) return
        val entry = requests.reserve(request) ?: return
        CenterThreadPool.run {
            if (!requests.owns(entry)) return@run
            try {
                entry.resolve()
            } catch (e: Exception) {
                requests.discard(entry)
                Logu.w("dash-preload", "预取清单失败 ${e.cause?.javaClass?.simpleName ?: e.javaClass.simpleName}")
            }
        }
    }
}
