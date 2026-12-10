package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.model.Subtitle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
    NETEASE("netease"),
    /** 用户手输歌名并选定的歌词（落盘 `filesDir/audio_lyrics_bound/`，永久离线有效）。 */
    NETEASE_MANUAL("netease_manual");

    companion object {
        fun fromStorage(value: String?): LyricSource =
            entries.firstOrNull { it.storageValue == value } ?: NONE
    }
}

/**
 * 歌词解析、时间轴二分定位与网易云候选打分（纯函数，零 Android 依赖，有完整 JVM 单测）。
 */
object AudioLyricParser {

    /** 网易云候选最低采纳分：宁可没有歌词，也不乱配一首不相干的歌。 */
    const val MIN_NETEASE_SCORE = 0.45

    private val LRC_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val BRACKET_NOISE_REGEX = Regex("""[【\[（(][^】\]）)]*[】\]）)]""")
    private val NON_WORD_REGEX = Regex("""[^\p{L}\p{Nd}\u4e00-\u9fff]+""")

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

    /**
     * 清洗 B 站视频标题，提取更适合查歌词的关键词。
     *
     * 例如：`【Hi-Res/MV】周杰伦 - 晴天 (官方完整版)` → `周杰伦 晴天`。
     */
    fun cleanTitleForSearch(rawTitle: String?): String {
        if (rawTitle.isNullOrBlank()) return ""
        // 优先提取《歌名》里的内容（B 站音乐视频最常见写法）
        val bookMatch = Regex("""《([^《》]{1,40})》""").find(rawTitle)
        if (bookMatch != null) {
            val inner = bookMatch.groupValues[1].trim()
            if (inner.length >= 2) return inner
        }
        var cleaned = BRACKET_NOISE_REGEX.replace(rawTitle, " ")
        cleaned = cleaned
            .replace(Regex("""(?i)\b(mv|pv|official|music\s*video|hi-?res|flac|4k|60fps|hdr|live|ver\.?)\b"""), " ")
            .replace(Regex("""(官方版|完整版|高清|无损|纯享|现场版|翻唱|伴奏|歌词版|高音质)"""), " ")
            .replace(Regex("""[|｜/／\\—–\-_]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (cleaned.length >= 2) cleaned.take(50) else rawTitle.trim().take(50)
    }

    /**
     * 对网易云候选歌曲进行综合打分（歌名相似度 0.55 + 时长匹配度 0.35 + 搜索排名 0.10）。
     */
    fun scoreNeteaseCandidate(
        queryTitle: String,
        targetDurationSec: Int,
        candidateName: String,
        candidateArtists: String,
        candidateDurationMs: Long,
        rankIndex: Int
    ): Double {
        val normQuery = normalizeForCompare(queryTitle)
        val normCand = normalizeForCompare(candidateName)
        if (normQuery.isEmpty() || normCand.isEmpty()) return 0.0

        val nameScore = when {
            normQuery == normCand -> 1.0
            normQuery.contains(normCand) || normCand.contains(normQuery) -> {
                val ratio = min(normQuery.length, normCand.length).toDouble() /
                    max(normQuery.length, normCand.length).toDouble()
                0.65 + 0.35 * ratio
            }
            else -> {
                // 混合「歌名 + 歌手」再算字符重叠度（Dice 系数）
                val combined = normalizeForCompare("$candidateName $candidateArtists")
                max(bigramSimilarity(normQuery, normCand), bigramSimilarity(normQuery, combined))
            }
        }

        val durationScore = if (targetDurationSec <= 0 || candidateDurationMs <= 0L) {
            0.5
        } else {
            val candSec = candidateDurationMs / 1000.0
            val diff = abs(candSec - targetDurationSec)
            when {
                diff <= 3.0 -> 1.0
                diff <= 8.0 -> 0.8
                diff <= 15.0 -> 0.55
                diff <= 30.0 -> 0.25
                else -> 0.0
            }
        }

        val rankScore = (1.0 - rankIndex * 0.15).coerceIn(0.0, 1.0)
        return nameScore * 0.55 + durationScore * 0.35 + rankScore * 0.10
    }

    private fun normalizeForCompare(s: String): String =
        NON_WORD_REGEX.replace(s.lowercase(), "")

    private fun bigramSimilarity(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) {
            return if (a == b) 1.0 else 0.0
        }
        val setA = HashSet<String>(a.length)
        for (i in 0 until a.length - 1) setA.add(a.substring(i, i + 2))
        val setB = HashSet<String>(b.length)
        for (i in 0 until b.length - 1) setB.add(b.substring(i, i + 2))
        var inter = 0
        for (g in setA) if (g in setB) inter++
        return (2.0 * inter) / (setA.size + setB.size)
    }
}
