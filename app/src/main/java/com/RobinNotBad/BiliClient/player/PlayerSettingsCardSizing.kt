package com.RobinNotBad.BiliClient.player

import kotlin.math.roundToInt

/** 播放器界面编辑卡片的限高。输入只取实际布局测量得到的可用像素（已扣顶栏、系统栏、边距）。 */
object PlayerSettingsCardSizing {
    fun maxHeightPx(availablePx: Int, density: Float, fontScale: Float): Int {
        if (availablePx <= 0) return 0
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: 1f
        val safeScale = fontScale.takeIf { it.isFinite() && it > 0f } ?: 1f
        // 常规窗口只取可用高度约 2/3。紧凑屏优先让标题、提示和首条真正可点的成员有空间；
        // 大字号也适当提高目标高度，而不是缩字体或缩按钮的命中区。
        val comfortableDp = 168f + 40f * (safeScale.coerceIn(1f, 2f) - 1f)
        val preferred = maxOf((availablePx * 0.67f).roundToInt(), (comfortableDp * safeDensity).roundToInt())
        // 始终在顶栏下面保留一小条可点的遮罩；极矮窗口按比例留，不把整张卡挤没。
        // 关闭按钮仍在卡片标题栏，不将遮罩作为唯一的退出手段。
        val reserve = minOf((24f * safeDensity).roundToInt().coerceAtLeast(1), availablePx / 8)
        return minOf(preferred, (240f * safeDensity).roundToInt().coerceAtLeast(1), availablePx - reserve)
    }
}
