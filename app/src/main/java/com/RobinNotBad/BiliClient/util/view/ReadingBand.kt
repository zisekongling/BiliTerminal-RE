package com.RobinNotBad.BiliClient.util.view

/** 阅读视口的横向安全边界，坐标单位是物理屏幕像素。 */
internal object ReadingBand {
    /** 只有已判定为圆屏的阅读页才调用；从当前显示尺寸起步，绝不复用旧档的偏移或圆角。 */
    fun physicalContour(display: ScreenProfile): ScreenProfile? =
        ScreenProfile(display.width, display.height, display.rotation,
            if (display.width == display.height) ScreenProfile.Shape.CIRCLE else ScreenProfile.Shape.ELLIPSE
        ).takeIf { it.valid() }

    /**
     * A document wraps once to the visible scrolling viewport; rows get just the part of
     * their vertical band currently on screen. Never pass offscreen content ends to band().
     * The window/parent may already be inset: return local, not screen-relative margins.
     */
    fun local(
        p: ScreenProfile, safe: RoundInsets.Insets, floor: ScreenProfile.Horizontal,
        viewportTop: Int, viewportBottom: Int, itemTop: Int, itemBottom: Int,
        hostLeft: Int, hostRight: Int
    ): ScreenProfile.Horizontal? {
        val top = maxOf(viewportTop, itemTop, safe.top)
        val bottom = minOf(viewportBottom, itemBottom, p.height - safe.bottom)
        if (top >= bottom || hostLeft >= hostRight) return null
        val band = p.band(top, bottom)
        val left = (maxOf(band.left, floor.left) - hostLeft).coerceAtLeast(0)
        val right = (hostRight - (p.width - maxOf(band.right, floor.right))).coerceAtLeast(0)
        if (left + right >= hostRight - hostLeft) return null
        return ScreenProfile.Horizontal(left, right)
    }
}
