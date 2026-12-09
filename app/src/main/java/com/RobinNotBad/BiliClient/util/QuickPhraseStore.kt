package com.RobinNotBad.BiliClient.util

import org.json.JSONArray

/**
 * 常用快捷短语的纯逻辑（26.12.08）。
 *
 * 服务于手表端四个输入场景：写评论、写私信、发动态、播放器发弹幕。
 * 把校验、编码、去重、上限控制收在纯函数里，方便 JVM 单测直接守住边界，
 * 避免在多个 Activity 里各自拆字符串。
 */
object QuickPhrasePolicy {

    /** 默认预置短语：贴合 B 站与手表日常互动，简短好点。 */
    val DEFAULT_PHRASES: List<String> = listOf(
        "下次一定",
        "前方高能",
        "感谢分享",
        "泪目",
        "666",
        "好耶"
    )

    const val MAX_COUNT = 20
    const val MAX_LENGTH = 32

    enum class AddStatus {
        ADDED,
        EMPTY,
        DUPLICATE,
        LIMIT_REACHED
    }

    data class AddResult(
        val status: AddStatus,
        val phrases: List<String>
    )

    /**
     * 解析存储串；`null`（首次使用）或 JSON 损坏回落 [DEFAULT_PHRASES]。
     * 合法空数组 `[]` 保持为空，尊重用户主动清空的选择。
     */
    fun parse(raw: String?): List<String> {
        if (raw == null) return DEFAULT_PHRASES
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<String>(minOf(array.length(), MAX_COUNT))
            val seen = HashSet<String>()
            for (i in 0 until array.length()) {
                val item = normalize(array.optString(i, ""))
                if (item.isEmpty() || !seen.add(item)) continue
                result.add(item)
                if (result.size >= MAX_COUNT) break
            }
            result
        } catch (_: Exception) {
            DEFAULT_PHRASES
        }
    }

    /** 编码为 JSON 数组字符串，供 [SharedPreferencesUtil] 落盘。 */
    fun encode(phrases: List<String>): String {
        val array = JSONArray()
        val seen = HashSet<String>()
        for (raw in phrases) {
            val item = normalize(raw)
            if (item.isEmpty() || !seen.add(item)) continue
            array.put(item)
            if (array.length() >= MAX_COUNT) break
        }
        return array.toString()
    }

    /** 新增一条短语，自动去首尾空白、限长、去重并检查上限。 */
    fun add(current: List<String>, raw: String?): AddResult {
        val clean = normalize(raw)
        if (clean.isEmpty()) return AddResult(AddStatus.EMPTY, current)
        if (current.any { it == clean }) return AddResult(AddStatus.DUPLICATE, current)
        if (current.size >= MAX_COUNT) return AddResult(AddStatus.LIMIT_REACHED, current)
        return AddResult(AddStatus.ADDED, current + clean)
    }

    /** 按下标移除一条短语；越界返回原列表。 */
    fun removeAt(current: List<String>, index: Int): List<String> {
        if (index !in current.indices) return current
        return current.filterIndexed { i, _ -> i != index }
    }

    /** 发送直播弹幕等有严格字数限制的场景，按上限裁断，避免直接被接口拒绝。 */
    fun fitForLimit(phrase: String, maxLength: Int): String {
        if (maxLength <= 0) return ""
        return if (phrase.length <= maxLength) phrase else phrase.substring(0, maxLength)
    }

    private fun normalize(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.length > MAX_LENGTH) trimmed.substring(0, MAX_LENGTH) else trimmed
    }
}

/**
 * 常用快捷短语的持久化读写封装。
 */
object QuickPhraseStore {

    fun load(): List<String> {
        val raw = SharedPreferencesUtil.getString(SettingsKeys.QUICK_PHRASES, null)
        return QuickPhrasePolicy.parse(raw)
    }

    fun save(phrases: List<String>) {
        SharedPreferencesUtil.putString(
            SettingsKeys.QUICK_PHRASES,
            QuickPhrasePolicy.encode(phrases)
        )
    }

    fun reset(): List<String> {
        save(QuickPhrasePolicy.DEFAULT_PHRASES)
        return QuickPhrasePolicy.DEFAULT_PHRASES
    }
}
