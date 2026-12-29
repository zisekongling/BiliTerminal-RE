package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DnsCacheTest {

    private fun addr(host: String, lastOctet: Int): InetAddress =
        InetAddress.getByAddress(host, byteArrayOf(10, 0, 0, lastOctet.toByte()))

    @Test
    fun positiveCacheHitAndCaseInsensitiveKey() {
        var now = 1_000L
        val calls = AtomicInteger(0)
        val first = listOf(addr("api.bilibili.com", 1))
        val cache = DnsCache(
            maxEntries = 16,
            positiveTtlMs = WeakNetworkPolicy.DNS_POSITIVE_TTL_MS,
            negativeTtlMs = WeakNetworkPolicy.DNS_NEGATIVE_TTL_MS,
            staleIfErrorMs = WeakNetworkPolicy.DNS_STALE_IF_ERROR_MS,
            clock = { now },
            resolver = {
                calls.incrementAndGet()
                first
            }
        )

        assertEquals(first, cache.lookup("api.bilibili.com"))
        now += WeakNetworkPolicy.DNS_POSITIVE_TTL_MS - 1L
        assertEquals(first, cache.lookup("API.BILIBILI.COM"))
        assertEquals("新鲜期内不应重复调用 resolver", 1, calls.get())
    }

    @Test
    fun positiveCacheExpiresAndRefreshes() {
        var now = 0L
        val calls = AtomicInteger(0)
        val v1 = listOf(addr("api.bilibili.com", 1))
        val v2 = listOf(addr("api.bilibili.com", 2))
        val cache = DnsCache(
            maxEntries = 16,
            positiveTtlMs = 60_000L,
            negativeTtlMs = 5_000L,
            staleIfErrorMs = 600_000L,
            clock = { now },
            resolver = { if (calls.getAndIncrement() == 0) v1 else v2 }
        )

        assertEquals(v1, cache.lookup("api.bilibili.com"))
        now = 60_000L
        assertEquals(v2, cache.lookup("api.bilibili.com"))
        assertEquals(2, calls.get())
    }

    @Test
    fun negativeCacheSuppressesRepeatedFailuresThenRecovers() {
        var now = 0L
        var shouldFail = true
        val calls = AtomicInteger(0)
        val recovered = listOf(addr("slow.bilibili.com", 9))
        val cache = DnsCache(
            maxEntries = 16,
            positiveTtlMs = 60_000L,
            negativeTtlMs = 5_000L,
            staleIfErrorMs = 600_000L,
            clock = { now },
            resolver = {
                calls.incrementAndGet()
                if (shouldFail) throw UnknownHostException("temporary dns error")
                recovered
            }
        )

        try {
            cache.lookup("slow.bilibili.com")
            fail("首次失败应抛出 UnknownHostException")
        } catch (_: UnknownHostException) {
            // expected
        }
        assertEquals(1, calls.get())

        // 负缓存窗口内直接快速失败，不重复打 resolver
        now = 4_999L
        try {
            cache.lookup("slow.bilibili.com")
            fail("负缓存窗口内应直接抛 UnknownHostException")
        } catch (_: UnknownHostException) {
            // expected
        }
        assertEquals("短负缓存内不应重复调用 resolver", 1, calls.get())

        // 超出负缓存 TTL 后重新解析并恢复
        now = 5_000L
        shouldFail = false
        assertEquals(recovered, cache.lookup("slow.bilibili.com"))
        assertEquals(2, calls.get())
    }

    @Test
    fun emptyResolverResultTreatedAsFailureAndCachedNegatively() {
        var now = 100L
        val calls = AtomicInteger(0)
        val cache = DnsCache(
            maxEntries = 8,
            positiveTtlMs = 60_000L,
            negativeTtlMs = 5_000L,
            staleIfErrorMs = 600_000L,
            clock = { now },
            resolver = {
                calls.incrementAndGet()
                emptyList()
            }
        )

        try {
            cache.lookup("empty.bilibili.com")
            fail("空 DNS 结果应抛出 UnknownHostException")
        } catch (_: UnknownHostException) {
            // expected
        }

        now = 2_000L
        try {
            cache.lookup("empty.bilibili.com")
            fail("负缓存期应直接失败")
        } catch (_: UnknownHostException) {
            // expected
        }
        assertEquals(1, calls.get())
    }

    @Test
    fun staleIfErrorReturnsHistoricalAddressesWithoutOverwritingWindow() {
        var now = 0L
        var mode = 0 // 0=返回 v1, 1=失败, 2=返回 v2
        val calls = AtomicInteger(0)
        val v1 = listOf(addr("cdn.bilivideo.com", 11))
        val v2 = listOf(addr("cdn.bilivideo.com", 22))
        val cache = DnsCache(
            maxEntries = 16,
            positiveTtlMs = 60_000L,
            negativeTtlMs = 5_000L,
            staleIfErrorMs = 600_000L,
            clock = { now },
            resolver = {
                calls.incrementAndGet()
                when (mode) {
                    0 -> v1
                    1 -> throw UnknownHostException("resolver down")
                    else -> v2
                }
            }
        )

        // t=0 建立正缓存
        assertEquals(v1, cache.lookup("cdn.bilivideo.com"))
        assertEquals(1, calls.get())

        // t=70s 正缓存过期但仍在 10min stale 窗口内：失败时返回 v1，且不重置原 cachedAtMs=0
        now = 70_000L
        mode = 1
        assertEquals(v1, cache.lookup("cdn.bilivideo.com"))
        assertEquals(2, calls.get())

        // t=72s 仍处于 5s 负抑制期：直接返回 v1，不重复调用 resolver
        now = 72_000L
        assertEquals(v1, cache.lookup("cdn.bilivideo.com"))
        assertEquals("负抑制期内应直接复用历史正缓存", 2, calls.get())

        // t=76s 负抑制过期但仍在 stale 窗口内：重试仍失败，继续复用 v1
        now = 76_000L
        assertEquals(v1, cache.lookup("cdn.bilivideo.com"))
        assertEquals(3, calls.get())

        // t=600s 超出原始 cachedAtMs(0) 的 10min 宽限期：失败不应再复用 v1，覆盖为负缓存并抛异常
        now = 600_000L
        try {
            cache.lookup("cdn.bilivideo.com")
            fail("超出 stale-if-error 窗口后失败应抛出异常")
        } catch (_: UnknownHostException) {
            // expected
        }
        assertEquals(4, calls.get())

        // 超过负缓存 TTL 后恢复成功
        now = 606_000L
        mode = 2
        assertEquals(v2, cache.lookup("cdn.bilivideo.com"))
        assertEquals(5, calls.get())
    }

    @Test
    fun evictsLeastRecentlyUsedHostWhenExceedingCapacity() {
        var now = 0L
        val calls = HashMap<String, Int>()
        val cache = DnsCache(
            maxEntries = 2,
            positiveTtlMs = 60_000L,
            negativeTtlMs = 5_000L,
            staleIfErrorMs = 600_000L,
            clock = { now },
            resolver = { host ->
                calls[host] = (calls[host] ?: 0) + 1
                listOf(addr(host, host.hashCode() and 0x7F))
            }
        )

        cache.lookup("a.bilibili.com")
        now += 10
        cache.lookup("b.bilibili.com")
        now += 10
        // 访问 a，使其成为最近使用，b 成为最久未访问
        cache.lookup("a.bilibili.com")
        now += 10
        cache.lookup("c.bilibili.com")

        assertEquals(2, cache.size())
        // a 应仍在缓存中
        cache.lookup("a.bilibili.com")
        assertEquals(1, calls["a.bilibili.com"])
        // b 已被淘汰，重新查会触发第 2 次 resolver
        cache.lookup("b.bilibili.com")
        assertEquals(2, calls["b.bilibili.com"])
    }

    @Test
    fun concurrentLookupsForSameHostShareSingleResolverCall() {
        val calls = AtomicInteger(0)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val expected = listOf(addr("live.bilibili.com", 77))
        val cache = DnsCache(
            maxEntries = 16,
            positiveTtlMs = 60_000L,
            negativeTtlMs = 5_000L,
            staleIfErrorMs = 600_000L,
            clock = { 1_000L },
            resolver = {
                calls.incrementAndGet()
                started.countDown()
                assertTrue(release.await(3, TimeUnit.SECONDS))
                expected
            }
        )

        val pool = Executors.newFixedThreadPool(4)
        try {
            val f1 = pool.submit<List<InetAddress>> { cache.lookup("live.bilibili.com") }
            assertTrue(started.await(3, TimeUnit.SECONDS))
            val f2 = pool.submit<List<InetAddress>> { cache.lookup("live.bilibili.com") }
            val f3 = pool.submit<List<InetAddress>> { cache.lookup("live.bilibili.com") }
            Thread.sleep(50L)
            release.countDown()

            val r1 = f1.get(3, TimeUnit.SECONDS)
            val r2 = f2.get(3, TimeUnit.SECONDS)
            val r3 = f3.get(3, TimeUnit.SECONDS)
            assertEquals(expected, r1)
            assertSame(r1, r2)
            assertSame(r1, r3)
            assertEquals("同一主机并发冷查询应只触发一次 resolver", 1, calls.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun inet4SelectorUsesInjectedDnsCacheAndPrefersIpv4() {
        val v4 = InetAddress.getByAddress("api.bilibili.com", byteArrayOf(1, 2, 3, 4))
        val v6 = InetAddress.getByAddress("api.bilibili.com", ByteArray(16) { 1 })
        val calls = AtomicInteger(0)
        val cache = DnsCache(
            maxEntries = 8,
            clock = { 0L },
            resolver = {
                calls.incrementAndGet()
                listOf(v6, v4)
            }
        )
        val selector = NetWorkUtil.Inet4Selector(cache)
        assertEquals(listOf(v4), selector.lookup("api.bilibili.com"))
        assertEquals(listOf(v4), selector.lookup("api.bilibili.com"))
        assertEquals(1, calls.get())
    }
}
