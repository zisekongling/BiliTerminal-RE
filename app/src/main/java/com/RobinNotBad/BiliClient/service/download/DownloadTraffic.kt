package com.RobinNotBad.BiliClient.service.download

/** 每轮队列固定分配连接数，避免任务增减改变正在续传的分片边界。 */
internal class DownloadTraffic(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    companion object {
        const val DEFAULT_CONNECTIONS = 6
        fun limit(value: Int) = value.coerceIn(1, 64)
    }

    class Plan(connections: Int, parallel: Int, requested: Int) {
        val tasks = parallel.coerceIn(1, minOf(10, limit(connections)))
        val split = requested.coerceIn(1, limit(connections) / tasks)
    }

    @Volatile private var deadline = 0L

    @Synchronized
    fun observe(status: Int, retryAfter: String?) {
        if (status != 429 && (status != 503 || retryAfter == null)) return
        val seconds = retryAfter?.trim()?.toLongOrNull() ?: 15L
        deadline = maxOf(deadline, now() + seconds.coerceIn(1L, 300L) * 1000L)
    }

    fun remainingMs(): Long = (deadline - now()).coerceAtLeast(0L)
}
