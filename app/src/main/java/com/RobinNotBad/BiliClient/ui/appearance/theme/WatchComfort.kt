package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject
import kotlin.math.roundToInt

/** 外观建议而非硬件权限；主题只能请求更易读、更安静，不能解除系统保护。 */
data class WatchComfort(
    val roundInsetDp: Int = 0,
    val highContrast: Boolean = false,
    val reduceMotion: Boolean = false
) {
    companion object {
        const val CAPABILITY = "watch.comfort_v1"

        private val fields = setOf("roundInsetDp", "highContrast", "reduceMotion")

        fun decode(theme: JSONObject, manifest: ThemeManifest): WatchComfort? {
            if (!theme.has("watchComfort")) return null
            require(CAPABILITY in manifest.requires || CAPABILITY in manifest.optional) { "watchComfort 必须声明 $CAPABILITY" }
            val obj = theme.optJSONObject("watchComfort") ?: throw IllegalArgumentException("watchComfort 必须是对象")
            require(obj.keys().asSequence().all { it in fields }) { "watchComfort 含未知字段" }
            fun flag(key: String): Boolean = if (obj.has(key)) obj.opt(key) as? Boolean
                ?: throw IllegalArgumentException("watchComfort.$key 必须是布尔值") else false
            val inset = if (!obj.has("roundInsetDp")) 0 else {
                val n = obj.opt("roundInsetDp") as? Number ?: throw IllegalArgumentException("watchComfort.roundInsetDp 必须是数值")
                val i = n.toInt()
                require(i in 0..24 && n.toDouble() == i.toDouble()) { "watchComfort.roundInsetDp 仅可为 0–24 的整数" }
                i
            }
            return WatchComfort(inset, flag("highContrast"), flag("reduceMotion"))
        }
    }
    fun encode() = JSONObject().apply {
        put("roundInsetDp", roundInsetDp)
        put("highContrast", highContrast)
        put("reduceMotion", reduceMotion)
    }
}

/** 最终防护层：不持有 Activity、可变 View 或电量数值。用户手工留白由宿主另外保留。 */
data class WatchComfortPlan(
    val minRoundInsetPx: Int = 0,
    val highContrast: Boolean = false,
    val largeText: Boolean = false,
    val touchExploration: Boolean = false,
    val staticEffects: Boolean = false,
    val severeText: Boolean = false
) {
    val nativeLayout: Boolean get() = highContrast || severeText || touchExploration
    fun readableSp(request: Float) = if (largeText) maxOf(12f, request) else request

    companion object {
        fun resolve(pref: WatchComfort?, s: ScreenProfile, external: Boolean): WatchComfortPlan {
            if (!external && pref == null) return WatchComfortPlan()
            // 留白从 0 到上限；小窗口最多再让出短边的 1/8，而不是让作者挤掉操作区。
            val inset = if (s.roundAdaptEnabled && s.shape == ScreenShape.ROUND) {
                ((pref?.roundInsetDp ?: 0).coerceIn(0, 24) * s.effectiveDensity).roundToInt()
                    .coerceIn(0, minOf(s.availableWidthPx, s.availableHeightPx).coerceAtLeast(0) / 8)
            } else 0
            return WatchComfortPlan(
                minRoundInsetPx = inset,
                highContrast = s.highContrast || pref?.highContrast == true,
                largeText = s.fontScale >= 1.3f,
                touchExploration = s.touchExploration,
                staticEffects = s.reducedMotion || s.lowBattery || s.shouldDegradeEffects || pref?.reduceMotion == true,
                severeText = s.fontScale >= 1.6f
            )
        }
    }
}
