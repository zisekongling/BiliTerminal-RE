package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 直播间「刷新」键纯策略（[LiveRefreshPolicy]）的 JVM 测试：
 * 连点冷却边界 + 空地址过滤。
 */
class LiveRefreshPolicyTest {

    @Test
    fun `first tap in page lifetime is always accepted`() {
        assertTrue(LiveRefreshPolicy.shouldAcceptTap(nowMs = 0L, lastTapMs = 0L))
        assertTrue(LiveRefreshPolicy.shouldAcceptTap(nowMs = 12_345L, lastTapMs = 0L))
    }

    @Test
    fun `tap inside cooldown is dropped`() {
        val last = 10_000L
        assertFalse(LiveRefreshPolicy.shouldAcceptTap(nowMs = last + 1, lastTapMs = last))
        assertFalse(LiveRefreshPolicy.shouldAcceptTap(nowMs = last + LiveRefreshPolicy.TAP_COOLDOWN_MS - 1, lastTapMs = last))
    }

    @Test
    fun `tap exactly at cooldown boundary is accepted`() {
        val last = 10_000L
        assertTrue(LiveRefreshPolicy.shouldAcceptTap(nowMs = last + LiveRefreshPolicy.TAP_COOLDOWN_MS, lastTapMs = last))
        assertTrue(LiveRefreshPolicy.shouldAcceptTap(nowMs = last + LiveRefreshPolicy.TAP_COOLDOWN_MS * 3, lastTapMs = last))
    }

    @Test
    fun `usable candidates drop blank urls but keep order`() {
        assertEquals(
            listOf("https://a", "https://c"),
            LiveRefreshPolicy.usableCandidates(listOf("https://a", "", "  ", "https://c"))
        )
        // 全空 / 空表 / null 都算「没拿到可用地址」
        assertTrue(LiveRefreshPolicy.usableCandidates(listOf("", " ")).isEmpty())
        assertTrue(LiveRefreshPolicy.usableCandidates(emptyList()).isEmpty())
        assertTrue(LiveRefreshPolicy.usableCandidates(null).isEmpty())
    }
}
