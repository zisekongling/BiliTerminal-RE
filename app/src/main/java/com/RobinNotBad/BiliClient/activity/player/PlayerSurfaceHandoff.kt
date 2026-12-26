package com.RobinNotBad.BiliClient.activity.player

/**
 * 同一个显示面一次只能交给一个解码器。所有操作都在主线程执行。
 * 释放完成和超时共用同一个回调，快速换片时只有最后一次开播能接管显示面。
 */
internal class PlayerSurfaceHandoff {
    private val pending = mutableSetOf<Runnable>()
    private var next: (() -> Unit)? = null

    fun beginRelease(): Runnable {
        next = null
        val ticket = object : Runnable {
            override fun run() {
                if (!pending.remove(this) || pending.isNotEmpty()) return
                val start = next
                next = null
                start?.invoke()
            }
        }
        pending.add(ticket)
        return ticket
    }

    fun await(start: () -> Unit) {
        if (pending.isEmpty()) start() else next = start
    }

    fun clear() {
        next = null
        pending.clear()
    }

    companion object {
        const val RELEASE_TIMEOUT_MS = 600L
    }
}
