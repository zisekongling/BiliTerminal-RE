package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** 唯一数据入口；不接受任意页面、Intent、系统浮层或自定义回调。 */
data class ScrollOverlaySpec(
    val actions: List<String> = listOf("menu", "top"),
    val status: String = "clockBattery",
    val hideWhileScrolling: Boolean = true,
    val idleCollapseMs: Int = 3000,
    val endPaddingDp: Int = 0,
    val cardDepth: Boolean = false,
    val excludePages: List<String> = emptyList()
) {
    fun appliesTo(id: String?) = id in PAGES && id !in excludePages
    fun check() {
        require(actions.size <= 3 && actions.toSet().size == actions.size && actions.all { it in ACTIONS }) { "scrollOverlay.actions 非法或重复" }
        require(status in setOf("off", "clock", "clockBattery")) { "scrollOverlay.status 非法" }
        require(idleCollapseMs == 0 || idleCollapseMs in 1000..10000) { "scrollOverlay.idleCollapseMs 应为 0 或 1000–10000" }
        require(endPaddingDp in 0..80) { "scrollOverlay.endPaddingDp 应在 0–80" }
        require(excludePages.toSet().size == excludePages.size && excludePages.all { it in PAGES }) { "scrollOverlay.excludePages 未知或重复" }
    }
    fun json() = JSONObject().apply {
        put("actions", JSONArray(actions)); put("status", status); put("hideWhileScrolling", hideWhileScrolling)
        put("idleCollapseMs", idleCollapseMs); put("endPaddingDp", endPaddingDp); put("cardDepth", cardDepth)
        put("excludePages", JSONArray(excludePages))
    }
    companion object {
        const val CAP = "page.scroll_overlay_v1"
        val ACTIONS = setOf("menu", "refresh", "top")
        // 明确接入宿主纵向列表：短视频、播放、输入、付款、伪装及未注册页面永久不匹配。
        val PAGES = setOf("home.recommend", "dynamic.feed", "user.history", "favorite.videos",
            "favorite.folders", "home.watch_later", "home.follow", "home.live", "home.hotsearch", "downloads.list")
        fun read(theme: JSONObject): ScrollOverlaySpec? {
            if (!theme.has("scrollOverlay")) return null
            val o = theme.opt("scrollOverlay") as? JSONObject ?: error("scrollOverlay 必须是对象")
            val keys = setOf("actions","status","hideWhileScrolling","idleCollapseMs","endPaddingDp","cardDepth","excludePages")
            require(o.keys().asSequence().all { it in keys }) { "scrollOverlay 含未知字段" }
            fun strings(k: String, default: List<String>, max: Int): List<String> {
                if (!o.has(k)) return default
                val a = o.opt(k) as? JSONArray ?: error("scrollOverlay.$k 必须是字符串数组")
                require(a.length() <= max) { "scrollOverlay.$k 项数过多" }
                return List(a.length()) { a.opt(it) as? String ?: error("scrollOverlay.$k 非字符串") }
            }
            fun int(k: String, default: Int): Int {
                if (!o.has(k)) return default
                return o.opt(k) as? Int ?: error("scrollOverlay.$k 必须是整数")
            }
            fun bool(k: String, default: Boolean): Boolean = if (!o.has(k)) default
                else o.opt(k) as? Boolean ?: error("scrollOverlay.$k 必须是真假值")
            return ScrollOverlaySpec(
                strings("actions", listOf("menu","top"), 3),
                if (o.has("status")) o.opt("status") as? String ?: error("scrollOverlay.status 必须是字符串") else "clockBattery",
                bool("hideWhileScrolling", true), int("idleCollapseMs",3000), int("endPaddingDp",0),
                bool("cardDepth", false), strings("excludePages", emptyList(), PAGES.size)
            ).also { it.check() }
        }
    }
}

/** 状态独立于 Android；读屏时不消失、不自动收起。已收起不等于永久消失。 */
class ScrollOverlayState(private val spec: ScrollOverlaySpec) {
    var expanded = false
        private set
    var scrolling = false
        private set
    fun toggle() { expanded = !expanded }
    fun scroll(moving: Boolean) { scrolling = moving }
    fun showTools(exploring: Boolean) = !scrolling || !spec.hideWhileScrolling || exploring
    fun needsTimer(exploring: Boolean) = expanded && !scrolling && !exploring && spec.idleCollapseMs > 0
    fun collapse() { expanded = false }
    companion object {
        /** 仅触及可见的普通行，幅度最多 6%；超高行不缩，禁用时完全不参与。 */
        fun depthScale(top: Int, height: Int, viewport: Int): Float {
            if (height <= 0 || viewport <= 0 || height >= viewport) return 1f
            val d = ((abs(top + height * .5f - viewport * .5f) - height * .5f).coerceAtLeast(0f) / (viewport * .5f)).coerceIn(0f, 1f)
            return 1f - d * .06f
        }
    }
}
