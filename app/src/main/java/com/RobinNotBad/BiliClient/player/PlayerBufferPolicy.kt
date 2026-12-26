package com.RobinNotBad.BiliClient.player

/**
 * IjkMediaPlayer 缓冲上限策略（纯逻辑，不碰 Android API，供 JVM 单测覆盖）。
 *
 * 原生包队列按设备分档，随包 IJK 的 max-buffer-size 上限为 15 MiB。
 * 在线点播的回环代理另设独立预读窗口，所有设备至少 30 MiB。
 */
object PlayerBufferPolicy {

    /** 低内存设备只提前请求下一条，避免快速滑动时堆积多个解析任务。 */
    fun shortPreloadCount(lowRam: Boolean, lowPerf: Boolean): Int = if (lowRam || lowPerf) 1 else 3

    const val VOD_READ_AHEAD_BYTES = 30 * 1024 * 1024
    const val LONG_VIDEO_POWER_SAVE = 3L * 1024 * 1024
    const val LONG_VIDEO_LOW_PERF = 5L * 1024 * 1024
    const val LONG_VIDEO_MEDIUM_PERF = 8L * 1024 * 1024
    const val LONG_VIDEO_HIGH_PERF = 15L * 1024 * 1024

    const val SHORT_VIDEO_POWER_SAVE = 2L * 1024 * 1024
    const val SHORT_VIDEO_LOW_PERF = 3L * 1024 * 1024
    const val SHORT_VIDEO_MEDIUM_PERF = 5L * 1024 * 1024
    const val SHORT_VIDEO_HIGH_PERF = 8L * 1024 * 1024

    @JvmStatic
    fun maxBufferBytesLongVideo(powerSave: Boolean, lowPerf: Boolean, highPerf: Boolean): Long = when {
        powerSave -> LONG_VIDEO_POWER_SAVE
        lowPerf -> LONG_VIDEO_LOW_PERF
        highPerf -> LONG_VIDEO_HIGH_PERF
        else -> LONG_VIDEO_MEDIUM_PERF
    }

    @JvmStatic
    fun maxBufferBytesShortVideo(powerSave: Boolean, lowPerf: Boolean, highPerf: Boolean): Long = when {
        powerSave -> SHORT_VIDEO_POWER_SAVE
        lowPerf -> SHORT_VIDEO_LOW_PERF
        highPerf -> SHORT_VIDEO_HIGH_PERF
        else -> SHORT_VIDEO_MEDIUM_PERF
    }
}
