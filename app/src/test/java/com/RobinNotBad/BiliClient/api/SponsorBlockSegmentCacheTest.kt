package com.RobinNotBad.BiliClient.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SponsorBlockSegmentCache] 的纯 JVM 单测。
 *
 * 关键是两条口径：空结果**要**缓存（否则每次进视频都把节点问一遍），
 * 过期与淘汰要能真的把条目丢掉（否则内存只增不减）。
 */
class SponsorBlockSegmentCacheTest {

    private var clock = 0L

    private val cache = SponsorBlockSegmentCache(maxEntries = 2, ttlMs = 1_000L, now = { clock })

    private fun segment(from: Double): SponsorBlockApi.RawSegment = SponsorBlockApi.RawSegment(
        cid = 1L,
        category = "sponsor",
        actionType = "skip",
        fromSec = from,
        toSec = from + 10,
        videoDuration = 100.0,
        votes = 1,
    )

    @Test
    fun `存进去能取出来`() {
        cache.put("BV1", listOf(segment(5.0)))
        val got = cache.get("BV1")
        assertNotNull(got)
        assertEquals(1, got!!.size)
        assertEquals(5.0, got[0].fromSec, 0.001)
    }

    @Test
    fun `空结果也要缓存`() {
        cache.put("BV1", emptyList())
        val got = cache.get("BV1")
        assertNotNull("空表命中缓存，说明这个视频确实没人标注", got)
        assertTrue(got!!.isEmpty())
        assertEquals(1, cache.size())
    }

    @Test
    fun `过期会丢掉条目`() {
        cache.put("BV1", listOf(segment(1.0)))
        clock = 1_000L
        assertNotNull("刚好到 TTL 边界不算过期", cache.get("BV1"))
        clock = 1_001L
        assertNull(cache.get("BV1"))
        assertEquals(0, cache.size())
    }

    @Test
    fun `超出容量淘汰最久没用的`() {
        cache.put("BV1", emptyList())
        cache.put("BV2", emptyList())
        cache.get("BV1") // 用一下 BV1，让它变成"最近用过"
        cache.put("BV3", emptyList())

        assertEquals(2, cache.size())
        assertNotNull(cache.get("BV1"))
        assertNull("最久没用的 BV2 应该被淘汰", cache.get("BV2"))
        assertNotNull(cache.get("BV3"))
    }

    @Test
    fun `可以清空`() {
        cache.put("BV1", emptyList())
        cache.clear()
        assertEquals(0, cache.size())
        assertNull(cache.get("BV1"))
    }
}
