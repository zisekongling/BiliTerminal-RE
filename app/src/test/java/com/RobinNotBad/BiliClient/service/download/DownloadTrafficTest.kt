package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.*
import org.junit.Test

class DownloadTrafficTest {
    @Test fun 队列与分片共享上限() {
        assertEquals(64, DownloadTraffic.DEFAULT_CONNECTIONS)
        assertEquals(100, DownloadTraffic.Plan(100, 1, 100).split)
        assertEquals(10, DownloadTraffic.Plan(0, 10, 128).tasks)
        assertEquals(128, DownloadTraffic.Plan(0, 10, 128).split)
        assertEquals(DownloadTraffic.UNLIMITED, DownloadTraffic.limit(0))
        assertEquals(DownloadTraffic.UNLIMITED, DownloadTraffic.limit(-5))
        assertEquals(128, DownloadTraffic.limit(128))
        for (cap in 1..64) for (parallel in 1..10) for (requested in 1..64) {
            val plan = DownloadTraffic.Plan(cap, parallel, requested)
            assertTrue(plan.split in 1..requested)
            assertTrue(plan.tasks in 1..parallel)
            assertTrue(plan.tasks * plan.split <= cap)
        }
    }

    @Test fun 并发限流只延长冷却() {
        var now = 100L
        val traffic = DownloadTraffic { now }
        traffic.observe(403, null)
        assertEquals(0L, traffic.remainingMs())
        traffic.observe(429, "30")
        now += 1000
        traffic.observe(429, null)
        assertEquals(29000L, traffic.remainingMs())
        now += 30000
        assertEquals(0L, traffic.remainingMs())
        traffic.observe(503, "20")
        assertEquals(20000L, traffic.remainingMs())
    }

    @Test fun 日期与秒数使用相同等待时间并支持三种HTTP日期() {
        val date = 784_111_777_000L  // Sun, 06 Nov 1994 08:49:37 GMT
        val wall = date - 120_000L
        val headers = listOf(
            "120",
            "Sun, 06 Nov 1994 08:49:37 GMT",
            "Sunday, 06-Nov-94 08:49:37 GMT",
            "Sun Nov  6 08:49:37 1994",
        )
        for (header in headers) {
            val traffic = DownloadTraffic(wallNow = { wall }, now = { 42_000L })
            traffic.observe(503, header)
            assertEquals(header, 120_000L, traffic.remainingMs())
        }
    }

    @Test fun 冷却用单调时钟不随墙上时间跳变() {
        var wall = 784_111_657_000L
        var mono = -10_000L
        val traffic = DownloadTraffic(wallNow = { wall }, now = { mono })
        assertEquals(0L, traffic.remainingMs())
        traffic.observe(429, "Sun, 06 Nov 1994 08:49:37 GMT")
        wall += 600_000L
        mono += 5_000L
        traffic.observe(429, "invalid")
        assertEquals(115_000L, traffic.remainingMs())
        mono += 115_000L
        assertEquals(0L, traffic.remainingMs())
    }

    @Test fun 过期日期和超长秒数遵守原冷却边界() {
        val traffic = DownloadTraffic(wallNow = { 784_111_900_000L }, now = { 1L })
        traffic.observe(503, null)
        assertEquals(0L, traffic.remainingMs())
        traffic.observe(429, "Sun, 06 Nov 1994 08:49:37 GMT")
        assertEquals(1_000L, traffic.remainingMs())
        traffic.observe(429, "9999999999999999999999999")
        assertEquals(300_000L, traffic.remainingMs())
        val farFuture = DownloadTraffic(wallNow = { 784_110_000_000L }, now = { 1L })
        farFuture.observe(429, "Sun, 06 Nov 1994 08:49:37 GMT")
        assertEquals(300_000L, farFuture.remainingMs())
    }

    @Test fun 分片拒绝错位截短和换源变长() {
        fun valid(header: String?, size: Long = 10) = SegmentDownloadPolicy.matches(header, 10, 19, 30, size)
        assertTrue(valid("bytes 10-19/30"))
        assertFalse(valid("bytes 10-19/300"))
        assertFalse(valid("bytes 10-18/30"))
        assertFalse(valid("bytes 0-9/30"))
        assertFalse(valid("bytes 10-19/30", 9))
        assertFalse(valid(null))
        assertTrue(SegmentDownloadPolicy.rejectStatus(403))
        assertTrue(SegmentDownloadPolicy.rejectStatus(567))
        assertFalse(SegmentDownloadPolicy.rejectStatus(503))
    }
}
