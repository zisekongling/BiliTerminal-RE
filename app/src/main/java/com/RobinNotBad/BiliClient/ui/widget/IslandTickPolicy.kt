package com.RobinNotBad.BiliClient.ui.widget

import com.RobinNotBad.BiliClient.util.IslandState
import kotlin.math.abs

/**
 * 顶栏灵动岛的刷新周期与呼吸帧节流策略（纯逻辑，不碰 Android API，供 JVM 单测覆盖）。
 *
 * 目标：在**零观感损失**的前提下避免普通页面每 1 秒做一次 `render() + invalidate()`：
 * - 瞬时事件（5 秒短播）、下载进度、快速轮换（≤5 秒）与充电指示灯闪烁保持 1 秒节拍；
 * - 纯后台播放常驻态（文案与图标静止）放宽到 3 秒；
 * - 基础时间态（仅显示 HH:mm + 电量徽标）对齐下一整分钟边界且上限 15 秒，
 *   保证分钟跳变准时，同时把空转唤醒频率降低约 93%。
 * - 播放图标呼吸动画通过 [shouldDrawBreathFrame] 节流到 ~15fps，砍掉约 75% 无效合成。
 */
object IslandTickPolicy {

    const val FAST_TICK_MS = 1_000L
    const val PLAYING_TICK_MS = 3_000L
    const val IDLE_MAX_TICK_MS = 15_000L

    /** 呼吸动画最小刷新间隔（ms），约 15fps，视觉平滑且大幅减少主线程/SurfaceFlinger 合成。 */
    const val BREATH_MIN_FRAME_INTERVAL_MS = 66L
    const val BREATH_MIN_ALPHA_DELTA = 4

    @JvmStatic
    fun nextTickDelayMs(
        state: IslandState,
        hasBurst: Boolean,
        downloading: Boolean,
        charging: Boolean,
        rotateMs: Long,
        powerSave: Boolean,
        nowWallMs: Long
    ): Long {
        if (hasBurst || downloading ||
            state == IslandState.DOWNLOADING ||
            state == IslandState.UNREAD ||
            state == IslandState.ANNOUNCEMENT
        ) {
            return FAST_TICK_MS
        }
        if (state == IslandState.BATTERY && charging && !powerSave) {
            return FAST_TICK_MS
        }
        if (rotateMs in 1L..5_000L && state == IslandState.PLAYING) {
            return FAST_TICK_MS
        }
        if (state == IslandState.PLAYING) {
            return PLAYING_TICK_MS
        }
        val remainder = ((nowWallMs % 60_000L) + 60_000L) % 60_000L
        val msToNextMinute = if (remainder == 0L) 60_000L else 60_000L - remainder
        return minOf(msToNextMinute, IDLE_MAX_TICK_MS).coerceAtLeast(FAST_TICK_MS)
    }

    @JvmStatic
    fun shouldDrawBreathFrame(
        nowUptimeMs: Long,
        lastDrawUptimeMs: Long,
        nextAlpha: Int,
        lastAlpha: Int
    ): Boolean {
        if (lastDrawUptimeMs < 0L) return true
        if (nowUptimeMs - lastDrawUptimeMs < BREATH_MIN_FRAME_INTERVAL_MS) return false
        return abs(nextAlpha - lastAlpha) >= BREATH_MIN_ALPHA_DELTA
    }
}
