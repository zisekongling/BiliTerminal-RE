package com.RobinNotBad.BiliClient.player

/**
 * 直播间「刷新」键（控制台反馈）的纯策略：连点冷却 + 新地址可用性判定。
 *
 * 刷新一次要重新请求播放地址再重建播放器（几百毫秒到几秒），这期间再点一次只会叠出两套
 * 重建，画面反而更乱，所以同一颗键在 [TAP_COOLDOWN_MS] 内只认第一次。
 * 与 [PlayerSurfaceRebindPolicy] 等一样把判断抽成纯函数，好让 JVM 单测覆盖。
 */
object LiveRefreshPolicy {

    /**
     * 两次手动刷新之间的最小间隔。
     *
     * 取 1.5 秒：一次「重取地址 + 重建 IJK」的常规耗时就在这个量级内，冷却比它短等于没冷却，
     * 太长又会让用户觉得按键没反应（他真正在意的是画面跳没跳到最新帧）。
     */
    const val TAP_COOLDOWN_MS = 1500L

    /**
     * 这次点击该不该被接受。
     *
     * @param nowMs 当前单调时钟（`SystemClock.elapsedRealtime()`，不受用户改系统时间影响）
     * @param lastTapMs 上次被接受的点击时刻，0 表示本次页面生命周期内还没点过
     */
    fun shouldAcceptTap(nowMs: Long, lastTapMs: Long): Boolean {
        if (lastTapMs <= 0L) return true
        return nowMs - lastTapMs >= TAP_COOLDOWN_MS
    }

    /**
     * 过滤出真能交给播放器的地址：接口偶尔回空串，交给 IJK 会直接吃一个 -10000。
     *
     * 只做「非空白」这一层过滤，不碰排序——顺序仍由 [LiveStreamSelector] 决定。
     */
    fun usableCandidates(candidates: List<String>?): List<String> {
        if (candidates.isNullOrEmpty()) return emptyList()
        return candidates.filter { it.isNotBlank() }
    }
}
