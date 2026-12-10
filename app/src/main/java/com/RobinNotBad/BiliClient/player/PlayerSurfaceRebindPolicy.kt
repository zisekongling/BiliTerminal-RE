package com.RobinNotBad.BiliClient.player

/**
 * 播放器 Surface 重建回调（[PlayerSurfaceBinder.onSurfaceReattached]）时的处置动作。
 */
enum class SurfaceReattachAction {
    /** 仅挂回 Surface（未 prepared / 报错 / 纯音频或听视频 / 已播完）。 */
    ATTACH_ONLY,

    /** 点播正在播放：重挂后 seek 回当前位置强制刷新关键帧。 */
    SEEK_CURRENT,

    /** 点播处于暂停态：重挂后静音短暂出 1 帧再立刻暂停，避免停在黑屏。 */
    REPAINT_PAUSED,

    /** 直播流重挂 Surface：直接重建并重连最新直播流。 */
    RECONNECT_LIVE
}

/**
 * 播放页回到前台（[android.app.Activity.onResume]）时的恢复策略。
 */
enum class ForegroundResumeAction {
    /** 无需额外动作。 */
    NONE,

    /** 直播流退后台后需要重连最新流。 */
    RECONNECT_LIVE,

    /** 点播处于暂停态且使用了 TextureView（未触发 Surface 重建回调），回前台补绘一帧。 */
    REPAINT_PAUSED
}

/**
 * 播放器 Surface 重建、暂停态出帧与直播后台恢复的纯策略（可 JVM 单测）。
 *
 * <h3>要解决的两个真机问题</h3>
 * 1. **视频暂停后退后台重进黑屏**：`SurfaceView` 退后台会销毁 Surface 并调用 `setDisplay(null)`，
 *    `TextureView` 销毁纹理也会解绑；回前台时若仅调用 `seekTo()`，处于暂停态（`is->paused == 1`）
 *    的 IJK 内核会跳过 `video_refresh()` 的渲染分支，直到用户点播放才会出画。因此暂停态重挂后
 *    需要短暂静音 `seekTo` + `start()` 拿到首个渲染帧（或兜底延时）再立刻 `pause()` 并还原音量。
 * 2. **直播退后台黑屏且假缓冲**：直播默认会在 `onPause` 暂停、回前台又不自动重连（旧 UI 还没有
 *    播放键），新 UI 点恢复时旧代码又因 `video_all == 0` 触发 `seekTo(0)` 把不可 seek 的直播拖死；
 *    开启后台播放时 MediaCodec 对直播流中途换 Surface 也极易卡在假缓冲。因此直播重挂 Surface
 *    或从后台恢复时直接走重建重连，并在进度持续推进时兜底收掉漏发结束回调的缓冲浮层。
 */
object PlayerSurfaceRebindPolicy {

    /** 暂停态重绘出帧的硬超时（毫秒）：覆盖慢网 / 长 GOP / 软解 accurate-seek 的兜底上限。 */
    const val PAUSED_REPAINT_HARD_TIMEOUT_MS = 4000L

    /** 收到 `VIDEO_SEEK_RENDERING_START` / `VIDEO_RENDERING_START` 后留给 SurfaceFlinger 消费帧的短暂延时（毫秒）。 */
    const val PAUSED_REPAINT_AFTER_RENDER_DELAY_MS = 60L

    /** 收到 `MEDIA_INFO_MEDIA_ACCURATE_SEEK_COMPLETE` 后等待渲染帧的兜底延迟（毫秒）。 */
    const val PAUSED_REPAINT_POST_SEEK_DELAY_MS = 400L

    /** 重建直播播放器时等待旧实例释放的上限（毫秒），防止死 TCP 连接阻塞新流建立。 */
    const val LIVE_RELEASE_WAIT_TIMEOUT_MS = 300L

    /** 直播 `prepareAsync` 超过此时间仍未就绪时触发换线或刷新流地址（毫秒）。 */
    const val LIVE_PREPARE_TIMEOUT_MS = 10_000L

    /** 判定「假缓冲」所需的最少连续位置前进 tick 数。 */
    const val STALE_BUFFERING_MIN_TICKS = 2

    /** 判定「假缓冲」所需的最小位置前进量（毫秒）。 */
    const val STALE_BUFFERING_MIN_ADVANCE_MS = 300

