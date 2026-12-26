package com.RobinNotBad.BiliClient.activity.player

/** 第二次落指到允许单指拖动缩放的时间。0 保留原来的纯距离判据；不计两击之间的间隔。 */
internal class PlayerQuickScaleHold {
    companion object {
        const val DEFAULT = "0"
        val values = listOf(DEFAULT, "100", "200", "300", "500", "750", "1000")
        fun millis(stored: String): Int = if (stored in values) stored.toInt() else 0
    }
    enum class Decision { WAIT, PASS, REJECT }

    private var deadline: Long? = null
    private var startX = 0f
    private var startY = 0f

    fun begin(time: Long, x: Float, y: Float, ms: Int) {
        deadline = if (ms > 0) time + ms else null
        startX = x
        startY = y
    }

    fun reset() { deadline = null }

    fun move(time: Long, x: Float, y: Float, slop: Int): Decision {
        val end = deadline ?: return Decision.PASS
        if (time >= end) {
            reset()
            return Decision.PASS
        }
        val dx = x - startX
        val dy = y - startY
        if (dx * dx + dy * dy > slop.toFloat() * slop) {
            reset()
            return Decision.REJECT
        }
        return Decision.WAIT
    }
}
