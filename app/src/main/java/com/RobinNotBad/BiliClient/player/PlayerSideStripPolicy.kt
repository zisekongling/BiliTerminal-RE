package com.RobinNotBad.BiliClient.player

/** 左右两侧「更多」共用两列按钮之间的空间，短列表仍由布局按内容收缩。 */
object PlayerSideStripPolicy {
    fun maxStripWidthPx(
        containerWidthPx: Int,
        leftOccupiedPx: Int,
        rightOccupiedPx: Int,
        bothOpen: Boolean,
        gapPx: Int = 0,
    ): Int {
        val afterLeft = (containerWidthPx.coerceAtLeast(0) - leftOccupiedPx.coerceAtLeast(0)).coerceAtLeast(0)
        val available = (afterLeft - rightOccupiedPx.coerceAtLeast(0)).coerceAtLeast(0)
        val usable = (available - gapPx.coerceAtLeast(0)).coerceAtLeast(0)
        return if (bothOpen) usable / 2 else usable
    }
}
