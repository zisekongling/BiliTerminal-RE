package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sqrt

/** 两处设置引用和一个可选的触发距离设置；不接收脚本、Intent 或应用数据。 */
data class CornerShortcuts(val upperRight: String?, val lowerRight: String?, val distanceDp: String?) {
    companion object {
        const val CAPABILITY = "navigation.corner_shortcuts_v1"
        const val OFF = "@shortcut/off"
        val actions = setOf(OFF, "@shortcut/menu", "@shortcut/favorites", "@shortcut/watch_later", "@shortcut/history")
        private val fields = setOf("upperRight", "lowerRight", "distanceDp")

        /** 只在已接入的普通浏览页启用。未登记页、认证、设置、播放器、伪装页等不拦截触摸。 */
        fun eligiblePage(page: String?): Boolean = page in browsingPages
        private val browsingPages = setOf("home.recommend", "home.popular", "home.precious", "home.ranking",
            "home.live", "home.hotsearch", "home.follow", "home.timeline", "user.history", "home.watch_later",
            "favorite.folders", "favorite.videos", "downloads.list")

        fun decode(theme: JSONObject): CornerShortcuts? {
            if (!theme.has("cornerShortcuts")) return null
            val o = theme.getJSONObject("cornerShortcuts")
            val keys = o.keys().asSequence().toSet()
            require(keys.all { it in fields && o.opt(it) is String && o.getString(it).isNotBlank() }) {
                "cornerShortcuts 仅允许 upperRight、lowerRight、distanceDp 设置项 ID"
            }
            return CornerShortcuts(o.opt("upperRight") as? String, o.opt("lowerRight") as? String, o.opt("distanceDp") as? String)
        }
    }

    fun encode() = JSONObject().apply {
        upperRight?.let { put("upperRight", it) }; lowerRight?.let { put("lowerRight", it) }
        distanceDp?.let { put("distanceDp", it) }
    }

    fun validate(def: ThemeDefinition): List<String> {
        val errors = mutableListOf<String>()
        if (CAPABILITY !in def.manifest.requires) errors += "cornerShortcuts 需要 requires: $CAPABILITY"
        val corners = listOfNotNull(upperRight, lowerRight)
        if (corners.isEmpty() || corners.distinct().size != corners.size)
            errors += "至少绑定一处角落；两处必须使用独立设置"
        for (id in corners) {
            val s = def.settings.singleOrNull { it.id == id }
            if (s == null || s.type != ThemeSettingType.SINGLE_CHOICE || s.defaultValue != OFF ||
                s.options.size !in 2..actions.size || OFF !in s.options || !actions.containsAll(s.options) ||
                s.options.distinct().size != s.options.size || s.bindTarget != null)
                errors += "角落 $id 需要默认关闭的独立 single_choice，且仅限 @shortcut 白名单选项"
        }
        if (distanceDp != null) {
            val s = def.settings.singleOrNull { it.id == distanceDp }
            val lo = s?.min; val hi = s?.max; val dv = s?.defaultValue?.toFloatOrNull()
            if (s?.type != ThemeSettingType.SLIDER || lo == null || hi == null || dv == null ||
                !(lo >= 20f && hi <= 64f && lo < hi && dv in lo..hi) || s.bindTarget != null)
                errors += "触发距离需要独立 slider：20 ≤ min < max ≤ 64 dp，默认值须在范围内"
        }
        return errors
    }

    fun resolve(def: ThemeDefinition, settings: ThemeSettingsStore): CornerBindings? {
        if (validate(def).isNotEmpty()) return null
        fun value(id: String?): String? = id?.let { key ->
            settings.readValidated(def.manifest.id, def.settings.single { it.id == key }).first
        }
        fun action(id: String?) = value(id)?.takeIf { it in actions && it != OFF }
        val top = action(upperRight); val bottom = action(lowerRight)
        if (top == null && bottom == null) return null
        return CornerBindings(top, bottom, value(distanceDp)?.toFloatOrNull()?.coerceIn(20f, 64f) ?: 32f)
    }
}

data class CornerBindings(val top: String?, val bottom: String?, val distanceDp: Float)
enum class Corner { TOP, BOTTOM }
enum class SwipeRoute { NATIVE, CANCEL_NATIVE, EAT, INVOKE }

/**
 * 圆盘 1:30 / 4:30 附近的小弧才可起手；沿对角线向内划。直到清晰超过阈值才向原控件发一次 CANCEL。
 * 首次明确的横/纵移动让出整段手势，不能在滚动中途改判。只有在确认方向上抬手才导航。
 */
class CornerSwipe {
    companion object {
        fun origin(x: Float, y: Float, w: Int, h: Int): Corner? {
            if (w < 1 || h < 1) return null
            val nx = (x - w / 2f) / (w / 2f); val ny = (y - h / 2f) / (h / 2f)
            val r2 = nx * nx + ny * ny
            if (r2 !in .72f..1.001f || nx < .42f || abs(ny) !in .43f..(.91f * nx + .20f)) return null
            return if (ny < 0) Corner.TOP else Corner.BOTTOM
        }
    }

    private var corner: Corner? = null
    private var claimed = false
    private var permitted = false
    private var startX = 0f
    private var startY = 0f
    private var startTime = 0L
    private var threshold = 0f
    private var slop = 0f
    private var maxWait = 0L

    fun begin(which: Corner?, x: Float, y: Float, time: Long, thresholdPx: Float, slopPx: Float, longPressMs: Long) {
        corner = which; claimed = false; permitted = which != null
        startX = x; startY = y; startTime = time
        slop = slopPx.coerceAtLeast(1f)
        threshold = thresholdPx.coerceAtLeast(slop * 2f); maxWait = longPressMs
    }

    /** 多指、中断、失焦、触摸探索等：已取消原控件时吞掉尾巴，否则原样归还。 */
    fun abort(): SwipeRoute {
        permitted = false
        return if (claimed) SwipeRoute.EAT else SwipeRoute.NATIVE
    }

    fun sample(x: Float, y: Float, time: Long, up: Boolean): SwipeRoute {
        if (!permitted) return if (claimed) SwipeRoute.EAT else SwipeRoute.NATIVE
        val inward = startX - x
        val vertical = if (corner == Corner.TOP) y - startY else startY - y
        val distance = sqrt(inward * inward + vertical * vertical)
        val age = time - startTime
        if (age < 0 || (!claimed && age >= maxWait) || age > 1000L) return abort()
        if (!distance.isFinite() || (distance >= slop && (inward <= 0 || vertical < inward * .5f || vertical > inward * 2f)))
            return abort()
        if (up) {
            permitted = false
            return if (claimed && distance >= threshold) SwipeRoute.INVOKE else if (claimed) SwipeRoute.EAT else SwipeRoute.NATIVE
        }
        if (!claimed && distance >= threshold) { claimed = true; return SwipeRoute.CANCEL_NATIVE }
        return if (claimed) SwipeRoute.EAT else SwipeRoute.NATIVE
    }
}
