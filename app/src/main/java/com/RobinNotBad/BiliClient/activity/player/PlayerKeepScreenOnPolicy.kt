package com.RobinNotBad.BiliClient.activity.player

/**
 * 长视频播放页的窗口亮屏策略（纯逻辑，不碰 Android API，供 JVM 单测覆盖）。
 *
 * 只有当播放页处于前台、非纯音频/非本地音频、未播完，且正在播放或缓冲中时，
 * 才保持屏幕常亮；暂停、播完、报错停住、纯音频听视频、退后台全部交还熄屏权。
 */
object PlayerKeepScreenOnPolicy {

    @JvmStatic
    fun shouldKeepScreenOn(
        inForeground: Boolean,
        isPlaying: Boolean,
        isBuffering: Boolean,
        isAudioOnly: Boolean,
        isLocalAudioFile: Boolean,
        finishWatching: Boolean
    ): Boolean =
        inForeground && !isAudioOnly && !isLocalAudioFile && !finishWatching && (isPlaying || isBuffering)
}
