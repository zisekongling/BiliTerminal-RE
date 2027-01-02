package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.FavoriteApi

/**
 * 「缓存整个收藏夹」的**纯计算**部分（不含任何网络与 UI，便于 JVM 单测）。
 *
 * <p>背景：夹内多选只能勾**已加载进列表**的内容（列表接口每页固定 20 条），没翻到的地方
 * 就不在多选集合里。整夹缓存改走 `x/v3/fav/resource/ids` 全量 id 接口（一次请求、
 * 不分页），再由本策略把「能被批量缓存链路接受的条目」挑出来——下载链路
 * （[com.RobinNotBad.BiliClient.api.VideoBatchGateway] 的 enqueue）只需要 aid，
 * 标题封面由它自己按 aid 取视频详情补齐，所以不依赖列表加载进度。
 *
 * <p>口径：
 * - 只保留 `type = 2`（视频）的条目；音频 / 合集的 id 空间与视频不同，塞给下载链路只会
 *   被逐条判「失败」，白白多打 N 个注定失败的请求——不如提前在本地剔除并在确认框说明差额；
 * - `id <= 0` 的脏数据直接丢弃（`parseFolderAllIds` 已挡一层，这里再兜一道）；
 * - 去重并保持接口返回顺序（收藏时间序）。
 */
object FavoriteFolderCachePolicy {

    /** 整夹缓存计划：[videoAids] 逐条送下载链路；[skippedNonVideo] 是被剔除的音频/合集条数 */
    data class Plan(val videoAids: List<Long>, val skippedNonVideo: Int)

    /** 空计划：收藏夹里没有可缓存的视频 */
    val EMPTY = Plan(emptyList(), 0)

    fun plan(ids: List<FavoriteApi.FavId>?): Plan {
        if (ids.isNullOrEmpty()) return EMPTY
        val seen = HashSet<Long>()
        val videoAids = ArrayList<Long>()
        var skipped = 0
        for (item in ids) {
            if (item.id <= 0) continue
            if (item.type != FavoriteApi.FAV_TYPE_VIDEO) {
                skipped++
                continue
            }
            if (seen.add(item.id)) videoAids.add(item.id)
        }
        return Plan(videoAids, skipped)
    }
}
