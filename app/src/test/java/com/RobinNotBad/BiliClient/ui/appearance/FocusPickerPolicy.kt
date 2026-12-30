package com.RobinNotBad.BiliClient.ui.appearance

/**
 * 仅供旧输入回归测试对照的历史计算，取自 a430f02d1 的 FocusPickerPolicy.step。
 * 12.14 菜单不使用步进；不要移到主源集，也不要套用后来的节流或方向裁剪。
 */
internal object FocusPickerPolicy {
    fun step(index: Int, direction: Int, count: Int): Int {
        if (count <= 0) return -1
        val base = index.coerceIn(0, count - 1)
        return (base + direction).coerceIn(0, count - 1)
    }
}
