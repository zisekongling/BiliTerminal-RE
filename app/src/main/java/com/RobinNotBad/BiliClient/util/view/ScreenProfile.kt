package com.RobinNotBad.BiliClient.util.view

import kotlin.math.ceil
import kotlin.math.sqrt

/** 坐标为校准时显示器像素，四边为向内距离，圆角从左上顺时针排列。 */
data class ScreenProfile(
    val width: Int, val height: Int, val rotation: Int,
    val shape: Shape = Shape.RECT,
    val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0,
    val radii: List<Int> = List(4) { 0 }
) {
    enum class Shape { RECT, ROUNDED, CIRCLE, ELLIPSE }

    val w get() = width - left - right
    val h get() = height - top - bottom
    val maxRadius get() = minOf(w, h) / 2

    fun valid(): Boolean =
        width in 16..65535 && height in 16..65535 && rotation in 0..3 &&
            left in 0..width && right in 0..width && top in 0..height && bottom in 0..height &&
            w * 10 >= width * 7 && h * 10 >= height * 7 &&
            (shape != Shape.CIRCLE || w == h) &&
            radii.size == 4 && radii.all { it in 0..maxRadius }

    // Android 的显示旋转每增加一档，物理左上角移至画面左下角。
    fun atRotation(target: Int): ScreenProfile {
        var p = this
        repeat((target - rotation + 4) % 4) {
            p = ScreenProfile(p.height, p.width, (p.rotation + 1) % 4, shape,
                p.top, p.right, p.bottom, p.left, p.radii.drop(1) + p.radii.first())
        }
        return p
    }

    private fun cut(y: Int, upper: Int, lower: Int): Int {
        fun arc(rx: Double, ry: Double, distance: Int): Int {
            if (distance >= ry) return 0
            val t = (ry - distance) / ry
            return ceil(rx * (1 - sqrt(1 - t * t))).toInt()
        }
        return when (shape) {
            Shape.RECT -> 0
            Shape.ROUNDED -> maxOf(
                arc(upper.toDouble(), upper.toDouble(), y),
                arc(lower.toDouble(), lower.toDouble(), h - y)
            )
            else -> arc(w / 2.0, h / 2.0, minOf(y, h - y))
        }
    }

    /** 凸轮廓只需检查控件上下两条边。返回相对整屏的四边距离。 */
    fun band(t: Int, b: Int): RoundInsets.Insets {
        require(t >= top && b >= bottom && t + b <= height)
        fun side(a: Int, z: Int) = maxOf(cut(t - top, a, z), cut(height - b - top, a, z))
        return RoundInsets.Insets(left + side(radii[0], radii[3]), t,
            right + side(radii[1], radii[2]), b)
    }

    /** 通用容器取内接框。已有百分比边距按最小留白处理，避免重复收缩。 */
    fun safe(pad: RoundInsets.PaddingPercents): RoundInsets.Insets {
        val old = RoundInsets.compute(width, height, pad.h, pad.top, pad.bottom, false)
        val dy = when (shape) {
            Shape.RECT -> 0
            Shape.ROUNDED -> ceil(radii.maxOrNull()!! * (1 - sqrt(0.5))).toInt()
            else -> ceil(h * (1 - sqrt(0.5)) / 2).toInt()
        }
        val box = band(maxOf(top + dy, old.top), maxOf(bottom + dy, old.bottom))
        return box.copy(left = maxOf(box.left, old.left), right = maxOf(box.right, old.right))
    }

    fun encode() = (listOf(width, height, rotation, shape.ordinal, left, top, right, bottom) +
        radii).joinToString(",")

    companion object {
        fun decode(raw: String): ScreenProfile? {
            if (raw.length !in 23..96) return null
            val v = raw.split(',').map { it.toIntOrNull() ?: return null }
            if (v.size != 12) return null
            val shape = Shape.values().getOrNull(v[3]) ?: return null
            return ScreenProfile(v[0], v[1], v[2], shape, v[4], v[5], v[6], v[7],
                v.drop(8)).takeIf { it.valid() }
        }
    }
}
