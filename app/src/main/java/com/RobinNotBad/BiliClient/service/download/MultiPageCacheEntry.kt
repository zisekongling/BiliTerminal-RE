package com.RobinNotBad.BiliClient.service.download

/**
 * 多 P 投稿缓存入队的一「页」载荷：缓存页勾好一批分 P 之后，按页拼成它交给下载服务。
 *
 * 与番剧侧的 [BangumiCacheSeason] 对称：那边落成「番剧名-季名当父目录、集名当子目录」，
 * 这边落成「投稿标题当父目录、分 P 名当子目录」——与 PlayerApi.startDownloading 的单 P / 多 P
 * 下载口径完全一致，所以新入口下的缓存与老入口下的缓存混在同一个缓存页里也认得出、能互相去重。
 *
 * @param cid      这一页的 cid（下载表 cid 列，也是「是否已在队列」的去重键）
 * @param pageName 这一页的名字（= VideoInfo.pagenames[i]，落成下载表 child 列）
 */
class MultiPageCacheEntry(@JvmField val cid: Long, @JvmField val pageName: String) {
    companion object {
        /**
         * 这一页落盘时用的子目录名（= 下载表 child 列）。
         *
         * 与番剧侧的 childNameOf 同理，下载服务和缓存页**必须用同一个函数算**：
         * 缓存页要靠「标题 + 这个名字」推算目录、判断这一页是不是已经下载过；两边各写一套，
         * 改完一边就会出现「明明下过了却还让勾」，或者重复下一个同名目录。
         *
         * @param pageName       分 P 名，可能为空串（合集与早期投稿里有这种数据）
         * @param index          分 P 下标（从 0 起），名字为空时按它生成「P1」「P2」…
         * @param fallbackFormat 名字为空时的兜底格式串（调用方传本地化字符串，含一个 %1\$d）
         */
        fun childNameOf(pageName: String, index: Int, fallbackFormat: String): String {
            val name = pageName.trim()
            if (name.isNotEmpty()) return name
            return if (fallbackFormat.contains("%")) String.format(fallbackFormat, index + 1)
            else fallbackFormat
        }
    }
}