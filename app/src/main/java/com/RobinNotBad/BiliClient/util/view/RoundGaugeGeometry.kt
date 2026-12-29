package com.RobinNotBad.BiliClient.util.view

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * 圆屏下载总进度「贴表圈弧形进度条」的纯几何计算（反馈 #377，26.12.29 重绘）。
 *
 * 与 `RoundChoiceListOverlay.ArcScrollbarOverlayView` 共用同一套同心圆弧口径：
 * - 以物理表盘窗口短边 `min(windowWidth, windowHeight)` 为直径、窗口正中为圆心；
 * - 弧外缘距物理表盘边缘统一保留 [INSET_DP]，描边宽 [STROKE_DP]，
 *   所以中心线半径恒为 `diameter / 2 - (insetPx + strokeWidthPx / 2)`；
 * - 弧以正下方 90° 为中心对称展开 [SWEEP_ANGLE]（112°），与听歌模式 `AudioArcProgressView` 一致，
 *   起点 [START_ANGLE]（34°）到终点 [END_ANGLE]（146°）；进度从左端 [END_ANGLE] 逆时针往右涨。
 *
 * 这个 object 只算数，不碰 Canvas / View，纯 JVM 就能测（见 `RoundGaugeGeometryTest`）。
 */
object RoundGaugeGeometry {

    /** 弧的扫角（度）：与听歌模式 `AudioArcProgressView` 一致的 112° 贴表圈底部弧。 */
    const val SWEEP_ANGLE = 112f

    /** 弧的右端起始角（度）：正下方 90° 减去半个扫角，即 34°（Canvas 0° 在 3 点钟、顺时针为正）。 */
    const val START_ANGLE = 90f - SWEEP_ANGLE / 2f

    /** 弧的左端结束角（度）：34° + 112° = 146°。进度从左端起画负扫角，与普通进度条一样左 → 右增长。 */
    const val END_ANGLE = START_ANGLE + SWEEP_ANGLE

    /** 描边宽度（dp）：对齐 `ArcScrollbarOverlayView` 的 3dp。 */
    const val STROKE_DP = 3f

    /** 弧外缘到物理表盘边缘的间距（dp）：对齐 `ArcScrollbarOverlayView` 的 3dp。 */
    const val INSET_DP = 3f

    /** 碗底文字与弧内缘之间的最小横向呼吸间距（dp）。 */
    const val TEXT_INNER_GAP_DP = 3f

    /** 碗底文字块底边到屏幕底边的默认留白（dp）：避开 3dp 边距 + 3dp 描边，并给最下行留出可读弦宽。 */
    const val TEXT_BOTTOM_INSET_DP = 14f

    /** 碗底单行文字高度估算（dp）：覆盖 12~13sp 的中文行高与字重余量。 */
    const val TEXT_LINE_HEIGHT_DP = 17f

    /** 弧中心线到物理表盘边缘的总内缩（px）：对齐 `ArcScrollbarOverlayView` 的 `inset + stroke / 2`。 */
    fun edgeInsetPx(insetPx: Float, strokeWidthPx: Float): Float =
        insetPx.coerceAtLeast(0f) + strokeWidthPx.coerceAtLeast(0f) * 0.5f

    /** 同心弧中心线半径（px）；尺寸或边距导致半径非正时返回 0，调用方据此不画。 */
    fun arcRadiusPx(diameterPx: Float, edgeInsetPx: Float): Float =
        (diameterPx * 0.5f - edgeInsetPx.coerceAtLeast(0f)).coerceAtLeast(0f)

    /** 窗口坐标系下圆心横坐标。 */
    fun centerXPx(windowWidthPx: Float): Float = windowWidthPx * 0.5f

    /** 窗口坐标系下圆心纵坐标。 */
    fun centerYPx(windowHeightPx: Float): Float = windowHeightPx * 0.5f

