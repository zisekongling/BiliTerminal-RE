package com.RobinNotBad.BiliClient.util.shortvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 单槽短时预热缓存单测：命中、一次性消费、过期、换 key、时钟回退与清空。 */
class WarmSlotTest {
    @Test
    fun takeHitsKeyOnceAndConsumes() {
        var now = 0L
        val slot = WarmSlot<String>(ttlMs = 1_000L, nowMs = { now })
        slot.put("a", "x")
        assertTrue(slot.hasFresh("a"))
        assertEquals("x", slot.take("a"))
        // 取走即清空：同一 key 第二次不再命中，不会挡住下拉刷新
        assertNull(slot.take("a"))
        assertFalse(slot.hasFresh("a"))
    }

    @Test
    fun mismatchedKeyOrExpiredValueMisses() {
        var now = 0L
        val slot = WarmSlot<String>(ttlMs = 1_000L, nowMs = { now })
        slot.put("a", "x")
        assertNull(slot.take("b"))
        now = 999L
        assertTrue(slot.hasFresh("a"))
        now = 1_000L
        assertFalse(slot.hasFresh("a"))
        assertNull(slot.take("a"))
    }

    @Test
    fun newPutReplacesPreviousKey() {
        var now = 0L
        val slot = WarmSlot<String>(ttlMs = 1_000L, nowMs = { now })
        slot.put("a", "x")
        slot.put("b", "y")
        assertNull(slot.take("a"))
        assertEquals("y", slot.take("b"))
    }

    @Test
    fun clockRollbackIsTreatedAsExpired() {
        var now = 1_000L
        val slot = WarmSlot<String>(ttlMs = 500L, nowMs = { now })
        slot.put("a", "x")
        now = 100L
        assertFalse(slot.hasFresh("a"))
        assertNull(slot.take("a"))
    }

    @Test
    fun clearDropsValue() {
        var now = 0L
        val slot = WarmSlot<String>(ttlMs = 1_000L, nowMs = { now })
        slot.put("a", "x")
        slot.clear()
        assertNull(slot.take("a"))
    }
}
