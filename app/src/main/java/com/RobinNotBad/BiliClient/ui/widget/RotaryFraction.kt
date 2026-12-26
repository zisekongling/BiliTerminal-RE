package com.RobinNotBad.BiliClient.ui.widget

import kotlin.math.roundToInt

/** 连续小步先累计再取整。反向、变速或停转之后不沿用上一串输入的舍入误差。 */
internal class RotaryFraction {
    private var remainder = 0f
    private var lastRatio = 0f
    private var lastFactor = 0f
    private var lastTime = 0L

    fun reset() {
        remainder = 0f
    }

    fun take(ratio: Float, factor: Float, timeMs: Long): Int {
        val pixels = ratio * factor
        if (factor <= 0f || !pixels.isFinite() || pixels == 0f) {
            reset()
            return 0
        }
        if (ratio * lastRatio <= 0f || factor != lastFactor || timeMs - lastTime !in 0L..350L) reset()
        lastRatio = ratio
        lastTime = timeMs
        lastFactor = factor
        val total = pixels + remainder
        val delta = total.roundToInt()
        remainder = (total - delta).coerceIn(-0.5f, 0.5f)
        return delta
    }
}
