package com.RobinNotBad.BiliClient.player

import okhttp3.HttpUrl
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ln
import kotlin.math.pow

/**
 * 同设备、同默认网络、进程级的被动历史选择器。它不发网络请求、不下载探针、也不改签名。
 * 记录仅含已交付的媒体字节/读取耗时、明确运输失败及主机/端口；
 * 未提交的首包、元数据探测、取消与 seek 不得作为成功或失败样本交给它。
 *
 * profile 由外层真实网络监测提供；null 表示无法区分网络，保持服务端顺序且不跨次存分。
 * 网络切换清空历史，并拒绝旧代次的迟到记录。进程重启自然回到冷启动排序；
 * 不使用 SSID、BSSID、IP、账号、完整 URL 或签名来持久识别用户或网络。
 */
internal class CdnHistory(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private var profile: String? = null
    private var generation = 0L
    private val entries = LinkedHashMap<String, Evidence>()

    private class Evidence(var updatedAt: Long) {
        var successes = 0.0
        var failures = 0.0
        var throughput: Double? = null
        var throughputSamples = 0.0
        var firstByte: Double? = null
        var latencySamples = 0.0
        var lastFailed = false

        fun advance(now: Long) {
            val w = decay(now, updatedAt)
            successes *= w
            failures *= w
            throughputSamples *= w
            latencySamples *= w
            updatedAt = now
        }

        fun capEvidence() {
            val weight = successes + failures
            if (weight > MAX_OBSERVATIONS) {
                successes *= MAX_OBSERVATIONS / weight
                failures *= MAX_OBSERVATIONS / weight
            }
        }

        fun score(now: Long): Double {
            val w = decay(now, updatedAt)
            val s = successes * w
            val f = failures * w
            // 未知节点是 0。真实成功有优势，明确失败扣分更重；
            // 低样本一条极快/极慢的长流不能独自支配排序。
            val reliability = (s - 2 * f) / (s + f + 2.0)
            val speed = throughput?.let {
                if (throughputSamples < 1.8) 0.0
                else ln(it / REFERENCE_BPS).coerceIn(-2.0, 2.0) *
                    (throughputSamples * w / (throughputSamples * w + 3.0)) * 0.22
            } ?: 0.0
            val latency = firstByte?.let {
                if (latencySamples < 1.8) 0.0
                else ln(REFERENCE_TTFB_MS / it).coerceIn(-2.0, 2.0) *
                    (latencySamples * w / (latencySamples * w + 3.0)) * 0.10
            } ?: 0.0
            val cooldown = if (lastFailed)
                1.0 - ((now - updatedAt).coerceAtLeast(0L).toDouble() / COOLDOWN_MS).coerceAtMost(1.0)
            else 0.0
            return reliability + speed + latency - cooldown
        }
    }

    @Synchronized
    fun activate(profile: String?) {
        if (this.profile == profile) return
        this.profile = profile
        generation++
        entries.clear()
    }

    /** 冷启动、分值相同与陈旧历史：原样保持服务端候选次序；返回本次不可变的排序快照。 */
    @Synchronized
    fun order(urls: List<HttpUrl>, profile: String?): List<HttpUrl> {
        activate(profile)
        if (profile == null || urls.size < 2) return urls.toList()
        val now = nowMs()
        prune(now)
        return urls.sortedByDescending { entries[key(it)]?.score(now) ?: 0.0 }
    }

    /**
     * 只允许当前网络的实际请求创建记分票据。旧代理即使还在尝试下一候选，也不能把网络切回去。
     * 一个票据仅可有一个最终结果，避免 close / EOF / callback 重复扣分或加分。
     */
    @Synchronized
    fun begin(profile: String?, url: HttpUrl): Attempt =
        Attempt(generation, key(url).takeIf { profile != null && profile == this.profile })

    internal inner class Attempt internal constructor(private val generation: Long, private val origin: String?) {
        private val finished = AtomicBoolean(false)

        fun accepted(deliveredBytes: Long, activeReadMs: Long, firstByteMs: Long? = null) {
            if (!finished.compareAndSet(false, true)) return
            val node = origin ?: return
            // 真正交给当前媒体消费者的有效字节才记；小探针和仅响应头始终中立。
            if (deliveredBytes < MIN_DELIVERED_BYTES) return
            record(generation, node, deliveredBytes, activeReadMs, firstByteMs, false)
        }

        /** 调用方需确认是当前未取消真实需求的运输失败；不能借此报告 HTTP 探针或本地写失败。 */
        fun failed() {
            if (!finished.compareAndSet(false, true)) return
            val node = origin ?: return
            record(generation, node, 0L, 0L, null, true)
        }

        fun cancelled() {
            finished.compareAndSet(false, true)
        }
    }

    @Synchronized
    private fun record(generation: Long, key: String, bytes: Long, readMs: Long, ttfb: Long?, failed: Boolean) {
        if (generation != this.generation || profile == null) return
        val now = nowMs()
        prune(now)
        // 更新插入时间，而非按排序次数刷新生存期。
        val entry = entries.remove(key) ?: Evidence(now)
        entry.advance(now)
        if (failed) {
            entry.failures += 1.0
        } else {
            entry.successes += 1.0
            // 使用活跃网络读取的时间而非播放器暂停、写回环/磁盘或等待消费者时间；
            // 小到无法稳定计时或异常长的样本不参与吞吐 EWMA。
            if (readMs in MIN_READ_MS..MAX_READ_MS) {
                val rate = (bytes.toDouble() * 1_000 / readMs).coerceIn(8_192.0, 64.0 * 1024 * 1024)
                entry.throughput = average(entry.throughput, entry.throughputSamples, rate)
                entry.throughputSamples = (entry.throughputSamples + 1.0).coerceAtMost(MAX_OBSERVATIONS)
            }
            if (ttfb != null && ttfb in 0L..MAX_TTFB_MS) {
                val ms = ttfb.toDouble().coerceAtLeast(5.0)
                entry.firstByte = average(entry.firstByte, entry.latencySamples, ms)
                entry.latencySamples = (entry.latencySamples + 1.0).coerceAtMost(MAX_OBSERVATIONS)
            }
        }
        entry.capEvidence()
        entry.lastFailed = failed
        entries[key] = entry
        while (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
    }

    private fun prune(now: Long) {
        val iterator = entries.values.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().updatedAt >= HISTORY_TTL_MS) iterator.remove()
        }
    }

    companion object {
        private const val MAX_ENTRIES = 64
        private const val HISTORY_TTL_MS = 2 * 60 * 60 * 1000L
        private const val HALF_LIFE_MS = 30 * 60 * 1000L
        private const val COOLDOWN_MS = 60_000.0
        private const val MAX_OBSERVATIONS = 12.0
        private const val MIN_DELIVERED_BYTES = 32 * 1024L
        private const val MIN_READ_MS = 25L
        private const val MAX_READ_MS = 120_000L
        private const val MAX_TTFB_MS = 30_000L
        private const val REFERENCE_BPS = 512.0 * 1024
        private const val REFERENCE_TTFB_MS = 500.0

        // 原始输入 HttpUrl 已由运输层解析；保留原 URL 用于请求，归档键只有规范化 host + port。
        private fun key(url: HttpUrl) = "[${url.host()}]:${url.port()}"
        private fun decay(now: Long, updatedAt: Long) =
            0.5.pow((now - updatedAt).coerceAtLeast(0L).toDouble() / HALF_LIFE_MS)

        private fun average(previous: Double?, count: Double, next: Double): Double =
            if (previous == null || count < 0.05) next
            else previous + (next - previous) / (count.coerceAtMost(3.0) + 1.0)
    }
}

/** 所有普通点播的不同代理实例共享同一个进程内网络历史，实际排序不持有响应或任何 URL。 */
internal object PlaybackCdnHistory {
    private val history = CdnHistory()
    fun activate(profile: String?) = history.activate(profile)
    fun order(urls: List<HttpUrl>, profile: String?) = history.order(urls, profile)
    fun begin(profile: String?, url: HttpUrl) = history.begin(profile, url)
}
