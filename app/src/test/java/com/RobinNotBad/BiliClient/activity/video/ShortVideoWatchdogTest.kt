package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.player.PlayerState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShortVideoWatchdogTest {
    private val dog = ShortVideoWatchdog()
    private var clock = 0L

    private fun runUntilTimeout(weak: Boolean, sample: (Long) -> Long?) = runBlocking {
        dog.awaitStall({ clock }, { sample(clock) }, { weak }) {
            clock += 500
            check(clock <= 100_000)
        }
    }

    @Test fun bufferingWithoutPlayingStillTimesOut() {
        val buffering = PlayerState(isPrepared = true, isBuffering = true, currentPosition = 900L)
        assertNull(dog.samplePosition(buffering.copy(isBuffering = false)))
        assertEquals(900L, runUntilTimeout(true) { dog.samplePosition(buffering) })
        assertEquals(25_000L, clock)
        clock = 0L
        runUntilTimeout(false) { time ->
            dog.samplePosition(if (time < 5_000L) buffering.copy(isPlaying = true, isBuffering = false) else buffering)
        }
        assertEquals(12_000L, clock)
    }

    @Test fun fixedStateNeedsNoNewPlayerEvent() {
        assertEquals(1000L, runUntilTimeout(true) { 1000L })
        assertEquals(25_000L, clock)
        assertTrue(dog.reserve(clock))
        // 30 秒内同一次卡死不能重复消耗预算。
        assertFalse(dog.reserve(30_000))
        clock = 0
        dog.reset()
        runUntilTimeout(false) { 0 }
        assertEquals(12_000L, clock)
    }

    @Test fun pausedOrDraggingDoesNotAccumulateStallTime() {
        runUntilTimeout(true) { time ->
            when {
                time < 11_000 -> 9000L
                time < 41_000 -> null
                else -> 2000L
            }
        }
        assertEquals(66_000L, clock)
    }

    @Test fun seekAndRebuildPreserveBudgetUntilRealProgress() {
        assertTrue(dog.reserve(0))
        assertFalse(dog.reserve(7999))
        assertTrue(dog.reserve(8000))
        clock = 9000
        runUntilTimeout(false) {
            if (it == 19_000L) dog.resetBaseline()
            1000L
        }
        assertEquals(31_000L, clock)
        assertFalse(dog.reserve(clock))
        runUntilTimeout(false) { it.coerceAtMost(37_000L) }
        assertTrue(dog.reserve(clock))
    }
}
