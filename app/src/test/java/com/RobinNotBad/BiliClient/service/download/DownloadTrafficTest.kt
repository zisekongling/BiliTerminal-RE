package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.*
import org.junit.Test

class DownloadTrafficTest {
    @Test fun 队列与分片共享上限() {
        assertEquals(6, DownloadTraffic.DEFAULT_CONNECTIONS)
        assertEquals(64, DownloadTraffic.Plan(100, 1, 100).split)
        assertEquals(1, DownloadTraffic.Plan(0, 10, 0).tasks)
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
