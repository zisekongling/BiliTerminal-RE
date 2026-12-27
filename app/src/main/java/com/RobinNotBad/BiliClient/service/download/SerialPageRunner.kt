package com.RobinNotBad.BiliClient.service.download

/**
 * 每次同步处理一段；只有确认成品之后才能提交游标。停止时不遗留会继续启动下一段的后台回调。
 */
internal object SerialPageRunner {
    sealed class Next<out T> {
        object Done : Next<Nothing>()
        object Stopped : Next<Nothing>()
        data class Page<T>(val value: T) : Next<T>()
    }
    /** 第二轮仍失败的分段也移到末尾，让其他失败项各补一次。再次遇到它时结束。 */
    class Retries {
        private val deferred = HashSet<Long>()
        private val failed = HashMap<Long, String>()

        fun defer(cid: Long, reason: String) {
            if (!deferred.add(cid)) failed[cid] = reason
        }

        fun isRetry(cid: Long) = cid in deferred

        fun failure(cid: Long): String? = failed[cid]
    }

    enum class Result { COMPLETE, FAILED, STOPPED }

    fun <T> run(first: T, active: (T) -> Boolean, transfer: (T) -> Boolean,
                commit: (T) -> Next<T>, defer: (T) -> Next<T>? = { null }): Result {
        var page = first
        while (active(page)) {
            val next = if (transfer(page)) commit(page) else {
                if (!active(page)) return Result.STOPPED
                defer(page) ?: return Result.FAILED
            }
            when (next) {
                Next.Done -> return Result.COMPLETE
                Next.Stopped -> return Result.STOPPED
                is Next.Page -> page = next.value
            }
        }
        return Result.STOPPED
    }
}
