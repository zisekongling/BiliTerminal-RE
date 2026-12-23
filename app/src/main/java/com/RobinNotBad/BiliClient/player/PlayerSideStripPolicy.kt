package com.RobinNotBad.BiliClient.player

/**
 * 左右两侧「更多」组展开条的最大宽度策略。
 *
 * 所有界面风格统一限制：展开条靠近屏幕中线的一侧边缘停在屏幕宽度的二分之一处
 * （计入该侧靠边外边距、内边距与「更多」按钮所在列的宽度），超出部分由横向滚动容器承载。
 */
object PlayerSideStripPolicy {
    /**
     * 计算单侧展开条允许的最大宽度（px）。
     *
     * @param containerWidthPx 播放器根容器宽度（含圆屏留边与软件旋屏后的逻辑宽度）。
     * @param occupiedPx 该侧展开条外侧已被占用的总宽度（靠边外边距 + 内边距 + 列宽 + 展开条自身外边距）。
     * @return 最大宽度（px），不小于 0。
     */
    fun maxStripWidthPx(containerWidthPx: Int, occupiedPx: Int): Int {
        if (containerWidthPx <= 0) return 0
        val half = containerWidthPx / 2
        return (half - occupiedPx.coerceAtLeast(0)).coerceAtLeast(0)
    }
}
