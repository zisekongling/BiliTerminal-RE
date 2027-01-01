package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.player.PlayerState
import kotlinx.coroutines.delay

/** 单页、主线程独占。准备和播放共享恢复预算，换源不能借机重置次数。 */
internal class ShortVideoWatchdog {
    private var lastPosition = -1L
    private var advancedAt = 0L
    private var movingSince = -1L
    private var retries = 0
    private var lastRetry: Long? = null

    fun resetBaseline() {
        lastPosition = -1
        movingSince = -1
    }

    fun reset() {
        resetBaseline()
        retries = 0
        lastRetry = null
    }

    fun reserve(now: Long): Boolean {
        if (retries >= 2 || lastRetry?.let { now - it < 8_000L } == true) return false
        retries++
        lastRetry = now
        resetBaseline()
        return true
    }

    // 缓冲时可能没有播放标记，但仍在等待进度，不能每次采样都重置计时。
    fun samplePosition(state: PlayerState): Long? =
        if (state.isPlaying || state.isBuffering) state.currentPosition else null

    // null 表示暂停监测（例如正在拖动）。即使播放器状态完全静止也按时采样。
    suspend fun awaitStall(
        now: () -> Long,
        position: () -> Long?,
        weak: () -> Boolean,
        waitTick: suspend () -> Unit = { delay(500L) }
    ): Long {
        resetBaseline()
        while (true) {
            val pos = position()
            val time = now()
            if (pos == null) {
                resetBaseline()
            } else if (lastPosition < 0 || pos < lastPosition || pos - lastPosition > 200L) {
                if (lastPosition < 0 || pos < lastPosition || time - advancedAt > 2_000L) {
                    movingSince = time
                } else if (time - movingSince >= 5_000L) {
                    retries = 0
                }
                lastPosition = pos
                advancedAt = time
            } else if (time - advancedAt >= 12_000L && (!weak() || time - advancedAt >= 25_000L)) {
                return pos
            }
            waitTick()
        }
    }
}
