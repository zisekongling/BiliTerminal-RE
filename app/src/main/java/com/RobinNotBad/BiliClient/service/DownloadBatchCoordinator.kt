package com.RobinNotBad.BiliClient.service

/**
 * 入队后的 start、系统投递和查空后的退出共用一把锁（在服务里就是 Companion）。
 * 不在锁内查库：正在跑时只记一次唤醒，退出前要么消费它再查，要么让下一次 start 真正启动服务。
 * [Batch] 是本轮调度的凭据，不持有 Service；旧实例的销毁和迟到的回调不能释放下一轮。
 */
internal class DownloadBatchCoordinator(
    private val lock: Any,
    private val publishStarted: (Boolean) -> Unit = {}
) {
    class Batch(var startId: Int)

    enum class Result { DRAINED, STICKY_EMPTY, HALTED, FAILED }
    enum class Finish { RECHECK, STOP, STALE }

    var started = false
        private set(value) {
            field = value
            publishStarted(value)
        }
    private var active: Batch? = null
    private var wakeRequested = false

    /** true 由调用方启动服务；false 合并到已发出的启动请求或正在执行的批次。 */
    fun requestStart(): Boolean = synchronized(lock) {
        if (started) {
            wakeRequested = true
            return false
        }
        started = true
        wakeRequested = false
        true
    }

    fun startFailed() = synchronized(lock) {
        if (active == null) release()
    }

    /** 重复投递不创建第二个调度器，但收尾要用系统最后交付的 startId。 */
    fun begin(startId: Int): Batch? = synchronized(lock) {
        active?.let {
            it.startId = startId
            wakeRequested = true
            return null
        }
        started = true // 粘性重建没有经过 requestStart。
        Batch(startId).also { active = it }
    }

    fun finish(batch: Batch, result: Result): Finish = synchronized(lock) {
        if (active !== batch) return Finish.STALE
        // 串行遇错必须停，异常也不能因先前一次入队就自动重跑。
        val drained = result == Result.DRAINED || result == Result.STICKY_EMPTY
        if (drained && started && wakeRequested) {
            wakeRequested = false
            return Finish.RECHECK
        }
        release()
        Finish.STOP
    }

    /** 只有服务在批次执行中被中断才需接管清理，正常退出已由 finish 释放。 */
    fun destroy(batch: Batch?): Boolean = synchronized(lock) {
        if (batch == null || active !== batch) return false
        release()
        true
    }

    private fun release() {
        active = null
        started = false
        wakeRequested = false
    }
}
