package com.RobinNotBad.BiliClient.ui.appearance.theme

import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/** 扇叶以十二点为第零格，沿顺时针等分；画图和触摸共用同一内外径和间隙。 */
internal data class MenuFanBand(val cx: Float, val cy: Float, val inner: Float, val outer: Float, val count: Int,
                                val gapDegrees: Float = 3f, val activeMask: Int = 0xff) {
    val valid get() = count in 1..8 && outer > inner && inner > 0f
    val step get() = if (count > 0) 360f / count else 0f
    val gap get() = if (count == 1) 0f else gapDegrees
    fun occupied(slot: Int): Boolean = slot in 0 until count && activeMask and (1 shl slot) != 0

    fun hit(x: Float, y: Float): Int? {
        if (!valid || !x.isFinite() || !y.isFinite()) return null
        val dx = (x - cx).toDouble()
        val dy = (y - cy).toDouble()
        val radius = hypot(dx, dy)
        if (radius < inner || radius > outer) return null
        val shifted = (Math.toDegrees(atan2(dx, -dy)) + 360 + step / 2) % 360
        val sector = floor(shifted / step).toInt()
        val offset = shifted - sector * step
        if (offset < gap / 2 || offset > step - gap / 2) return null
        return sector.takeIf(::occupied)
    }
}

/** 按住或划过只预览。中途移过扇叶边界、撤销或多指出现后，即使回到起点也不激活。 */
internal class MenuFanPress {
    var tracking = false
        private set
    var preview: Int? = null
        private set
    private var origin: Int? = null
    private var x0 = 0f
    private var y0 = 0f
    private var whenDown = 0L

    fun down(cell: Int?, x: Float, y: Float, time: Long) {
        origin = cell; preview = cell; tracking = true
        x0 = x; y0 = y; whenDown = time
    }

    fun move(cell: Int?, x: Float, y: Float, slop: Int) {
        if (!tracking) return
        preview = cell
        if (origin != cell || hypot((x - x0).toDouble(), (y - y0).toDouble()) > slop) origin = null
    }

    val previewOnly get() = tracking && origin == null

    fun up(cell: Int?, x: Float, y: Float, slop: Int, time: Long, holdMillis: Int): Int? {
        move(cell, x, y, slop)
        val result = origin.takeIf { tracking && time - whenDown in 0L until holdMillis.toLong() }
        cancel()
        return result
    }

    fun cancel() { tracking = false; preview = null; origin = null }
}
