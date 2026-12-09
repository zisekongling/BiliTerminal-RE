package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.PlayerData

/**
 * 「继续播放」长按时要打开的那一页。
 *
 * <p>短按仍然由 [com.RobinNotBad.BiliClient.api.PlayerApi.buildResumeIntent] 直接续播；
 * 长按只多问一句「这条视频的详情页是哪一页」，所以这里只做纯数据换算：
 * 不碰 Context、不碰 Intent、不发请求（番剧的 media_id 反查在
 * [ResumeDetailIntents] 里），好让规则本身能在 JVM 单测里钉住。
 *
 * <p>**本地/缓存会话返回 null**：会话里只有一个目录，没有可打开的在线稿件；
 * 直播也没有详情页。这两类的长按按短按处理（用户 2026.12.09 拍板：不提示、不跳别的页）。
 */
data class ResumeDetailTarget(
    val kind: Kind,
    /**
     * 详情页的 id：投稿是 aid，番剧是 season_id（= media_id 的常见情形）。
     *
     * <p>番剧反查 media_id 失败时拿它兜底；两边都是 0 才认为没得跳（见 [ResumeDetailIntents.build]）。
     */
    val id: Long,
    /** 番剧上次看到的那一集（epid）；0 = 会话里没记，详情页就不定位剧集。 */
    val epid: Long = 0L,
    /** 上次看到的位置，**秒**（详情页 progress_sec 的单位，不是会话里的毫秒）；0 = 不带。 */
    val progressSec: Int = 0,
) {
    enum class Kind {
        /** 普通投稿：进 VideoInfoActivity（不带 type，页面按 aid 拉稿件）。 */
        VIDEO,

        /** 番剧/影视：进 VideoInfoActivity 并置 type="media"，页面换成番剧详情。 */
        MEDIA,
    }

    companion object {
        /**
         * 从上次播放会话换算出详情页目标。
         *
         * @return 没有可打开的详情页（本地/缓存、直播、关键字段缺失）时 null
         */
        fun from(session: PlaySession): ResumeDetailTarget? = when (session.type) {
            PlayerData.TYPE_LOCAL, PlayerData.TYPE_LIVE -> null

            // 番剧优先认 epid：详情页要定位到「上次那一集」，只给 media 进不去具体集数；
            // 只有 season_id 时也能进详情页，只是停在第一集。
            PlayerData.TYPE_BANGUMI ->
                if (session.epid > 0L || session.seasonId > 0L) {
                    ResumeDetailTarget(
                        kind = Kind.MEDIA,
                        id = session.seasonId,
                        epid = session.epid,
                        progressSec = (session.positionMs / 1000L).toInt(),
                    )
                } else null

            // 其余按普通投稿处理（TYPE_VIDEO 是常态，也包括将来加的其它视频类型）
            else -> if (session.aid > 0L) ResumeDetailTarget(Kind.VIDEO, session.aid) else null
        }
    }
}
