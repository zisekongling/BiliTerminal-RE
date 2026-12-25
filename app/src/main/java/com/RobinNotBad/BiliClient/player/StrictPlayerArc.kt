package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.view.RoundInsets
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/** 严格 M3 原生播放器的下弧。所有输入都是物理屏幕像素；不假定圆心在窗口中心。 */
internal data class StrictPlayerArc(val profile: ScreenProfile, val floor: ScreenProfile.Horizontal) {
    private val rx = profile.w / 2.0
    private val ry = profile.h / 2.0
    private val cx = profile.left + rx

    /** 只占下方一段圆弧，给上面的拖动轨和侧栏留高度，不缩按钮。 */
    fun rise(cell: Int, contentWidth: Int = profile.w): Int {
        val half = (contentWidth + 1) / 2
        val center = ceil(cx).toInt()
        return minOf(profile.h / 6, cell * 5 / 4,
            lift(center - half, center + half, profile.height - profile.bottom) + 1)
    }

    /** 用户设置/系统栏已收了底距时用同心椭圆投影，不再把这些距离扣第二次。 */
    private fun localRadius(bottom: Int) = (bottom - (profile.top + ry)).coerceIn(1.0, ry)

    /** 给定最大抬升量，裁出能容纳整格、也不越过用户横向留白的原生横滑视口。 */
    fun viewport(rise: Int, rowTop: Int, bottom: Int, hostLeft: Int, hostRight: Int): IntRange {
        val t = 1 - ((rise - 1) / localRadius(bottom)).coerceIn(0.0, 1.0)
        val half = rx * sqrt(1 - t * t)
        val band = profile.band(rowTop, rowTop)
        // 上边若越过赤道也必须避让；下半屏则由各按钮自己的下边约束。
        val topHalf = rowTop < profile.top + ry
        val l = maxOf(hostLeft, ceil(cx - half).toInt(), floor.left, if (topHalf) band.left else 0)
        val r = minOf(hostRight, floor(cx + half).toInt(), profile.width - floor.right,
            if (topHalf) profile.width - band.right else profile.width)
        return l until r
    }

    /** 以最远的可见角而非按钮中心算弧高，整块矩形含最外侧像素才真的可见。 */
    fun lift(left: Int, right: Int, bottom: Int): Int {
        val t = (maxOf(abs(left - cx), abs(right - cx)) / rx).coerceIn(0.0, 1.0)
        // 正反向浮点换算恰落整数时按 band() 的向内舍入再留 1px。
        return ceil(localRadius(bottom) * (1 - sqrt(1 - t * t))).toInt() + 1
    }

    companion object {
        fun choose(strict: Boolean, nativeSlots: Boolean, transformedWindow: Boolean,
                   calibrated: ScreenProfile?, bandEnabled: Boolean, explicitRound: Boolean?, inferredRound: () -> Boolean,
                   width: Int, height: Int, padding: RoundInsets.PaddingPercents): StrictPlayerArc? {
            // 关圆屏布局时仍保留调用方原有校准留白，但不再重排原生按钮。
            if (!strict || !nativeSlots || transformedWindow || explicitRound == false ||
                width <= 0 || height <= 0) return null
            val profile = calibrated ?: if (explicitRound == true || inferredRound())
                ScreenProfile(width, height, 0, ScreenProfile.Shape.ELLIPSE) else return null
            if (calibrated != null && !bandEnabled) return null
            if (profile.shape != ScreenProfile.Shape.CIRCLE && profile.shape != ScreenProfile.Shape.ELLIPSE) return null
            return StrictPlayerArc(profile, profile.horizontalFloor(padding))
        }
    }
}
