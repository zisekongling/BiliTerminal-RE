package com.RobinNotBad.BiliClient.player

/**
 * 点播「起播准备」超时判据（反馈 #511）。
 *
 * 背景：既有的停滞看门狗在播放器还没 prepared 时直接返回，所以 prepareAsync() 既不回调
 * onPrepared 也不回调 onError（或者等 surface 一直等不到）时，界面会永远停在转圈。
 * 这里只回答一个问题——「这一轮准备该不该继续等」，计时与接线在 PlayerActivity 里。
 *
 * 判据写反的后果：
 *  - 在已出错 / 已 prepared 时仍然弹引导：用户看到「播放出错了」但视频其实在放，或者引导叠着引导；
 *  - 切后台时弹引导：用户回到页面看到的是一张不该出现的对话框；
 *  - 超时后继续无限再查：又回到「永久转圈」。
 */
object VodPrepareTimeoutPolicy {

    /**
     * 点播一轮准备（等 surface + prepareAsync）的上限。
     *
     * 比直播的准备超时（[PlayerSurfaceRebindPolicy.LIVE_PREPARE_TIMEOUT_MS]，10 秒）宽：点播要先等
     * surface 回调、再等首帧缓冲。长视频准备较慢，先更新加载提示，再给重试入口。
     */
    const val LOADING_HINT_MS = 20_000L
    const val VOD_PREPARE_TIMEOUT_MS = 60_000L

    /** 用户正在拖动进度条时，延后再查一次的间隔。 */
    const val RECHECK_DELAY_MS = 5_000L

    /** 拖动时最多额外等待两次。 */
    const val MAX_RECHECKS = 2

    enum class Action {
        /** 这一轮已经有别的结论（出错 / 已就绪 / 页面不在了），什么都不做。 */
        NONE,

        SHOW_LOADING_HINT,

        /** 暂时不该下结论，再等一小段。 */
        RECHECK,

        /** 超时仍无结果，弹出与播放器错误一致的引导（重试 / 换清晰度 / 退出）。 */
        SHOW_ERROR_GUIDE
    }

    /**
     * 这一轮准备要不要挂看门狗。
     *
     * 直播有自己的准备看门狗；没有地址、或还在等第三方片源解析回来时不算「准备中」
     * （解析可能要用户去别的页面操作，给它套 20 秒会误报）。
     */
    @JvmStatic
    fun shouldArm(isLiveMode: Boolean, hasUrl: Boolean, waitingThirdPartySource: Boolean): Boolean =
        !isLiveMode && hasUrl && !waitingThirdPartySource

    /**
     * 超时那一刻的判定。
     *
     * @param rechecksUsed 已经因为「用户正在拖动」再查过几次。
     */
    @JvmStatic
    fun decide(
        destroyed: Boolean,
        finishing: Boolean,
        isLiveMode: Boolean,
        isPrepared: Boolean,
        playerError: Boolean,
        isInForeground: Boolean,
        isSeeking: Boolean,
        waitingThirdPartySource: Boolean,
        rechecksUsed: Int,
        hintShown: Boolean = true
    ): Action {
        if (destroyed || finishing) return Action.NONE
        if (isLiveMode) return Action.NONE
        if (isPrepared) return Action.NONE
        if (playerError) return Action.NONE
        if (!isInForeground) return Action.NONE
        if (waitingThirdPartySource) return Action.NONE
        if (!hintShown) return Action.SHOW_LOADING_HINT
        if (isSeeking && rechecksUsed < MAX_RECHECKS) return Action.RECHECK
        return Action.SHOW_ERROR_GUIDE
    }

}
