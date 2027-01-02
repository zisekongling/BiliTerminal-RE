package com.RobinNotBad.BiliClient.player

/**
 * 播放中「画面冻结，但进度条还在走」的判据（反馈 #889）。
 *
 * 背景：DASH 双轨 / 兼容 HLS 下 IJK 以音频为主时钟。视频轨提前结束或断流时，音频继续播放，
 * `currentPosition` 继续增长，进度条照走而画面停在最后一帧。既有的位置停滞看门狗只看
 * 「位置是否前进」，起播缺帧守卫又只在首帧前生效，两种都覆盖不到这种中途冻结。
 *
 * 判据：**视频输出帧率曾真实大于 0**（旧内核或设备不上报帧率时自动退出，绝不误重建），
 * 此后在可播放窗口内、位置仍在前进的前提下，连续 [FREEZE_TIMEOUT_MS] 没有输出帧就认为
 * 画面冻结。每次冻结只重建一次，带冷却，连续 [MAX_REBUILDS] 次后交回用户手动重试。
 */
class VideoFreezeDetector {
    enum class Action { NONE, REBUILD, GIVE_UP }

    /** 是否见过真实输出帧；没见过说明当前内核/设备不报这项指标，看门狗不布防。 */
    private var sawOutputFrames = false
    /** 本轮「位置在走、画面没出」的起始时刻与位置；0 表示还没开始计。 */
    private var frozenSinceMs = 0L
    private var frozenAtPositionMs = 0
    private var lastPositionMs = Int.MIN_VALUE
    /** 连续看到输出帧的起始时刻，用于恢复预算。 */
    private var healthySinceMs = 0L
    private var cooldownUntilMs = 0L
    private var rebuilds = 0
    private var gaveUp = false

    /** 只读：本轮已经因画面冻结重建过几次（日志/调试用）。 */
    val rebuildCount: Int get() = rebuilds

    /** 新建播放器或换源：首帧标记、统计窗与恢复预算全部重来。 */
    fun onNewSource() {
        sawOutputFrames = false
        clearWindow()
        lastPositionMs = Int.MIN_VALUE
        healthySinceMs = 0L
        cooldownUntilMs = 0L
        rebuilds = 0
        gaveUp = false
    }

    /** 暂停、缓冲、拖动、切后台、收尾等不可判定的时段：清统计窗，保留「出过帧」与恢复预算。 */
    fun suspend() {
        clearWindow()
        healthySinceMs = 0L
    }

    private fun clearWindow() {
        frozenSinceMs = 0L
        frozenAtPositionMs = 0
    }

    /**
     * 每拍（250ms）调用一次。
     *
     * @param eligible 前台、已准备、正在播放，且没有暂停/缓冲/拖动/错误/收尾等用户态
     * @param positionMs 当前媒体位置（`video_now`），用来确认音频时钟确实还在前进
     * @param outputFps  IJK 实际渲染输出帧率（`videoOutputFramesPerSecond`）
     * @param nowMs      `SystemClock.elapsedRealtime()`
     */
    fun onSample(eligible: Boolean, positionMs: Int, outputFps: Float, nowMs: Long): Action {
        if (!eligible) {
            suspend()
            lastPositionMs = positionMs
            return Action.NONE
        }
        val advancing = lastPositionMs != Int.MIN_VALUE && positionMs > lastPositionMs
        lastPositionMs = positionMs

        if (outputFps > 0f && outputFps.isFinite()) {
            sawOutputFrames = true
            clearWindow()
            if (healthySinceMs == 0L) {
                healthySinceMs = nowMs
            } else if (nowMs - healthySinceMs >= HEALTHY_RESET_MS) {
                // 确实稳定出帧了一段时间，把之前的恢复次数还回去，避免长视频后半段无力自愈。
                rebuilds = 0
                gaveUp = false
            }
            return Action.NONE
        }
        healthySinceMs = 0L
        if (!sawOutputFrames) return Action.NONE
        if (nowMs < cooldownUntilMs) {
            clearWindow()
            return Action.NONE
        }
        if (frozenSinceMs == 0L) {
            // 首拍只记起点；位置没动也不算冻结（位置停滞有独立看门狗）。
            if (!advancing) return Action.NONE
            frozenSinceMs = nowMs
            frozenAtPositionMs = positionMs
            return Action.NONE
        }
        if (nowMs - frozenSinceMs < FREEZE_TIMEOUT_MS) return Action.NONE
        if (positionMs - frozenAtPositionMs < MIN_ADVANCE_MS) return Action.NONE

        clearWindow()
        cooldownUntilMs = nowMs + RETRY_COOLDOWN_MS
        if (gaveUp) return Action.NONE
        if (rebuilds >= MAX_REBUILDS) {
            gaveUp = true
            return Action.GIVE_UP
        }
        rebuilds++
        return Action.REBUILD
    }

    companion object {
        /** 连续无输出帧多久判冻结；要盖住 1 秒级帧率统计的滞后与单次掉帧。 */
        const val FREEZE_TIMEOUT_MS = 4_500L
        /** 冻结窗口内位置至少要前进这么多，才算「音轨在走、画面停了」。 */
        const val MIN_ADVANCE_MS = 800
        /** 连续正常出帧这么久后，归还自动重建预算。 */
        const val HEALTHY_RESET_MS = 15_000L
        /** 一次重建后的冷却，避免重建未完成时重复触发。 */
        const val RETRY_COOLDOWN_MS = 12_000L
        /** 同一轮播放内自动重建上限，超过后提示用户手动重试。 */
        const val MAX_REBUILDS = 2
    }
}
