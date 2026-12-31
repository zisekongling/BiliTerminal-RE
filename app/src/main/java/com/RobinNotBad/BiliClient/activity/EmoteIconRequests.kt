package com.RobinNotBad.BiliClient.activity

/** 主线程持有页签的加载目标，直到图标从界面解除绑定并交还加载器。 */
internal class EmoteIconRequests<T>(private val clear: (T) -> Unit) {
    private val targets = mutableListOf<T>()
    var closed = false
        private set

    fun start(target: T, load: (T) -> Unit) {
        if (closed) return
        targets.add(target)
        try {
            load(target)
        } catch (e: Exception) {
            targets.remove(target)
            clear(target)
            throw e
        }
    }

    fun close() {
        if (closed) return
        closed = true
        targets.forEach(clear)
        targets.clear()
    }
}
