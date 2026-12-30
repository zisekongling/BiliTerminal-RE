package com.RobinNotBad.BiliClient.service.download

/**
 * 一条下载任务的重连预算（26.12.10）。
 *
 * 为什么要有它：重连次数原先按「每次单连接下载调用」计，而一条任务会顺序走过
 * 候选线路 × 引擎档（分片 → 单连接 → 旧版）× 分段 × 视频流/音频流，每个文件都能各自重连、
 * 每次断网还各等一分钟——用户看到的就是「永远在失败重试」。
 *
 * 口径（26.12.10 与用户确认）：**整条任务**最多重连 [MAX_RECONNECTS] 次，断网等待**合计**最多
 * [DownloadReconnectPolicy.OFFLINE_WAIT_MS]。任务里的每个文件（视频流 / 音频流 / 分段 / 附件）
 * 共享同一份预算；预算用完就按失败结束，不再重连。
 *
 * 纯逻辑、不碰 IO，线程安全。
 */
class DownloadReconnectBudget(
    val maxReconnects: Int = MAX_RECONNECTS,
    val maxOfflineWaitMs: Long = DownloadReconnectPolicy.OFFLINE_WAIT_MS
) {
    // 顺序计划把重试交给队尾，每次只使用一条线路。补跑时优先尝试备用线路。
    internal val deferNetworkFailure: Boolean get() = maxReconnects == 0
    internal var retryPage = false

    internal fun candidates(urls: List<String>): List<String> = when {
        !deferNetworkFailure -> urls
        retryPage && urls.size > 1 -> listOf(urls[1])
        else -> urls.take(1)
    }

    private val lock = Any()
    private var reconnects = 0
    private var offlineWaitedMs = 0L
    private val baselineBytes = HashMap<String, Long>()

    /** 已用掉的重连次数。 */
    val usedReconnects: Int get() = synchronized(lock) { reconnects }

    /** 已用掉的断网等待时长。 */
    val usedOfflineWaitMs: Long get() = synchronized(lock) { offlineWaitedMs }

    /**
     * 记录已落盘的字节数（参考 Bili23-Downloader `_retry_baseline_size`）：
     * 按文件 [key] 独立比较，避免视频流下完后音频流因体积更小而永远无法触发配额归零。
     */
    fun onProgress(downloadedBytes: Long, key: String = "") {
        if (downloadedBytes <= 0L) return
        synchronized(lock) {
            val previous = baselineBytes[key] ?: 0L
            if (downloadedBytes > previous) {
                baselineBytes[key] = downloadedBytes
                reconnects = 0
            }
        }
    }

    /**
     * 这次失败该不该原地重连：开关开着、次数没用完、失败是网络类、HTTP 状态值得重发。
     *
     * 「值不值得重发」的口径在 [DownloadReconnectPolicy.isRetryableStatus]；次数预算在这里，
     * 因为它属于任务而不属于某一次调用。
     */
    fun canReconnect(enabled: Boolean, resultCode: Int, httpStatus: Int): Boolean =
        enabled && resultCode == DownloadPathSpec.ERR_NETWORK &&
            DownloadReconnectPolicy.isRetryableStatus(httpStatus) &&
            synchronized(lock) { reconnects < maxReconnects }

    /** 记一次重连，返回记完之后已用的次数（从 1 起算，用于文案与退避）。 */
    fun consumeReconnect(): Int = synchronized(lock) { ++reconnects }

    /** 这次断网还能等多久；0 表示等待预算已经用完，调用方应立刻按失败结束。 */
    fun remainingOfflineWaitMs(): Long =
        synchronized(lock) { (maxOfflineWaitMs - offlineWaitedMs).coerceAtLeast(0L) }

    /** 记一次断网等待（实际等了多久就记多久）。 */
    fun addOfflineWait(ms: Long) {
        synchronized(lock) { offlineWaitedMs += ms.coerceAtLeast(0L) }
    }

    companion object {
        /** 整条任务连续无进展时最多重连几次（不含首次尝试）：首次 + 6 次重连 = 7 次机会。 */
        const val MAX_RECONNECTS = 6
    }
}
