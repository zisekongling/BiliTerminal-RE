package com.RobinNotBad.BiliClient.player

/**
 * 播放中「画面冻结，但进度条还在走」的判据（反馈 #889）。
 *
 * 背景：DASH 双轨 / 兼容 HLS 下 IJK 以音频为主时钟。视频轨提前结束或断流时，音频继续播放，
 * `currentPosition` 继续增长，进度条照走而画面停在最后一帧。既有的位置停滞看门狗只看
 * 「位置是否前进」，起播缺帧守卫又只在首帧前生效，两种都覆盖不到这种中途冻结。
 *
 * 纹理路径需先观测到真实连续的呈现更新；表面路径仅保留支持输出 FPS 明确掉零内核的兼容判据。
 * 此后在可播放窗口内、位置仍在前进的前提下，连续 [FREEZE_TIMEOUT_MS] 没有输出帧就认为
 * 画面冻结。每次冻结只重建一次，带冷却，连续 [MAX_REBUILDS] 次后交回用户手动重试。
 */
class VideoFreezeDetector {
    enum class Action { NONE, REBUILD, GIVE_UP }

    /** 是否见过真实输出帧；没见过说明当前内核/设备不报这项指标，看门狗不布防。 */
    private var sawOutputFrames = false
    private var previousTextureSerial = -1L
    private var previousTextureSampleMs = -1L
    private var consecutiveUpdates = 0
    private var content: Content? = null

    /** 画质、CDN、签名地址及播放器实例都不是新内容。仅在准备时取一次，不进入逐帧路径。 */
    data class Content(val aid: Long, val cid: Long, val epid: Long, val page: Int,
                       val localDir: String?)

    fun onPrepare(item: Content) {
        if (content != item) {
            content = item
            onNewSource()
        } else {
            onPlayerReplaced()
        }
    }

    fun onPlayerReplaced() {
        suspend()
        sawOutputFrames = false
        lastPositionMs = Int.MIN_VALUE
    }

    /** TextureView 的实际缓冲区更新序号；不读取可能永远停在最后一帧的 IJK FPS。 */
    fun onTextureSample(eligible: Boolean, positionMs: Int, serial: Long, nowMs: Long): Action {
        if (!eligible || serial < 0L) {
            suspend()
            lastPositionMs = positionMs
            return Action.NONE
        }
        val previous = previousTextureSerial
        val gap = nowMs - previousTextureSampleMs
        previousTextureSerial = serial
        previousTextureSampleMs = nowMs
        // 主线程长时间没得到采样机会，不能把这段空白当成连续冻结。
        if (previous < 0 || serial < previous || gap !in 1L..1_000L) {
            consecutiveUpdates = 0
            clearWindow()
            sawOutputFrames = false
            healthySinceMs = 0L
            lastPositionMs = positionMs
            return Action.NONE
        }
        // 老 ROM 不回调、只刷首帧或稀疏静帧源均不布防；需要三个连续采样窗口有新呈现。
        if (!sawOutputFrames) {
            consecutiveUpdates = if (serial != previous) consecutiveUpdates + 1 else 0
            if (consecutiveUpdates < 3) {
                lastPositionMs = positionMs
                return Action.NONE
            }
        }
        return observe(true, positionMs, serial != previous, nowMs)
    }

    /** 本轮「位置在走、画面没出」的起始时刻与位置；0 表示还没开始计。 */
    private var frozenSinceMs = 0L
    private var frozenAtPositionMs = 0
    private var lastPositionMs = Int.MIN_VALUE
    /** 连续看到输出帧的起始时刻，用于恢复预算。 */
    private var healthySinceMs = 0L
    private var lastEvidenceMs = -1L
    private var lastAdvanceMs = -1L
    private var legacyFps = Float.NaN
    private var previousLegacySampleMs = -1L
    private var cooldownUntilMs = 0L
    private var rebuilds = 0
    private var gaveUp = false

    /** 只读：本轮已经因画面冻结重建过几次（日志/调试用）。 */
    val rebuildCount: Int get() = rebuilds
    val awaitingManualRetry: Boolean get() = gaveUp

    /** 新内容或显式用户重试：重置统计与恢复预算；同一内容换播放器不走这里。 */
    fun onNewSource() {
        onPlayerReplaced()
        cooldownUntilMs = 0L
        rebuilds = 0
        gaveUp = false
    }

    /** 暂停、缓冲、拖动、切后台、收尾等不可判定的时段：清统计窗，保留「出过帧」与恢复预算。 */
    fun suspend() {
        previousTextureSerial = -1L
        previousLegacySampleMs = -1L
        legacyFps = Float.NaN
        lastEvidenceMs = -1L
        lastAdvanceMs = -1L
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
        // SurfaceView 没有公开的呈现序号；保持原有明确 FPS 掉零的兼容判据，
        // 不把不变的正 FPS、NaN 或负数猜作视频卡死。
        if (!outputFps.isFinite() || outputFps < 0f) {
            onPlayerReplaced()
            return Action.NONE
        }
        if (previousLegacySampleMs >= 0 && nowMs - previousLegacySampleMs !in 1L..1_000L) suspend()
        val updated = legacyFps.isFinite() && legacyFps != outputFps && outputFps > 0f
        legacyFps = outputFps
        previousLegacySampleMs = nowMs
        return observe(eligible, positionMs, outputFps > 0f, nowMs, renewed = updated)
    }

    private fun observe(eligible: Boolean, positionMs: Int, freshFrame: Boolean, nowMs: Long,
                        renewed: Boolean = freshFrame): Action {
        if (!eligible) {
            suspend()
            lastPositionMs = positionMs
            return Action.NONE
        }
        val backwards = lastPositionMs != Int.MIN_VALUE && positionMs < lastPositionMs
        val advancing = lastPositionMs != Int.MIN_VALUE && positionMs > lastPositionMs
        if (advancing) lastAdvanceMs = nowMs
        lastPositionMs = positionMs
        if (backwards) {
            suspend()
            return Action.NONE
        }

        if (freshFrame) {
            sawOutputFrames = true
            clearWindow()
            // 只有能够证明值刚被更新的证据才归还预算。SurfaceView 的正 FPS
            // 可以在最后一帧永久卡住；它既不是停帧证据，也不是持续健康证据。
            if (renewed) {
                if (healthySinceMs == 0L || nowMs - lastEvidenceMs > PROGRESS_GRACE_MS) healthySinceMs = nowMs
                lastEvidenceMs = nowMs
            }
            if (renewed && nowMs - healthySinceMs >= HEALTHY_RESET_MS) {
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
        // 短暂前进后停住由位置看门狗负责，不能累计静止时间或把回拖算入下一次。
        // 低端内核的位置有时以整秒跳变：允许中间数拍相等，但不能用停滞时间触发。
        if (!advancing) {
            if (lastAdvanceMs < 0 || nowMs - lastAdvanceMs > PROGRESS_GRACE_MS) clearWindow()
            return Action.NONE
        }
        if (frozenSinceMs == 0L) {
            // 首拍只记起点；位置没动也不算冻结（位置停滞有独立看门狗）。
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
        private const val PROGRESS_GRACE_MS = 1_500L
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
