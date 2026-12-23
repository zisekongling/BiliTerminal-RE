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

    // 最多读取文件开头的 256 KiB，避免在手表上缓存整条轨道。
    const val MAX_HEADER = 256 * 1024
    private const val SIDX = 0x73696478

    private fun ByteBuffer.uint() = int.toLong() and 0xffffffffL

    /** 按顶层 box 边界定位索引。缺失、截断或不支持的多级索引交给调用方降级。 */
    fun media(header: ByteArray, total: Long, file: String): String? =
        window(header, total, file, 0L)?.text

    data class Window(val text: String, val startMs: Long)

    fun window(header: ByteArray, total: Long, file: String, startMs: Long, alignAudio: Boolean = false): Window? {
        val data = ByteBuffer.wrap(header, 0, minOf(header.size, MAX_HEADER))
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
            if (size < data.position() - start || size > data.limit() - start) return null
            val end = start + size.toInt()
            if (type == SIDX) {
                cursor.limit(end)
                return fromIndex(data, start, total, file, startMs, alignAudio)
            }
            cursor.position(end)
        }
        return null
    }

    private fun fromIndex(data: ByteBuffer, initSize: Int, total: Long, file: String,
                          startMs: Long, alignAudio: Boolean): Window? {
        if (initSize == 0 || data.remaining() < 24) return null
        val version = data.int ushr 24
        data.int // 轨道 ID
        val scale = data.uint()
        if (scale == 0L) return null
        val firstOffset = when (version) {
            0 -> {
                data.int // 最早显示时间
                data.uint()
            }
            1 -> {
                if (data.remaining() < 20) return null
                data.long
                data.long
            }
            else -> return null
        }
        if (total <= 0 || firstOffset < 0 || firstOffset > total - data.limit()) return null
        var offset = data.limit() + firstOffset
        val count = data.int and 0xffff
        if (count == 0 || count > data.remaining() / 12) return null
        val segments = StringBuilder()
        var longest = 0L
        var skippedTicks = 0L
        repeat(count) { index ->
            // 最高位为 1 表示还需读取下级索引，不能当媒体片段。
            val size = data.int
            val ticks = data.uint()
            data.int // 随机访问点标记
            if (size <= 0 || size > total - offset || ticks == 0L) return null
            // 直接从包含目标时间的独立分片起播，避开旧内核在分片 MP4 上的随机定位。
            // 视频取包含目标的段；音频的 AAC 边界与视频不完全重合，取离视频起点最近的边界。
            // 等距时保留较早的段：两边都只能落在分片边界上，至少别在没有收益时多跳过一段。
            val boundary = skippedTicks + if (alignAudio) ticks / 2 else ticks
            if (startMs > 0 && segments.isEmpty() && index < count - 1 && boundary * 1000 / scale < startMs) {
                skippedTicks += ticks
                offset += size
                return@repeat
            }
            longest = maxOf(longest, ticks)
            segments.append("#EXTINF:").append(ticks.toDouble() / scale).append(",\n")
                .append("#EXT-X-BYTERANGE:").append(size).append('@').append(offset).append('\n')
                .append(file).append('\n')
            offset += size
        }
        val target = (longest + scale - 1) / scale
        val text = "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-PLAYLIST-TYPE:VOD\n" +
            "#EXT-X-TARGETDURATION:$target\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXT-X-MAP:URI=\"$file\",BYTERANGE=\"$initSize@0\"\n" +
            segments + "#EXT-X-ENDLIST\n"
        return Window(text, skippedTicks * 1000 / scale)
    }
}
