package com.RobinNotBad.BiliClient.util.view

import kotlin.math.abs

/** 圆 / 椭圆的鱼眼投影；坐标统一为校准显示器上的物理像素，不含窗口假原点。 */
internal object FisheyeGeometry {
    fun round(p: ScreenProfile?) =
        p?.shape == ScreenProfile.Shape.CIRCLE || p?.shape == ScreenProfile.Shape.ELLIPSE

    /** 仅在已开启圆屏布局且无校准时调用，避免把长方形手机当作圆表。 */
    fun fallbackShape(width: Int, height: Int, reported: Boolean): ScreenProfile.Shape? {
        if (width <= 0 || height <= 0) return null
        if (!reported && minOf(width, height) < maxOf(width, height) * .97f) return null
        return if (width == height) ScreenProfile.Shape.CIRCLE else ScreenProfile.Shape.ELLIPSE
    }

    /** 以未变换的行中心为输入，避免上一帧的偏移反馈到下一帧。 */
    fun distance(top: Int, height: Int, center: Float, screenHeight: Int) =
        abs(top + height * .5f - center) * 2f / screenHeight.coerceAtLeast(1)

    private fun ease(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun scale(distance: Float) = 1f - .2f * ease((distance - .2f) / .8f)

    // 变换后行中心比原位置更靠内，越过原屏幕边界后仍应保留一段可见过渡。
    fun opacity(distance: Float) = 1f - ease((distance - .82f) / .55f)

    /** 跨过圆心的行只累计上半部分的压缩量，切换锚点时不跳动。 */
    fun lossAboveCenter(top: Int, height: Int, center: Float, scale: Float) =
        (center - top).coerceIn(0f, height.toFloat()) * (1f - scale)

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
