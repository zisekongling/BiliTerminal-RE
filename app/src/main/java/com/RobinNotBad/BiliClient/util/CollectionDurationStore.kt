package com.RobinNotBad.BiliClient.util

import org.json.JSONObject

/**
 * 合集（season）总时长的本地缓存。
 *
 * <h3>为什么需要这一层</h3>
 * 合集条目（收藏夹里的 type=21、订阅列表里的合集）接口只给「里面有几个视频」，
 * 不给总时长，要卡片上显示总时长只能逐页把 [com.RobinNotBad.BiliClient.api.SeriesApi.getSeasonTotalDurationSeconds]
 * 拉一遍再求和——一屏十几张卡就是十几次请求。所以：
 * <ul>
 *   <li><b>只求一次</b>：求过的 season_id 记在这里，7 天内直接读，不再发请求；</li>
 *   <li><b>串行 + 去重</b>：同一个 season 同时只允许一个线程去求，页面各自排队即可；</li>
 *   <li><b>失败不记</b>：请求失败或合计不出来（超页数上限、某集时长不明）返回 -1，
 *       不写缓存，下次进页面还会重试——但不会把「0 秒」这种假数据画到卡片上。</li>
 * </ul>
 *
 * <p>存储格式：`{"<season_id>":[秒数, 更新时间毫秒]}`，整体写成一条 SharedPreferences 字符串，
 * 与 [LocalDurationStore] 的私有索引是同一套思路（不新增文件、不污染缓存目录）。
 */
object CollectionDurationStore {

    private const val PREF_KEY = "collection_duration_v1"

    /** 最多记多少条；超了就丢掉最久没更新的，避免这条字符串无限长。 */
    private const val MAX_ENTRIES = 200

    /** 有效期 7 天：UP 主增减分 P 很正常，过期后重求一次即可。 */
    private const val TTL_MS = 7L * 24 * 60 * 60 * 1000

    private class Entry(var seconds: Long, var updatedAt: Long)

    /** null = 还没从 SharedPreferences 读过。 */
    private var entries: HashMap<Long, Entry>? = null

    /** 正在求的 season_id，用来避免同一合集被并发求好几遍。 */
    private val inFlight = HashSet<Long>()

    /**
     * 读缓存的合集总时长；没有、过期、或本来就不是合法 season_id 时返回 0（0 = 未知）。
     *
     * <p>主线程可以调：第一次会解析一次 JSON，之后就是内存查表。
     */
    @Synchronized
    fun peek(seasonId: Long): Long {
        if (seasonId <= 0) return 0
        val map = load()
        val entry = map[seasonId] ?: return 0
        if (entry.seconds <= 0 || System.currentTimeMillis() - entry.updatedAt > TTL_MS) {
            map.remove(seasonId)
            return 0
        }
        return entry.seconds
    }

    /** 记下求出来的总时长（秒）。只有正数才记。 */
    @Synchronized
    fun remember(seasonId: Long, seconds: Long) {
        if (seasonId <= 0 || seconds <= 0) return
        val map = load()
        map[seasonId] = Entry(seconds, System.currentTimeMillis())
        if (map.size > MAX_ENTRIES) {
            // 丢掉最久没更新的那些；entries 最多 200 条，排序代价可以忽略
            val stale = map.entries.sortedBy { it.value.updatedAt }.take(map.size - MAX_ENTRIES)
            for (item in stale) map.remove(item.key)
        }
        flush(map)
    }

    /**
     * 读缓存，没有就调 [fetcher] 求一次。
     *
     * <p><b>必须在后台线程调用</b>（fetcher 里是同步网络请求）。返回值：>0 为总秒数；
     * -1 表示这次拿不到（请求失败 / 合计不出来 / 别的线程正在求同一个合集），调用方别画。
     */
    fun loadOrFetch(seasonId: Long, fetcher: () -> Long): Long {
        if (seasonId <= 0) return -1
        val cached = peek(seasonId)
        if (cached > 0) return cached
        if (!beginFetch(seasonId)) return -1
        return try {
            val seconds = fetcher()
            if (seconds > 0) remember(seasonId, seconds)
            seconds
        } catch (e: Exception) {
            Logu.e("合集时长", "求和失败 season=" + seasonId + "：" + e.message)
            -1
        } finally {
            endFetch(seasonId)
        }
    }

    @Synchronized
    private fun beginFetch(seasonId: Long): Boolean = inFlight.add(seasonId)

    @Synchronized
    private fun endFetch(seasonId: Long) {
        inFlight.remove(seasonId)
    }

    @Synchronized
    private fun load(): HashMap<Long, Entry> {
        entries?.let { return it }
        val map = HashMap<Long, Entry>()
        val raw = try {
            SharedPreferencesUtil.getString(PREF_KEY, "")
        } catch (e: Exception) {
            ""
        }
        if (!raw.isNullOrEmpty()) {
            try {
                val json = JSONObject(raw)
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = key.toLongOrNull() ?: continue
                    val value = json.optJSONArray(key) ?: continue
                    val seconds = value.optLong(0, 0)
                    val updatedAt = value.optLong(1, 0)
                    if (seconds > 0) map[id] = Entry(seconds, updatedAt)
                }
            } catch (e: Exception) {
                // 存坏了就当没缓存：宁可重求一次，也别让整页崩
                Logu.w("合集时长", "缓存解析失败，已忽略：" + e.message)
            }
        }
        entries = map
        return map
    }

    @Synchronized
    private fun flush(map: HashMap<Long, Entry>) {
        val json = JSONObject()
        for ((key, value) in map) {
            val item = org.json.JSONArray()
            item.put(value.seconds)
            item.put(value.updatedAt)
            json.put(key.toString(), item)
        }
        try {
            SharedPreferencesUtil.putString(PREF_KEY, json.toString())
        } catch (e: Exception) {
            Logu.w("合集时长", "缓存写入失败：" + e.message)
        }
    }
}
