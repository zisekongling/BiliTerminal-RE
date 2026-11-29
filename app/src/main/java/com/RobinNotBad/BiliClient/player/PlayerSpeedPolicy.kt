package com.RobinNotBad.BiliClient.player

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * 播放器倍速的口径（反馈 #287：档位写死 8 档，用户想要能输入数值）。
 *
 * <p>为什么上限是 4.0 而不是更高：弹幕引擎 MediaClockSync 的「不连续」判据是 1000ms，
 * 3 倍速下两次 250ms 采样已经差 750ms，再快就必然判成不连续、每 250ms 硬对齐一次时间轴——
 * 弹幕会乱。所以 4.0 是「再快弹幕就没法看」的硬边界，不是随手取的数。
 *
 * <p>为什么下限 0.25：低于这个值 IJK 的 soundtouch 变速后基本听不出内容，且弹幕会挤成一团。
 */
object PlayerSpeedPolicy {
    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 4.0f
    const val DEFAULT_SPEED = 1.0f

    /**
     * 把任意值收进合法区间，并统一到两位小数。
     *
     * 先四舍五入到两位小数再钳制：文字显示与真正下发的倍速必须完全一致，
     * 否则用户填 1.375 会看到「x 1.38」而播放器按 1.375 走。
     * NaN / Infinity 这类脏值一律退回 1 倍速，避免把播放器设成不可播的速度。
     */
    @JvmStatic
    fun clamp(speed: Float): Float {
        if (speed.isNaN() || speed.isInfinite()) return DEFAULT_SPEED
        val rounded = round(speed * 100f) / 100f
        return rounded.coerceIn(MIN_SPEED, MAX_SPEED)
    }

    /**
     * 解析用户输入。允许前后空白，以及「x / X / ×」出现在前面或后面（「x 1.5」「1.5x」都认）——
     * 播放器标签本身就是「x 1.37」的形状，用户照抄回来必须能用。
     * 解析不出数字返回 null —— 调用方据此提示「请输入数字」，而不是静默当成 1 倍速。
     */
    @JvmStatic
    fun parse(text: String?): Float? {
        var body = text?.trim().orEmpty()
        if (body.isEmpty()) return null
        if (body.endsWith("x", ignoreCase = true) || body.endsWith("×")) body = body.dropLast(1).trim()
        if (body.startsWith("x", ignoreCase = true) || body.startsWith("×")) body = body.drop(1).trim()
        val value = body.toFloatOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return null
        return value
    }

    /** 场景一：播放器/按钮上的标签，形状与旧的 speed_strs 一致（「x 1.0」「x 1.37」）。 */
    @JvmStatic
    fun label(speed: Float): String = "x " + inputText(speed)

    /** 场景二：输入框预填值（「1.0」「1.37」），不带 x 前缀。 */
    @JvmStatic
    fun inputText(speed: Float): String {
        var text = String.format(Locale.US, "%.2f", clamp(speed))
        while (text.length > 3 && text.endsWith("0")) text = text.dropLast(1)
        return text
    }

    /**
     * 滑条只有 8 个档位，自定义值（如 1.37）落在两档之间：滑条停在最近的档位，
     * 文字由 [label] 显示真实值（口径来自用户：不要吸附，也不要藏起来）。
     */
    @JvmStatic
    fun nearestIndex(speed: Float, presets: FloatArray): Int {
        if (presets.isEmpty()) return 0
        val target = clamp(speed)
        var best = 0
        var bestDelta = Float.MAX_VALUE
        for (index in presets.indices) {
            val delta = abs(presets[index] - target)
            if (delta < bestDelta) {
                bestDelta = delta
                best = index
            }
        }
        return best
    }
}