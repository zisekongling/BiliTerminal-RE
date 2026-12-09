package com.RobinNotBad.BiliClient.player

/**
 * IjkMediaPlayer 缓冲上限策略（纯逻辑，不碰 Android API，供 JVM 单测覆盖）。
 *
 * 按省电模式 / 设备性能档动态收紧 `max-buffer-size`，避免低配手表无谓预读浪费射频功耗和内存。
 */
object PlayerBufferPolicy {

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
