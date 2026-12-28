package com.RobinNotBad.BiliClient.player

/**
 * 左右两侧「更多」组展开条的最大宽度策略。
 *
 * 所有界面风格统一限制：展开条靠近屏幕中线的一侧边缘停在屏幕宽度的二分之一处
 * （计入该侧靠边留白与按钮列宽度），超出部分由横向滚动容器承载；短列表仍由布局按内容收缩。
 * 若对侧按钮列过宽跨过中线，则再收窄到对侧列外并保留 [gapPx] 间隙；双侧同时展开时在中线两侧各留半个间隙。
 */
object PlayerSideStripPolicy {
    fun maxStripWidthPx(
        containerWidthPx: Int,
        occupiedPx: Int,
        oppositeOccupiedPx: Int = 0,
        bothOpen: Boolean = false,
        gapPx: Int = 0,
    ): Int {
        val width = containerWidthPx.coerceAtLeast(0)
        val self = occupiedPx.coerceAtLeast(0)
        val opposite = oppositeOccupiedPx.coerceAtLeast(0)
        val gap = gapPx.coerceAtLeast(0)
        val centerMargin = if (bothOpen) (gap + 1) / 2 else 0
        val toCenter = (width / 2 - self - centerMargin).coerceAtLeast(0)
        val betweenColumns = (width - self - opposite - gap).coerceAtLeast(0)
        return minOf(toCenter, betweenColumns)
    }
}
