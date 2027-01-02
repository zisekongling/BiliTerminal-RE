package com.RobinNotBad.BiliClient.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.activity.message.MessageActivity
import com.RobinNotBad.BiliClient.activity.reply.ReplyInfoActivity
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

    /** 深链日志统一用这个 tag（反馈 #478 要求「点了没反应」时能从日志看出走到哪一步）。 */
    private const val TAG = "deeplink"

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
        Logu.d(TAG, "打开链接：" + url)
        val target = DeepLinkRoute.resolve(url) ?: return fallbackToBrowser(context, url, fallbackToBrowser)
        return dispatch(context, target, fallbackToBrowser)
    }

    private fun dispatch(context: Context, target: DeepLinkRoute.Target, fallbackToBrowser: Boolean): Boolean {
        when (target) {
            is DeepLinkRoute.Target.Video -> {
                val bvid = target.bvid
                if (bvid != null) {
                    BiliTerminal.jumpToVideo(context, bvid)
                } else {
                    BiliTerminal.jumpToVideo(context, target.aid)
                }
            }

            is DeepLinkRoute.Target.VideoComment -> {
                context.startActivitySafe(Intent(context, ReplyInfoActivity::class.java).apply {
                    putExtra("oid", target.aid)
                    putExtra("type", 1)
                    putExtra("rpid", target.root)
                    putExtra(ReplyInfoActivity.EXTRA_SHARED_REPLY, target.rpid)
                })
            }

            is DeepLinkRoute.Target.Article -> BiliTerminal.jumpToArticle(context, target.cvid)

            is DeepLinkRoute.Target.Opus -> TerminalContext.getInstance().enterOpusDetailPage(context, target.id)

            is DeepLinkRoute.Target.Dynamic -> {
                // 动态详情统一走 TerminalContext：新式动态落 OpusInfoActivity，老式动态由它自己再转
                // DynamicInfoActivity（两边的 id 是同一套），这里不直接点名 Activity
                Logu.d(TAG, "分派：动态 " + target.id)
                TerminalContext.getInstance().enterDynamicDetailPage(context, target.id, 0, -1L)
            }

            is DeepLinkRoute.Target.Live -> TerminalContext.getInstance().enterLiveDetailPage(context, target.roomId)

            is DeepLinkRoute.Target.Space -> BiliTerminal.jumpToUser(context, target.mid)

            is DeepLinkRoute.Target.Audio -> TerminalContext.getInstance().enterAudioPage(context, target.sid)

            is DeepLinkRoute.Target.Search -> {
                val intent = Intent(context, SearchActivity::class.java)
                intent.putExtra("keyword", target.keyword)
                context.startActivitySafe(intent)
            }

            is DeepLinkRoute.Target.Page -> when (target.page) {
                DeepLinkRoute.PageId.HISTORY -> context.startActivitySafe(Intent(context, HistoryActivity::class.java))
                DeepLinkRoute.PageId.WATCH_LATER -> context.startActivitySafe(Intent(context, WatchLaterActivity::class.java))
                DeepLinkRoute.PageId.MESSAGE -> context.startActivitySafe(Intent(context, MessageActivity::class.java))
            }

            is DeepLinkRoute.Target.Bangumi -> openBangumi(context, target)

            is DeepLinkRoute.Target.Story -> {
                // 短视频没有「按 id 取单条」的接口（取流只有 feed 列表），先明确提示而不是乱开一页
                MsgUtil.showMsgLong(UiText.of("暂不支持按链接打开短视频"))
            }

            is DeepLinkRoute.Target.ShortLink -> followShortLink(context, target.url)

            is DeepLinkRoute.Target.Toy -> {
                // 优先交私有实现（内置玩具详情页 / 广场页）；私有注入不在场时退回系统浏览器——
                // 这是这个功能在公开构建里的既定行为：能看到、能玩，只是没有内置页面。
                // 浏览器不打「兜底开关」的折扣：toy 链接即使从导出入口进来也要能看到东西。
                return OptionalFeatures.openToyFromUrl(context, target.url) ||
                    openExternally(context, target.url)
            }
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
        // 入口页 GetIntentActivity 处理完同步分派就 finish 了，异步回调里很可能已经没有 Activity，
        // 所以优先用应用 Context 兜住；跳转侧 startActivitySafe / TerminalContext.startActivitySafely
        // 会补上 FLAG_ACTIVITY_NEW_TASK（反馈 #478）。
        val host = BiliTerminal.context ?: context
        CenterThreadPool.run {
            var followed = false
            try {
                NetWorkUtil.get(url, NetWorkUtil.webHeaders) { location ->
                    followed = true
                    Logu.d(TAG, "短链命中，真实地址：" + location)
                    CenterThreadPool.runOnUiThread {
                        if (!open(host, location, false)) {
                            MsgUtil.showMsgLong(UiText.of("暂时无法识别这个链接"))
                        }
                    }
                }?.use { Logu.d(TAG, "短链响应码：" + it.code()) }
                // 关键判活：短码不存在时短链服务返回的是 200 加一段 JSON（没有 Location），
                // 跟随拦截器压根不回调——以前这种链接点了什么都不发生，用户只能看到"没反应"。
                if (!followed) {
                    Logu.w(TAG, "短链未返回可跟随的 Location：" + url)
                    CenterThreadPool.runOnUiThread {
                        MsgUtil.showMsgLong(UiText.of("链接可能已失效或无法识别"))
                    }
                }
            } catch (e: Exception) {
                Logu.e(TAG, "短链请求失败：" + url, e)
                CenterThreadPool.runOnUiThread { MsgUtil.showMsgLong(UiText.of("暂时无法识别这个链接")) }
            }
        }
    }

    /** 异步重分派时 context 可能已经不是 Activity，补上 NEW_TASK 再启动，否则会抛 AndroidRuntimeException。 */
    private fun Context.startActivitySafe(intent: Intent) {
        if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    /**
     * 用系统浏览器打开一条链接，**并且排除本应用自己**。
     *
     * [com.RobinNotBad.BiliClient.activity.GetIntentActivity] 注册了不带 host 限定的 http/https，
     * 直接 ACTION_VIEW 的话很容易把自己的 intent-filter 又命中一次（反馈 #322 那个坑），
     * 表现就是点了链接什么都没发生。所以这里先问一遍「谁能处理」，挑一个非本应用的处理者再显式指定包名。
     */
    private fun openExternally(context: Context, url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            val pkg = context.packageManager.queryIntentActivities(intent, 0)
                .firstOrNull { it.activityInfo.packageName != context.packageName }
                ?.activityInfo?.packageName ?: return false
            intent.setPackage(pkg)
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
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
