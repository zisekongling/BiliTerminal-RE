package com.RobinNotBad.BiliClient.ui.appearance.theme

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 位置是居中的宿主动作下标。重排/过滤按动作 ID 保留位置，不以旧下标导航。 */
internal class QuickPanelPosition {
    var actions: List<String> = emptyList(); private set
    var index: Float = 0f; private set

    fun replace(next: List<String>): Boolean {
        if (next == actions) return false
        val old = actions.getOrNull(index.roundToInt())
        actions = next.toList()
        val same = if (old == null) -1 else next.indexOf(old)
        moveTo(if (same >= 0) same.toFloat() else index)
        return true
    }
    fun moveTo(target: Float) {
        if (target.isFinite()) index = target.coerceIn(0f, actions.lastIndex.coerceAtLeast(0).toFloat())
    }
    fun settle() = moveTo(index.roundToInt().toFloat())
}

internal data class QuickPanelTile(val id: String, val x: Int, val y: Int, val width: Int, val height: Int, val opacity: Float) {
    fun contains(px: Float, py: Float): Boolean = px >= x && py >= y && px < x + width && py < y + height
}

/** 在窄窗/圆形弦长容不下完整 48dp 点击区时隐藏槽，不画半个可点按钮。 */
internal object QuickPanelArc {
    fun corner(x: Float, y: Float, w: Int, h: Int, round: Boolean): Corner? {
        if (round) return CornerSwipe.origin(x, y, w, h)
        if (w <= 0 || h <= 0 || !x.isFinite() || !y.isFinite() || x < 0 || y < 0 || x >= w || y >= h) return null
        val side = min(w, h) * .26f
        return if (w - x > side) null else if (y <= side) Corner.TOP else if (h - y <= side) Corner.BOTTOM else null
    }

    fun pitch(w: Int, h: Int, density: Float, spec: QuickPanelV1): Float = max(50f * density,
        min(w, h) * .78f * sin(Math.toRadians(spec.slotStepDeg.toDouble())).toFloat())

    fun slots(w: Int, h: Int, density: Float, insets: SafeInsetsPx, round: Boolean,
              spec: QuickPanelV1, actions: List<String>, index: Float): List<QuickPanelTile> {
        if (w < 1 || h < 1 || !density.isFinite() || density <= 0 || !index.isFinite()) return emptyList()
        val outer = spec.safeInsetDp * density
        val size = ceil(48f * density).toInt().coerceAtLeast(1)
        val left = insets.left + outer; val right = w - insets.right - outer
        val top = insets.top + outer; val bottom = h - insets.bottom - outer
        if (right - left < size || bottom - top < size) return emptyList()
        val cy = (top + bottom) / 2f
        val spacing = pitch(w, h, density, spec)
        val radius = spacing / sin(Math.toRadians(spec.slotStepDeg.toDouble())).toFloat()
        // 屏幕中心的槽最靠左，边槽沿右缘圆弧向右弯；方屏也保留相同方向。
        val insetAtMiddle = min(right - left - size, (right - left) * .13f)
        return actions.mapIndexedNotNull { i, id ->
            val dy = (i - index) * spacing
            val y = (cy + dy - size / 2f).roundToInt()
            if (y < ceil(top).toInt() || y + size > floor(bottom).toInt() || abs(dy) >= radius) return@mapIndexedNotNull null
            var l = left; var r = right
            if (round) {
                // 弧形表盘取按钮上下两条弦中较窄者；保留真实系统/用户边距。
                val ry = h / 2f - outer; val rx = w / 2f - outer
                if (rx <= 0 || ry <= 0) return@mapIndexedNotNull null
                val n = max(abs(y - h / 2f), abs(y + size - h / 2f)) / ry
                if (n >= 1f) return@mapIndexedNotNull null
                val half = rx * sqrt(1f - n * n)
                l = max(l, w / 2f - half); r = min(r, w / 2f + half)
            }
            val lo = ceil(l).toInt(); val hi = floor(r).toInt()
            if (hi - lo < size) return@mapIndexedNotNull null
            val width = if (spec.labels) min(hi - lo, max(size, min(108f * density, (right - left) * .60f).toInt())) else size
            val shift = radius - sqrt(max(0f, radius * radius - dy * dy))
            val x = (right - insetAtMiddle + shift - width).roundToInt().coerceIn(lo, hi - width)
            val edgeFraction = abs(dy) / max(1f, (bottom - top - size) / 2f)
            val alpha = if (!spec.edgeFade) 1f else (1f - ((edgeFraction - .45f) / .55f).coerceIn(0f, 1f) * .5f)
            QuickPanelTile(id, x, y, width, size, alpha)
        }
    }
}

internal enum class QuickPanelFinish { CANCEL, ACTION, DISMISS }

/** 一次流只认 DOWN 的同一动作；拖动、第三方覆盖、增删选项、多指后都不“顺手”导航。 */
internal class QuickPanelTouch {
    private var x = 0f; private var y = 0f; private var downIndex = 0f; private var downId: String? = null
    private var drag = false; private var tracking = false
    fun begin(px: Float, py: Float, index: Float, id: String?) {
        x = px; y = py; downIndex = index; downId = id; drag = false; tracking = true
    }
    fun cancel() { tracking = false; downId = null }
    fun motion(px: Float, py: Float, slop: Float, pitch: Float, position: QuickPanelPosition) {
        if (!tracking) return
        val dx = px - x; val dy = py - y
        if (max(abs(dx), abs(dy)) > slop) drag = true
        if (drag && abs(dy) > abs(dx) && pitch > 0f) position.moveTo(downIndex - dy / pitch)
    }
    fun finish(px: Float, py: Float, hit: String?, slop: Float, dismissPx: Float): QuickPanelFinish {
        if (!tracking) return QuickPanelFinish.CANCEL
        tracking = false
        val dx = px - x; val dy = py - y
        return when {
            dx > max(dismissPx, slop) && dx > abs(dy) * 1.25f -> QuickPanelFinish.DISMISS
            !drag && max(abs(dx), abs(dy)) <= slop && downId != null && downId == hit -> QuickPanelFinish.ACTION
            else -> QuickPanelFinish.CANCEL
        }
    }
}
