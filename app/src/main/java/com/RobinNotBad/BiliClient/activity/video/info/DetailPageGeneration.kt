package com.RobinNotBad.BiliClient.activity.video.info

/** 每个普通视频详情页持有一份；仅在主线程处理恢复与回调。 */
internal class DetailPageGeneration(val initial: Long) {
    private var reloadRequested = false

    fun canRestore(saved: Long?): Boolean = saved == null || saved == initial

    /** 过期结果始终丢弃。后台不消耗重建机会，回前台后只触发一次。 */
    fun rejectStale(current: Long, active: Boolean, reload: () -> Unit): Boolean {
        if (current == initial) return false
        if (active && !reloadRequested) {
            reloadRequested = true
            reload()
        }
        return true
    }
}
