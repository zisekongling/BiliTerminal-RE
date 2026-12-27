package com.RobinNotBad.BiliClient.player

import java.util.concurrent.FutureTask

/** 预取与开播共用一次清单请求。只在移交时取走已完成的首片，播放器永远不等首片下载。 */
internal class DashRequests(
    private val nowMs: () -> Long,
    private val fetch: (DashRequest) -> DashCatalog
) {
    internal class Entry(
        val request: DashRequest,
        val createdMs: Long,
        fetch: (DashRequest) -> DashCatalog
    ) {
        private val task = FutureTask<DashCatalog> { fetch(request) }
        @Volatile var video: TrackPrefix? = null
        @Volatile var audio: TrackPrefix? = null

        fun resolve(): DashCatalog {
            // FutureTask.run 只执行一次。线程池积压时前台可直接接管还没开始的任务。
            task.run()
            return task.get()
        }
    }

    private val entries = LinkedHashMap<DashRequest, Entry>()

    @Synchronized
    fun reserve(request: DashRequest): Entry? {
        if (!request.eligible) return null
        prune()
        if (request in entries) return null
        if (entries.size >= 3) entries.remove(entries.keys.first())
        return Entry(request, nowMs(), fetch).also { entries[request] = it }
    }

    @Synchronized
    fun take(request: DashRequest): Entry {
        prune()
        return entries.remove(request) ?: Entry(request, nowMs(), fetch)
    }

    @Synchronized
    fun owns(entry: Entry) = entries[entry.request] === entry

    @Synchronized
    fun discard(entry: Entry) {
        if (owns(entry)) entries.remove(entry.request)
    }

    private fun prune() {
        val now = nowMs()
        val iter = entries.values.iterator()
        while (iter.hasNext()) {
            if (now - iter.next().createdMs >= 60_000L) iter.remove()
        }
    }
}
