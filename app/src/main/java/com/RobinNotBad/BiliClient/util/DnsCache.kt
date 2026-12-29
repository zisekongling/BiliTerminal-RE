package com.RobinNotBad.BiliClient.util

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch

/**
 * 线程安全的进程内 DNS 内存缓存（纯 JVM 可测，兼容 API 19+）。
 *
 * 设计要点：
 * - 正缓存 TTL 使用 [WeakNetworkPolicy.DNS_POSITIVE_TTL_MS]（默认 60s），减少弱网重复解析开销；
 * - 解析失败写入短负缓存 [WeakNetworkPolicy.DNS_NEGATIVE_TTL_MS]（默认 5s），避免抖动时连续阻塞系统 resolver；
 * - 若该主机已有未超出 [WeakNetworkPolicy.DNS_STALE_IF_ERROR_MS]（默认 10min）的历史正缓存，
 *   解析失败时优先返回历史正缓存（stale-if-error），且不覆盖原正缓存地址与写入时间；
 * - 同一主机的并发解析通过 in-flight 合并去重，且系统 DNS IO 全程在锁外执行；
 * - 容量超出上限时按最久未访问（LRU）顺序淘汰旧条目。
 */
class DnsCache @JvmOverloads constructor(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val positiveTtlMs: Long = WeakNetworkPolicy.DNS_POSITIVE_TTL_MS,
    private val negativeTtlMs: Long = WeakNetworkPolicy.DNS_NEGATIVE_TTL_MS,
    private val staleIfErrorMs: Long = WeakNetworkPolicy.DNS_STALE_IF_ERROR_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val resolver: (String) -> List<InetAddress> = { Dns.SYSTEM.lookup(it) }
) {

    private class Entry(
        /** 正缓存地址列表（不可变只读）；null 表示纯负缓存。 */
        val addresses: List<InetAddress>?,
        /** 正缓存写入时间（ms）；纯负缓存时为失败时间。 */
        val cachedAtMs: Long,
        /** 是否处于最近一次失败抑制状态。 */
        val hasFailure: Boolean = false,
        /** 最近一次解析失败时间（ms）。 */
        val lastFailureAtMs: Long = 0L,
        /** 最近一次解析失败信息。 */
        val lastFailureMessage: String? = null
    )

    private class InFlight {
        val done = CountDownLatch(1)

        @Volatile
        var addresses: List<InetAddress>? = null

        @Volatile
        var error: UnknownHostException? = null
    }

    private val lock = Any()

    // accessOrder = true：命中或写入后移到队尾，容量超限时淘汰队头最久未访问条目。
    // 仅使用 API 1 基础方法（get / put / remove / size / clear / entries.iterator）。
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private val inFlight = HashMap<String, InFlight>()

    /**
     * 解析主机地址；优先命中新鲜正缓存、短负缓存或 stale-if-error 历史正缓存。
     */
    @Throws(UnknownHostException::class)
    fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) {
            throw UnknownHostException("hostname is blank")
        }

        val follower: InFlight?
        val leader: InFlight?
        synchronized(lock) {
            val now = clock()
            val cached = entries[key]
            if (cached != null) {
                val cachedAddrs = cached.addresses
                if (cachedAddrs != null && WeakNetworkPolicy.isDnsFresh(now, cached.cachedAtMs, positiveTtlMs)) {
                    return cachedAddrs
                }
                if (cached.hasFailure && WeakNetworkPolicy.isDnsFresh(now, cached.lastFailureAtMs, negativeTtlMs)) {
                    if (cachedAddrs != null && WeakNetworkPolicy.canUseStaleDns(now, cached.cachedAtMs, staleIfErrorMs)) {
                        return cachedAddrs
                    }
                    if (cachedAddrs == null) {
                        throw UnknownHostException(cached.lastFailureMessage ?: hostname)
                    }
                }
            }

            val existingFlight = inFlight[key]
            if (existingFlight != null) {
                follower = existingFlight
                leader = null
            } else {
                val created = InFlight()
                inFlight[key] = created
                follower = null
                leader = created
            }
        }

        if (follower != null) {
            try {
                follower.done.await()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw UnknownHostException("DNS lookup interrupted: $hostname")
            }
            follower.addresses?.let { return it }
            throw follower.error ?: UnknownHostException(hostname)
        }

        val mine = leader!!
        var returnAddresses: List<InetAddress>? = null
        var returnError: UnknownHostException? = null
        var completed = false
        try {
            var resolved: List<InetAddress>? = null
            var failure: UnknownHostException? = null
            try {
                val result = resolver(hostname)
                if (result.isEmpty()) {
                    failure = UnknownHostException("Empty DNS result for $hostname")
                } else {
                    resolved = Collections.unmodifiableList(ArrayList(result))
                }
            } catch (e: UnknownHostException) {
                failure = e
            } catch (e: RuntimeException) {
                val wrapped = UnknownHostException(e.message ?: hostname)
                wrapped.initCause(e)
                failure = wrapped
            }

            val finishedAt = clock()
            synchronized(lock) {
                if (resolved != null) {
                    putEntryLocked(
                        key,
                        Entry(
                            addresses = resolved,
                            cachedAtMs = finishedAt
                        )
                    )
                    returnAddresses = resolved
                } else {
                    val err = failure ?: UnknownHostException(hostname)
                    val prev = entries[key]
                    val prevAddrs = prev?.addresses
                    if (prev != null && prevAddrs != null &&
                        WeakNetworkPolicy.canUseStaleDns(finishedAt, prev.cachedAtMs, staleIfErrorMs)
                    ) {
                        // stale-if-error：保留历史正缓存地址与原 cachedAtMs，避免无限延长宽限窗口
                        putEntryLocked(
                            key,
                            Entry(
                                addresses = prevAddrs,
                                cachedAtMs = prev.cachedAtMs,
                                hasFailure = true,
                                lastFailureAtMs = finishedAt,
                                lastFailureMessage = err.message
                            )
                        )
                        returnAddresses = prevAddrs
                    } else {
                        putEntryLocked(
                            key,
                            Entry(
                                addresses = null,
                                cachedAtMs = finishedAt,
                                hasFailure = true,
                                lastFailureAtMs = finishedAt,
                                lastFailureMessage = err.message
                            )
                        )
                        returnError = err
                    }
                }
                inFlight.remove(key)
                mine.addresses = returnAddresses
                mine.error = returnError
                mine.done.countDown()
                completed = true
            }
        } finally {
            if (!completed) {
                synchronized(lock) {
                    inFlight.remove(key)
                    if (mine.addresses == null && mine.error == null) {
                        mine.error = UnknownHostException(hostname)
                    }
                    mine.done.countDown()
                }
            }
        }

        returnAddresses?.let { return it }
        throw returnError ?: UnknownHostException(hostname)
    }

    /** 清空所有缓存条目（不影响正在飞的解析，其结果仍会正常唤醒等待者）。 */
    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    /** 当前缓存条目数量。 */
    fun size(): Int {
        synchronized(lock) {
            return entries.size
        }
    }

    private fun putEntryLocked(key: String, entry: Entry) {
        if (maxEntries <= 0) return
        entries[key] = entry
        while (entries.size > maxEntries) {
            val iterator = entries.entries.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            } else {
                break
            }
        }
    }

    companion object {
        /** 默认最大缓存主机数。 */
        const val DEFAULT_MAX_ENTRIES = 64

        /** 进程内共享的默认 DNS 缓存实例。 */
        @JvmField
        val SHARED = DnsCache()
    }
}
