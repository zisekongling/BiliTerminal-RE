package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.R

/**
 * 弹幕渲染帧率、缓存池大小与省电行数策略（纯逻辑，不碰 Android API，供 JVM 单测直接覆盖）。
 *
 * - 目标帧率：显式指定 60/30/24 时严格尊重用户选择；`"auto"` 时普通/低配手表 30fps、
 *   高性能模式 60fps、省电模式 24fps。
 * - 缓存池上限：避免高内存设备默认分配 `memoryClass / 3` 的大池，低配/省电档控制在 3~4MB。
 * - 行数：只在省电模式下封顶到 6 行，默认/非省电模式绝不改动用户自己的最大行数配置。
 */
object DanmakuRenderPolicy {

    const val MODE_AUTO = "auto"
    const val MODE_60 = "60"
    const val MODE_30 = "30"
    const val MODE_24 = "24"

    const val CACHE_BYTES_POWER_SAVE = 3 * 1024 * 1024
    const val CACHE_BYTES_LOW_PERF = 4 * 1024 * 1024
    const val CACHE_BYTES_MEDIUM_PERF = 8 * 1024 * 1024
    const val CACHE_BYTES_HIGH_PERF = 24 * 1024 * 1024

    const val POWER_SAVE_MAX_LINES = 6

    val storedValues: List<String> = listOf(MODE_AUTO, MODE_60, MODE_30, MODE_24)

    val displayNameRes: List<Int> = listOf(
        R.string.danmaku_fps_auto,
        R.string.danmaku_fps_60,
        R.string.danmaku_fps_30,
        R.string.danmaku_fps_24
    )

    @JvmStatic
    fun resolveTargetFps(storedMode: String?, powerSave: Boolean, highPerf: Boolean): Int =
        when (storedMode) {
            MODE_60 -> 60
            MODE_30 -> 30
            MODE_24 -> 24
            else -> when {
                powerSave -> 24
                highPerf -> 60
                else -> 30
            }
        }

    @JvmStatic
    fun frameIntervalMsForFps(fps: Int): Long {
        val clamped = fps.coerceIn(15, 60)
        return when (clamped) {
            60 -> 16L
            30 -> 33L
            24 -> 41L
            else -> (1000L / clamped).coerceAtLeast(16L)
        }
    }

    @JvmStatic
    fun maxCacheBytes(powerSave: Boolean, lowPerf: Boolean, highPerf: Boolean): Int = when {
        powerSave -> CACHE_BYTES_POWER_SAVE
        lowPerf -> CACHE_BYTES_LOW_PERF
        highPerf -> CACHE_BYTES_HIGH_PERF
        else -> CACHE_BYTES_MEDIUM_PERF
    }

    @JvmStatic
    fun effectiveMaxLines(userMaxLines: Int, powerSave: Boolean): Int =
        if (powerSave) minOf(userMaxLines, POWER_SAVE_MAX_LINES).coerceAtLeast(1) else userMaxLines
}
