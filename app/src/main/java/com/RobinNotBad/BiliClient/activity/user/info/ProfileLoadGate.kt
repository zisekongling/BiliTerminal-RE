package com.RobinNotBad.BiliClient.activity.user.info

/**
 * 用户主页单个页签的首次加载闸（纯 JVM 逻辑，见 `ProfileLoadGateTest`）。
 *
 * <p>用户主页会预建全部页签的视图，但网络请求必须等页签真正可见后再发：
 * 进入主页时如果五个页签同时请求资料、公告、投稿、专栏和收藏夹，很容易触发接口风控，
 * 表现成当前「动态」页先报网络错误。这里只放行一次首屏加载；下拉刷新等用户主动操作
 * 不走这个闸，仍由各页签自己直接发起。
 */
internal class ProfileLoadGate(private val canLoad: () -> Boolean) {
    private var pending: (() -> Unit)? = null
    private var started = false

    /** 登记首屏任务；当前已经可见就立即放行，否则等可见性回调再次调用 [tryStart]。 */
    fun arm(load: () -> Unit) {
        pending = load
        started = false
        tryStart()
    }

    /** 只在首次满足可见条件时执行一次；重复回调不会重复请求。 */
    fun tryStart() {
        if (started) return
        val load = pending ?: return
        if (!canLoad()) return
        // 先置位再执行：任务里若同步触发 onResume / setUserVisibleHint，也不会再次进入。
        started = true
        pending = null
        load()
    }

    /** 视图销毁时丢弃尚未放行的任务；重建后由 onViewCreated / onViewStateRestored 重新登记。 */
    fun cancel() {
        pending = null
        started = false
    }
}
