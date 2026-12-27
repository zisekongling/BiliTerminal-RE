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
    enum class Result { COMPLETE, FAILED, STOPPED }

    fun <T> run(first: T, active: (T) -> Boolean, transfer: (T) -> Boolean,
                commit: (T) -> Next<T>): Result {
        var page = first
        while (active(page)) {
            if (!transfer(page)) return if (active(page)) Result.FAILED else Result.STOPPED
            when (val next = commit(page)) {
                Next.Done -> return Result.COMPLETE
                Next.Stopped -> return Result.STOPPED
                is Next.Page -> page = next.value
            }
        }
        return Result.STOPPED
    }
}
