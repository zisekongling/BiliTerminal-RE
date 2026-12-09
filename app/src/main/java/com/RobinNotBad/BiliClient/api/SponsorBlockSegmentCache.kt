package com.RobinNotBad.BiliClient.api

/**
 * SponsorBlock 查询结果的**进程内缓存**（纯逻辑，可直接单测）。
 *
 * 为什么需要：同一视频会被问两次——详情页要判断"这条有没有广告"给标题补胶囊，
 * 播放页要拿秒数去跳；用户来来回回进同一个视频也会各问一次。缓存挡掉重复请求，
 * 既省第三方节点，也让第二次进来的响应是"立刻"的。
 *
 * 口径：
 * - 键是 **BVID**（不是哈希前缀）：前缀只是查询手段，命中后按视频归位才不会串号；
 * - 值存**不按 cid 过滤**的整份结果：同一视频的不同分 P 共用一次请求，读的时候再按 cid 筛；
 * - TTL [DEFAULT_TTL_MS]（10 分钟）：社区标注是"慢慢变准"的数据，10 分钟内的新鲜度足够，
 *   又能挡住连续进出同一个视频时的重复请求；
 * - 失败**不进缓存**（调用方拿到异常就该重试），空结果**进缓存**（"这个视频没人标注"也是答案，
 *   否则每次进视频都要把 9 台节点问一遍）。
 *
 * 容量按 LRU 淘汰，最多 [DEFAULT_MAX_ENTRIES] 条，一个条目就是一两个视频的片段表，占用可忽略。
 */
class SponsorBlockSegmentCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    companion object {
        const val DEFAULT_MAX_ENTRIES = 64
        const val DEFAULT_TTL_MS = 10 * 60 * 1000L
    }

    private class Entry(val segments: List<SponsorBlockApi.RawSegment>, val storedAt: Long)

    /** accessOrder = true：迭代顺序即"最近使用顺序"，淘汰时丢最前面的。 */
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    /** 取缓存；没有或已过期返回 null（过期条目顺手删掉）。 */
    @Synchronized
    fun get(bvid: String): List<SponsorBlockApi.RawSegment>? {
        val entry = entries[bvid] ?: return null
        if (now() - entry.storedAt > ttlMs) {
            entries.remove(bvid)
            return null
        }
        return entry.segments
    }

    @Synchronized
    fun put(bvid: String, segments: List<SponsorBlockApi.RawSegment>) {
        entries[bvid] = Entry(segments, now())
        while (entries.size > maxEntries) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @Synchronized
    fun size(): Int = entries.size
}
