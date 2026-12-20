package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.content.Intent
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData

/**
 * 「继续播放」按钮点下去的目的地，由上次会话的类型决定（26.12.13 用户口径）。
 *
 * - 投稿视频 / 本地缓存 → [Play]：直接进播放器续播（与改动前一致）；
 * - 番剧 / 电影 / 纪录片（PGC）→ [MediaDetail]：先进对应详情页，定位上次那一集与进度；
 * - 直播 → [LiveRoom]：回直播间页面，不自动起播——直播地址会过期，进页面后由用户自己点播放。
 *
 * <p>为什么不直接用 Intent 区分：菜单按钮的显隐、点击、长按三处都要知道"这条会话算什么"，
 * 一个 sealed class 比 null / 魔法 extra 好读，也让类型分流能单独测。
 */
sealed class ResumeEntry {
    /** 直接起播：intent 由 [PlayerApi.buildResumeIntent] 构造（投稿走 JumpToPlayerActivity，本地直接进播放器）。 */
    data class Play(val intent: Intent) : ResumeEntry()

    /** PGC 详情页：media_id 的换算留在点击时由 [ResumeDetailIntents] 在后台补。 */
    data class MediaDetail(val target: ResumeDetailTarget) : ResumeEntry()

    /** 直播间：room_id 即会话里的 aid。 */
    data class LiveRoom(val roomId: Long) : ResumeEntry()
}

/** [ResumeEntryResolver.routeOf] 的纯类型分流结果。 */
enum class ResumeRoute { PLAY, MEDIA_DETAIL, LIVE_ROOM }

/**
 * 把会话哨兵（[PlaySessionStore]）里那条会话还原成"该跳哪个页面"。
 *
 * <p>只做本地判定、不发网络请求：菜单每回一次前台都会重建（[buildMenu] 的既有设计），
 * 番剧的 media_id 换算要是放这里，菜单就得等网络。
 */
object ResumeEntryResolver {

    /** @return 没有可续播的会话、或会话不足以决定目的地时返回 null（调用方不显示入口） */
    fun resolve(context: Context): ResumeEntry? {
        val session = PlaySessionStore.last() ?: return null
        return resolve(context, session, clearOnInvalidLocal = true)
    }

    /**
     * 使用调用方已读取的 [session] 快照解析续播入口，一次解析只读一次存储。
     */
    fun resolve(
        context: Context,
        session: PlaySession?,
        clearOnInvalidLocal: Boolean = false
    ): ResumeEntry? {
        if (session == null) return null
        if (!ResumeEligibility.isResumable(session, System.currentTimeMillis())) return null
        return when (routeOf(session)) {
            ResumeRoute.LIVE_ROOM -> ResumeEntry.LiveRoom(session.aid)
            ResumeRoute.MEDIA_DETAIL ->
                ResumeDetailTarget.from(session)?.let { ResumeEntry.MediaDetail(it) }
            ResumeRoute.PLAY ->
                PlayerApi.buildResumeIntent(context, session, clearOnInvalidLocal)?.let { ResumeEntry.Play(it) }
            null -> null
        }
    }

    /**
     * 纯类型分流（单测覆盖）。
     *
     * <p>番剧只在能换算出详情页目标时才走详情；缺 season_id/epid 这类脏会话回落到续播，
     * 至少不让用户点了没反应。
     */
    internal fun routeOf(session: PlaySession): ResumeRoute? = when (session.type) {
        PlayerData.TYPE_LIVE -> if (session.aid > 0L) ResumeRoute.LIVE_ROOM else null
        PlayerData.TYPE_BANGUMI ->
            if (ResumeDetailTarget.from(session) != null) ResumeRoute.MEDIA_DETAIL else ResumeRoute.PLAY
        else -> ResumeRoute.PLAY
    }
}
