package com.RobinNotBad.BiliClient.util.view

/** Geometry for bounded reading viewports. All inputs are in calibrated display pixels. */
internal object ReadingBand {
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
