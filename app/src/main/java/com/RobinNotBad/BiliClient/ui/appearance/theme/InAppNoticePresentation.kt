package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import kotlin.math.pow

/** 纯数据契约，不接受正文、选择器、URI、事件监听器、动作或外部资源。 */
data class InAppNoticePresentation(
    val form: String,
    val edge: String = "bottom",
    val timing: String = "host",
    val background: String = "#27272A",
    val unreadHint: Boolean = false
) {
    companion object {
        const val CAPABILITY = "notice.presentation_v1"
        const val SHAKE = "notice.shake_dismiss_v1"
        const val FIELD = "noticePresentation"
        private val fields = setOf("form", "edge", "timing", "background", "unreadHint")
        private val rgb = Regex("#[0-9A-Fa-f]{6}")

        fun decode(theme: JSONObject): InAppNoticePresentation? {
            if (!theme.has(FIELD)) return null
            val obj = theme.opt(FIELD) as? JSONObject ?: throw IllegalArgumentException("$FIELD 必须是对象")
            require(obj.keys().asSequence().all { it in fields }) { "$FIELD 含不支持的属性" }
            fun string(key: String, fallback: String? = null): String {
                if (!obj.has(key) && fallback != null) return fallback
                return obj.opt(key) as? String ?: throw IllegalArgumentException("$FIELD.$key 必须是字符串")
            }
            return InAppNoticePresentation(
                string("form"), string("edge", "bottom"), string("timing", "host"), string("background", "#27272A"),
                if (!obj.has("unreadHint")) false else obj.opt("unreadHint") as? Boolean
                    ?: throw IllegalArgumentException("$FIELD.unreadHint 必须是布尔值")
            ).also { require(it.valid()) { "$FIELD 样式或颜色不受支持" } }
        }

        // 只在宿主列出的浏览页生效；私信、登录、设置、恢复、伪装、弹窗和播放保留原生行为。
        private val publicPages = setOf("menu.main", "home.recommend", "home.watch_later",
            "home.popular", "home.timeline", "home.bangumi", "home.live", "home.follow", "home.precious",
            "home.hotsearch", "video.detail", "search.main", "dynamic.feed", "favorite.folders", "favorite.videos", "user.history")

        fun supportsPage(id: String?) = id in publicPages

        /** 黑、白前景在相对亮度约 0.179 处对比度相同；始终选择对比度更高的一色。 */
        fun foreground(rgb: Int): Int {
            fun linear(v: Int): Double { val x = (v and 255) / 255.0; return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
            val luminance = .2126 * linear(rgb ushr 16) + .7152 * linear(rgb ushr 8) + .0722 * linear(rgb)
            return if ((luminance + .05) / .05 >= 1.05 / (luminance + .05)) 0xFF000000.toInt() else -1
        }
    }

    fun valid() = form in setOf("banner", "capsule") && edge in setOf("top", "bottom") &&
        timing in setOf("host", "reading") && rgb.matches(background)

    fun encode(): JSONObject = JSONObject().put("form", form).put("edge", edge).put("timing", timing)
        .put("background", background).put("unreadHint", unreadHint)

    /** 已标记的普通反馈由宿主计算时间；主题不能读取文长或缩短原时长。 */
    fun remainingMs(length: Int, ageMs: Long, baselineMs: Int): Int {
        val desired = if (timing == "reading") maxOf(baselineMs, 2000 + length.coerceIn(0, 120) * 45) else baselineMs
        return (desired.toLong() - ageMs.coerceAtLeast(0)).coerceIn(0, desired.toLong()).toInt()
    }
}
