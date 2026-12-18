package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/** 同一目标下的纯数据视图替代项；条件必须同时满足，同等匹配按作者声明顺序选第一项。 */
data class LayoutVariant(val id: String, val condition: Map<String, String>, val root: LayoutNode) {
    fun matches(screen: ScreenProfile): Boolean = condition.all { (key, value) ->
        val actual = when (key) {
            "shape" -> when (screen.shape) {
                ScreenShape.ROUND -> "round"
                ScreenShape.SQUARE -> "square"
                ScreenShape.RECT -> "rect"
                else -> "unknown"
            }
            "orientation" -> when {
                screen.availableWidthPx > screen.availableHeightPx -> "landscape"
                screen.availableWidthPx < screen.availableHeightPx -> "portrait"
                else -> "square"
            }
            "text" -> if (screen.fontScale >= 1.30f) "large" else "normal"
            "power" -> if (screen.lowPowerMode) "saving" else "normal"
            else -> return@all false
        }
        actual == value
    }
}

object LayoutVariants {
    const val CAPABILITY = "layout.variants_v1"
    const val MAX_VARIANTS = 8
    private val idPattern = Regex("[a-z][a-z0-9_-]{0,31}")
    private val enums = mapOf(
        "shape" to setOf("round", "square", "rect"),
        "orientation" to setOf("portrait", "landscape", "square"),
        "text" to setOf("normal", "large"),
        "power" to setOf("normal", "saving")
    )

    internal fun parse(doc: JSONObject, errors: MutableList<String>,
                       parseRoot: (JSONObject, String) -> LayoutNode?): List<LayoutVariant> {
        if (!doc.has("variants")) return emptyList()
        val version = doc.opt("dslVersion")
        if ((doc.has("dslVersion") && (version !is Number || version.toString() != "2")) || doc.optJSONObject("root") == null)
            errors += "布局变体需要 DSL v2 和显式默认 root"
        val arr = doc.optJSONArray("variants")
        if (arr == null || arr.length() !in 1..MAX_VARIANTS) {
            errors += "variants 只能含 1–8 个变体"
            return emptyList()
        }
        val seen = HashSet<String>()
        val predicates = HashSet<Map<String,String>>()
        val result = mutableListOf<LayoutVariant>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)
            if (item == null || item.keys().asSequence().toSet() != setOf("id","when","root")) {
                errors += "variants[$i]: 必须且仅包含 id、when、root"
                continue
            }
            val id = item.opt("id") as? String
            if (id == null || !idPattern.matches(id) || id == "default" || !seen.add(id)) {
                errors += "variants[$i]: 无效或重复的 ID"
                continue
            }
            val cond = item.optJSONObject("when")
            val fields = linkedMapOf<String, String>()
            if (cond == null || cond.length() == 0) errors += "$id: 缺少变体条件"
            else for (key in cond.keys()) {
                val v = cond.opt(key) as? String
                if (v == null || enums[key]?.contains(v) != true) errors += "$id: 无效变体条件 $key"
                else fields[key] = v
            }
            if (!predicates.add(fields)) errors += "$id: 重复变体条件"
            val root = item.optJSONObject("root")
            if (root == null) errors += "$id: root 必须是布局节点"
            else parseRoot(root, "variants[$i].root")?.let { result += LayoutVariant(id, fields, it) }
        }
        return result
    }
}
