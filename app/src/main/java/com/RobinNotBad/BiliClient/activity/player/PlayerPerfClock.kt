package com.RobinNotBad.BiliClient.activity.player

/** 只累计同一播放段内的相邻采样，剔除暂停、定位和长时间收起面板的间隔。 */
internal class PlayerPerfClock {
    data class Interval(val durationMs: Long = 0, val advanceMs: Long = 0, val cpuPct: Float = -1f)

    private var lastTime = 0L
    private var lastPosition = 0L
    private var lastCpu = 0L
    private var lastGroup: String? = null

    fun reset() {
        lastGroup = null
    }

    fun record(now: Long, position: Long, cpu: Long, group: String, live: Boolean): Interval? {
        val elapsed = now - lastTime
        val advance = position - lastPosition
        val continuous = lastGroup == group
        if (continuous && elapsed < 900) return null
        // 有些直播内核始终返回位置零，仍可采集输出帧率。
        if (!live && (position <= 0 || (continuous && advance == 0L))) return null
        val interval = if (continuous && elapsed <= 2000 && (live || advance > 0)) {
            Interval(elapsed, if (live) 0 else advance, (cpu - lastCpu) * 100f / elapsed)
        } else Interval()
        lastTime = now
        lastPosition = position
        lastCpu = cpu
        lastGroup = group
        return interval
    }
}
