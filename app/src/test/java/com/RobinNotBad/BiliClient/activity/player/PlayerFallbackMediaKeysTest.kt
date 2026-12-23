package com.RobinNotBad.BiliClient.activity.player

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class PlayerFallbackMediaKeysTest {
    private val keys = PlayerFallbackMediaKeys()
    private val calls = mutableListOf<Int>()
    private fun down(k: Int, repeat: Int = 0, time: Long = 3, device: Int = 1, ready: Boolean = true, available: Boolean = true) =
        keys.onDown(k, device, time, repeat, ready) { calls.add(it); available }

    @Test fun supportedMediaKeysAreConsumedOnce() {
        for (k in listOf(79, 85, 126, 127, 87, 88)) {
            calls.clear()
            assertTrue(down(k))
            assertTrue(down(k, repeat = 1))
            assertTrue(down(k, repeat = 2, ready = false))
            assertTrue(keys.onUp(k, 1, 3))
            assertFalse(keys.onUp(k, 1, 3))
            assertEquals(listOf(k), calls)
        }
    }

    @Test fun unrelatedOrUnpreparedAreNotStolen() {
        assertFalse(down(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertFalse(down(79, ready = false))
        assertFalse(down(79, repeat = 1))
        assertFalse(keys.onUp(79, 1, 3))
        assertTrue(calls.isEmpty())
    }

    @Test fun queueBoundaryFallsThroughOnceAndDoesNotClaimUp() {
        assertFalse(down(87, available = false))
        assertFalse(down(87, repeat = 1))
        assertFalse(keys.onUp(87, 1, 3))
        assertEquals(listOf(87), calls)
    }

    @Test fun twoSeparateClicksEvenIfDownWasDuplicated() {
        assertTrue(down(85)); assertTrue(down(85))
        assertTrue(keys.onUp(85, 1, 3))
        assertTrue(down(85, time = 10)); assertTrue(keys.onUp(85, 1, 10))
        assertEquals(listOf(85, 85), calls)
    }

    @Test fun differentDevicesAndLateKeyUpCannotFinishAnotherPress() {
        assertTrue(down(79))
        assertTrue(down(79, time = 5))
        assertTrue(down(79, time = 5, device = 2))
        assertFalse(keys.onUp(79, 1, 3))
        assertTrue(keys.onUp(79, 2, 5))
        assertTrue(keys.onUp(79, 1, 5))
        assertEquals(3, calls.size)
    }
}
