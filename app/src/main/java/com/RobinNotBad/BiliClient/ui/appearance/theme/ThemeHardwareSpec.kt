package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/** 纯数据：没有键码表、自由动作、脚本或系统设置引用。缺项保持宿主行为。 */
data class ThemeHardwareSpec(
    val listStepDp: Int? = null,
    val playerSeekSeconds: Int? = null,
    val playerDpad: String? = null
) {
    fun valid(): Boolean =
        (listStepDp != null || playerSeekSeconds != null || playerDpad != null) &&
        (listStepDp == null || listStepDp in 8..96) &&
        (playerSeekSeconds == null || playerSeekSeconds in 1..10) &&
        (playerDpad == null || playerDpad == "focus")

    fun toJson() = JSONObject().apply {
        listStepDp?.let { put("listStepDp", it) }
        playerSeekSeconds?.let { put("playerSeekSeconds", it) }
        playerDpad?.let { put("playerDpad", it) }
    }

    companion object {
        const val CAP = "input.hardware_v1"
        val LIST_PAGES = setOf("home.recommend", "dynamic.feed", "user.history", "favorite.videos", "favorite.folders")

        fun read(theme: JSONObject): ThemeHardwareSpec? {
            if (!theme.has("hardwareInput")) return null
            val obj = theme.opt("hardwareInput") as? JSONObject ?: error("hardwareInput 不是对象")
            require(obj.keys().asSequence().all { it in setOf("listStepDp", "playerSeekSeconds", "playerDpad") }) {
                "hardwareInput 有不支持的字段"
            }
            fun integer(k: String): Int? = if (!obj.has(k)) null else obj.opt(k) as? Int
                ?: error("hardwareInput.$k 必须是整数")
            val dpad = if (!obj.has("playerDpad")) null else obj.opt("playerDpad") as? String
                ?: error("playerDpad 必须为 focus")
            return ThemeHardwareSpec(integer("listStepDp"), integer("playerSeekSeconds"), dpad)
                .also { require(it.valid()) { "hardwareInput 无有效操作或超出允许范围" } }
        }
    }
}

/** 高频细分表冠脉冲合成整格；每次最多三格，避免异常轴数值和解码器 seek 风暴。 */
class ThemeCrownSteps {
    private var rest = 0f
    private var lastSeen = -1L
    private var lastSeek = -1L
    private var identity = ""
    private var device = -1
    fun reset() { rest = 0f; lastSeen = -1; lastSeek = -1 }
    fun next(axis: Float, timeMs: Long, deviceId: Int, owner: String): Int {
        if (!axis.isFinite() || axis == 0f || timeMs < 0) { reset(); return 0 }
        if (owner != identity || device != deviceId || timeMs < lastSeen || timeMs - lastSeen > 350) reset()
        identity = owner
        device = deviceId
        lastSeen = timeMs
        rest = (rest + axis.coerceIn(-3f, 3f)).coerceIn(-3f, 3f)
        return drain(timeMs)
    }

    /** 停转时也能交付最后一格，而不必等待下一次硬件事件。过期的回调不补跳。 */
    fun pendingDelay(now: Long): Long? =
        if (rest.toInt() != 0 && lastSeek >= 0 && now >= lastSeen && now - lastSeen <= 350)
            (120 - (now - lastSeek)).coerceAtLeast(0) else null

    fun drain(timeMs: Long): Int {
        if (timeMs < lastSeen || timeMs - lastSeen > 350) { reset(); return 0 }
        val ticks = rest.toInt()
        if (ticks == 0 || (lastSeek >= 0 && timeMs - lastSeek < 120)) return 0
        rest -= ticks
        lastSeek = timeMs
        return ticks
    }
}

fun themeSeekTarget(position: Long, duration: Long, steps: Int, seconds: Int): Long? {
    if (duration <= 0 || steps !in -3..3 || steps == 0 || seconds !in 1..10) return null
    val from = position.coerceIn(0L, duration)
    val delta = steps * seconds * 1000L
    val move = delta.coerceIn(-from, duration - from)
    return if (move == 0L) null else from + move
}
