package com.RobinNotBad.BiliClient.adapter.favorite

import com.RobinNotBad.BiliClient.model.Stats
import org.junit.Assert.*
import org.junit.Test

class FavoritePickerStateTest {
    @Test fun 多夹只变一次稿件收藏数且逐夹计数更新() {
        val chosen = mutableListOf(false, false)
        val counts = mutableListOf(2, 6)
        val state = FavoritePickerState(chosen, counts)
        val first = state.begin(0)!!
        assertNull(state.begin(1))
        assertEquals(listOf(false, false), chosen)
        assertEquals(listOf(2, 6), counts)
        assertTrue(state.complete(first, true))
        assertTrue(state.complete(state.begin(1)!!, true))
        assertEquals(listOf(true, true), chosen)
        assertEquals(listOf(3, 7), counts)
        assertEquals(FavoritePickerOutcome(false, true), state.outcome)
        val stats = Stats().apply { favorite = 9 }
        state.outcome!!.applyTo(stats)
        assertTrue(stats.favoured)
        assertEquals(10, stats.favorite)
        state.outcome!!.applyTo(stats) // 重复消费或缓存已更新，不能重复加。
        assertEquals(10, stats.favorite)
    }

    @Test fun 删除最后一夹才减稿件收藏数() {
        val chosen = mutableListOf(true, true)
        val counts = mutableListOf(2, 6)
        val state = FavoritePickerState(chosen, counts)
        val stats = Stats().apply { favorite = 9; favoured = true }
        state.complete(state.begin(0)!!, true)
        state.outcome!!.applyTo(stats)
        assertTrue(stats.favoured)
        assertEquals(9, stats.favorite)
        state.complete(state.begin(1)!!, true)
        state.outcome!!.applyTo(stats)
        assertFalse(stats.favoured)
        assertEquals(8, stats.favorite)
        assertEquals(listOf(1, 5), counts)
    }

    @Test fun 同一会话先加再删最终未收藏且不改变稿件总数() {
        val chosen = mutableListOf(false)
        val counts = mutableListOf(3)
        val state = FavoritePickerState(chosen, counts)
        state.complete(state.begin(0)!!, true)
        state.complete(state.begin(0)!!, true)
        assertEquals(listOf(false), chosen)
        assertEquals(listOf(3), counts)
        assertEquals(FavoritePickerOutcome(false, false), state.outcome)
        val stats = Stats().apply { favorite = 9 }
        state.outcome!!.applyTo(stats)
        assertFalse(stats.favoured)
        assertEquals(9, stats.favorite)
    }

    @Test fun 未操作和失败不产生收藏成功结果且释放锁() {
        val chosen = mutableListOf(false)
        val counts = mutableListOf(3)
        val state = FavoritePickerState(chosen, counts)
        assertNull(state.outcome)
        val op = state.begin(0)!!
        assertFalse(state.complete(op.copy(), true))
        assertTrue(state.complete(op, false))
        assertNull(state.pending)
        assertNull(state.outcome)
        assertEquals(listOf(false), chosen)
        assertEquals(listOf(3), counts)
        val next = state.begin(0)!!
        assertFalse(state.complete(op, true))
        assertTrue(state.complete(next, true))
        assertEquals(FavoritePickerOutcome(false, true), state.outcome)
        state.complete(state.begin(0)!!, false)
        assertEquals(FavoritePickerOutcome(false, true), state.outcome)
        assertEquals(listOf(4), counts)
    }

    @Test fun 重建恢复首次状态及最后一次确认且不重复计数() {
        val saved = FavoritePickerOutcome(false, true)
        val state = FavoritePickerState(mutableListOf(true), mutableListOf(10), saved)
        assertEquals(saved, state.outcome)
        state.complete(state.begin(0)!!, true)
        assertEquals(FavoritePickerOutcome(false, false), state.outcome)
        val stats = Stats().apply { favorite = 7 }
        state.outcome!!.applyTo(stats)
        assertEquals(7, stats.favorite)
        assertFalse(stats.favoured)
    }

    @Test fun 陈旧缓存或异常计数安全处理() {
        val stats = Stats().apply { favorite = 10; favoured = true }
        FavoritePickerOutcome(false, true).applyTo(stats)
        assertEquals(10, stats.favorite)
        FavoritePickerOutcome(true, false).applyTo(stats)
        assertEquals(9, stats.favorite)
        FavoritePickerOutcome(true, false).applyTo(stats)
        assertEquals(9, stats.favorite)
        assertEquals(0, FavoritePickerOutcome.adjustCount(0, false))
        assertEquals(Int.MAX_VALUE, FavoritePickerOutcome.adjustCount(Int.MAX_VALUE, true))
    }
}
