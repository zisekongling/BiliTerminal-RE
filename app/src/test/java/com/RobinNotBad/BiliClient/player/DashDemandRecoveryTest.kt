package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.player.DashDemandRecovery.Action.*
import com.RobinNotBad.BiliClient.player.DashDemandGaps.Track.*
import org.junit.Assert.*
import org.junit.Test

class DashDemandRecoveryTest {
    @Test fun subSecondTailAndUnknownDurationDoNotTurnFaultIntoNaturalEnd() {
        for ((position, duration) in listOf(9580L to 10000, 12000L to 0)) {
            val policy = DashDemandRecovery()
            assertEquals(NORMAL, policy.plan(false, true, null, position, duration).action)
            assertEquals(DashDemandRecovery.Plan(REOPEN, position), policy.plan(true, true, null, position, duration))
            assertEquals(FALLBACK, policy.plan(true, true, null, position, duration).action)
        }
    }

    @Test fun pausedFaultWaitsWithoutSpendingReopenAndExplicitZeroWins() {
        val p = DashDemandRecovery()
        repeat(4) { assertEquals(HOLD, p.plan(true, false, null, 15000, 0).action) }
        assertEquals(DashDemandRecovery.Plan(REOPEN, 0), p.plan(true, true, 0, 15000, 0))
    }

    @Test fun pauseAndResumeWithoutFaultDoesNotRestartOrRewind() {
        val p = DashDemandRecovery()
        for (play in listOf(false, true)) assertEquals(NORMAL, p.plan(false, play, null, 9999, 10000).action)
        assertEquals(9999L, p.plan(true, true, null, 10000, 10000).position)
    }

    @Test fun explicitEndIsNotRewrittenToGapOrLastFrame() {
        assertEquals(10000L, DashDemandRecovery().plan(true, false, 10000L, 400, 10000).position)
    }

    @Test fun oldEpochCancelledSocketAndLateOldFailureCannotPoisonCurrentDemand() {
        val g = DashDemandGaps()
        val old = g.begin(g.epoch, VIDEO, 0L..999L)
        g.invalidate()
        g.finish(old, 3)
        assertFalse(g.interrupted())
        val cancelled = g.begin(g.epoch, VIDEO, 0L..999L)
        g.cancel(cancelled)
        g.finish(cancelled, 100)
        assertFalse(g.interrupted())
        val late = g.begin(g.epoch, VIDEO, 0L..999L)
        g.finish(g.begin(g.epoch, VIDEO, 10L..999L), 1000)
        g.finish(late, 10)
        assertFalse(g.interrupted())
    }

    @Test fun lateUserSeekIncludingZeroWinsDuringSerialHandoff() {
        val h = DashDemandHandoff()
        assertEquals(500L, h.userSeek(500))
        h.openedWindowAt(500)
        assertNull(h.changedWindowTarget())
        assertEquals(1200L, h.userSeek(1200))
        assertEquals(0L, h.userSeek(0))
        assertEquals(0L, h.changedWindowTarget())
        h.openedWindowAt(null)
        assertNull("MPD 在本实例就绪后通过正常 seek 通道应用目标", h.changedWindowTarget())
    }

    @Test fun trueMiddleGapsFromConcurrentTracksAndReadersDoNotOverwriteOneAnother() {
        val g = DashDemandGaps()
        g.finish(g.begin(g.epoch, VIDEO, 400L..700L), 410)
        g.finish(g.begin(g.epoch, AUDIO, 400L..700L), 690)
        g.finish(g.begin(g.epoch, VIDEO, 440L..600L), 601)
        g.finish(g.begin(g.epoch, VIDEO, 410L..439L), 440)
        g.finish(g.begin(g.epoch, VIDEO, 601L..700L), 701)
        assertTrue(g.interrupted())
        g.finish(g.begin(g.epoch, AUDIO, 690L..700L), 701)
        assertFalse(g.interrupted())
    }
}
