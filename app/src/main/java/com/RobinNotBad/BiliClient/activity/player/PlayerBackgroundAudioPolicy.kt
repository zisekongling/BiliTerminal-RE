package com.RobinNotBad.BiliClient.activity.player

/**
 * 后台播放自动切纯音频 & 主线程进度轮询调度策略（纯逻辑，不碰 Android API，供 JVM 单测覆盖）。
 */
object PlayerBackgroundAudioPolicy {

    const val POLL_STOP = -1L
    const val POLL_FOREGROUND_MS = 250L
    const val POLL_BACKGROUND_MS = 1_000L

    /**
     * 退到后台且走后台保活路径时，是否自动切换到纯音频以省去视频解码功耗。
     * 直播流不做自动切换（重连开销高且部分直播源无纯音频轨）。
     */
    @JvmStatic
    fun shouldSwitchToAudioOnBackground(
        autoAudioEnabled: Boolean,
        keepAliveAction: Boolean,
        isAudioOnly: Boolean,
        isLocalAudioFile: Boolean,
        isLiveMode: Boolean,
        isPrepared: Boolean,
        isPlaying: Boolean
    ): Boolean =
        autoAudioEnabled &&
            keepAliveAction &&
            !isAudioOnly &&
            !isLocalAudioFile &&
            !isLiveMode &&
            isPrepared &&
            isPlaying

    /** 回到前台时，若之前是由后台自动切成的纯音频，则恢复视频模式。 */
    @JvmStatic
    fun shouldRestoreVideoOnForeground(
        switchedByBackground: Boolean,
        isAudioOnly: Boolean,
        isLocalAudioFile: Boolean,
        isLiveMode: Boolean
    ): Boolean =
        switchedByBackground && isAudioOnly && !isLocalAudioFile && !isLiveMode

    /**
     * 决定 `progressChange` 主线程定时器的下一拍间隔：
     * - 未播且未缓冲（暂停/完播/报错停住）：返回 [POLL_STOP]（停掉循环，零唤醒）；
     * - 后台播放：降频到 [POLL_BACKGROUND_MS]（1s，足以覆盖上报/MediaSession/自动跳过）；
     * - 前台播放/缓冲：保持 [POLL_FOREGROUND_MS]（250ms）。
     */
    @JvmStatic
    fun progressPollIntervalMs(inForeground: Boolean, isPlaying: Boolean, isBuffering: Boolean): Long =
        when {
            !isPlaying && !isBuffering -> POLL_STOP
            !inForeground -> POLL_BACKGROUND_MS
            else -> POLL_FOREGROUND_MS
        }
}
