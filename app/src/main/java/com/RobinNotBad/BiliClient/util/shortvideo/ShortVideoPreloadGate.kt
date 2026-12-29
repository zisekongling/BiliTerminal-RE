package com.RobinNotBad.BiliClient.util.shortvideo

/**
 * 下一组播放地址预取的闸门：滑到一条新视频后先关闸，等这一条真正出帧再放行一次。
 *
 * 不在滑停瞬间就预取：取流请求会和当前条的起播取流、首帧解码挤在同一秒里，
 * 手表带宽窄时最先卡的就是刚刷进来的那一条（26.12.29 反馈：从详情/评论区回来就不卡）。
 */
internal class ShortVideoPreloadGate {
    private var waitingFirstFrame = true

    /** 切到新条目：在它出帧之前不放行预取。 */
    fun onSwipeToIndex() {
        waitingFirstFrame = true
    }

    /** 当前条真正出帧：只在等待出帧时放行一次。 */
    fun onPlaybackStarted(): Boolean {
        if (!waitingFirstFrame) return false
        waitingFirstFrame = false
        return true
    }

    /** 列表加载回调里判断：还在等首帧时不预取，起播后的追加/刷新可以正常预取。 */
    fun canPreloadOnLoad(): Boolean = !waitingFirstFrame
}
