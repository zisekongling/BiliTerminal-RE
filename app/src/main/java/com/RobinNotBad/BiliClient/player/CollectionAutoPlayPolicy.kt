package com.RobinNotBad.BiliClient.player

/**
 * 连播该不该走「这条视频所属的真实合集」的顺序（反馈 #399）。
 *
 * 用户的抱怨：一条属于合集的普通投稿点连播后，队列是「UP 主投稿顺序」——合集里的第 5 集
 * 播完手里拿到的是一堆别的视频，而不是这一门课的第 6 集。
 *
 * 这里只管「这条视频本身值不值得按合集连播」，**层与层的关系由调用方决定**：
 * - 已经在某个真实合集里（`collectionId != 0`）→ 不归这里管，列表本来就是合集，正常切集即可；
 * - 收藏夹 / 多P 那一层要不要自动换列表，是 [com.RobinNotBad.BiliClient.activity.player.PlayerActivity]
 *   的 `returnPlaylist` 机制在管（26.10.16 的约束仍在：不替用户偷偷换掉收藏夹列表）。
 */
object CollectionAutoPlayPolicy {

    /** [nextEpisodeIndex] / [episodeIndex] 找不到时的返回值。 */
    const val NO_INDEX = -1

    /**
     * 值不值得为这条视频**去查一次**它所属的合集（点「连播」时、或一集播完时）。
     *
     * 与 [shouldFollowCollection] 的区别是这条不看集数——还没查，先按能判的条件筛掉：
     * 本地/直播/番剧没有 UGC 合集，已经在某个合集里时列表本来就是对的。
     */
    fun shouldLookupCollection(
        isOnline: Boolean,
        isLive: Boolean,
        isPgc: Boolean,
        inCollection: Boolean
    ): Boolean = isOnline && !isLive && !isPgc && !inCollection

    /**
     * 这条视频该不该按它所属的合集顺序连播。
     *
     * @param isOnline 在线视频（本地缓存与直播没有合集）
     * @param isLive 直播
     * @param isPgc 番剧/影视：它连的是剧集列表（epid/seasonId），不是 UGC 合集
     * @param inCollection 当前播放列表**已经**是某个真实合集（`collectionId != 0`）
     * @param episodeCount 该合集的集数
     * @param currentAid 当前这条的 aid；<= 0 时无法在合集里定位
     */
    fun shouldFollowCollection(
        isOnline: Boolean,
        isLive: Boolean,
        isPgc: Boolean,
        inCollection: Boolean,
        episodeCount: Int,
        currentAid: Long
    ): Boolean {
        if (!shouldLookupCollection(isOnline, isLive, isPgc, inCollection)) return false
        // 只有一集的「合集」不值得为它换掉播放列表（与选集卡片的 enterable 判定同一口径）
        if (episodeCount <= 1) return false
        return currentAid > 0L
    }

    /** 当前 aid 在合集条目里的下标；找不到返回 [NO_INDEX]。 */
    fun episodeIndex(aids: List<Long>, currentAid: Long): Int {
        if (currentAid <= 0L) return NO_INDEX
        return aids.indexOfFirst { it == currentAid }
    }

    /**
     * 合集里的下一集下标；当前这条不在合集里、或者已经是最后一集时返回 [NO_INDEX]。
     *
     * 只按顺序找下一集，不看合集内的分段（`sections`）：[Collection.toPlaylist] 已经把
     * 所有分段摊平成一条列表，下标与 `pagenames/cids` 一一对应。
     */
    fun nextEpisodeIndex(aids: List<Long>, currentAid: Long): Int {
        val index = episodeIndex(aids, currentAid)
        if (index < 0 || index + 1 >= aids.size) return NO_INDEX
        return index + 1
    }
}
