package com.RobinNotBad.BiliClient.util.view

/** 圆角不是一条横贯屏幕的遮挡：保留实际物理上沿和用户边距，只让两个边缘标签进弧。 */
internal object RoundedHeaderPolicy {
    fun topInset(p: ScreenProfile, pad: RoundInsets.PaddingPercents): Int =
        maxOf(p.top, p.height * pad.top.coerceIn(0, 30) / 100)

    data class Edges(val start: Int, val end: Int, val down: Int)

    /** 居中栏若必须下沉 dy，就补至能提供该半高的最小高度；保留用户设的下界。 */
    data class Centered(val edges: Edges, val minimumHeight: Int)

    /**
     * 先回到未加高的栏算一次，避免在下一轮看到可用宽度足够后又缩回原高，来回跳。
     * 两条文字可能不同高；奇偶像素的半高差要分别算，不能统一四舍五入。
     */
    fun centered(
        profile: ScreenProfile, floor: ScreenProfile.Horizontal, left: Int, right: Int,
        titleTop: Int, titleHeight: Int, clockTop: Int, clockHeight: Int,
        baseStart: Int, baseEnd: Int, rtl: Boolean, minimumTextWidth: Int,
        actualHeight: Int, naturalHeight: Int, baseMinimumHeight: Int
    ): Centered {
        val baseline = maxOf(naturalHeight, baseMinimumHeight).coerceAtMost(actualHeight)
        fun shift(height: Int) =
            ((actualHeight - height) / 2 - (baseline - height) / 2).coerceAtLeast(0)
        val e = edges(profile, floor, left, right,
            titleTop - shift(titleHeight), titleHeight, clockTop - shift(clockHeight), clockHeight,
            baseStart, baseEnd, rtl, minimumTextWidth)
        return Centered(e, if (e.down == 0) baseMinimumHeight else maxOf(baseMinimumHeight, baseline + 2 * e.down))
    }

    /** 依据两标签各自的实际纵向范围求 start/end margin，不重复叠加父容器或系统已有的侧距。 */
    fun edges(
        profile: ScreenProfile, floor: ScreenProfile.Horizontal, left: Int, right: Int,
        titleTop: Int, titleHeight: Int, clockTop: Int, clockHeight: Int,
        baseStart: Int, baseEnd: Int, rtl: Boolean, minimumTextWidth: Int
    ): Edges {
        fun at(dy: Int): Edges {
            val t = profile.band(titleTop + dy, titleTop + dy + titleHeight)
            val c = profile.band(clockTop + dy, clockTop + dy + clockHeight)
            fun l(x: Int) = maxOf(x, floor.left) - left
            fun r(x: Int) = right - (profile.width - maxOf(x, floor.right))
            return Edges(maxOf(baseStart, if (rtl) r(t.right) else l(t.left)),
                maxOf(baseEnd, if (rtl) l(c.left) else r(c.right)), dy)
        }
        val initial = at(0)
        fun width(e: Edges) = right - left - e.start - e.end
        if (width(initial) >= minimumTextWidth) return initial
        // 两个很大的上圆角可能在最上缘几乎相接。只在放不下时微降标签，
        // 二分找够用的最小偏移；无需全页承担内接矩形的固定空白。
        var hi = (profile.top + minOf(maxOf(profile.radii[0], profile.radii[1]), profile.h / 2) -
            minOf(titleTop, clockTop)).coerceAtLeast(0)
        val target = minOf(minimumTextWidth, width(at(hi)))
        if (hi == 0 || width(initial) >= target) return initial
        var lo = 1
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (width(at(mid)) >= target) hi = mid else lo = mid + 1
        }
        return at(lo)
    }
}
