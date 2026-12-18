package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONArray
import org.json.JSONObject

/** 纯展示约定。包只指认已有面板，拿不到会话、账号、文件、类名或 Intent。 */
data class DashboardLayout(val panels: List<String>, val layout: String = "list") {
    init {
        require(panels.size in 1..3 && panels.distinct() == panels && panels.all { it in PANEL_IDS }) {
            "dashboard.panels 必须是 1–3 个不重复的原生面板"
        }
        require(layout in setOf("list", "pairs")) { "dashboard.layout 仅支持 list 或 pairs" }
    }

    /** 给窄屏和大字号留完整一行，不压缩触控区。 */
    fun columns(widthDp: Int, fontScale: Float): Int =
        if (layout == "pairs" && widthDp >= 280 && fontScale < 1.3f) 2 else 1

    fun encode(): JSONObject = JSONObject().put("panels", JSONArray(panels)).put("layout", layout)

    companion object {
        const val CAPABILITY = "home.dashboard_v1"
        val PANEL_IDS = listOf("continue", "downloads", "favorites")
        val NATIVE = DashboardLayout(PANEL_IDS)

        fun decode(theme: JSONObject): DashboardLayout? {
            if (!theme.has("dashboard")) return null
            val obj = theme.opt("dashboard") as? JSONObject ?: error("dashboard 必须是对象")
            val keys = obj.keys()
            while (keys.hasNext()) require(keys.next() in setOf("panels", "layout")) { "未知 dashboard 字段" }
            val arr = obj.opt("panels") as? JSONArray ?: error("dashboard.panels 必须是数组")
            require(arr.length() in 1..3) { "dashboard.panels 最多 3 项且不能为空" }
            val ids = (0 until arr.length()).map { arr.opt(it) as? String ?: error("dashboard 面板必须是字符串") }
            val style = if (obj.has("layout")) obj.opt("layout") as? String ?: error("dashboard.layout 必须是字符串") else "list"
            return DashboardLayout(ids, style)
        }
    }
}
