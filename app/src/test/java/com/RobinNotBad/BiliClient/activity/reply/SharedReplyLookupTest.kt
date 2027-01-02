package com.RobinNotBad.BiliClient.activity.reply

import org.junit.Assert.*
import org.junit.Test

class SharedReplyLookupTest {
    private fun matches(id: Int) = id == 42

    @Test fun threeThemePulsesAreGentleAndReturnToTransparent() {
        assertEquals(3, SharedReplyLookup.FLASH_COUNT)
        assertEquals(800L, SharedReplyLookup.FLASH_DURATION_MS)
        assertEquals(0, SharedReplyLookup.flashAlpha(0f))
        assertEquals(12, SharedReplyLookup.flashAlpha(1f / 6))
        assertEquals(48, SharedReplyLookup.flashAlpha(0.5f))
        assertEquals(0, SharedReplyLookup.flashAlpha(1f))
        assertTrue((0..100).all { SharedReplyLookup.flashAlpha(it / 100f) in 0..48 })
    }

    @Test fun alreadyInFirstPageAvoidsAllExtraRequests() {
        val output = mutableListOf(1, 42)
        val result = SharedReplyLookup.locate(0, output, emptyList(), ::matches,
            { true }, { error("unneeded seek") }, { _, _ -> error("unneeded page") })
        assertEquals(SharedReplyLookup.Result(0, 1), result)
        assertEquals(listOf(1, 42), output)
    }

    @Test fun exactPreviewOrSeekDoesNotDestroyPagination() {
        val output = mutableListOf(1)
        assertEquals(SharedReplyLookup.Result(0, 1), SharedReplyLookup.locate(
            0, output, listOf(42), ::matches, { true }, { error("unneeded seek") },
            { _, _ -> error("unneeded page") }))
        assertEquals(listOf(1, 42), output)
        val second = mutableListOf(1)
        assertEquals(SharedReplyLookup.Result(0, 1), SharedReplyLookup.locate(
            0, second, emptyList(), ::matches, { true }, { 42 },
            { _, _ -> error("unneeded page") }))
        assertEquals(listOf(1, 42), second)
    }

    @Test fun unrelatedSeekFallsBackToPagesAndKeepsPosition() {
        val output = mutableListOf(1)
        val pages = mutableListOf<Int>()
        val result = SharedReplyLookup.locate(0, output, emptyList(), ::matches, { true }, { 999 }) { p, into ->
            pages.add(p)
            into.add(if (p == 3) 42 else 2)
            0
        }
        assertEquals(listOf(2, 3), pages)
        assertEquals(listOf(1, 2, 42), output)
        assertEquals(SharedReplyLookup.Result(0, 3), result)
        assertEquals(4, SharedReplyLookup.adapterPosition(3))
        assertEquals(0, SharedReplyLookup.adapterPosition(0))
        assertNull(SharedReplyLookup.adapterPosition(-1))
    }

    @Test fun missingReplyStopsAtBudgetEndAndFailedPageDoesNotAdvanceCursor() {
        val output = mutableListOf(1)
        val result = SharedReplyLookup.locate(0, output, emptyList(), ::matches, { true }, { null }) { p, into ->
            into.add(p)
            0
        }
        assertEquals(SharedReplyLookup.MAX_PAGES, result.lastPage)
        assertFalse(output.contains(42))
        assertEquals(SharedReplyLookup.Result(0, 1), SharedReplyLookup.locate(
            0, mutableListOf(1), emptyList(), ::matches, { false }, { error("deadline") },
            { _, _ -> error("deadline") }))
        assertEquals(SharedReplyLookup.Result(0, 1), SharedReplyLookup.locate(
            0, mutableListOf(1), emptyList(), ::matches, { true }, { null }, { _, _ -> -1 }))
        assertEquals(SharedReplyLookup.Result(1, 2), SharedReplyLookup.locate(
            0, mutableListOf(1), emptyList(), ::matches, { true }, { null }, { _, _ -> 1 }))
    }
}
