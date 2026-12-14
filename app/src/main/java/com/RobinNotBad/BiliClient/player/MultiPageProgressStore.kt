package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 多P 投稿「每个分P 独立进度」的本地记录（反馈 #517 的第三层兜底）。
 *
 * 为什么需要：playurl 的 `last_play_cid`/`last_play_time` 是 **aid 级**的一对，只属于上次播的那一 P；
 * 换 P 之后服务端那份就指向别的分P 了，于是「上次看 P2 到一半，退出再进 P2」时
 * 服务端给不出属于 P2 的进度，只能从头播。这里按 `aid:cid` 本地记一份，
 * 纯本地缓存、不新增任何网络请求，与番剧的 [BangumiProgressStore]（按 epid）互不相干、各用各的 key。
 *
 * 只给**多P 投稿**记：单P 视频、番剧、虚拟合集（cids 里装的是 aid）都不写，
 * 由调用方（PlayerActivity）先判好再调这里。写入时机与番剧那份一致：播放器退出/切后台的补报、
 * 以及看完（onCompletion）。
 */
data class MultiPageProgress(
    val aid: Long,
    val cid: Long,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val updatedAt: Long
)

/**
 * 纯函数：编解码 + 合并规则（JVM 单测用）。
 *
 * 存储格式：一行一条 `aid\tcid\tposition\tduration\tcompleted\tupdatedAt`，
 * 条目键是 `aid:cid`（同一个 aid 的不同分P 各占一条）。
 */
object MultiPageProgressCodec {
    /** 条数上限：按 updatedAt 新的优先保留，超出的旧条目直接丢弃。 */
    const val MAX_ENTRIES = 128

    @JvmStatic
    fun keyOf(aid: Long, cid: Long): String = "$aid:$cid"

    @JvmStatic
    fun encode(entries: Collection<MultiPageProgress>): String {
        if (entries.isEmpty()) return ""
        val sorted = entries.sortedByDescending { it.updatedAt }.take(MAX_ENTRIES)
        return sorted.joinToString("\n") { p ->
            "${p.aid}\t${p.cid}\t${p.positionMs}\t${p.durationMs}\t${if (p.completed) 1 else 0}\t${p.updatedAt}"
        }
    }

    @JvmStatic
    fun decode(text: String?): Map<String, MultiPageProgress> {
        if (text.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, MultiPageProgress>()
        for (line in text.split('\n')) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 6) continue
            val aid = parts[0].toLongOrNull() ?: continue
            if (aid <= 0L) continue
            val cid = parts[1].toLongOrNull() ?: continue
            if (cid <= 0L) continue
            val position = parts[2].toLongOrNull() ?: continue
            val duration = parts[3].toLongOrNull() ?: 0L
            val completed = parts[4] == "1"
            val updatedAt = parts[5].toLongOrNull() ?: 0L
            out[keyOf(aid, cid)] = MultiPageProgress(
                aid = aid,
                cid = cid,
                positionMs = position.coerceAtLeast(0L),
                durationMs = duration.coerceAtLeast(0L),
                completed = completed,
                updatedAt = updatedAt
            )
        }
        return out
    }

    /**
     * 合并「服务端三层给出的进度」与「本地按 aid+cid 记的进度」，返回最终续播位置（毫秒）。
     *
     * 规则（维护者拍板）：
     * - 服务端（观看记录）明确记着**这一 cid** 已看完 → 一律从头，本地旧位置作废（调用方同时清掉本地条目）；
     * - 服务端三层（playurl / wbi v2 / 观看记录）都没给出**这一 cid** 的进度 → 用本地；本地记着已看完则从头；
     * - 服务端有值 → 取服务端与本地的较大者（本地已看完时按 0 参与比较）。
     *
     * 这样与 P1 现有「进度只前进」的口径一致：另一台设备看过更靠后的位置时，不会被本地旧值盖掉。
     * 任何一层都不许跨 cid——跨 cid 的值在各自那一层就已经被丢弃了，到不了这里。
     *
     * @param serverMs        服务端给出的、已按 cid 校验过的进度（毫秒）；<= 0 表示没有
     * @param localPositionMs 本地记的位置（毫秒）；<= 0 表示没有
     * @param localCompleted  本地是否记着「这一 P 已看完」
     * @param serverFinished  服务端（观看记录）是否明确记着「这一 P 已看完」；为 true 时不看其余参数，直接从头
     * @return 续播位置（毫秒）；0 表示从头播
     */
    @JvmStatic
    fun resolveResumeMs(
        serverMs: Long,
        localPositionMs: Long,
        localCompleted: Boolean,
        serverFinished: Boolean
    ): Long {
        if (serverFinished) return 0L
        val local = if (localCompleted) 0L else localPositionMs.coerceAtLeast(0L)
        if (serverMs <= 0L) return local
        return maxOf(serverMs, local)
    }
}

object MultiPageProgressStore {
    const val KEY = "player_multipage_progress_v1"

    @JvmStatic
    fun progress(aid: Long, cid: Long): MultiPageProgress? {
        if (aid <= 0L || cid <= 0L) return null
        return load()[MultiPageProgressCodec.keyOf(aid, cid)]
    }

    /**
     * 记一条（覆盖同 aid+cid 的旧值）。
     *
     * @param completed true 表示这一 P 已看完：位置按 0 存，读取时按「从头播」处理
     */
    @JvmStatic
    fun remember(aid: Long, cid: Long, positionMs: Long, durationMs: Long, completed: Boolean = false) {
        if (aid <= 0L || cid <= 0L) return
        val entries = load().toMutableMap()
        val pos = if (completed) 0L else positionMs.coerceAtLeast(0L)
        entries[MultiPageProgressCodec.keyOf(aid, cid)] = MultiPageProgress(
            aid = aid,
            cid = cid,
            positionMs = pos,
            durationMs = durationMs.coerceAtLeast(0L),
            completed = completed,
            updatedAt = System.currentTimeMillis()
        )
        SharedPreferencesUtil.putString(KEY, MultiPageProgressCodec.encode(entries.values))
    }

    /** 这一 P 播完了：记成「已看完」，下次进来从头播。 */
    @JvmStatic
    fun markCompleted(aid: Long, cid: Long, durationMs: Long) {
        remember(aid, cid, 0L, durationMs, completed = true)
    }

    @JvmStatic
    fun forget(aid: Long, cid: Long) {
        val entries = load().toMutableMap()
        if (entries.remove(MultiPageProgressCodec.keyOf(aid, cid)) != null) {
            SharedPreferencesUtil.putString(KEY, MultiPageProgressCodec.encode(entries.values))
        }
    }

    /** 清理：留给调试/设置页用（当前无入口）。 */
    @JvmStatic
    fun clear() {
        SharedPreferencesUtil.removeValue(KEY)
    }

    private fun load(): Map<String, MultiPageProgress> =
        MultiPageProgressCodec.decode(SharedPreferencesUtil.getString(KEY, ""))
}
