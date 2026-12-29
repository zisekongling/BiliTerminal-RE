package com.RobinNotBad.BiliClient.activity.video

import android.os.SystemClock
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.api.ReplySectionMode
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.shortvideo.WarmSlot

/**
 * 短视频「详情页 / 评论区」预热。
 *
 * - 详情：走与详情页相同的 [TerminalContext.getVideoInfoByAidOrBvId] 入口，后台拉取并写入
 *   LRU 缓存；横滑到详情页时直接命中缓存，不再等一次网络请求。
 * - 评论：预取主楼首页（普通视频、默认热度排序）放进一次性短时缓存，评论区首次刷新时命中
 *   即可直接渲染；随后照常翻页。缓存只消费一次，不会挡住下拉刷新，也不会影响排序切换。
 */
internal object ShortVideoDetailWarm {
    /** 与 ReplyFragment 默认排序（热度）保持一致。 */
    const val REPLY_SORT = 3

    private const val REPLY_WARM_TTL_MS = 60_000L

    internal class ReplyWarmPage(
        val pageState: Int,
        val cursor: String,
        val mode: ReplySectionMode,
        val hint: String?,
        val replies: List<Reply>
    )

    private val replyWarm = WarmSlot<ReplyWarmPage>(REPLY_WARM_TTL_MS, SystemClock::elapsedRealtime)

    /** 预热当前条的详情与评论首页；失败静默，不影响用户。 */
    fun warm(aid: Long, bvid: String?) {
        if (aid <= 0) return
        TerminalContext.getInstance().getVideoInfoByAidOrBvId(aid, bvid ?: "")
        if (replyWarm.hasFresh(replyKey(aid))) return
        CenterThreadPool.run { warmReply(aid) }
    }

    /** 评论区首屏命中预热结果时取走；其它类型、其它排序或带楼层定位都不命中。 */
    fun takeReply(aid: Long, type: Int, sort: Int, seek: Long): ReplyWarmPage? {
        if (aid <= 0 || type != ReplyApi.REPLY_TYPE_VIDEO || sort != REPLY_SORT || seek > 0) return null
        return replyWarm.take(replyKey(aid))
    }

    private fun warmReply(aid: Long) {
        try {
            val list = ArrayList<Reply>()
            var mode = ReplySectionMode.UNKNOWN
            var hint: String? = null
            val reader = ReplyApi.SectionModeListener { m, h ->
                mode = m
                hint = h
            }
            val state = ReplyApi.getRepliesLazy(aid, 0, "", ReplyApi.REPLY_TYPE_VIDEO, REPLY_SORT, list, reader)
            // 只缓存正常拿到内容的首页；空页/失败留给评论区按原有兜底逻辑处理
            if (state.first == ReplyApi.PAGE_ERROR || list.isEmpty()) return
            replyWarm.put(
                replyKey(aid),
                ReplyWarmPage(state.first, state.second ?: "", mode, hint, ArrayList(list))
            )
        } catch (_: Exception) {
            // 预热失败不打扰用户，打开评论区时会按原流程重新请求
        }
    }

    private fun replyKey(aid: Long) = "$aid:${ReplyApi.REPLY_TYPE_VIDEO}:$REPLY_SORT"
}
