package com.RobinNotBad.BiliClient.player

/** 只记交给解码器的有界媒体需求。每个代理独占一份；定位/关闭后旧请求不能再写入。 */
internal class DashDemandGaps {
    enum class Track { VIDEO, AUDIO }
    class Request(val track: Track, val range: LongRange) {
        // 同轨并发读可能先补到了本次请求稍后才发现的缺口。
        internal val covered = mutableListOf<LongRange>()
    }
    private val pending = mutableSetOf<Request>()
    private val gaps = mutableMapOf<Track, MutableList<LongRange>>()
    @Volatile var epoch = 0L
        private set

    @Synchronized fun begin(generation: Long, track: Track, range: LongRange): Request? {
        if (generation != epoch || range.isEmpty()) return null
        return Request(track, range).also { pending.add(it) }
    }

    @Synchronized fun finish(req: Request?, next: Long) {
        if (req == null || !pending.remove(req)) return
        val delivered = req.range.first until next
        val holes = gaps.getOrPut(req.track) { mutableListOf() }
        if (!delivered.isEmpty()) {
            replaceWithout(holes, delivered)
            for (other in pending) if (other.track == req.track) {
                val shared = maxOf(other.range.first, delivered.first)..minOf(other.range.last, delivered.last)
                if (!shared.isEmpty()) add(other.covered, shared)
            }
        }
        if (next <= req.range.last) {
            val missing = mutableListOf(next..req.range.last)
            for (part in req.covered) replaceWithout(missing, part)
            for (gap in missing) add(holes, gap)
        }
    }

    /** 下游断开、取消或本地 I/O 异常没有上游证据，不能新增缺口。 */
    @Synchronized fun cancel(req: Request?) { pending.remove(req) }
    @Synchronized fun inFlight() = pending.isNotEmpty()
    @Synchronized fun interrupted() = gaps.values.any { it.isNotEmpty() }
    @Synchronized fun invalidate() { epoch++; pending.clear(); gaps.clear() }

    // 端点不超过总长度 - 1，不会溢出。区间合并保证同一长连接反复补读不会积累重复记录。
    private fun add(parts: MutableList<LongRange>, range: LongRange) {
        var lo = range.first
        var hi = range.last
        val it = parts.iterator()
        while (it.hasNext()) {
            val old = it.next()
            if (old.last + 1 < lo || hi + 1 < old.first) continue
            lo = minOf(lo, old.first); hi = maxOf(hi, old.last)
            it.remove()
        }
        parts.add(lo..hi)
    }

    private fun replaceWithout(parts: MutableList<LongRange>, covered: LongRange) {
        val remainder = mutableListOf<LongRange>()
        val it = parts.iterator()
        while (it.hasNext()) {
            val old = it.next()
            if (old.last < covered.first || covered.last < old.first) continue
            it.remove()
            if (old.first < covered.first) remainder.add(old.first until covered.first)
            if (old.last > covered.last) remainder.add((covered.last + 1)..old.last)
        }
        parts.addAll(remainder)
    }
}
