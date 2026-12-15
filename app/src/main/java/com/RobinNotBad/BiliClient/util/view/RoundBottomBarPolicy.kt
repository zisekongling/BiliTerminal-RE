package com.RobinNotBad.BiliClient.util.view

/**
 * 圆屏底栏的竖向压缩规则（与 Android View 解耦，便于纯 JVM 单测）。
 *
 * 列表操作条的 `minHeight` 是给方屏保留触控热区用的；宽屏档（≥200dp）会把它抬到 48dp。
 * 但圆屏的底栏本身已经被弧线收窄，文字居中时这 48dp 里上下各有十几 dp 的空白，视觉上
 * 就是一条「虚高」的底栏。圆屏下只压缩 **高度为 wrap_content 的按钮**：去掉额外的最小
 * 高度，让按钮回到「文字行高 + 原有上下 padding」的自然高度；固定高度的自定义条不动。
 */
object RoundBottomBarPolicy {
    /**
     * 圆屏下按钮实际应使用的最小高度（px）。
     *
     * @param minHeightPx 当前解析出的 `minHeight`（已含资源分档换算）
     * @param wrapContent 按钮高度是否是 `wrap_content`
     * @return 圆屏压缩后的 `minHeight`；非 wrap_content 原样返回，避免把固定高度的条压扁
     */
    fun compactedMinHeightPx(minHeightPx: Int, wrapContent: Boolean): Int {
        if (!wrapContent || minHeightPx <= 0) return minHeightPx
        return 0
    }
}
