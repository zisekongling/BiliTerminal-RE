package com.RobinNotBad.BiliClient.activity.message

import kotlin.math.abs

/** 只识别从列表空白处开始并结束的单指轻触；不把行点击、长按或父容器取消的手势当作收起。 */
internal class ComposerBlankTap(private val slop: Int, private val longPressMs: Int) {
    private var downAt: Long? = null
    private var x0 = 0f
    private var y0 = 0f
    fun down(blank: Boolean, x: Float, y: Float, ms: Long) {
        downAt = if (blank) ms else null; x0 = x; y0 = y
    }
    fun move(x: Float, y: Float) {
        if (abs(x - x0) > slop || abs(y - y0) > slop) cancel()
    }
    fun up(blank: Boolean, x: Float, y: Float, ms: Long): Boolean {
        move(x, y)
        val start = downAt
        cancel()
        return start != null && blank && ms - start in 0L until longPressMs.toLong()
    }
    fun cancel() { downAt = null }
}
