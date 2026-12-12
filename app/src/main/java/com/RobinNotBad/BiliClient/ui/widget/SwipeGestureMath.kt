package com.RobinNotBad.BiliClient.ui.widget

/**
 * [SwipePageLayout] 的左/右滑位移纯计算（26.12.12）。
 *
 * 抽成不依赖 Android 的文件是为了能进 JVM 单测：左滑方向若写反，表现是「手指往左划、页面往右跑」
 * 或「永远判不出越过阈值」，真机上很难一眼定位，纯函数一测就出来。
 */
object SwipeGestureMath {

    /**
     * 把手指原始横向位移 [rawDx]（ev.x - downX）换算成「朝退出方向的有效位移」（恒为正）。
     * 右滑 [swipeLeft]=false 时就是 rawDx；左滑时取反。
     */
    fun distance(rawDx: Float, swipeLeft: Boolean): Float =
        if (swipeLeft) -rawDx else rawDx

    /**
     * 跟手时页面该平移多少（带符号，直接赋给 translationX）：
     * 右滑为正、左滑为负；反向位移归零不跟手。
     */
    fun translationX(rawDx: Float, swipeLeft: Boolean): Float {
        val d = distance(rawDx, swipeLeft)
        if (d <= 0f) return 0f
        return if (swipeLeft) -d else d
    }

    /** 有效位移为正、且横向是纵向的 2 倍以上才算横滑（与竖列表滚动区分）。 */
    fun isHorizontalSwipe(distance: Float, dy: Float): Boolean =
        distance > 0f && kotlin.math.abs(distance) > kotlin.math.abs(dy) * 2f

    /** 滑出屏幕的终点：右滑 +width，左滑 -width。 */
    fun exitTranslationX(width: Int, swipeLeft: Boolean): Float =
        if (swipeLeft) -width.toFloat() else width.toFloat()
}