    /**
     * Surface 重建并重新挂回播放器后的动作判定。
     */
    @JvmStatic
    fun decideOnSurfaceReattached(
        isPrepared: Boolean,
        isLiveMode: Boolean,
        isAudioOnly: Boolean,
        isPlaying: Boolean,
        playerError: Boolean,
        finishWatching: Boolean
    ): SurfaceReattachAction {
        if (!isPrepared || playerError || isAudioOnly) return SurfaceReattachAction.ATTACH_ONLY
        if (isLiveMode) return SurfaceReattachAction.RECONNECT_LIVE
        if (finishWatching) return SurfaceReattachAction.ATTACH_ONLY
        return if (isPlaying) SurfaceReattachAction.SEEK_CURRENT else SurfaceReattachAction.REPAINT_PAUSED
    }

    /**
     * 播放页 `onResume()` 时的后台恢复策略：
     * - **直播**：只要退过后台（含 TextureView 未销毁纹理的场景）、丢失 Surface、被后台暂停、
     *   处于缓冲中或上次重连被推迟，一律干净重连最新流；
     * - **点播**：`TextureView` 退后台默认不销毁 SurfaceTexture，若暂停中退后台后回来，补绘一帧避免黑帧。
     */
    @JvmStatic
    @JvmOverloads
    fun decideOnResume(
        isPrepared: Boolean,
        isLiveMode: Boolean,
        isAudioOnly: Boolean,
        playerError: Boolean,
        liveWentBackground: Boolean,
        surfaceDetached: Boolean,
        pausedByBackground: Boolean,
        isBuffering: Boolean,
        liveReconnectDeferred: Boolean,
        isPlaying: Boolean = true,
        finishWatching: Boolean = false,
        usesTextureView: Boolean = false,
        vodWentBackgroundWhilePaused: Boolean = false
    ): ForegroundResumeAction {
        if (isAudioOnly || playerError) return ForegroundResumeAction.NONE
        if (isLiveMode) {
            if (liveReconnectDeferred) return ForegroundResumeAction.RECONNECT_LIVE
            if (!isPrepared) return ForegroundResumeAction.NONE
            return if (liveWentBackground || surfaceDetached || pausedByBackground || isBuffering) {
                ForegroundResumeAction.RECONNECT_LIVE
            } else {
                ForegroundResumeAction.NONE
            }
        }
        if (isPrepared && !finishWatching && !isPlaying && usesTextureView &&
            !surfaceDetached && vodWentBackgroundWhilePaused
        ) {
            return ForegroundResumeAction.REPAINT_PAUSED
        }
        return ForegroundResumeAction.NONE
    }

    /**
     * 钳制暂停态重绘的 seek 目标位置，防止贴近片尾时短暂 `start()` 误触发 EOF。
     */
    @JvmStatic
    fun clampPausedRepaintPositionMs(currentPositionMs: Long, durationMs: Long): Long {
        val pos = currentPositionMs.coerceAtLeast(0L)
        if (durationMs <= 0L) return pos
        val maxPos = (durationMs - 500L).coerceAtLeast(0L)
        return pos.coerceAtMost(maxPos)
    }

    /**
     * 兜底清理「假缓冲」：IJK 偶发漏发 `MEDIA_INFO_BUFFERING_END`，
     * 若在显示缓冲期间进度持续推进达到阈值，应认为已经恢复出画/出声并收起缓冲层。
     */
    @JvmStatic
    fun shouldClearStaleBuffering(
        isBuffering: Boolean,
        currentPosMs: Int,
        bufferingStartPosMs: Int,
        advanceTicks: Int
    ): Boolean {
        if (!isBuffering) return false
        if (advanceTicks < STALE_BUFFERING_MIN_TICKS) return false
        return (currentPosMs - bufferingStartPosMs) >= STALE_BUFFERING_MIN_ADVANCE_MS
    }

    /**
     * 点击播放键恢复时是否需要从头重播：直播没有总时长（`durationMs == 0`），绝不允许走 `seekTo(0)`。
     */
    @JvmStatic
    fun shouldReplayFromStartOnResume(
        isLiveMode: Boolean,
        currentPosMs: Int,
        durationMs: Int
    ): Boolean {
        if (isLiveMode) return false
        if (durationMs <= 0) return false
        return currentPosMs >= durationMs - 250
    }
}
