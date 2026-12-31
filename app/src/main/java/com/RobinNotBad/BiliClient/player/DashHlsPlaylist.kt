package com.RobinNotBad.BiliClient.player

import java.nio.Buffer
import java.nio.ByteBuffer

/**
 * 旧版 IJK 可以读 HLS 与分片 MP4。用 DASH 文件自带的 sidx 生成两份字节范围列表，
 * 音视频仍交给同一播放器。所有 URI 都相对于回环地址，清单只包含本地资源名。
 */
internal object DashHlsPlaylist {
    const val MASTER = "#EXTM3U\n#EXT-X-VERSION:7\n" +
        "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"AAC\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"\n" +
        "#EXT-X-STREAM-INF:BANDWIDTH=2000000,AUDIO=\"audio\"\nvideo.m3u8\n"

    const val MAX_HEADER = 256 * 1024
    const val NEXT_HEADER = 4 * 1024
    private const val MAX_FOLLOW = 16
    private const val SIDX = 0x73696478
    private const val STARTS_WITH_SAP = Int.MIN_VALUE

    private fun ByteBuffer.uint() = int.toLong() and 0xffffffffL

    fun media(header: ByteArray, total: Long, file: String): String? =
        window(header, total, file, 0L)?.text

    data class Window(val text: String, val startMs: Long)

    /** 相邻索引每段大小和时间独立校验，只保存元数据，不缓存媒体本体。 */
    internal class Index(
        val offset: Long, val referenceId: Long, val scale: Long, val earliest: Long,
        val first: Long, val end: Long, val sizes: IntArray, val ticks: LongArray,
        val independent: BooleanArray, val totalTicks: Long
    )

    /** 按顶层 box 边界定位首索引；单个正常全局索引仍使用旧首片路径。 */
    fun firstIndex(header: ByteArray, total: Long): Index? =
        readIndex(header, total, 0L, first = true)

    fun window(header: ByteArray, total: Long, file: String, startMs: Long, alignAudio: Boolean = false): Window? =
        firstIndex(header, total)?.let { render(listOf(it), file, startMs, alignAudio) }

    /**
     * 仅当已知时长还差超过一秒、或已经读到下一个相邻 sidx 时，尝试补全多索引。
     * 后继索引必须恰好出现在前一索引声明的最后一个媒体片之后，且同轨、同刻度、时间连续。
     * 无法完整验证时宁可明确退回旧播放路径，不将短清单冒充自然完播。
     */
    internal class Plan(private val indexes: List<Index>) {
        // 只复用小型多索引；常见单个 global sidx 不增加验证请求。
        fun reusable(durationMs: Long): Boolean = durationMs > 0 && indexes.size > 1 &&
            indexes.sumOf { it.sizes.size } <= 4096 &&
            indexes.sumOf { it.totalTicks } * 1000 / indexes.first().scale >= durationMs - 1000L
        fun window(file: String, startMs: Long, alignAudio: Boolean): Window =
            render(indexes, file, startMs, alignAudio)
    }

    fun complete(first: Index, header: ByteArray, total: Long, expectedMs: Long, file: String,
                 startMs: Long, alignAudio: Boolean, fetch: (Long) -> ByteArray?): Window? =
        completePlan(first, header, total, expectedMs, alignAudio, fetch)?.window(file, startMs, alignAudio)

    fun completePlan(first: Index, header: ByteArray, total: Long, expectedMs: Long,
                     alignAudio: Boolean, fetch: (Long) -> ByteArray?): Plan? {
        val indexes = mutableListOf(first)
        var ticks = first.totalTicks
        var end = first.end
        while (end < total) {
            val missingMs = if (expectedMs > 0) expectedMs - ticks * 1000 / first.scale else 0
            // API 时长与实际媒体/编辑列表可有小偏差；首次跟随仅处理明显不足。
            val short = if (indexes.size == 1) missingMs >= maxOf(2000L, expectedMs / 10)
                else missingMs > 1000
            val inPrefix = end <= header.size - 8L
            val knownNext = inPrefix && isSidx(header, end.toInt())
            if (!short && !knownNext && indexes.size == 1) break
            if (indexes.size > MAX_FOLLOW) return null
            val embedded = if (knownNext) header.copyOfRange(end.toInt(),
                minOf(header.size.toLong(), end + NEXT_HEADER).toInt()) else null
            var next = embedded?.let { readIndex(it, total, end, first = false) }
            if (next == null) {
                if (inPrefix && !knownNext) {
                    if (indexes.size > 1 && short) return null
                    break
                }
                val bytes = fetch(end) ?: return null
                if (bytes.size < 8) return null
                if (!isSidx(bytes, 0)) {
                    if (indexes.size > 1 && short || knownNext) return null
                    break
                }
                next = readIndex(bytes, total, end, first = false) ?: return null
            }
            if (next.referenceId != first.referenceId || next.scale != first.scale ||
                first.earliest > Long.MAX_VALUE - ticks || next.earliest != first.earliest + ticks ||
                next.end <= end || ticks > Long.MAX_VALUE / 1000 - next.totalTicks) return null
            // 多索引模式仅支持明确独立访问的视频片；没有 SAP 证据不猜关键帧。
            if (!alignAudio && (!next.independent.all { it } || !first.independent.all { it })) return null
            indexes.add(next)
            ticks += next.totalTicks
            end = next.end
        }
        return Plan(indexes.toList())
    }

