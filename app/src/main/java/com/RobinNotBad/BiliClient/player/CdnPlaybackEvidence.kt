package com.RobinNotBad.BiliClient.player

import okhttp3.HttpUrl

/**
 * A playback-scoped meter. Only actual demanded response bytes are counted.
 * A disk pre-read is not a playback result: its transport observation is intersected
 * with the bytes actually written to the local decoder, within the same seek generation.
 * Small and bounded, no disk writes or global state in the hot per-byte loop.
 */
internal class CdnPlaybackEvidence(private val profile: String?, private val eligible: (HttpUrl) -> Boolean = { true }) {
    private data class Stats(var bytes: Long = 0, var readNs: Long = 0, var firstMs: Long? = null)
    private data class Piece(val url: HttpUrl, val gen: Long, val range: LongRange,
                             val ns: Long, val firstMs: Long?)
    private data class Read(val gen: Long, val range: LongRange)
    private val direct = LinkedHashMap<HttpUrl, Stats>()
    private val produced = ArrayList<Piece>()
    private val consumed = ArrayList<Read>()
    private val failures = HashSet<HttpUrl>()
    private var closed = false

    @Synchronized fun failed(url: HttpUrl) {
        if (!closed && profile != null && eligible(url) && failures.size < CAPACITY && failures.add(url))
            PlaybackCdnHistory.begin(profile, url).failed()
    }
    @Synchronized fun accepted(url: HttpUrl, start: Long, endExclusive: Long,
                              readNs: Long, firstMs: Long?, cache: Boolean, generation: Long) {
        if (closed || profile == null || !eligible(url) || endExclusive <= start || start < 0) return
        if (!cache) add(url, endExclusive - start, readNs, firstMs)
        else {
            if (produced.size == CAPACITY) produced.removeAt(0)
            produced.add(Piece(url, generation, start until endExclusive, readNs, firstMs))
        }
    }
    @Synchronized fun deliveredFromCache(generation: Long, start: Long, endExclusive: Long) {
        if (closed || profile == null || endExclusive <= start) return
        var range = start until endExclusive
        val it = consumed.iterator()
        while (it.hasNext()) {
            val old = it.next()
            if (old.gen != generation || old.range.last + 1 < range.first || range.last + 1 < old.range.first) continue
            range = minOf(range.first, old.range.first)..maxOf(range.last, old.range.last)
            it.remove()
        }
        if (consumed.size == CAPACITY) consumed.removeAt(0)
        consumed.add(Read(generation, range))
    }
    private fun add(url: HttpUrl, bytes: Long, readNs: Long, firstMs: Long?) {
        if (bytes <= 0) return
        if (url !in direct && direct.size >= CAPACITY) return
        val s = direct.getOrPut(url) { Stats() }
        s.bytes = (s.bytes + bytes).coerceAtLeast(s.bytes)
        s.readNs = (s.readNs + readNs.coerceAtLeast(0L)).coerceAtLeast(s.readNs)
        if (s.firstMs == null) s.firstMs = firstMs
    }

    @Synchronized fun seal() {
        if (closed) return
        closed = true
        // Deduplicate consumed ranges so cache hits, seeks and overlapping requests
        // cannot credit the same real upstream transport segment more than once.
        var remaining = consumed.toList()
        for (piece in produced) {
            var used = 0L
            val leftover = ArrayList<Read>()
            for (read in remaining) {
                if (read.gen != piece.gen || read.range.last < piece.range.first || read.range.first > piece.range.last) {
                    leftover.add(read); continue
                }
                val lo = maxOf(read.range.first, piece.range.first)
                val hi = minOf(read.range.last, piece.range.last)
                used += hi - lo + 1
                if (read.range.first < lo) leftover.add(Read(read.gen, read.range.first until lo))
                if (read.range.last > hi) leftover.add(Read(read.gen, (hi + 1)..read.range.last))
            }
            remaining = leftover.take(CAPACITY * 2)
            if (used > 0) {
                val full = piece.range.last - piece.range.first + 1
                // Only the consumed fraction contributes both bytes and actual upstream read time.
                add(piece.url, used, (piece.ns.toDouble() * used / full).toLong(), piece.firstMs)
            }
        }
        for ((url, s) in direct) {
            PlaybackCdnHistory.begin(profile, url).accepted(s.bytes, s.readNs / 1_000_000L, s.firstMs)
        }
        direct.clear(); produced.clear(); consumed.clear(); failures.clear()
    }
    companion object { private const val CAPACITY = 96 }
}
