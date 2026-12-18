package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONArray
import org.json.JSONObject

/** Pure visual choices. No callbacks, identifiers, text bindings or custom labels. */
data class MessageComposerSpec(
    val launcher: String = "full",
    val controls: String = "stacked",
    val tools: List<String> = TOOLS,
    val jumpOnNew: Boolean = false
) {
    companion object {
        const val CAPABILITY = "message.composer_v1"
        const val FIELD = "messageComposer"
        val TOOLS = listOf("image", "emote", "newline", "phrases")

        fun decode(theme: JSONObject): MessageComposerSpec? {
            if (!theme.has(FIELD)) return null
            val obj = theme.getJSONObject(FIELD)
            require(obj.keys().asSequence().all { it in setOf("launcher", "controls", "tools", "jumpOnNew") }) {
                "messageComposer 只接受原生布局选项"
            }
            fun choice(key: String, default: String): String =
                if (!obj.has(key)) default else obj.opt(key) as? String ?: error("messageComposer.$key 需要字符串")
            val raw = if (obj.has("tools")) obj.getJSONArray("tools") else null
            val tools = if (raw == null) TOOLS else {
                require(raw.length() == TOOLS.size) { "messageComposer.tools 须恰含四个内置工具" }
                (0 until raw.length()).map { raw.opt(it) as? String ?: error("messageComposer.tools 需要字符串") }
            }
            val jump = if (!obj.has("jumpOnNew")) false else obj.opt("jumpOnNew") as? Boolean
                ?: error("messageComposer.jumpOnNew 需要布尔值")
            return MessageComposerSpec(choice("launcher", "full"), choice("controls", "stacked"), tools, jump)
                .also { require(it.valid()) { "messageComposer 选项非法" } }
        }
    }

    fun valid() = launcher in setOf("full", "center") && controls in setOf("stacked", "row") &&
        tools.size == TOOLS.size && tools.toSet() == TOOLS.toSet()

    fun toJson() = JSONObject().put("launcher", launcher).put("controls", controls)
        .put("tools", JSONArray(tools)).put("jumpOnNew", jumpOnNew)
}
