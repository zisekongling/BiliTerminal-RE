package com.RobinNotBad.BiliClient.ui.widget

/** 整个测试共用一个单调时钟起点，掉帧不会把后面的轮次推迟。 */
internal object CrownCapturePlan {
    private val starts = longArrayOf(3000, 7000, 13000)
    private val durations = longArrayOf(1000, 3000, 5000)
    const val END_MS = 18000L

    fun startMs(round: Int): Long = starts[round - 1]
    fun durationMs(round: Int): Long = durations[round - 1]

    /** 采样时间按左闭右开区间判定，准备期及测试外返回 0。 */
    fun roundAt(elapsedMs: Long): Int {
        for (i in starts.indices) {
            if (elapsedMs < starts[i]) return 0
            if (elapsedMs < starts[i] + durations[i]) return i + 1
        }
        return 0
    }

    fun promptRound(elapsedMs: Long): Int = when {
        elapsedMs < startMs(2) - 3000 -> 1
        elapsedMs < startMs(3) - 3000 -> 2
        else -> 3
    }
}
