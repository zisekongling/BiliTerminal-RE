package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RotaryOverlayTest {
    private val original = Any()
    private val copy = Any()
    private val calls = mutableListOf<String>()

    private fun dispatch(mapped: Any, handle: (Any) -> Boolean): Boolean =
        dispatchMapped(original, mapped, send = {
            calls += if (it === original) "原件" else "副本"
            handle(it)
        }, report = { calls += "记录:$it" }, recycle = { calls += "回收" })

    @Test fun unchangedEventIsNeverRetriedOrRecycled() {
        assertFalse(dispatch(original) { false })
        assertEquals(listOf("原件"), calls)
    }

    @Test fun consumedCopyStopsBeforeOriginal() {
        assertTrue(dispatch(copy) { true })
        assertEquals(listOf("副本", "记录:true", "回收"), calls)
    }

    @Test fun fallbackReportsCopyResultAndReturnsOriginalResult() {
        assertTrue(dispatch(copy) { it === original })
        assertEquals(listOf("副本", "记录:false", "原件", "回收"), calls)
    }

    @Test fun neitherConsumedReturnsFalseAndRecyclesOnce() {
        assertFalse(dispatch(copy) { false })
        assertEquals(listOf("副本", "记录:false", "原件", "回收"), calls)
    }

    @Test fun dispatchFailureRecyclesWithoutRedelivery() {
        val failure = IllegalStateException()
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            dispatch(copy) { throw failure }
        })
        assertEquals(listOf("副本", "回收"), calls)
    }

    @Test fun fallbackFailureAlsoRecycles() {
        assertThrows(IllegalStateException::class.java) {
            dispatch(copy) { if (it === original) error("原件分发异常") else false }
        }
        assertEquals(listOf("副本", "记录:false", "原件", "回收"), calls)
    }

    @Test fun stationaryAndOppositeScrollDoNotCountAsMovement() {
        val down = RotaryTick(-1f, 100L)
        val up = RotaryTick(0.1f, 100L)
        assertFalse(down.matches(0, 0))
        assertFalse(down.matches(0, -1))
        assertTrue(down.matches(0, 1))
        assertFalse(up.matches(0, 1))
        assertTrue(up.matches(0, -1))
        assertTrue(up.matches(1, 0))
    }

    @Test fun asyncMovementMustBeWithinTheShortObservationWindow() {
        val tick = RotaryTick(1f, 1000L)
        assertFalse(tick.isCurrent(999L))
        assertTrue(tick.isCurrent(1000L))
        assertTrue(tick.isCurrent(1033L))
        assertTrue(tick.isCurrent(1100L))
        assertFalse(tick.isCurrent(1101L))
    }
}
