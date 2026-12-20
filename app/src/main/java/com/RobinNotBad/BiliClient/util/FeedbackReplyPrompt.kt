package com.RobinNotBad.BiliClient.util

import java.lang.ref.WeakReference

/** 宿主只由主线程切换；旧页面迟到的 pause 不能清掉新页面。 */
internal class ResumedHost<H : Any> {
    @Volatile private var ref = WeakReference<H>(null)
    val current: H? get() = ref.get()

    fun onResumed(host: H) { ref = WeakReference(host) }
    fun onPaused(host: H) {
        if (current === host) ref = WeakReference(null)
    }
}

/** 主线程上的反馈提醒投递：暂时没有可用窗口时只保留最新条数，不轮询、不另起页面。 */
internal class FeedbackReplyPrompt<H : Any>(
    private val hosts: ResumedHost<H>,
    private val presentOrSuppress: (H, Int) -> Boolean
) {
    private var latestCount = 0
    private var delivering = false
    var hasPending = false
        private set

    fun onUnreadCount(count: Int) {
        latestCount = count
        hasPending = count > 0
        tryDeliver()
    }

    /** 不是用户关闭，而是页面暂停导致窗口撤下。用最新结果恢复，不重新请求。 */
    fun onPresentationInterrupted() {
        hasPending = latestCount > 0
        tryDeliver()
    }

    fun tryDeliver() {
        if (!hasPending || delivering) return
        val count = latestCount
        val host = hosts.current ?: return
        delivering = true
        try {
            if (presentOrSuppress(host, count) && latestCount == count) hasPending = false
        } finally {
            delivering = false
        }
    }
}
