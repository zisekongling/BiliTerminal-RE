package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min

/** Optional host module. Coordinates are clockwise from twelve; never commands, assets or screen pixels. */
data class PlayerControlsV2(
    val buttonAngles: Map<String, Double> = emptyMap(),
    val radiusPermille: Int? = null,
    val moreArc: Arc? = null,
    val playHold: String = "inherit",
    val dial: Dial = Dial()
) {
    data class Arc(val id: String, val slotAngles: List<Double>)
    data class Dial(
        val slowSecondsPerTurn: Int = 60, val fastSecondsPerTurn: Int = 360,
        val slowDegPerSec: Int = 60, val fastDegPerSec: Int = 360
    )

    fun toJson() = JSONObject().apply {
        if (buttonAngles.isNotEmpty()) put("buttonAngles", JSONObject().also { o -> buttonAngles.forEach { (k, v) -> o.put(k, v) } })
        radiusPermille?.let { put("radiusPermille", it) }
        moreArc?.let { arc -> put("moreArc", JSONObject().put("id", arc.id).put("slotAngles", JSONArray(arc.slotAngles))) }
        if (playHold != "inherit") put("playHold", playHold)
        if (playHold == "velocity_seek" && dial != Dial()) put("dial", JSONObject()
            .put("slowSecondsPerTurn", dial.slowSecondsPerTurn).put("fastSecondsPerTurn", dial.fastSecondsPerTurn)
            .put("slowDegPerSec", dial.slowDegPerSec).put("fastDegPerSec", dial.fastDegPerSec))
    }

    companion object {
        private val id = Regex("[a-z][a-z0-9_]{0,39}")
        private fun keys(o: JSONObject, vararg names: String) {
            for (key in o.keys()) require(key in names) { "player.controls_v2: unknown field $key" }
        }
        private fun child(o: JSONObject, key: String): JSONObject =
            o.get(key) as? JSONObject ?: throw IllegalArgumentException("$key must be an object")
        private fun number(v: Any): Double {
            require(v is Number) { "angle must be numeric" }
            return v.toDouble().also { require(it.isFinite() && it in -360.0..360.0) { "angle outside [-360,360]" } }
        }
        private fun integer(o: JSONObject, key: String, range: IntRange, default: Int): Int {
            if (!o.has(key)) return default
            val v = o.get(key)
            require(v is Int || v is Long) { "$key must be an integer" }
            val n = (v as Number).toLong()
            require(n in range.first.toLong()..range.last.toLong()) { "$key outside $range" }
            return n.toInt()
        }
        fun decode(obj: JSONObject): PlayerControlsV2 {
            keys(obj, "buttonAngles", "radiusPermille", "moreArc", "playHold", "dial")
            val angles = linkedMapOf<String, Double>()
            if (obj.has("buttonAngles")) {
                val map = child(obj, "buttonAngles")
                require(map.length() <= 24) { "too many buttonAngles" }
                for (key in map.keys()) {
                    require(id.matches(key)) { "invalid buttonAngles id" }
                    angles[key] = number(map.get(key))
                }
            }
            val radius = if (obj.has("radiusPermille")) integer(obj, "radiusPermille", 100..900, 0) else null
            val arc = if (obj.has("moreArc")) {
                val a = child(obj, "moreArc")
                keys(a, "id", "slotAngles")
                val name = a.get("id")
                require(name is String && id.matches(name)) { "invalid arc id" }
                val arr = a.get("slotAngles")
                require(arr is JSONArray && arr.length() in 2..8) { "need 2..8 arc angles" }
                val slots = (0 until arr.length()).map { number(arr.get(it)) }
                require(slots.zipWithNext().all { (x, y) -> y > x }) { "arc angles must increase" }
                for (i in slots.indices) for (j in 0 until i) {
                    val d = abs(slots[i] - slots[j]) % 360.0
                    require(min(d, 360.0 - d) >= 10.0) { "arc slots overlap" }
                }
                Arc(name, slots)
            } else null
            val hold = if (obj.has("playHold")) obj.get("playHold") else "inherit"
            require(hold is String && hold in setOf("inherit", "sleep_timer", "velocity_seek")) { "unknown playHold" }
            val dial = if (obj.has("dial")) {
                require(hold == "velocity_seek") { "dial needs playHold=velocity_seek" }
                val d = child(obj, "dial")
                keys(d, "slowSecondsPerTurn", "fastSecondsPerTurn", "slowDegPerSec", "fastDegPerSec")
                Dial(integer(d, "slowSecondsPerTurn", 5..300, 60), integer(d, "fastSecondsPerTurn", 10..1800, 360),
                    integer(d, "slowDegPerSec", 5..300, 60), integer(d, "fastDegPerSec", 10..1800, 360)).also {
                    require(it.fastSecondsPerTurn >= it.slowSecondsPerTurn && it.fastDegPerSec > it.slowDegPerSec) {
                        "invalid dial speed/gain ordering"
                    }
                }
            } else Dial()
            return PlayerControlsV2(angles, radius, arc, hold, dial)
        }
    }
}

/** Integrate only *new* arc travel at the current angular velocity. Changing speed never
 * re-values earlier travel. Lost angle at the hub, timestamp discontinuities and 180° ambiguity
 * re-anchor instead of jumping. No seek is sent before release. */
internal class VelocityPlayerDial(private val curve: PlayerControlsV2.Dial) {
    private var angle: Double? = null
    private var time = 0L
    private var position = 0.0
    private var duration = 0L
    val preview: Long? get() = if (duration > 0) position.toLong() else null
    fun begin(degrees: Double?, t: Long, start: Long, length: Long) {
        cancel()
        if (length <= 0) return
        position = start.coerceIn(0, length).toDouble()
        duration = length
        angle = degrees?.takeIf { it.isFinite() }; time = t
    }
    fun step(degrees: Double?, now: Long): Long? {
        if (duration <= 0) return null
        if (now < time) return preview // a historical MOVE batched before long-press armed
        val next = degrees?.takeIf { it.isFinite() }
        val old = angle
        val elapsed = now - time
        angle = next; time = now
        if (old == null || next == null || elapsed <= 0) return preview
        val delta = ((next - old) % 360 + 540) % 360 - 180
        // A very sparse/missed sample cannot reliably distinguish turning from crossing the hub.
        if (abs(delta) > 120) return preview
        val speed = abs(delta) * 1000.0 / elapsed
        val mix = ((speed - curve.slowDegPerSec) / (curve.fastDegPerSec - curve.slowDegPerSec)).coerceIn(0.0, 1.0)
        val seconds = curve.slowSecondsPerTurn + mix * (curve.fastSecondsPerTurn - curve.slowSecondsPerTurn)
        position = (position + delta * seconds * 1000.0 / 360.0).coerceIn(0.0, duration.toDouble())
        return preview
    }
    fun cancel() { angle = null; duration = 0; position = 0.0 }
}
