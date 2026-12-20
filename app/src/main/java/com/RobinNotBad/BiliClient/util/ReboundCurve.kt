package com.RobinNotBad.BiliClient.util

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 非线性回弹的纯数学部分（不依赖 Android，JVM 单测见 `ReboundCurveTest`）。
 *
 * 「非线性」指进度不是匀速直线，而是有阻尼的弹簧：先冲过终点，再衰减着*回*到终点。
 * 对应实际观感就是按下的按钮松开时略微弹过头、再收回来。
 */
object ReboundCurve {

    /**
     * 有阻尼弹簧的阶跃响应，返回 0~1 之间（过冲时会 >1）的进度。
     *
     * @param fraction 归一化时间 0..1（0 返回 0，1 强制收敛到 1）
     * @param damping 阻尼比，[0.05, 0.95]；越小越「弹」
     * @param frequency 归一化角频率，越大来回越快
     */
    @JvmStatic
    fun spring(fraction: Float, damping: Float = 0.35f, frequency: Float = 9f): Float {
        val f = fraction.coerceIn(0f, 1f)
        if (f <= 0f) return 0f
        // 尾段残差很小，但为了动画最终精确落在目标值，这里直接收口。
        if (f >= 1f) return 1f
        val z = damping.coerceIn(0.05f, 0.95f)
        val w = frequency.coerceAtLeast(0.01f)
        val root = sqrt(1f - z * z)
        val wd = w * root
        val decay = exp((-z * w * f).toDouble())
        val oscillate = cos((wd * f).toDouble()) +
            (z / root) * sin((wd * f).toDouble())
        return (1.0 - decay * oscillate).toFloat()
    }

    /**
     * 越界拖动的阻尼位移：手指拖得越远，位移增长得越慢，并且永远不超过 [maxDistance]。
     * 返回值始终非负，方向由调用方根据拖动方向决定。
     */
    @JvmStatic
    fun dampedDrag(distance: Float, maxDistance: Float): Float {
        if (distance <= 0f || maxDistance <= 0f) return 0f
        val x = distance.toDouble() / maxDistance
        return (maxDistance * (1.0 - exp(-x))).toFloat()
    }
}
