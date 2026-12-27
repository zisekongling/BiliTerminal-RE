package com.RobinNotBad.BiliClient.ui.widget

import kotlin.math.roundToInt

object TopbarCornerInset {
    data class PaddingState(
        val left: Int,
        val right: Int,
        val appliedPx: Int
    )

    fun clampDp(raw: Int): Int = raw.coerceIn(0, 24)

    fun resolvePx(raw: Int, density: Float, roundMode: Boolean): Int =
        if (roundMode) 0 else (clampDp(raw) * density).roundToInt()

    /** 根据上次应用的本设置贡献，计算下一次左右内边距。 */
    fun nextPadding(
        currentLeft: Int,
        currentRight: Int,
        previousAppliedPx: Int,
        raw: Int,
        density: Float,
        roundMode: Boolean
    ): PaddingState {
        val applied = resolvePx(raw, density, roundMode)
        val delta = applied - previousAppliedPx
        return PaddingState(currentLeft + delta, currentRight + delta, applied)
    }
}
