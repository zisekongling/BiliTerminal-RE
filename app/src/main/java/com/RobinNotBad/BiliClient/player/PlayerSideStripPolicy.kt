package com.RobinNotBad.BiliClient.player

/**
 * 左右两侧「更多」组展开条的最大宽度策略。
 *
 * 所有界面风格统一限制：单侧展开时，展开条靠近对侧的一端边缘停在自本侧起算屏宽的 70% 处
 * （计入本侧靠边留白与按钮列宽度），超出部分由横向滚动容器承载；短列表仍由布局按内容收缩。
 * 若对侧按钮列过宽跨过该边界，则再收窄到对侧列外并保留 [gapPx] 间隙；
 * 双侧同时展开时各自退回屏幕 50% 中线以内，并在中线两侧各留半个间隙，确保互不重叠。
 */
object PlayerSideStripPolicy {
    /** 单侧展开时，本侧列宽 + 展开条允许占用的最大屏宽百分比。 */
    const val SINGLE_OPEN_MAX_PERCENT = 70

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
        val boundary = if (bothOpen) {
            width / 2 - (gap + 1) / 2
        } else {
            width * SINGLE_OPEN_MAX_PERCENT / 100
        }
        val toBoundary = (boundary - self).coerceAtLeast(0)
        val betweenColumns = (width - self - opposite - gap).coerceAtLeast(0)
        return minOf(toBoundary, betweenColumns)
    }
}
