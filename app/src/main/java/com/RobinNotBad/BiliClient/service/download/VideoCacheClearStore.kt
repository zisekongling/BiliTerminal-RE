package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONArray

/**
 * 「强制清除投稿视频缓存状态」的记号表（详情页「下载」按钮长按，26.12.10）。
 *
 * 与番剧那套 [BangumiCacheClearStore] 同构，差别只在记的东西：番剧记 season_id，这里记 cid
 * （投稿视频每一页一个 cid）。长按详情页的下载按钮**只记号、不删文件**：
 * 多 P 缓存页的「已下载」是只看磁盘算出来的（[BangumiCacheDownloadIndex.isDownloaded]），
 * 目录里有成品就画成「已下载」且勾不动；记过号的页一律当没下过，用户能重新勾、重新下
 * （下载服务本来就是先写临时文件、成功后再替换成品，覆盖旧成品不用额外做）。
 *
 * 记号是**一次性的**：[restore] 在入队后撤销，清一次只解锁一次；
 * 不撤销的话用户下次进页面还会看到「明明下过了却还能勾」，而且旧记号会一直留着。
 */
object VideoCacheClearStore {

    /** 键名沿用 [BangumiCacheClearStore] 的「模块前缀」习惯。 */
    private const val KEY = "video_cache_cleared_cids"

    private const val TAG = "VideoCacheClear"

    /** 当前被强制清过状态的页；解析不了就按「没清过」处理，绝不让缓存页打不开。 */
    fun load(): Set<Long> {
        val raw = SharedPreferencesUtil.getString(KEY, "").orEmpty()
        if (raw.isEmpty()) return emptySet()
        return try {
            val array = JSONArray(raw)
            val result = LinkedHashSet<Long>()
            for (index in 0 until array.length()) {
                val cid = array.optLong(index, 0L)
                if (cid > 0) result.add(cid)
            }
            result
        } catch (e: Exception) {
            // 旧版本 / 手工改坏的数据只该让这一条功能失效，不该连累整页（同 BangumiCacheClearStore）
            Logu.w(TAG, "清除记号解析失败，按没清过处理：" + e.message)
            emptySet()
        }
    }

    fun isCleared(cid: Long): Boolean = cid > 0 && load().contains(cid)

    /** 标记这些页「缓存状态已强行清空」；多次清除会累加（记的是整部视频的所有页）。 */
    fun clear(cids: Collection<Long>) {
        val merged = load().toMutableSet()
        merged.addAll(cids.filter { it > 0 })
        save(merged)
    }

    /** 入队后撤销记号：清一次只解锁一次，下回再进页面就按磁盘的真实状态画。 */
    fun restore(cids: Collection<Long>) {
        val current = load()
        val remain = current.filterNot { it in cids }
        if (remain.size == current.size) return
        save(remain.toSet())
    }

    private fun save(cids: Set<Long>) {
        if (cids.isEmpty()) {
            SharedPreferencesUtil.removeValue(KEY)
            return
        }
        val array = JSONArray()
        // 排序只是为了写入稳定，方便排查时肉眼比对
        for (cid in cids.sorted()) array.put(cid)
        SharedPreferencesUtil.putString(KEY, array.toString())
    }
}
