package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.content.Intent
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.activity.message.MessageActivity
import com.RobinNotBad.BiliClient.activity.search.SearchActivity
import com.RobinNotBad.BiliClient.activity.user.HistoryActivity
import com.RobinNotBad.BiliClient.activity.user.WatchLaterActivity
import com.RobinNotBad.BiliClient.api.BangumiApi

/**
 * 外部链接的**执行层**：把 [DeepLinkRoute] 判出来的目标变成一次页面跳转。
 *
 * 分工：
 * - [DeepLinkRoute] 只回答「这个 URL 指向什么」，纯函数、可单测；
 * - 这里只负责「怎么把它打开」（Intent、异步反查、跟随短链），因此需要 Context。
 *
 * 为什么单独一层：以前 [LinkUrlUtil.handleWebURL] 与 GetIntentActivity 各写一套解析，
 * 谁改都只改一半——深链入口不认 `bilibili://video/BV…`，网页入口不认直播，两边还都不认
 * `bili22.cn` 那批短链。现在两个入口都调这一处，规则只有一份。
 */
object DeepLinkDispatcher {

    /**
     * 打开一条外部链接。
     *
     * @param fallbackToBrowser 识别不了时是否退化成系统浏览器。页面内点击（私信、评论、搜索框）
     *                          传 true；**导出的深链入口必须传 false**——那边本来就在响应
     *                          ACTION_VIEW，再 startActivity 一次会把自己的 intent-filter 又命中一次。
     * @return true = 已跳进站内页面，或已交给短链解析（稍后在回调里再跳）；false = 没能识别
     */
    @JvmStatic
    fun open(context: Context, rawUrl: String?, fallbackToBrowser: Boolean): Boolean {
        val url = withScheme(rawUrl)
        if (url.isEmpty()) return false
        val target = DeepLinkRoute.resolve(url) ?: return fallbackToBrowser(context, url, fallbackToBrowser)
        return dispatch(context, target)
    }

    private fun dispatch(context: Context, target: DeepLinkRoute.Target): Boolean {
        when (target) {
            is DeepLinkRoute.Target.Video -> {
                val bvid = target.bvid
                if (bvid != null) {
                    BiliTerminal.jumpToVideo(context, bvid)
                } else {
                    BiliTerminal.jumpToVideo(context, target.aid)
                }
            }

            is DeepLinkRoute.Target.Article -> BiliTerminal.jumpToArticle(context, target.cvid)

            is DeepLinkRoute.Target.Opus -> TerminalContext.getInstance().enterOpusDetailPage(context, target.id)

            is DeepLinkRoute.Target.Live -> TerminalContext.getInstance().enterLiveDetailPage(context, target.roomId)

            is DeepLinkRoute.Target.Space -> BiliTerminal.jumpToUser(context, target.mid)

            is DeepLinkRoute.Target.Search -> {
                val intent = Intent(context, SearchActivity::class.java)
                intent.putExtra("keyword", target.keyword)
                context.startActivity(intent)
            }

            is DeepLinkRoute.Target.Page -> when (target.page) {
                DeepLinkRoute.PageId.HISTORY -> context.startActivity(Intent(context, HistoryActivity::class.java))
                DeepLinkRoute.PageId.WATCH_LATER -> context.startActivity(Intent(context, WatchLaterActivity::class.java))
                DeepLinkRoute.PageId.MESSAGE -> context.startActivity(Intent(context, MessageActivity::class.java))
            }

            is DeepLinkRoute.Target.Bangumi -> openBangumi(context, target)

            is DeepLinkRoute.Target.Story -> {
                // 短视频没有「按 id 取单条」的接口（取流只有 feed 列表），先明确提示而不是乱开一页
                MsgUtil.showMsgLong(UiText.of("暂不支持按链接打开短视频"))
            }

            is DeepLinkRoute.Target.ShortLink -> followShortLink(context, target.url)
        }
        return true
    }

    /**
     * 番剧：media_id 直接开；只有 epid / season_id 时先反查一次 media_id。
     *
     * 三条链接形态（`/bangumi/media/md…`、`/bangumi/play/ep…`、`/bangumi/play/ss…`）各自的 id
     * 不是一套东西：详情页认 media_id，拿 epid 当 media_id 请求虽然也返回 code=0，但 season_id 是 0、
     * 标题为空，页面会变成空壳（BangumiInfoFragment.kt 里同一条注释）。
     */
    private fun openBangumi(context: Context, target: DeepLinkRoute.Target.Bangumi) {
        if (target.mediaId > 0) {
            enterBangumiPage(context, target.mediaId)
            return
        }
        CenterThreadPool.run {
            val mediaId = try {
                when {
                    target.epid > 0 -> BangumiApi.getMdidFromEpid(target.epid) ?: 0L
                    target.seasonId > 0 -> BangumiApi.getSeasonDetail(target.seasonId)?.mediaId ?: 0L
                    else -> 0L
                }
            } catch (e: Exception) {
                e.printStackTrace()
                0L
            }
            CenterThreadPool.runOnUiThread {
                if (mediaId > 0) enterBangumiPage(context, mediaId)
                else MsgUtil.showMsgLong(UiText.of("番剧信息获取失败"))
            }
        }
    }

    private fun enterBangumiPage(context: Context, mediaId: Long) {
        TerminalContext.getInstance().enterVideoDetailPage(context, mediaId, null, "media")
    }

    /**
     * 短链：发一次请求，跟着 3xx 拿到真实地址再走一遍路由。
     *
     * 短链的 Location 只可能是 B 站自己的域名（网络层对 Location 有白名单，见 NetWorkUtil 的跟随拦截器），
     * 所以这里拿到什么就直接再解析一次；解析不出来就提示，不再往浏览器送。
     */
    private fun followShortLink(context: Context, url: String) {
        CenterThreadPool.run {
            try {
                NetWorkUtil.get(url, NetWorkUtil.webHeaders) { location ->
                    CenterThreadPool.runOnUiThread {
                        if (!open(context, location, false)) {
                            MsgUtil.showMsgLong(UiText.of("暂时无法识别这个链接"))
                        }
                    }
                }?.use { }
            } catch (e: Exception) {
                e.printStackTrace()
                CenterThreadPool.runOnUiThread { MsgUtil.showMsgLong(UiText.of("暂时无法识别这个链接")) }
            }
        }
    }

    private fun fallbackToBrowser(context: Context, url: String, fallbackToBrowser: Boolean): Boolean {
        if (!fallbackToBrowser) return false
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /** 补协议：`b23.tv/xxx` → `https://b23.tv/xxx`。只走 https。 */
    private fun withScheme(rawUrl: String?): String {
        val url = rawUrl?.trim().orEmpty()
        if (url.isEmpty()) return ""
        return when {
            url.contains("://") -> url
            url.startsWith("//") -> "https:$url"
            else -> "https://$url"
        }
    }
}
