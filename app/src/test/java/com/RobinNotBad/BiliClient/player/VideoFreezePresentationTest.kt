package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.player.VideoFreezeDetector.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFreezePresentationTest {
    // At the actual watchdog's 250ms cadence. Native FPS is deliberately not a TextureView input:
    // the current IJK getter returns the last rendered FPS even if no further frame is submitted.
    private class Run {
        val d = VideoFreezeDetector()
        var t = 0L
        var pos = 0
        var seq = 0L
        val actions = mutableListOf<Action>()
        val item = VideoFreezeDetector.Content(1L, 11L, 0L, 0, null)
        fun prepare(same: Boolean = true) {
            d.onPlayerReplaced()
            d.onPrepare(if (same) item else item.copy(cid = 12L, page = 1))
        }
        fun tick(frames: Int = 0, advance: Int = 250, eligible: Boolean = true, elapsed: Long = 250L) {
            seq += frames
            pos += advance
            t += elapsed
            val a = d.onTextureSample(eligible, pos, seq, t)
            if (a != Action.NONE) actions += a
        }
        fun output(n: Int = 5) = repeat(n) { tick(frames = 6) }
        fun stopped(n: Int = 24) = repeat(n) { tick() }
    }

    @Test fun duplicatePresentationWithAdvancingAudioRecoversWithoutFpsDecay() = Run().run {
        prepare(); output(); stopped(); assertEquals(listOf(Action.REBUILD), actions)
    }

    @Test fun repeatedPrepareAndReplacementKeepBudgetAndCooldownAcrossSameContent() = Run().run {
        prepare(); output()
        // Mirror the actual callbacks: replace/prepare only after the watchdog requested recovery.
        repeat(320) {
            val old = actions.size
            tick()
            if (actions.size > old && actions.last() == Action.REBUILD) { prepare(); output() }
        }
        assertEquals(listOf(Action.REBUILD, Action.REBUILD, Action.GIVE_UP), actions)
        assertEquals(2, d.rebuildCount)
    }

    @Test fun aNewEpisodeOrExplicitRetryReceivesItsOwnBudget() = Run().run {
        prepare(); output(); stopped()
        prepare(same = false); assertEquals(0, d.rebuildCount)
        output(); stopped()
        d.onNewSource(); assertEquals(0, d.rebuildCount); output(); stopped()
        assertEquals(listOf(Action.REBUILD, Action.REBUILD, Action.REBUILD), actions)
    }

    @Test fun longHealthyRunOnSameItemCanRearmAfterASecondFailure() = Run().run {
        prepare(); output(); stopped(); prepare()
        output(70); assertEquals(0, d.rebuildCount)
        stopped(); assertEquals(listOf(Action.REBUILD, Action.REBUILD), actions)
    }

    @Test fun unsupportedOrSparsePresentationNeverArms() = Run().run {
        prepare(); stopped(80); tick(frames = 1); stopped(80)
        repeat(20) { tick(frames = 1); stopped(12) }
        assertEquals(emptyList<Action>(), actions)
        assertEquals(Action.NONE, d.onTextureSample(true, pos, -1, t))
    }

    @Test fun pauseSeekBufferingAndDetachedSurfaceRequireFreshEvidence() = Run().run {
        repeat(4) {
            output(); stopped(12); tick(eligible = false); stopped(30)
            assertEquals(emptyList<Action>(), actions)
        }
        output(); stopped(); assertEquals(listOf(Action.REBUILD), actions)
    }

    @Test fun stoppedOrBackwardPlayheadDoesNotCountAsAudioAdvancing() = Run().run {
        output(); stopped(12); repeat(20) { tick(advance = 0) }; tick(advance = -1500)
        stopped(10); assertEquals(emptyList<Action>(), actions)
    }

    @Test fun uiSchedulingGapIsNotObservedFrozenTime() = Run().run {
        output(); stopped(12); tick(elapsed = 6000); stopped()
        assertEquals(emptyList<Action>(), actions)
    }

    @Test fun quantizedAudioClockIsStillAdvancingAcrossSeveralEqualPolls() = Run().run {
        output()
        repeat(32) { tick(advance = if (it % 4 == 0) 1000 else 0) }
        assertEquals(listOf(Action.REBUILD), actions)
    }

    @Test fun stalePositiveLegacyFpsNeitherTriggersNorRefunds() {
        val d = VideoFreezeDetector()
        var t = 0L
        val acts = mutableListOf<Action>()
        fun sample(fps: Float) {
            t += 250
            val a = d.onSample(true, t.toInt(), fps, t)
            if (a != Action.NONE) acts += a
        }
        repeat(3) {
            sample(30f); repeat(75) { sample(30f) }; repeat(28) { sample(0f) }
        }
        assertEquals(listOf(Action.REBUILD, Action.REBUILD, Action.GIVE_UP), acts)
        assertEquals(true, d.awaitingManualRetry)
        d.onNewSource()
        assertEquals(false, d.awaitingManualRetry)
        assertEquals(0, d.rebuildCount)
    }

    @Test fun aSleepingLegacySamplerHasNotObservedADurationOfFreezing() {
        val d = VideoFreezeDetector()
        d.onSample(true, 0, 25f, 250)
        for (i in 2..9) assertEquals(Action.NONE, d.onSample(true, i*250, 0f, i*250L))
        assertEquals(Action.NONE, d.onSample(true, 10_000, 0f, 10_000L))
    }

    @Test fun invalidLegacyMetricsAreNotEvidence() {
        val d = VideoFreezeDetector()
        for (fps in listOf(Float.NaN, -1f, Float.NEGATIVE_INFINITY)) {
            d.onSample(true, 0, 30f, 250L)
            repeat(30) { assertEquals(Action.NONE, d.onSample(true, 1000 * it, fps, 500L + 250 * it)) }
        }
    }
}
