package com.RobinNotBad.BiliClient.util.view

import kotlin.math.cos
import kotlin.math.sin

/**
 * 圆屏下载总进度「弧形进度条」的几何（反馈 #377 第二轮，参照用户给的图）。
 *
 * 图上的样子：进度是一条贴着表盘下沿的大弧，弧内侧一圈小刻度，末端一个白色圆点滑块。
 * 这个 object 只算数，不碰 Canvas / View，纯 JVM 就能测（见 `RoundGaugeGeometryTest`）。
 *
 * ## 坐标系
 * 与 Android Canvas 一致：x 向右、y 向下、0° 在 3 点钟方向且角度**顺时针**增大，
 * 所以正下方是 90°。弧以 90° 为中心左右对称展开 [SWEEP_ANGLE] 度，两端分别落在
 * `90 - SWEEP/2` 与 `90 + SWEEP/2`——两端比最低点高、中间最低，就是图里那个「碗」。
 *
 * ## 半径为什么是反推出来的
 * 弧的最低点要压住视图底边（这样才贴得住表盘下沿），圆心就落在底边往上 [radiusPx] 处。
 * 已知视图高度与扫角，半径只有唯一解：`R = (H - 2m) / (1 - cos(S/2))`，`m` 是两端留的余量。
 * 于是任意表盘尺寸下两端都正好是 [EDGE_MARGIN_PX]，不用按机型硬调；半径再夹一次
 * `宽/2 - EDGE_MARGIN_PX`，保证两端不出左右边界。
 */
object RoundGaugeGeometry {

    /** 弧的起始角（度）：正下方 90° 往右抬半个扫角，即 20°。 */
    const val START_ANGLE = 20f

    /** 弧的扫角（度）：140° 的「碗」，与参考图观感接近，又不会把底栏顶得太高。 */
    const val SWEEP_ANGLE = 140f

    /** 弧两端到视图左右边缘、到视图上下边缘的余量（px），6px 在 380 表盘上约 1.6dp。 */
    const val EDGE_MARGIN_PX = 6f

    /** 弧的高度占表盘直径的比例：380 表盘 → 129px，正好够放下半径 178px 的 140° 弧。 */
    const val HEIGHT_RATIO = 0.34f

    /** 小刻度之间的夹角（度）：140 / 5 = 28 段，29 根刻度。 */
    const val TICK_STEP_DEG = 5f

    /** 弧所在视图该有多高（px）：按表盘直径等比，方屏不会用到。 */
    fun viewHeightPx(diameterPx: Int): Int = (diameterPx.coerceAtLeast(0) * HEIGHT_RATIO).toInt()

    /**
     * 弧的半径（px）：先由视图高度反推，再由「半宽减余量」封顶，取小的那个。
     *
     * 视图高度不足 2 倍余量（脏输入 / 还没测量完）时返回 0，调用方据此不画。
     */
    fun arcRadiusPx(viewWidthPx: Int, viewHeightPx: Int): Float {
        val usableHeight = (viewHeightPx - 2f * EDGE_MARGIN_PX).coerceAtLeast(0f)
        val maxByHeight = (usableHeight / (1.0 - cos(Math.toRadians((SWEEP_ANGLE / 2f).toDouble())))).toFloat()
        val maxByWidth = (viewWidthPx / 2f - EDGE_MARGIN_PX).coerceAtLeast(0f)
        return minOf(maxByHeight, maxByWidth)
    }

    /** 圆心横坐标：视图正中。 */
    fun centerXPx(viewWidthPx: Int): Float = viewWidthPx / 2f

    /** 圆心纵坐标：底边往上一个半径，于是弧的最低点正好压在底边上。 */
    fun centerYPx(viewHeightPx: Int, radiusPx: Float): Float = viewHeightPx - radiusPx

    /** 进度（0~1，超界夹紧）对应的角度：0 → 起始角，1 → 起始角 + 扫角。 */
    fun angleAt(progress: Float): Float = START_ANGLE + SWEEP_ANGLE * progress.coerceIn(0f, 1f)

    /** 滑块横坐标（px）。 */
    fun knobXPx(viewWidthPx: Int, radiusPx: Float, angleDeg: Float): Float =
        centerXPx(viewWidthPx) + radiusPx * cos(Math.toRadians(angleDeg.toDouble())).toFloat()

    /** 滑块纵坐标（px）。 */
    fun knobYPx(viewHeightPx: Int, radiusPx: Float, angleDeg: Float): Float =
        centerYPx(viewHeightPx, radiusPx) + radiusPx * sin(Math.toRadians(angleDeg.toDouble())).toFloat()
}
