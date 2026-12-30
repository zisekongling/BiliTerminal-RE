package com.RobinNotBad.BiliClient.util

import android.os.SystemClock
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.Collection
import org.json.JSONArray
import org.json.JSONObject

/** 缓存投稿合集的轻量顺序，在确认合集下载或分类文件夹缺失顺序时更新。不接触媒体文件和手动顺序。 */
object CacheCollectionOrderStore {
    private const val KEY = "cache_collection_order_v1"
    private const val MAX_GROUPS = 128
    private const val MAX_AIDS = 20_000
    private val lookupLock = Any()
    private val lookupGate = CacheCollectionOrder.LookupGate()
    private var groups: LinkedHashMap<Long, CacheCollectionOrder.Group>? = null

    /** UGC 合集的节/集原始顺序。只做投稿排序，不把收藏夹 cards 顺序或番剧分 P 混进来。 */
    fun fromCollection(collection: Collection?): CacheCollectionOrder.Group? {
        if (collection == null) return null
        if (collection.id <= 0) return null
        val aids = ArrayList<Long>()
        for (section in collection.sections.orEmpty()) {
            if (section == null) continue
            if (section.season_id > 0 && section.season_id != collection.id) return null
            for (episode in section.episodes.orEmpty()) {
                if (episode == null) continue
                if (episode.season_id > 0 && episode.season_id != collection.id) return null
                if (aids.size >= MAX_AIDS) return null
                aids.add(episode.aid)
            }
        }
        return CacheCollectionOrder.group(collection.id.toLong(), aids)
    }

    @Synchronized
    fun ranks(): Map<Long, CacheCollectionOrder.Rank> = CacheCollectionOrder.ranks(load().values)

    @Synchronized
    fun remember(group: CacheCollectionOrder.Group?) {
        if (group == null) return
        save(listOf(group))
    }

    /** 仅在后台自动补查未知稿件；多个页面共享串行预算和去重，失败仍使用离线快照。 */
    fun sync(aids: List<Long>): Map<Long, CacheCollectionOrder.Rank> = synchronized(lookupLock) {
        val candidates = lookupGate.candidates(aids, ranks().keys, SystemClock.elapsedRealtime())
        val found = CacheCollectionOrder.fetchGroups(candidates) { aid ->
            lookupGate.attempted(aid, SystemClock.elapsedRealtime())
            try {
                val info = VideoInfoApi.getVideoForDownload(aid)
                if (info == null || info.aid != aid) throw java.io.IOException("invalid video detail")
                fromCollection(info.collection)
            } catch (e: Exception) {
                lookupGate.networkFailed(SystemClock.elapsedRealtime())
                throw e
            }
        }
        synchronized(this) {
            if (found.isNotEmpty()) save(found)
            ranks()
        }
    }

    private fun load(): LinkedHashMap<Long, CacheCollectionOrder.Group> {
        groups?.let { return it }
        val result = decode(SharedPreferencesUtil.getString(KEY, "[]").orEmpty())
        groups = result
        return result
    }

    /** 数组保留更新次序，便于在冷启动时也只保留最近得到的有限数据。 */
    internal fun decode(raw: String): LinkedHashMap<Long, CacheCollectionOrder.Group> {
        val result = LinkedHashMap<Long, CacheCollectionOrder.Group>()
        try {
            val json = JSONArray(raw)
            for (i in 0 until json.length()) {
                val item = json.optJSONObject(i) ?: continue
                val id = item.optLong("id", 0L)
                val array = item.optJSONArray("aids") ?: continue
                if (array.length() > MAX_AIDS) continue
                val group = CacheCollectionOrder.group(id, List(array.length()) { array.optLong(it) }) ?: continue
                result.remove(id)
                result[id] = group
                trim(result)
            }
        } catch (_: Exception) {
            // 存档不可读时不猜测；后续自动补查可恢复。
        }
        return result
    }

    internal fun encode(groups: Iterable<CacheCollectionOrder.Group>): String = JSONArray().apply {
        for (group in groups) put(JSONObject().put("id", group.id).put("aids", JSONArray(group.aids)))
    }.toString()

    @Synchronized
    internal fun resetMemoryOnlyForTest() { groups = null }

    private fun trim(map: LinkedHashMap<Long, CacheCollectionOrder.Group>) {
        var count = map.values.sumOf { it.aids.size }
        while (map.size > MAX_GROUPS || count > MAX_AIDS) {
            val oldest = map.entries.firstOrNull() ?: break
            count -= oldest.value.aids.size
            map.remove(oldest.key)
        }
    }

    private fun save(newGroups: List<CacheCollectionOrder.Group>) {
        val map = load()
        for (group in newGroups) {
            map.remove(group.id)
            map[group.id] = group
        }
        trim(map)
        try {
            SharedPreferencesUtil.putString(KEY, encode(map.values))
        } catch (_: Exception) {
            // 保存失败仍可使用内存结果；不影响缓存下载或已有手动档。
        }
    }
}
