package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.*
import org.junit.Test

class VodRouteQualityTest {
    @Test fun missingActualIsShownOnceWithoutInventingUnknownQuality() {
        val names = mutableListOf("1080P")
        val values = mutableListOf(80)
        for (actual in listOf(0, 64, 64)) includePlayingQuality(names, values, actual, 0)
        assertEquals(listOf(64, 80), values)
        assertEquals(listOf("720P", "1080P"), names)
    }

    @Test fun reconnectDoesNotRepeatNoticeOrChangePreference() {
        val state = VodRoutingState()
        state.quality = VodRouteQuality(80, 64)
        assertTrue(state.shouldNotifyFallback(1, 2, 64))
        assertFalse(state.shouldNotifyFallback(1, 2, 64))
        assertTrue(state.shouldNotifyFallback(1, 3, 64))
        assertFalse(state.shouldNotifyFallback(1, 3, 80))
        assertFalse(state.shouldNotifyFallback(1, 3, 0))
        assertEquals(80, state.quality.requested)
    }
}
