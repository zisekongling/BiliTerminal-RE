package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.model.ApiResult
import com.RobinNotBad.BiliClient.model.VideoCard

/** 主线程游标状态：首刷使旧请求失效，失败不推进游标，重复游标不是搜索完成。 */
internal class HistoryPageRequests {
    data class Request(val id: Long, val cursor: ApiResult, val refresh: Boolean)
    private data class Cursor(val timestamp: Long, val offset: Long, val business: String?)
    enum class Outcome { ACCEPTED, ERROR, REPEATED_CURSOR, STALE }

    private var nextId = 0L
    private var pending: Request? = null
    private var current: ApiResult? = null
    private val seen = HashSet<Cursor>()
    val busy get() = pending != null
    val hasPage get() = current != null
    val bottom get() = current?.isBottom == true
    val lastTimestamp get() = current?.timestamp ?: 0L

    fun begin(refresh: Boolean = false): Request? {
        if (!refresh && (busy || current == null || bottom)) return null
        return Request(++nextId, if (refresh) ApiResult() else current!!, refresh)
            .also { pending = it }
    }

    fun fail(request: Request): Boolean {
        if (pending?.id != request.id) return false
        pending = null
        return true
    }

    fun finish(request: Request, result: ApiResult): Outcome {
        if (!fail(request)) return Outcome.STALE
        if (result.code != 0) return Outcome.ERROR
        val key = Cursor(result.timestamp, result.offset, result.business)
        val requested = Cursor(request.cursor.timestamp, request.cursor.offset, request.cursor.business)
        if (!result.isBottom && (key == requested || (!request.refresh && key in seen))) {
            return Outcome.REPEATED_CURSOR
        }
        if (request.refresh) seen.clear()
        seen.add(key)
        current = result
        return Outcome.ACCEPTED
    }

    fun reset() {
        pending = null
        current = null
        seen.clear()
    }

    companion object {
        fun recordKey(card: VideoCard): String = when {
            card.aid > 0 -> "aid:${card.aid}"
            !card.bvid.isNullOrBlank() -> "bv:${card.bvid}"
            else -> "unknown:${card.title}:${card.viewAt}"
        }
    }
}
