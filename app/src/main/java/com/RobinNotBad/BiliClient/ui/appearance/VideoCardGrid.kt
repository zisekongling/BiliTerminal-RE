package com.RobinNotBad.BiliClient.ui.appearance

/**
 * 「还原B站」档推荐页网格卡的列数（26.12.10）。
 *
 * 为什么单独抽一个纯函数：列数决定格子宽度，也就决定封面高度与标题能显示几个字，
 * 是这个样式最容易被调错的一个数。放在这里能进纯 JVM 单测（`VideoCardGridTest`）。
 *
 * 口径（用户拍板）：宽屏两列、手表这类窄屏单列。**上限就是两列**——
 * 三列以上在手表和手机上都会让封面小到看不清，横屏 tablet 上两列已经足够宽。
 */
object VideoCardGrid {
    /**
     * 够放两列的最小屏宽（dp）。
     *
     * 300×300 的手表约 150–200dp、手机竖屏约 360–420dp，所以 360 正好把两类设备分开：
     * 手表单列、手机两列。这个值和 `BaseActivity.landscapeSpanCount()` 的 `widthDp / 220`
     * 不是一个口径（那个是给图片墙算密度的），不要互相替换。
     */
    const val TWO_COLUMN_MIN_DP = 360

    /** 屏宽 → 列数（永远是 1 或 2）。 */
    fun spanCount(widthDp: Int): Int = if (widthDp >= TWO_COLUMN_MIN_DP) 2 else 1
}
