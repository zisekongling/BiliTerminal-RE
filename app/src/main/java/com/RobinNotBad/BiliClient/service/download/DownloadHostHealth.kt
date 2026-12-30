package com.RobinNotBad.BiliClient.service.download

import java.net.URI

/**
 * CDN 节点健康状态（跨任务共享，线程安全，纯 Kotlin 可单测）。
 *
 * 参考 `ScottSloan/Bili23-Downloader` 的 `HostHealth`：
 * 连续失败达到 [FAILURE_THRESHOLD] 次的节点，在 [COOLDOWN_MS] 内会被降权到候选列表末尾。
 * **只降权、不丢弃**：失败也可能是本机网络临时中断，直接剔除会让恢复后的候选变空。
 */
object DownloadHostHealth {

    const val FAILURE_THRESHOLD = 2
    const val COOLDOWN_MS = 180_000L

    private val lock = Any()
    private val failures = HashMap<String, Int>()
    private val cooldownUntil = HashMap<String, Long>()

    @Volatile
    internal var clockMs: () -> Long = { System.nanoTime() / 1_000_000L }

    /** 从完整 URL 或裸主机名中提取规范化 host（小写、去端口）。 */
    @JvmStatic
    fun extractHost(urlOrHost: String?): String {
        val raw = urlOrHost?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val host = try {
            val uri = URI(raw)
            if (!uri.host.isNullOrEmpty()) uri.host else raw.substringBefore('/').substringBefore(':')
        } catch (_: Exception) {
            raw.substringAfter("://", raw).substringBefore('/').substringBefore(':')
        }
        return host.lowercase()
    }

    @JvmStatic
    fun reportSuccess(urlOrHost: String?) {
        val host = extractHost(urlOrHost)
        if (host.isEmpty()) return
        synchronized(lock) {
            failures.remove(host)
            cooldownUntil.remove(host)
        }
    }

    @JvmStatic
    fun reportFailure(urlOrHost: String?) {
        val host = extractHost(urlOrHost)
        if (host.isEmpty()) return
        synchronized(lock) {
            val count = (failures[host] ?: 0) + 1
            failures[host] = count
            if (count >= FAILURE_THRESHOLD) {
                cooldownUntil[host] = clockMs() + COOLDOWN_MS
            }
        }
    }

    @JvmStatic
    fun isCooling(urlOrHost: String?): Boolean {
        val host = extractHost(urlOrHost)
        if (host.isEmpty()) return false
        synchronized(lock) {
            val until = cooldownUntil[host] ?: return false
            if (clockMs() >= until) {
                cooldownUntil.remove(host)
                failures.remove(host)
                return false
            }
            return true
        }
    }

    @JvmStatic
    fun reset() {
        synchronized(lock) {
            failures.clear()
            cooldownUntil.clear()
        }
    }
}
