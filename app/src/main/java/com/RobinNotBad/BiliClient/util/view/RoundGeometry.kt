package com.RobinNotBad.BiliClient.util.view

import kotlin.math.max
import kotlin.math.sqrt

/**
 * 圆盘几何：直径 [diameterPx] 的圆形表盘上，距该边 [distancePx] 的那一行还能看见多宽。
 *
 * <h3>为什么需要它</h3>
 * 圆屏适配（`player_ui_round`）以前靠「按屏宽百分比内缩」估一个宽度（`window_width * 0.18`），
 * 那既不是弦宽、也没和内容所在的高度对上：标题行在 19dp 处只有约 110dp 可见，按 18% 算出来
 * 是 148dp，长标题照样两头被圆切掉，而且切在哪儿全看标题多长。
 *
 * 这里的公式是圆的弦长：`w(d) = 2·√(r² − (r − d)²)`，`r = 直径 / 2`。方屏没有圆盘，
 * 调用方直接按屏宽处理（本对象只做算术，不判断开关）。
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
        if (diameterPx <= 0) return 0
        val r = diameterPx / 2f
        val d = distancePx.coerceIn(0f, r)
        val half = sqrt(max(0f, r * r - (r - d) * (r - d)))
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
}
