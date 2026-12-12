package com.RobinNotBad.BiliClient.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 云屏蔽规则的三种类型。
 *
 * 取值与服务端 `/x/dm/filter/user` 里 `type` 字段完全一致（0 关键词 / 1 正则 / 2 用户），
 * 也与 PiliPlus 的 `DmBlockType` 同构——**这就是"相同数据结构"的第一层**：
 * 规则列表整条来自服务端，客户端只负责按 type 分桶，不自造字段。
 */
object DanmakuFilterRuleType {

    /** 关键词：弹幕正文**包含**该串即命中（区分大小写，与服务端口径一致）。 */
    const val KEYWORD = 0

    /** 正则：过滤串形如 `/pattern/`，剥掉两边的斜杠外壳后按不区分大小写匹配。 */
    const val REGEX = 1

    /** 用户：过滤串是**发送者 mid 的 CRC32 十六进制**（无前导零、小写），不是 mid 本身。 */
    const val UID = 2

    /** 类型总数（越界判定用）。 */
    const val COUNT = 3

    fun isValid(type: Int): Boolean = type >= KEYWORD && type < COUNT
}

/**
 * 一条云屏蔽规则（PiliPlus `SimpleRule` 的等价物）。
 *
 * 字段与顺序照抄服务端：`id` 用于删除、`type` 决定怎么解释 `filter`、`filter` 是规则正文。
 * 本类只做 JSON ↔ 对象的搬运，判定逻辑在 `player/DanmakuCloudFilterPolicy`，
 * 所以它可以被 JVM 单测直接构造。
 */
data class DanmakuFilterRule(val id: Long, val type: Int, val filter: String) {

    companion object {

        /**
         * 解析单条规则；type 非法或 filter 为空时返回 null（调用方跳过这一条）。
         *
         * 服务端偶尔会下发空串规则（用户在小程序里加了又删的残留），
         * 那种条目既没法展示也没法判定，直接丢弃比让列表里出现一行空白更实在。
         */
        fun fromJson(json: JSONObject?): DanmakuFilterRule? {
            if (json == null) return null
            val type = json.optInt("type", -1)
            if (!DanmakuFilterRuleType.isValid(type)) return null
            val filter = json.optString("filter").trim()
            if (filter.isEmpty()) return null
            return DanmakuFilterRule(json.optLong("id", 0L), type, filter)
        }

        fun listFromJson(array: JSONArray?): List<DanmakuFilterRule> {
            if (array == null) return emptyList()
            val out = ArrayList<DanmakuFilterRule>(array.length())
            for (index in 0 until array.length()) {
                val rule = fromJson(array.optJSONObject(index)) ?: continue
                out.add(rule)
            }
            return out
        }

        /** 解析本地缓存的那段 JSON；坏数据一律当成"没有规则"，不让它把播放流程带崩。 */
        fun listFromJson(raw: String?): List<DanmakuFilterRule> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                listFromJson(JSONArray(raw))
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", type)
        .put("filter", filter)
}
