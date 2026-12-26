package com.RobinNotBad.BiliClient.activity.player

/** 前台视频载入、播放、缓冲和暂停期间持续亮屏，结束或出错时释放。 */
object PlayerKeepScreenOnPolicy {

    @JvmStatic
    fun shouldKeepScreenOn(
        inForeground: Boolean,
        playerError: Boolean,
        isAudioOnly: Boolean,
        isLocalAudioFile: Boolean,
        finishWatching: Boolean,
        keepListenVideoScreenOn: Boolean = false
    ): Boolean =
        inForeground && !isLocalAudioFile && !finishWatching && !playerError &&
            (!isAudioOnly || keepListenVideoScreenOn)
}
