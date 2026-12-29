package com.RobinNotBad.BiliClient.player

import android.os.SystemClock
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu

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

    /** 后台线程调用。已在执行的清单请求与正式播放共用同一次结果。 */
    fun resolve(request: DashRequest): DashSelection {
        val catalog = requests.take(request).resolve()
        return DashSelection(catalog, null)
    }

    /** 跳转页并发准备清单，点开播放时不必再等解析。 */
    fun prepare(request: DashRequest) {
        if (request.source.aid <= 0 || request.source.cid <= 0) return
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
