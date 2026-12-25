package com.RobinNotBad.BiliClient.util.view

import kotlin.math.abs
import kotlin.math.sqrt

/** 圆 / 椭圆的鱼眼投影；坐标统一为校准显示器上的物理像素，不含窗口假原点。 */
internal object FisheyeGeometry {
    fun round(p: ScreenProfile?) =
        p?.shape == ScreenProfile.Shape.CIRCLE || p?.shape == ScreenProfile.Shape.ELLIPSE

    private const val EDGE = .8f

    /** 中部完整显示；接近边缘时平滑减缓缩放，让卡片保持可辨认的大小滑出屏幕。 */
    fun scale(p: ScreenProfile, x: Int, y: Int, w: Int, h: Int): Float {
        val fit = fittedScale(p, x, y, w, h)
        if (fit >= .9f) return fit
        // 在 0.7 到 0.9 之间用二次曲线连接水平段和原曲线，两端斜率连续。
        val t = ((fit - .7f) / .2f).coerceAtLeast(0f)
        return EDGE + .1f * t * t
    }

    /** 最远角满足 (x+s*u)^2+(y+s*v)^2=1 时，整行恰好内接椭圆。 */
    fun fittedScale(p: ScreenProfile, x: Int, y: Int, w: Int, h: Int): Float {
        if (!round(p) || w <= 0 || h <= 0 || p.w <= 0 || p.h <= 0) return 1f
        val cx = abs((2.0 * (x - p.left) + w) / p.w - 1)
        val cy = abs((2.0 * (y - p.top) + h) / p.h - 1)
        val u = w.toDouble() / p.w
        val v = h.toDouble() / p.h
        val a = u*u + v*v
        val b = cx*u + cy*v
        val room = 1 - cx*cx - cy*cy
        if (room <= 0.0) return 0f
        return (room / (sqrt(b*b + a*room) + b)).coerceAtMost(1.0).toFloat()
    }

    /** 仅对有界且独立滚动的列表放首尾余量，排除被外层滚动的内容型列表。 */
    fun boundedViewport(wrapContentHeight: Boolean, insideVerticalScroller: Boolean) =
        !wrapContentHeight && !insideVerticalScroller

    /**
     * 长评论、高卡或大字体不整体缩小；同一行的真实附着期间只有「晋升」没有反向切换。
     * 例如 466px 全宽的 16:9 图片高 262，改为 330px 后高 186：
     * 不能根据 186 又退回全宽。否则宽和高会轮番改变并持续请求布局。
     * freshMeasure 是这一轮宽度已经由装饰实际测量的证据（而非回收行原来的高度）。
     */
    fun stableReading(
        rowHeight: Int, screenHeight: Int, fontScale: Float,
        alreadyStable: Boolean = false, freshMeasure: Boolean = true
    ) = alreadyStable || fontScale >= 1.3f ||
        freshMeasure && rowHeight > 0 && rowHeight >= screenHeight * .5f

    /** 八成直径的弦距顶端两成屏高。已有顶栏和内边距占用的空间不再重复留白。 */
    fun firstInset(p: ScreenProfile, listStart: Int) =
        (p.top + p.h / 5 - listStart).coerceAtLeast(0)

    /** 末项仍可滚到中央，方便阅读和点击。 */
    fun runway(distance: Int, rowHeight: Int): Int = (distance - rowHeight / 2).coerceAtLeast(0)
}