    /** 112° 弧从屏幕底边到两端描边上沿所占的竖直高度（px）。 */
    fun arcBandHeightPx(diameterPx: Float, insetPx: Float, strokeWidthPx: Float): Int {
        if (diameterPx <= 0f) return 0
        val safeStroke = strokeWidthPx.coerceAtLeast(0f)
        val edgeInset = edgeInsetPx(insetPx, safeStroke)
        val radius = arcRadiusPx(diameterPx, edgeInset)
        if (radius <= 0f) return 0
        val sagitta = radius * (1.0 - cos(Math.toRadians((SWEEP_ANGLE / 2f).toDouble()))).toFloat()
        return ceil((edgeInset + sagitta + safeStroke * 0.5f).toDouble()).toInt()
    }

    /**
     * 圆屏下载底栏视图总高度（px）：取「弧带高度」与「碗底三行文字块高度」两者较大值，
     * 既不裁切 112° 弧两端，也不让三行文字顶出浮层范围（确保多选栏避让准确）。
     */
    fun viewHeightPx(
        diameterPx: Int,
        insetPx: Float,
        strokeWidthPx: Float,
        textBottomInsetPx: Int,
        textLineHeightPx: Int
    ): Int {
        if (diameterPx <= 0) return 0
        val arcHeight = arcBandHeightPx(diameterPx.toFloat(), insetPx, strokeWidthPx)
        val textHeight = textBottomInsetPx.coerceAtLeast(0) + textLineHeightPx.coerceAtLeast(0) * 3
        return maxOf(arcHeight, textHeight)
    }

    /** 进度（0~1，超界夹紧）对应的角度：0 → [START_ANGLE]，1 → [END_ANGLE]。 */
    fun angleAt(progress: Float): Float = START_ANGLE + SWEEP_ANGLE * progress.coerceIn(0f, 1f)

    /** 进度弧扫过的角度（度，恒为 0~[SWEEP_ANGLE] 的正数）；绘制时从 [END_ANGLE] 取负值。 */
    fun progressSweepDeg(progress: Float): Float = angleAt(progress) - START_ANGLE

    /** 碗底第 [lineFromBottom] 行（0 = 最下行）的底边到屏幕底边的高度（px）。 */
    fun textLineBottomPx(textBottomInsetPx: Int, textLineHeightPx: Int, lineFromBottom: Int): Int =
        textBottomInsetPx.coerceAtLeast(0) + textLineHeightPx.coerceAtLeast(0) * lineFromBottom.coerceAtLeast(0)

    /**
     * 碗底某一行可用的最大安全宽度（px）。
     *
     * 取「弧内缘再内缩 [gapPx]」的同心圆在 [lineBottomAboveBottomPx] 处的弦宽，
     * 保证该行矩形四个角都落在弧线内侧、绝不压线。
     */
    fun textLineWidthPx(
        diameterPx: Float,
        insetPx: Float,
        strokeWidthPx: Float,
        gapPx: Float,
        lineBottomAboveBottomPx: Float
    ): Int {
        if (diameterPx <= 0f) return 0
        val clearance = insetPx.coerceAtLeast(0f) + strokeWidthPx.coerceAtLeast(0f) + gapPx.coerceAtLeast(0f)
        val innerRadius = (diameterPx * 0.5f - clearance).coerceAtLeast(0f)
        val halfWidth = bowlHalfWidthPx(innerRadius, lineBottomAboveBottomPx - clearance)
        return floor((halfWidth * 2f).toDouble()).toInt().coerceAtLeast(0)
    }

    /**
     * 半径为 [radiusPx] 的圆在离其最低点 [distanceAboveBottomPx] 处的半弦宽（px）。
     *
     * 形状先宽后窄：`<= 0` 或 `>= 2R` 时返回 0，正对圆心（`d = R`）时最宽等于 [radiusPx]。
     */
    fun bowlHalfWidthPx(radiusPx: Float, distanceAboveBottomPx: Float): Float {
        if (radiusPx <= 0f) return 0f
        if (distanceAboveBottomPx <= 0f) return 0f
        val dy = radiusPx - distanceAboveBottomPx
        val squarish = radiusPx * radiusPx - dy * dy
        return if (squarish <= 0f) 0f else sqrt(squarish)
    }
}
