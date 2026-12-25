package com.RobinNotBad.BiliClient.util.view

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 坐标为校准时显示器像素，四边为向内距离，圆角从左上顺时针排列。 */
data class ScreenProfile(
    val width: Int, val height: Int, val rotation: Int,
    val shape: Shape = Shape.RECT,
    val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0,
    val radii: List<Int> = List(4) { 0 }
) {
    enum class Shape { RECT, ROUNDED, CIRCLE, ELLIPSE }

    /** 只有横向两个数的一对内缩（band 与下界都用它）。 */
    data class Horizontal(val left: Int, val right: Int)

    /** 解码失败的原因：区分「没写过」「串坏了」「串没坏但配置不合法」。 */
    enum class DecodeError { EMPTY, MALFORMED, INVALID }

    /** 解码结果：成功给 [profile]，失败给 [error]（两者必有其一）。 */
    data class DecodeResult(val profile: ScreenProfile?, val error: DecodeError?)

    val w get() = width - left - right
    val h get() = height - top - bottom
    val maxRadius get() = minOf(w, h) / 2

    /** 纵向可视区的下沿（屏幕坐标）。非法配置下也不会小于 [top]，避免夹取区间翻转。 */
    private val visibleBottom get() = maxOf(top, height - bottom)

    fun valid(): Boolean =
        width in 16..65535 && height in 16..65535 && rotation in 0..3 &&
            left in 0..width && right in 0..width && top in 0..height && bottom in 0..height &&
            w * 100 >= width * MIN_VISIBLE_PERCENT && h * 100 >= height * MIN_VISIBLE_PERCENT &&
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

    /**
     * 纵向区间 `[yTop, yBottom]`（**屏幕坐标**，含端点）对应的横向内缩。
     *
     * 这是 `docs/display-samples.md` §7 的落地口：控件按自己在屏幕上的纵向位置取左右内缩，
     * 中部的控件因此能比整页内接安全框更宽（圆屏中部空间不再被整页 `safe()` 浪费）。
     *
     * - 凸轮廓上「区间内最窄处」必在两端，所以只算上下两条边；
     * - 越界（区间伸到纵向可视区之外）**不抛异常**，先夹进可视区再算——列表行滚出屏幕、
     *   控件半截在状态栏下都是常态，抛异常会直接崩页面；需要判越界用 [containsVertical]；
     * - 返回的 `top`/`bottom` 是校准的纵向内缩（band 只约束横向），纵向由页面级内边距负责。
     */
    fun band(yTop: Int, yBottom: Int): RoundInsets.Insets {
        val lo = yTop.coerceIn(top, visibleBottom)
        val hi = yBottom.coerceIn(lo, visibleBottom)
        // 两条边各自到纵向可视区上/下沿的距离
        val distTop = lo - top
        val distBottom = visibleBottom - hi
        fun side(a: Int, z: Int) = maxOf(cut(distTop, a, z), cut(h - distBottom, a, z))
        return RoundInsets.Insets(
            left + side(radii[0], radii[3]), top,
            right + side(radii[1], radii[2]), bottom
        )
    }

    /** 纵向区间是否整体落在校准的纵向可视区内（band 越界判定，规则见 §7）。 */
    fun containsVertical(yTop: Int, yBottom: Int): Boolean =
        yTop <= yBottom && yTop >= top && yBottom <= height - bottom

    /**
     * 通用容器取内接框。已有百分比边距按最小留白处理，避免重复收缩。
     */
    fun safe(pad: RoundInsets.PaddingPercents): RoundInsets.Insets {
        val old = RoundInsets.compute(width, height, pad.h, pad.top, pad.bottom, false)
        val dy = when (shape) {
            Shape.RECT -> 0
            Shape.ROUNDED -> ceil(radii.maxOrNull()!! * (1 - sqrt(0.5))).toInt()
            else -> ceil(h * (1 - sqrt(0.5)) / 2).toInt()
        }
        val insetTop = maxOf(top + dy, old.top)
        val insetBottom = maxOf(bottom + dy, old.bottom)
        val box = band(insetTop, height - insetBottom)
        return RoundInsets.Insets(
            maxOf(box.left, old.left), insetTop,
            maxOf(box.right, old.right), insetBottom
        )
    }

    /**
     * band 的横向下界：整屏可视区里**最宽**处的内缩。
     *
     * 列表容器用它当自己的左右边界（容器本身跨越大段纵向，取自己的 band 等于又回到整页
     * 内接框），再由每一条目按自己的纵向位置取 [band] 收进去——中部条目宽、上下条目窄。
     * 与「界面边距」百分比取较大值：用户显式设的留白是下限，band 不会把它收回去。
     */
    fun horizontalFloor(pad: RoundInsets.PaddingPercents): Horizontal {
        val old = RoundInsets.compute(width, height, pad.h, pad.top, pad.bottom, false)
        return Horizontal(maxOf(left, old.left), maxOf(right, old.right))
    }

    /**
     * 分辨率变化后按比例换算四边与圆角（不合法返回 null，由上层清除并提示）。
     *
     * 只做同朝向的等比换算：调用方先用 [atRotation] 把存档转成当前朝向再换算。
     * 边距按各自方向的比例算（横边用宽、纵边用高），圆角取两个比例里较小的那个，
     * 免得换算后圆角超过新屏幕的半边长。
     */
    fun scaledTo(newWidth: Int, newHeight: Int): ScreenProfile? {
        if (width <= 0 || height <= 0 || newWidth <= 0 || newHeight <= 0) return null
        val sx = newWidth.toDouble() / width
        val sy = newHeight.toDouble() / height
        val sr = minOf(sx, sy)
        val scaled = ScreenProfile(
            newWidth, newHeight, rotation, shape,
            (left * sx).roundToInt(), (top * sy).roundToInt(),
            (right * sx).roundToInt(), (bottom * sy).roundToInt(),
            radii.map { (it * sr).roundToInt() }
        )
        return scaled.takeIf { it.valid() }
    }

    fun encode() = (listOf(width, height, rotation, shape.ordinal, left, top, right, bottom) +
        radii).joinToString(",")

    companion object {
        /**
         * 可视区占物理尺寸的百分比下限（`valid()` 用）。
         *
         * 70% 的由来与结论见 `docs/screen-calibration.md`「70% 下限」一节：圆屏 / 词典笔横屏 /
         * 大 R 角都留得住（这些设备真实可视区都 ≥ 70%），而「可视区不足一半」的配置在任何
         * 设备上都只会把界面挤到不可用；真正的兜底是自动回退（[CalibrationRecoveryPolicy]）
         * 与设置页的清除入口，不靠把下限调低。
         */
        const val MIN_VISIBLE_PERCENT = 70

        /** 解码并区分失败原因。 */
        fun parse(raw: String): DecodeResult {
            if (raw.isBlank()) return DecodeResult(null, DecodeError.EMPTY)
            if (raw.length !in 23..96) return DecodeResult(null, DecodeError.MALFORMED)
            val v = raw.split(',').map { it.toIntOrNull() ?: return DecodeResult(null, DecodeError.MALFORMED) }
            if (v.size != 12) return DecodeResult(null, DecodeError.MALFORMED)
            val shape = Shape.values().getOrNull(v[3]) ?: return DecodeResult(null, DecodeError.MALFORMED)
            val profile = ScreenProfile(v[0], v[1], v[2], shape, v[4], v[5], v[6], v[7], v.drop(8))
            return if (profile.valid()) DecodeResult(profile, null)
            else DecodeResult(null, DecodeError.INVALID)
        }

        /** 只要配置；失败原因见 [parse]。 */
        fun decode(raw: String): ScreenProfile? = parse(raw).profile
    }
}
