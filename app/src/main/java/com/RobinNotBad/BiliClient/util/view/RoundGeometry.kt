package com.RobinNotBad.BiliClient.util.view

import kotlin.math.max
import kotlin.math.sqrt

/**
 * 圆盘几何：圆形 / 椭圆形表盘上，距底边 [distancePx] 的那一行还能看见多宽。
 *
 * <h3>为什么需要它</h3>
 * 圆屏适配（`player_ui_round`）以前靠「按屏宽百分比内缩」估一个宽度（`window_width * 0.18`），
 * 那既不是弦宽、也没和内容所在的高度对上：标题行在 19dp 处只有约 110dp 可见，按 18% 算出来
 * 是 148dp，长标题照样两头被圆切掉，而且切在哪儿全看标题多长。
 *
 * 这里的公式是圆的弦长：`w(d) = 2·√(r² − (r − d)²)`，`r = 直径 / 2`。方屏没有圆盘，
 * 调用方直接按屏宽处理（本对象只做算术，不判断开关）。
 *
 * 圆屏不一定是正方分辨率（例如 OPPO Watch 4 Pro 是 378×496 的圆屏）：这时可见区域是
 * 与屏幕四边相切的椭圆，半轴为 `a = 屏宽/2`、`b = 屏高/2`，距底边 d 的弦宽为
 * `2a·√(1 − ((b − d)/b)²)`。只拿屏宽当直径套圆公式会高估底部的可见宽度（同一条底栏
 * 在 378×496 上会多算二三十像素），两端仍可能越出圆弧，所以底栏用 [ellipseChordWidthPx]。
 *
 * 纯算术、无 Android 依赖，边界在 [RoundGeometryTest] 里钉死。
 */
object RoundGeometry {

    /**
     * 弦宽（px）：直径 [diameterPx] 的圆盘上，距该边 [distancePx] 处能看见的宽度。
     *
     * 贴边（d = 0）为 0，过圆心（d = r）等于直径；超出半径按半径算。
     * 直径 <= 0（还没量到屏幕）时返回 0，由调用方兜底。
     */
    fun chordWidthPx(diameterPx: Int, distancePx: Float): Int {
        return ellipseChordWidthPx(diameterPx, diameterPx, distancePx)
    }

    /**
     * 椭圆表盘的弦宽（px）：宽 [widthPx]、高 [heightPx] 的圆屏上，距底边 [distancePx] 处
     * 还能看见多宽。宽高相等时就是 [chordWidthPx]；贴底为 0，过纵向半径等于屏宽，
     * 超出纵向半径按屏宽算（上半部分与下半部分对称）。
     *
     * 任一边 <= 0（还没量到屏幕）时返回 0，由调用方兜底。
     */
    fun ellipseChordWidthPx(widthPx: Int, heightPx: Int, distancePx: Float): Int {
        if (widthPx <= 0 || heightPx <= 0) return 0
        val a = widthPx / 2f
        val b = heightPx / 2f
        val d = distancePx.coerceIn(0f, b)
        val y = (b - d) / b
        val half = a * sqrt(max(0f, 1f - y * y))
        return (half * 2f).toInt()
    }

    /**
     * 反解：一块宽 [widthPx] 的内容要整块落在圆内，它的**上边**至少得离边多远。
     *
     * 块的下边比上边宽，所以判据取最窄的上边。宽度超过直径时返回半径（没有一行放得下）。
     */
    fun distanceForWidthPx(diameterPx: Int, widthPx: Float): Float {
        if (diameterPx <= 0) return 0f
        val r = diameterPx / 2f
        val half = (widthPx / 2f).coerceIn(0f, r)
        return r - sqrt(max(0f, r * r - half * half))
    }

    /**
     * 一块内容放在离边 [topPx] 的那一行时，实际能给多宽：`min(想要的宽度, 该行弦宽)`。
     *
     * 直径未知（<= 0）时原样返回 [wantedPx]，不把界面压成 0。
     */
    fun fitWidthPx(diameterPx: Int, wantedPx: Int, topPx: Float): Int {
        if (diameterPx <= 0 || wantedPx <= 0) return max(0, wantedPx)
        return minOf(wantedPx, chordWidthPx(diameterPx, topPx))
    }

    /**
     * 椭圆/圆形表盘在屏幕绝对纵坐标 [topPx] 处，单侧（左或右）需要内缩多少像素，
     * 才能保证该行内容落在圆弧内：`ceil((widthPx - chordAtTop) / 2)`。
     *
     * 尺寸未知（<= 0）时返回 0，由调用方兜底；超过半屏高度时按屏宽（0 内缩）算。
     */
    fun sideInsetPx(widthPx: Int, heightPx: Int, topPx: Float): Int {
        if (widthPx <= 0 || heightPx <= 0) return 0
        val chord = ellipseChordWidthPx(widthPx, heightPx, topPx)
        return ((widthPx - chord + 1) / 2).coerceAtLeast(0)
    }

    /**
     * 相对父容器 `[barLeftPx, barLeftPx + barWidthPx]` 计算单侧 margin，
     * 避免与父容器已有的横向边距叠算。[barWidthPx] <= 0 时返回相对物理屏边的绝对内缩。
     */
    fun relativeSideInsetPx(
        screenWidthPx: Int,
        screenHeightPx: Int,
        topOnScreenPx: Float,
        barLeftPx: Int,
        barWidthPx: Int,
        isEnd: Boolean
    ): Int {
        val absoluteInset = sideInsetPx(screenWidthPx, screenHeightPx, topOnScreenPx)
        if (barWidthPx <= 0) return absoluteInset
        val alreadyInset = if (isEnd) {
            (screenWidthPx - barLeftPx - barWidthPx).coerceAtLeast(0)
        } else {
            barLeftPx.coerceAtLeast(0)
        }
        return (absoluteInset - alreadyInset).coerceAtLeast(0)
    }
}
