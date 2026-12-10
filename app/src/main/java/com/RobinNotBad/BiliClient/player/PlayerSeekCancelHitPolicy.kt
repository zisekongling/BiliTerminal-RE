package com.RobinNotBad.BiliClient.player

/**
 * 横划调进度时底部「取消」胶囊（反馈 #449）的命中判定（纯函数，有单测）。
 *
 * 为什么单独抽出来：胶囊的可见矩形来自 `View.getGlobalVisibleRect`，那是**窗口坐标**；
 * 而 `MotionEvent.rawX/rawY` 是**屏幕坐标**。两者只有在「窗口左上角正好在屏幕 (0,0)」时才相等——
 * 状态栏没被全屏吃掉、挖孔/刘海屏窗口被下移、悬浮窗或分屏的设备上差一个固定偏移，
 * 于是手指压在胶囊上不触发、离开胶囊反而取消。这里统一把触摸点减掉窗口原点再比。
 *
 * 仓库既有的命中判定也是同一口径：`ui/appearance/SegmentedBarStyle.indexAtX` 用
 * `event.rawX` 比各格的 `getLocationOnScreen`（见 docs/review/fix-progress.md 拖动切换一节）。
 *
 * 不用 `android.graphics.Rect` 作参数是为了能在纯 JVM 单测里构造：这里只比四个整数边界。
 */
object PlayerSeekCancelHitPolicy {

    /**
     * 屏幕坐标 ([screenX], [screenY]) 是否落在胶囊的可见矩形内。
     *
     * @param left/top/right/bottom 胶囊的**窗口**坐标矩形（`getGlobalVisibleRect` 的返回值）
     * @param windowOriginX/windowOriginY 窗口左上角在屏幕上的位置（`decorView.getLocationOnScreen`）
     *
     * 右/下边界取开区间：可见区域是 [left, right) × [top, bottom)，
     * 这样命中范围与画出来的像素严格一致，不会多出一像素的「看不见却能点」。
     */
    fun contains(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        windowOriginX: Int,
        windowOriginY: Int,
        screenX: Float,
        screenY: Float
    ): Boolean {
        // 胶囊刚 VISIBLE、还没走布局时宽高都是 0：当作没命中，别把「屏幕左上角」当成胶囊
        if (right <= left || bottom <= top) return false
        val x = screenX - windowOriginX
        val y = screenY - windowOriginY
        return x >= left && x < right && y >= top && y < bottom
    }
}
