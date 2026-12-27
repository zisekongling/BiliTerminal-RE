package com.RobinNotBad.BiliClient.util

import java.lang.ref.WeakReference

/** 追踪当前处于前台的宿主页面；旧页面迟到的 pause 不会清掉新页面。 */
class ResumedHost<H : Any> {
    @Volatile private var ref = WeakReference<H>(null)
    val current: H? get() = ref.get()

    fun onResumed(host: H) {
        ref = WeakReference(host)
    }

    fun onPaused(host: H) {
        if (current === host) ref = WeakReference(null)
    }
}
