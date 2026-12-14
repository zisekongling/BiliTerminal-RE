package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 歌词 / 字幕延迟偏移纯函数编解码（按曲目永久缓存，零 Android SP 依赖，可 JVM 单测）。
 *
 * 偏移口径：
 * - 正值（如 `+500ms`）：歌词整体**延后** 0.5 秒（实际匹配时间 `effectivePos = playPos - offsetMs`）；
 * - 负值（如 `-500ms`）：歌词整体**提前** 0.5 秒（`effectivePos = playPos - offsetMs` 变大）。
 */
object AudioLyricDelayCodec {
    const val MIN_OFFSET_MS = -30_000L
    const val MAX_OFFSET_MS = 30_000L
    const val MAX_ENTRIES = 200

    fun clamp(offsetMs: Long): Long = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    /** 计算用于匹配歌词时间轴的有效播放时间（毫秒）。 */
    fun effectivePositionMs(playbackPosMs: Long, offsetMs: Long): Long =
        (playbackPosMs - clamp(offsetMs)).coerceAtLeast(0L)

    /** 格式化偏移显示文案，如 `+0.5s` / `-1.2s` / `0.0s`。 */
    fun formatOffsetSeconds(offsetMs: Long): String {
        val sec = clamp(offsetMs) / 1000.0
        return when {
            offsetMs > 0L -> String.format("+%.1fs", sec)
            offsetMs < 0L -> String.format("%.1fs", sec)
            else -> "0.0s"
        }
    }

    fun encode(entries: List<Pair<String, Long>>): String {
        if (entries.isEmpty()) return ""
        val sb = StringBuilder()
        val capped = if (entries.size > MAX_ENTRIES) entries.takeLast(MAX_ENTRIES) else entries
        for (i in capped.indices) {
            if (i > 0) sb.append('\n')
            val (hash, offset) = capped[i]
            sb.append(hash).append('\t').append(clamp(offset))
        }
        return sb.toString()
    }

    fun decode(raw: String?): LinkedHashMap<String, Long> {
        val map = LinkedHashMap<String, Long>()
        if (raw.isNullOrBlank()) return map
        for (line in raw.lineSequence()) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val hash = line.substring(0, tab)
            val offset = line.substring(tab + 1).toLongOrNull() ?: continue
            if (offset != 0L) {
                map[hash] = clamp(offset)
            }
        }
        return map
    }
}

/**
 * 持久化单曲歌词延迟缓存（SharedPreferences 永久保存，离线无网直接生效）。
 */
object AudioLyricDelayStore {
    private const val PREF_KEY = "audio_lyric_delay_map_v1"
    private val lock = Any()

    fun getOffsetMs(trackKey: String): Long = synchronized(lock) {
        if (trackKey.isBlank()) return 0L
        val hash = AudioResumeStore.stableHash(trackKey)
        val map = AudioLyricDelayCodec.decode(SharedPreferencesUtil.getString(PREF_KEY, ""))
        map[hash] ?: 0L
    }

    fun setOffsetMs(trackKey: String, offsetMs: Long): Long = synchronized(lock) {
        if (trackKey.isBlank()) return 0L
        val clamped = AudioLyricDelayCodec.clamp(offsetMs)
        val hash = AudioResumeStore.stableHash(trackKey)
        val map = AudioLyricDelayCodec.decode(SharedPreferencesUtil.getString(PREF_KEY, ""))
        map.remove(hash)
        if (clamped != 0L) {
            map[hash] = clamped
        }
        val list = ArrayList<Pair<String, Long>>(map.size)
        for ((k, v) in map) list.add(k to v)
        SharedPreferencesUtil.putString(PREF_KEY, AudioLyricDelayCodec.encode(list))
        clamped
    }

    fun shiftOffsetMs(trackKey: String, deltaMs: Long): Long = synchronized(lock) {
        val current = getOffsetMs(trackKey)
        setOffsetMs(trackKey, current + deltaMs)
    }
}
