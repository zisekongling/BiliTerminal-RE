package com.RobinNotBad.BiliClient.service.download

/**
 * 「断线自动重连」的判定与节奏（纯逻辑，纯 JVM 可单测）。
 *
 * 只回答两个问题，具体怎么发请求、怎么续传由 [com.RobinNotBad.BiliClient.service.DownloadService] 负责：
 * 1. 这次失败值不值得重发同一个请求（HTTP 状态，见 [isRetryableStatus]）；
 * 2. 节奏：重连前退避多久（[delayFor]：1s / 2s / 4s / 8s 封顶）、断网时等网络恢复的上限与轮询间隔
 *    （[OFFLINE_WAIT_MS] / [POLL_INTERVAL_MS]）。
 *
 * 「整条任务最多重连几次」不在这里：那是**任务**的属性，由 [DownloadReconnectBudget] 记账
 * （26.12.10 之前按每次调用计，叠加候选线路 × 引擎档 × 分段 × 音视频流后等于没有上限）。
 *
 * 口径（26.12.09 与用户确认）：只做**文件级**原地重连——同一个地址、同一份半成品、从断点接着下。
 * 换线路、重新取播放地址属于上层 `DownloadService.downFile` 的活，不在这里做。
 * 断网时等待网络恢复，最多 [OFFLINE_WAIT_MS]；等不到就按失败结束，不在后台无限空转。
 */
object DownloadReconnectPolicy {

    /** 退避起点：第 n 次重连前等 BASE_DELAY_MS * 2^(n-1)，即 1s / 2s / 4s / 8s。 */
    const val BASE_DELAY_MS = 1_000L

    /** 退避最多翻几倍（封顶 8 秒）：任务级重连有 6 次，不能让后面几次退避越拉越长。 */
    const val MAX_DELAY_SHIFT = 3

    /** 断网时等网络恢复的上限（用户口径：最多 60 秒）。 */
    const val OFFLINE_WAIT_MS = 60_000L

    /** 等待与退避期间的轮询间隔：暂停 / 停止靠它在一秒内生效。 */
    const val POLL_INTERVAL_MS = 1_000L

    /**
     * 这个 HTTP 状态值不值得重发同一个请求。
     *
     * - `<= 0`：压根没拿到响应（连接被拒 / DNS / 连接超时），值得重试；
     * - `2xx/3xx`：响应本身正常，坏在流上（读到一半断开、长度不符），值得重试；
     * - 408 / 429 / 5xx：服务端明说「稍后再来」，值得重试；
     * - 403 / 404 / 416 等：地址或 Range 本身不对，重发同一个请求只会再失败一次，直接交给上层换线路。
     */
    fun isRetryableStatus(status: Int): Boolean = when {
        status <= 0 -> true
        status < 400 -> true
        status == 408 || status == 429 -> true
        status in 500..599 -> true
        else -> false
    }

    /** 第 [reconnect] 次重连前的退避时长（从 1 起算）；越界时取首尾，不会算出 0 或负数。 */
    fun delayFor(reconnect: Int): Long {
        val step = (reconnect - 1).coerceIn(0, MAX_DELAY_SHIFT)
        return BASE_DELAY_MS shl step
    }
}
