package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.PlayerData

/**
 * 「继续播放」入口的资格判定（纯函数，单测覆盖）。
 *
 * <p>会话落盘只代表"播过"，不等于"值得在主页给一个入口"：只看几秒就退出、看完（位置归零）、
 * 超过 7 天的旧会话都不该占位置。这里把口径集中到一处——[com.RobinNotBad.BiliClient.api.PlayerApi.buildResumeIntent]
 * 与 [ResumeEntryResolver] 用的是同一套规则，避免两条路径对"能不能续播"给出不同答案。
 *
 * <p>直播的 [PlaySession.positionMs] 不是播放进度，而是"实际看了多久"（见 PlayerActivity 的
 * 直播累计分支）：直播没有进度可续，但看过 5 秒以上仍然值得给一个回直播间的入口。
 */
object ResumeEligibility {

    /** 看过不足 5 秒不算"没看完"，别在主页占一个入口。 */
    const val MIN_RESUME_POSITION_MS = 5_000L

    /** 超过 7 天的会话位置早就不作数，不再提示。 */
    const val MAX_SESSION_AGE_MS = 7L * 24L * 60L * 60L * 1000L

    /**
     * @param nowMs 当前墙钟；线上传 [System.currentTimeMillis]，测试注入固定值
     * @return true 表示这条会话可以还原成一次「继续播放」跳转
     */
    fun isResumable(session: PlaySession?, nowMs: Long): Boolean {
        if (session == null || !session.isMeaningful()) return false
        // updatedAt==0 是更老版本写下的会话（没有这个字段），按"不过期"处理，与旧实现一致
        if (session.updatedAt > 0L && nowMs - session.updatedAt > MAX_SESSION_AGE_MS) return false
        if (session.positionMs < MIN_RESUME_POSITION_MS) return false
        return when (session.type) {
            // 回直播间要 room_id，落在会话的 aid 上（LiveInfoActivity 起播时就是这么写的）
            PlayerData.TYPE_LIVE -> session.aid > 0L
            PlayerData.TYPE_VIDEO, PlayerData.TYPE_BANGUMI, PlayerData.TYPE_LOCAL -> true
            else -> false
        }
    }
}
