package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.content.Intent
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.api.BangumiApi

/**
 * 把 [ResumeDetailTarget] 变成一次详情页跳转的 Intent。
 *
 * <p>和 [ResumeDetailTarget.from] 分开是为了：那一步是纯函数（能单测），这一步要碰 Context
 * 与番剧接口（不能单测，但逻辑只有几行）。
 *
 * <p>**番剧为什么还要反查**：详情页只认 media_id，而会话里存的是 season_id 与 epid；
 * 与历史列表卡片（VideoCardHolder.openBangumiDetailPage）同一口径——用 epid 换 media_id。
 * 换不到（断网 / 接口变更 / 那一集被删）就退回 season_id：B 站里二者通常相同，
 * 至少能进到详情页，不会让长按变成没反应；两个都是 0 才返回 null。
 *
 * <p>**这个函数会做一次同步网络请求**（BangumiApi.getMdidFromEpid），必须在后台线程调用，
 * 见 MenuActivity.onMenuLongClick。
 */
object ResumeDetailIntents {
    /**
     * @return 可跳转的 Intent；没有可用的详情页（id 全是 0）时 null
     */
    fun build(context: Context, target: ResumeDetailTarget): Intent? = when (target.kind) {
        ResumeDetailTarget.Kind.VIDEO ->
            if (target.id <= 0L) null else videoInfo(context, target.id)

        ResumeDetailTarget.Kind.MEDIA -> {
            var mediaId = target.id
            if (target.epid > 0L) {
                val fromEpid = BangumiApi.getMdidFromEpid(target.epid)
                if (fromEpid != null && fromEpid > 0L) mediaId = fromEpid
            }
            if (mediaId <= 0L) null
            else videoInfo(context, mediaId).apply {
                putExtra("type", "media")
                putExtra("epid", target.epid)
                putExtra("progress_sec", target.progressSec)
                // 评论区页签的默认页；-1 = 不指定，页面自己挑（与卡片进详情时一致）
                putExtra("seekReply", -1L)
            }
        }
    }

    private fun videoInfo(context: Context, aid: Long): Intent =
        Intent(context, VideoInfoActivity::class.java).apply { putExtra("aid", aid) }
}
