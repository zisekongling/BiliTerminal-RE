package com.RobinNotBad.BiliClient.util

/** 投稿合集的真实顺序：只认服务端返回的合集 ID、投稿 aid 及节/集顺序，不从标题猜集数。 */
object CacheCollectionOrder {
    data class Group(val id: Long, val aids: List<Long>)
    data class Rank(val groupId: Long, val position: Int)

    /** 缓存列表一张卡片对应一个投稿；同投稿多 P 按首次出现的位置排列，卡片内 P 序不改。 */
    fun group(id: Long, aids: List<Long>): Group? {
        if (id <= 0L || aids.size > 20_000) return null
        val valid = aids.filter { it > 0L }.distinct()
        return if (valid.isEmpty()) null else Group(id, valid)
    }

    /** 若不同合集同时记有同一 aid，不能猜用哪个原合集，保留该条目原位。 */
    fun ranks(groups: Iterable<Group>): Map<Long, Rank> {
        val known = HashMap<Long, Rank>()
        val ambiguous = HashSet<Long>()
        for (group in groups) {
            for ((position, aid) in group.aids.withIndex()) {
                if (aid in ambiguous) continue
                val rank = Rank(group.id, position)
                val previous = known[aid]
                if (previous == null) known[aid] = rank
                else if (previous != rank) {
                    known.remove(aid)
                    ambiguous.add(aid)
                }
            }
        }
        return known
    }

    /** 只在同一合集已占据的位置中重排，夹内其它合集和未知来源的条目留在原位。 */
    fun order(indices: List<Int>, rankAt: (Int) -> Rank?): List<Int> {
        val out = indices.toMutableList()
        val slots = LinkedHashMap<Long, MutableList<Pair<Int, Rank>>>()
        for ((position, index) in indices.withIndex()) {
            val rank = rankAt(index) ?: continue
            slots.getOrPut(rank.groupId) { ArrayList() }.add(position to rank)
        }
        for (members in slots.values) {
            val sorted = members.sortedBy { it.second.position }
            for (i in members.indices) out[members[i].first] = indices[sorted[i].first]
        }
        return out
    }

    /** 自动查找历史缓存：进程内有界去重，短时间不重复查非合集/失败稿件。调用方串行执行。 */
    internal class LookupGate {
        private val attempts = LinkedHashMap<Long, Long>()
        private var retryAfter = 0L

        fun candidates(aids: List<Long>, known: Set<Long>, now: Long): List<Long> {
            if (now < retryAfter) return emptyList()
            return aids.distinct().filter { aid ->
                aid > 0L && aid !in known && (attempts[aid]?.let { now - it >= 10 * 60_000L } ?: true)
            }
        }

        fun attempted(aid: Long, now: Long) {
            attempts.remove(aid)
            attempts[aid] = now
            while (attempts.size > 4096) attempts.remove(attempts.keys.first())
        }

        fun networkFailed(now: Long) {
            retryAfter = now + 60_000L
        }
    }

    /** 一次有界同步；一份详情已给全合集顺序，不再对其中每个稿件重复请求。 */
    fun fetchGroups(aids: List<Long>, limit: Int = 24, fetch: (Long) -> Group?): List<Group> {
        val found = LinkedHashMap<Long, Group>()
        val covered = HashSet<Long>()
        var requests = 0
        for (aid in aids.distinct()) {
            if (aid <= 0 || aid in covered) continue
            if (requests >= limit) break
            requests++
            // 网络异常（弱网/离线/风控等）结束本轮，不能连续对全夹稿件盲目重试。
            val response = try { fetch(aid) } catch (_: Exception) { break }
            if (response != null && aid in response.aids) {
                found[response.id] = response
                covered.addAll(response.aids)
            }
        }
        return found.values.toList()
    }
}