    private fun isSidx(bytes: ByteArray, offset: Int): Boolean =
        offset >= 0 && offset <= bytes.size - 8 && ByteBuffer.wrap(bytes, offset + 4, 4).int == SIDX

    private fun readIndex(header: ByteArray, total: Long, base: Long, first: Boolean): Index? {
        if (base < 0 || base >= total) return null
        val limit = if (first) MAX_HEADER else NEXT_HEADER
        val data = ByteBuffer.wrap(header, 0, minOf(header.size, limit))
        // 使用旧 Android 也有的 Buffer 返回类型。
        val cursor: Buffer = data
        while (data.remaining() >= 8) {
            val start = data.position()
            var size = data.uint()
            val type = data.int
            if (size == 1L) {
                if (data.remaining() < 8) return null
                size = data.long
            }
            if (size < data.position() - start || size > data.limit() - start ||
                start > total - base || size > total - base - start) return null
            val end = start + size.toInt()
            if (type == SIDX) {
                if (first && start == 0) return null
                cursor.limit(end)
                return fromIndex(data, base + start, base + end, total)
            }
            if (!first) return null
            cursor.position(end)
        }
        return null
    }

    private fun fromIndex(data: ByteBuffer, indexOffset: Long, indexEnd: Long, total: Long): Index? {
        if (data.remaining() < 24) return null
        val version = data.int ushr 24
        val referenceId = data.uint()
        val scale = data.uint()
        if (scale == 0L) return null
        val earliest: Long
        val firstOffset: Long
        when (version) {
            0 -> { earliest = data.uint(); firstOffset = data.uint() }
            1 -> {
                if (data.remaining() < 20) return null
                earliest = data.long
                firstOffset = data.long
            }
            else -> return null
        }
        if (earliest < 0L || firstOffset < 0L || firstOffset > total - indexEnd) return null
        val first = indexEnd + firstOffset
        var offset = first
        val count = data.int and 0xffff
        if (count == 0 || count > data.remaining() / 12) return null
        val sizes = IntArray(count)
        val times = LongArray(count)
        val independent = BooleanArray(count)
        var ticksTotal = 0L
        repeat(count) { i ->
            val size = data.int
            val ticks = data.uint()
            val sap = data.int
            if (size <= 0 || size > total - offset || ticks == 0L || ticks > Long.MAX_VALUE / 1000 - ticksTotal)
                return null
            sizes[i] = size
            times[i] = ticks
            val sapType = sap ushr 28 and 7
            // 仅明确从访问点开始且没有偏移；0 型为未声明具体类型的常见封装标记。
            independent[i] = sap and STARTS_WITH_SAP != 0 && sapType <= 2 &&
                sap and 0x0fffffff == 0
            offset += size
            ticksTotal += ticks
        }
        return Index(indexOffset, referenceId, scale, earliest, first, offset, sizes, times, independent, ticksTotal)
    }

    private fun render(indexes: List<Index>, file: String, startMs: Long, alignAudio: Boolean): Window {
        val segments = StringBuilder()
        val scale = indexes.first().scale
        var longest = 0L
        var skippedTicks = 0L
        for ((group, index) in indexes.withIndex()) {
            var offset = index.first
            for (i in index.sizes.indices) {
                val size = index.sizes[i]
                val ticks = index.ticks[i]
                val last = group == indexes.lastIndex && i == index.sizes.lastIndex
                val boundary = skippedTicks + if (alignAudio) ticks / 2 else ticks
                val boundaryMs = boundary * 1000 / scale
                // 精确命中独立视频片边界时可以直接落到下一片；未知 SAP 或音频等距仍留在较早位置。
                val nextIndependent = if (i < index.sizes.lastIndex) index.independent[i + 1]
                    else indexes.getOrNull(group + 1)?.independent?.firstOrNull() == true
                val exact = !alignAudio && nextIndependent && boundaryMs == startMs && boundary * 1000 % scale == 0L
                if (startMs > 0 && segments.isEmpty() && !last && (boundaryMs < startMs || exact)) {
                    skippedTicks += ticks
                    offset += size
                    continue
                }
                longest = maxOf(longest, ticks)
                segments.append("#EXTINF:").append(ticks.toDouble() / scale).append(",\n")
                    .append("#EXT-X-BYTERANGE:").append(size).append('@').append(offset).append('\n')
                    .append(file).append('\n')
                offset += size
            }
        }
        val target = (longest + scale - 1) / scale
        val text = "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-PLAYLIST-TYPE:VOD\n" +
            "#EXT-X-TARGETDURATION:$target\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXT-X-MAP:URI=\"$file\",BYTERANGE=\"${indexes.first().offset}@0\"\n" +
            segments + "#EXT-X-ENDLIST\n"
        return Window(text, skippedTicks * 1000 / scale)
    }
}
