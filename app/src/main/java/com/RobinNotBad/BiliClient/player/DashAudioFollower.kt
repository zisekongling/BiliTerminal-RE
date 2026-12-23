package com.RobinNotBad.BiliClient.player

import kotlin.math.roundToInt

/**
 * 32 位 IJK 的音频时钟走在画面前面时，按视频进度调节 SoundTouch。
 * 前台每 250ms 采样一次，连续两次落后才介入，避免把单帧抖动放进声音里。
 */
class DashAudioFollower {
    var rate = 1f
        private set
    private var previousLag = 0f

    /** IJK 的 avDiff 为视频时钟减音频时钟，单位为秒。 */
    fun update(avDiff: Float): Float {
        if (!avDiff.isFinite()) return reset()
        val lag = (-avDiff).coerceIn(0f, 0.1f)
        val previous = previousLag
        previousLag = lag
        if (rate == 1f && minOf(previous, lag) < 0.065f) return rate
        // 回到 1 倍时旧版 IJK 会绕过 SoundTouch，连续两拍追上才退出。
        if (maxOf(previous, lag) <= 0.015f) return reset()

        // 每次最多调 2 个百分点，避免时钟读数在阈值附近跳动时反复变速。
        val target = ((previous + lag) * 50f).roundToInt().coerceIn(1, 10)
        val current = (100 - rate * 100f).roundToInt()
        val correction = target.coerceIn(current - 2, current + 2)
        rate = (100 - correction) / 100f
        return rate
    }

    fun reset(): Float {
        previousLag = 0f
        rate = 1f
        return rate
    }
}
