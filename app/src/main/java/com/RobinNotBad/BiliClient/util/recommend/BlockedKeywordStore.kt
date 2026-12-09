package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONArray

/**
 * 「推荐屏蔽词」的本地名单（SharedPreferences + JSON 字符串数组）。
 *
 * 语义是**本地标题过滤**：标题里包含名单中任意一个词的卡片，在首页推荐、热门、相关推荐与
 * 搜索结果里直接不显示（见 [RecommendFilter.withoutKeywords]），不改任何接口请求。
 *
 * 为什么只按标题（反馈 #467 的用户口径）：推荐接口
 * `x/web-interface/wbi/index/top/feed/rcmd` 的响应里既没有标签数组也没有分区名字段，
 * 「按分区 / 按标签屏蔽」这种更聪明的做法在这里拿不到数据，只能退到标题。
 *
 * 命中规则：**包含即命中**（不是整词相等）、忽略大小写、多个词任一命中即剔除。
 *
 * 上限 [MAX] 条，超出后丢弃最早加入的（按列表顺序，新加的排最后）；单词长度夹在
 * [MAX_LENGTH] 个字符以内（设置页的输入框也按这个值限长）。名单不设过期，
 * 要取消得自己进设置页删。
 */
object BlockedKeywordStore {

    private const val KEY = "recommend_blocked_keywords"

    /** 名单上限，防止 SP 无限膨胀。 */
    const val MAX: Int = 200

    /** 单个屏蔽词的长度上限（字符数）。 */
    const val MAX_LENGTH: Int = 20

    /** 当前名单（按加入顺序，新的在最后）。 */
    @JvmStatic
    fun list(): List<String> = decode(SharedPreferencesUtil.getString(KEY, null))

    /**
     * 加入名单。
     *
     * @return true = 这次是新加入；false = 这个词本来就在名单里（忽略大小写）或内容为空
     */
    @JvmStatic
    fun add(keyword: String?): Boolean {
        val word = normalize(keyword)
        if (word.isEmpty()) return false
        val current = list()
        for (existing in current) if (existing.equals(word, ignoreCase = true)) return false
        val updated = ArrayList<String>(current.size + 1)
        updated.addAll(current)
        updated.add(word)
        while (updated.size > MAX) updated.removeAt(0)
        SharedPreferencesUtil.putString(KEY, encode(updated))
        return true
    }

    /**
     * 从名单移除（忽略大小写）。
     *
     * @return true = 确实删掉了一条
     */
    @JvmStatic
    fun remove(keyword: String?): Boolean {
        val word = normalize(keyword)
        if (word.isEmpty()) return false
        val current = list()
        val updated = current.filter { !it.equals(word, ignoreCase = true) }
        if (updated.size == current.size) return false
        SharedPreferencesUtil.putString(KEY, encode(updated))
        return true
    }

    /** 清空名单。 */
    @JvmStatic
    fun clear() {
        SharedPreferencesUtil.putString(KEY, "")
    }

    /** 编码名单（纯函数，单测用）：去首尾空白、丢空串、超长的按 [MAX_LENGTH] 截断。 */
    @JvmStatic
    fun encode(keywords: List<String>?): String {
        val array = JSONArray()
        if (!keywords.isNullOrEmpty()) {
            for (keyword in keywords) {
                val word = normalize(keyword)
                if (word.isEmpty()) continue
                array.put(word)
            }
        }
        return array.toString()
    }

    /**
     * 解码名单；坏数据当空处理，逐条去空白后按**忽略大小写**去重
     * （早期版本或手改过的存档里可能躺着重复项）。
     */
    @JvmStatic
    fun decode(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        val array = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val result = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val word = normalize(array.optString(i, ""))
            if (word.isEmpty()) continue
            var duplicated = false
            for (existing in result) {
                if (existing.equals(word, ignoreCase = true)) {
                    duplicated = true
                    break
                }
            }
            if (!duplicated) result.add(word)
        }
        return result
    }

    /** 去首尾空白 + 夹长度：20 字以上的「长句」截断，避免一条词就把名单撑大。 */
    private fun normalize(keyword: String?): String {
        val trimmed = (keyword ?: "").trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.length <= MAX_LENGTH) trimmed else trimmed.substring(0, MAX_LENGTH)
    }
}
