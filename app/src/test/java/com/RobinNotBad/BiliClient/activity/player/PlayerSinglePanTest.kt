package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.*
import org.junit.Test

class PlayerSinglePanTest {
    @Test fun jitterAndExactSlopNeverWriteEvenWhenAlreadyOffset() {
        var x = 24f
        var calls = 0
        val pan = PlayerSinglePan(5f) { dx, _ -> x += dx; calls++ }
        repeat(2) {
            pan.begin(30f, 40f)
            assertFalse(pan.move(31f, 41f))
            assertFalse(pan.move(33f, 44f)) // 3-4-5 正好到门槛，仍算点击
            assertFalse(pan.move(29f, 40f))
            pan.cancel()
        }
        assertEquals(0, calls)
        assertEquals(24f, x, 0f)
    }

    @Test fun dragActivatesFromTotalDistanceAndOnlyAppliesExcessOnce() {
        var x = 0f
        var y = 0f
        val pan = PlayerSinglePan(5f) { dx, dy -> x += dx; y += dy }
        pan.begin(10f, 20f)
        assertFalse(pan.move(12f, 22f))
        assertTrue(pan.move(16f, 28f))
        assertEquals(3f, x, .001f)
        assertEquals(4f, y, .001f)
        assertTrue(pan.move(15f, 25f))
        assertEquals(2f, x, .001f)
        assertEquals(1f, y, .001f)
    }

    @Test fun cancelledAndReplacedPointerNeverReuseOldCoordinates() {
        var applied = 0f
        val pan = PlayerSinglePan(4f) { dx, _ -> applied += dx }
        assertFalse(pan.move(100f, 40f))
        pan.begin(10f, 10f)
        assertTrue(pan.move(20f, 10f))
        pan.cancel()
        assertFalse(pan.move(100f, 40f))
        pan.begin(100f, 40f)
        assertFalse(pan.move(97f, 40f))
        assertTrue(pan.move(90f, 40f))
        assertEquals(0f, applied, .001f)
    }
}
