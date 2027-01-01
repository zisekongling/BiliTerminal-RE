package com.RobinNotBad.BiliClient.service.download

import java.io.File

/**
 * 缓存页判断「这一集是不是已经在缓存里了」用的小工具。
 *
 * 为什么要问磁盘而不是只查下载表：任务成功落盘后那一行就被删了（见下载服务的收尾），
 * 下载表里只剩「还没下完/失败」的任务。所以「已下载」只能靠缓存目录里的成品文件判断，
 * 「队列中」才查下载表。
 */
object BangumiCacheDownloadIndex {

    /**
     * 下载表里还挂着的任务对应的 cid。
     *
     * 用来把「已排队、还没下完」的集标出来：这些集再入队只会被下载服务按 aid+cid 去重掉，
     * 提前标出来比让用户勾完再弹「已在队列中」友好。
     */
    fun queuedCids(): Set<Long> =
        DownloadRepository.getAll().orEmpty().map { it.cid }.toSet()

    /**
     * 这一集是不是已经下好了：目录里有成品文件，且没有「下载中」标记。
     *
     * 与写入端共用归属解析；只认同一投稿的同一集，不把同名的其他分 P 判作已下载。
     */
    fun isDownloaded(seasonTitle: String, childName: String, aid: Long, cid: Long, pgc: Boolean = false): Boolean {
        if (seasonTitle.isEmpty() || childName.isEmpty() || aid <= 0 || cid <= 0) return false
        val type = if (pgc) DownloadPathSpec.TYPE_VIDEO_PGC else "video"
        val dir = DownloadPathResolver.resolve(seasonTitle, childName, aid, cid, type)
        if (!dir.isDirectory) return false
        if (File(dir, DownloadPathSpec.FILE_DOWNLOADING).exists()) return false
        return File(dir, DownloadPathSpec.FILE_VIDEO).exists() ||
            File(dir, DownloadPathSpec.FILE_AUDIO).exists()
    }
}
