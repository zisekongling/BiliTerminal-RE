package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.model.Subtitle
import kotlin.math.abs

/** 一行带时间轴的歌词（支持原词 + 双语译文）。 */
data class LyricLine(
    val startMs: Long,
    val text: String,
    val translation: String = ""
)

/** 歌词来源标识。 */
enum class LyricSource(val storageValue: String) {
    NONE("none"),
    LOCAL_SUBTITLE("local_subtitle"),
    BILI_SUBTITLE("bili_subtitle"),
    /** B 站音频区（au）歌词接口返回的 LRC 文本。 */
    AU_LYRIC("au_lyric"),
    /** 可选歌词源的自动匹配结果（来源与文案都在私有侧）。 */
    OPTIONAL_AUTO("optional_auto"),
    /** 可选歌词源里用户手选并永久绑定的歌词（落盘 `filesDir/audio_lyrics_bound/`，永久离线有效）。 */
    OPTIONAL_BOUND("optional_bound");

    companion object {
        fun fromStorage(value: String?): LyricSource =
            entries.firstOrNull { it.storageValue == value } ?: NONE
    }
}

/**
 * 歌词解析与时间轴二分定位（纯函数，零 Android 依赖，有完整 JVM 单测）。
 */
object AudioLyricParser {

    private val LRC_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    /** 从 B 站 `Subtitle[]` 转换为按时间升序的 [LyricLine] 列表。 */
    fun fromBiliSubtitles(subtitles: Array<Subtitle>?): List<LyricLine> {
        if (subtitles.isNullOrEmpty()) return emptyList()
        val list = ArrayList<LyricLine>(subtitles.size)
        for (sub in subtitles) {
            val content = sub.content?.trim().orEmpty()
            if (content.isEmpty()) continue
            val ms = (sub.from * 1000.0).toLong().coerceAtLeast(0L)
            list.add(LyricLine(ms, content))
        }
        list.sortBy { it.startMs }
        return list
    }

    /**
     * 解析标准 LRC 歌词（支持一行多时间戳、毫秒 2/3 位、双语翻译合并）。
     */
    fun parseLrc(lrcText: String?, translationLrc: String? = null): List<LyricLine> {
        val main = parseSingleLrc(lrcText)
        if (main.isEmpty()) return emptyList()
        val trans = parseSingleLrc(translationLrc)
        if (trans.isEmpty()) return main

        // 按时间戳就近（±350ms）把译文贴到对应主歌词行上
        return main.map { line ->
            val matched = findNearestTranslation(trans, line.startMs)
            if (matched != null && matched != line.text) {
                line.copy(translation = matched)
            } else {
                line
            }
        }
    }

    private fun parseSingleLrc(raw: String?): List<LyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        val result = ArrayList<LyricLine>()
        for (rawLine in raw.lineSequence()) {
            val matches = LRC_TAG_REGEX.findAll(rawLine).toList()
            if (matches.isEmpty()) continue
            val text = rawLine.substring(matches.last().range.last + 1).trim()
            if (text.isEmpty()) continue
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: continue
                val sec = m.groupValues[2].toLongOrNull() ?: continue
                val fracStr = m.groupValues[3]
                val msFrac = when (fracStr.length) {
                    0 -> 0L
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    else -> (fracStr.take(3).toLongOrNull() ?: 0L)
                }
                val startMs = (min * 60L + sec) * 1000L + msFrac
                result.add(LyricLine(startMs, text))
            }
        }
        result.sortBy { it.startMs }
        return result
    }

    private fun findNearestTranslation(trans: List<LyricLine>, targetMs: Long): String? {
        var lo = 0
        var hi = trans.lastIndex
        var bestIdx = -1
        var bestDiff = 351L
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val diff = abs(trans[mid].startMs - targetMs)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIdx = mid
            }
            if (trans[mid].startMs < targetMs) lo = mid + 1 else hi = mid - 1
        }
        return if (bestIdx >= 0) trans[bestIdx].text else null
    }

    /**
     * 二分查找当前播放进度 [positionMs] 对应的歌词行下标；若尚未到第一句返回 -1。
     */
    fun findActiveIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < lines[0].startMs) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
