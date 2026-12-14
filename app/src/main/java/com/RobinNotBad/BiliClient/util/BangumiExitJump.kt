package com.RobinNotBad.BiliClient.util

/**
 * 「播放器退出后要不要跳番剧详情页」的判据（反馈 #516）。
 *
 * 只有「历史卡片 → 番剧 → 直接播放」这一条来路要跳：点一下照旧直接播放，
 * 退出播放器时落到该番剧的详情页。详情页里点播放不带标记，退出照旧回详情页。
 *
 * 纯判断：不发请求、不碰界面、不读资源。
 */
object BangumiExitJump {

    /**
     * @param fromHistoryCard 启动播放器时是否带了「退出后跳详情页」的标记
     * @param epid            播放器实际播的那一集 id；非正数说明拿不到剧集身份，不跳
     * @param mediaId         番剧的 media_id（详情页入口）；非正数说明反查失败，不跳
     */
    @JvmStatic
    fun shouldOpenDetail(fromHistoryCard: Boolean, epid: Long, mediaId: Long): Boolean =
        fromHistoryCard && epid > 0L && mediaId > 0L
}
