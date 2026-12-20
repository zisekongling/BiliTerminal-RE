package com.RobinNotBad.BiliClient.ui.appearance.theme

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Host-owned escape lane, outside the v2 author viewport's paint, touch and accessibility bounds.
 * Coordinates are relative to the safe (padded) part of the HUD, not the physical screen.
 */
internal class PlayerHudEscapeLane private constructor(
    val buttonWidth: Int, val buttonHeight: Int, val buttonTop: Int, val authorTop: Int
) {
    fun fits(width: Int, height: Int): Boolean = width >= buttonWidth && height >= authorTop + buttonHeight

    companion object {
        fun forDensity(density: Float, reserve: Boolean): PlayerHudEscapeLane {
            val top = (4 * density).toInt()
            val height = (30 * density).toInt()
            return PlayerHudEscapeLane((64 * density).toInt(), height, top,
                if (reserve) top + height + top else 0)
        }
    }
}

/** Single source of truth: these rectangles become Android child layout bounds (paint, touch and accessibility). */
internal object PlayerArcGeometry {
    data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
        // One-pixel rounding at the corners of circular buttons is harmless; reject substantial ambiguity.
        fun overlaps(other: Box) = minOf(r, other.r) - maxOf(l, other.l) > 2 &&
            minOf(b, other.b) - maxOf(t, other.t) > 2
        fun hit(x: Int, y: Int) = x in l until r && y in t until b
    }
    fun box(w: Int, h: Int, childW: Int, childH: Int, maxDiagonal: Double,
            radiusPermille: Int?, radiusFraction: Float, angle: Double): Box {
        val outer = min(w, h) * 0.5
        val safe = (outer - maxDiagonal * 0.5).coerceAtLeast(0.0)
        val radius = radiusPermille?.let { min(outer * it / 1000.0, safe) } ?: (safe * radiusFraction)
        val a = Math.toRadians(angle)
        val left = (w * 0.5 + radius * sin(a)).roundToInt() - childW / 2
        val top = (h * 0.5 - radius * cos(a)).roundToInt() - childH / 2
        return Box(left, top, left + childW, top + childH)
    }
    fun uniform(index: Int, count: Int, start: Float, sweep: Float): Double {
        val divisor = if (abs(sweep) >= 360) count else count - 1
        return start.toDouble() + if (divisor > 0) sweep.toDouble() * index / divisor else 0.0
    }
    fun canPlace(boxes: Collection<Box>): Boolean {
        val sorted = boxes.sortedBy { it.l }
        return sorted.indices.all { i -> (0 until i).none { j -> sorted[i].overlaps(sorted[j]) } }
    }
    /** Slot clipping is by the same window for painting, taps, keyboard and accessibility. */
    fun arcAngle(index: Int, offset: Double, angles: List<Double>): Double? {
        val pos = index - offset
        if (pos < 0 || pos > angles.lastIndex) return null
        val left = pos.toInt()
        return if (left == angles.lastIndex) angles[left] else angles[left] + (angles[left + 1] - angles[left]) * (pos - left)
    }
    /** Continuous scroll amount measured in adjacent-slot distances, pixel independent. */
    fun slotPitch(boxes: Collection<Box>, floor: Int): Double {
        return boxes.zipWithNext().map { (a,b) ->
            hypot(((a.l+a.r-b.l-b.r)*0.5), ((a.t+a.b-b.t-b.b)*0.5))
        }.sorted().let { if (it.isEmpty()) floor.toDouble() else maxOf(floor.toDouble(), it[it.size/2]) }.coerceAtLeast(1.0)
    }
}
