package com.RobinNotBad.BiliClient.util

import java.util.ArrayDeque
import java.util.concurrent.Executor

/**
 * 一个页面独享的串行后台队列。
 *
 * [CenterThreadPool] 的每次调用都是独立的 IO 协程，适合提交耗时任务，但不保证同页任务互斥。
 * 本类只负责调度：执行器仍由调用方提供，不把磁盘或网络操作带回主线程。
 *
 * - [execute] 保留每一次调用，删除等已确认的操作不会因页面关闭而丢失；
 * - [refresh] 在尚未开始时合并重复请求，只执行最后一次；
 * - [close] 拒绝新任务并丢弃尚未开始的刷新，已入队的普通任务仍会完成。
 *   正在执行的任务无法强制取消，其 UI 回调必须自行检查页面生命周期。
 */
class SerialTaskQueue(
    private val executor: Executor,
    private val onError: (Throwable) -> Unit = {}
) {
    private class Work(
        var action: () -> Unit,
        val refresh: Boolean = false
    )

    private val lock = Any()
    private val pending = ArrayDeque<Work>()
    private var pendingRefresh: Work? = null
    private var draining = false
    private var closed = false

    /** 普通任务按提交顺序逐个执行；页面关闭后返回 false。 */
    fun execute(action: () -> Unit): Boolean = enqueue(action, refresh = false)

    /**
     * 请求一次刷新。尚未开始的旧刷新会被新请求替换；正在运行时再来请求则补排一次。
     * 因而连续下拉不会形成无界扫描队列，也不会把最后一次刷新请求吞掉。
     */
    fun refresh(action: () -> Unit): Boolean = enqueue(action, refresh = true)

    private fun enqueue(action: () -> Unit, refresh: Boolean): Boolean {
        val error = synchronized(lock) {
            if (closed) return false
            val queued = pendingRefresh
            if (refresh && queued != null) {
                queued.action = action
            } else {
                val work = Work(action, refresh)
                if (refresh) pendingRefresh = work
                pending.addLast(work)
            }
            scheduleLocked()
        }
        // 执行器提交失败也必须在锁外回调：回调可能同步执行 UI 代码或重新操作本队列。
        error?.let(::reportError)
        return true
    }

    /** 错误回调自身失败也不能阻断后续任务。 */
    private fun reportError(error: Throwable) {
        try {
            onError(error)
        } catch (_: Throwable) {
            // 错误回调自身失败也不能中断 drain，后续删除仍须执行。
        }
    }

    /** 页面关闭：普通任务继续做，尚未开始的刷新不再做。可重复调用。 */
    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            pendingRefresh?.let(pending::remove)
            pendingRefresh = null
        }
    }

    /** 必须持有 [lock]；同一时刻最多只有一个 drain 循环在执行器里运行。 */
    private fun scheduleLocked(): Throwable? {
        if (draining || pending.isEmpty()) return null
        draining = true
        try {
            executor.execute(::drain)
        } catch (error: Throwable) {
            draining = false
            pending.clear()
            pendingRefresh = null
            return error
        }
        return null
    }

    private fun drain() {
        while (true) {
            val work = synchronized(lock) {
                val next = pending.pollFirst()
                if (next == null) {
                    // 同一个临界区内确认空队列并释放 drain；新任务只会在此前入队、
                    // 或在此后启动新 drain，不会留下“有待办却没执行器”的状态。
                    draining = false
                    return
                }
                if (next.refresh) pendingRefresh = null
                next
            }
            try {
                work.action()
            } catch (error: Throwable) {
                // 单个扫描失败不能卡住后面的删除；调用方负责记录日志。
                reportError(error)
            }
        }
    }
}
