package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 站内反馈 744：一个读数没有 seek 序号，旧起点及中间落点都不能冒充最终落点。 */
class OverlappingSeekReadbackTest {
    private val window = SeekSettleHoldPolicy.Window()

    private fun burst() {
        window.begin(30_000, 40_000, 0)
        window.begin(40_000, 50_000, 15)
        window.begin(50_000, 40_000, 30)
    }

    @Test fun reverseRejectsNativeOriginAndIntermediatePositions() {
        burst()
        assertTrue(window.shouldHold(30_000, 60, 1f))
        assertTrue(window.shouldHold(50_000, 80, 1f))
        assertFalse(window.shouldHold(40_000, 100, 1f))
    }

    @Test fun ambiguousFirstLandingCannotReleaseALateIntermediateJump() {
        burst()
        assertFalse(window.shouldHold(40_000, 60, 1f))
        assertTrue(window.shouldHold(50_000, 310, 1f))
        assertTrue(window.shouldHold(30_000, 560, 1f))
        assertFalse(window.shouldHold(40_750, 810, 1f))
    }

    @Test fun sameDirectionBurstKeepsLatestTarget() {
        window.begin(30_000, 40_000, 0)
        window.begin(40_000, 50_000, 100)
        assertTrue(window.shouldHold(40_000, 200, 1f))
        assertFalse(window.shouldHold(50_000, 500, 1f))
    }

    @Test fun reverseBackToTheStartingPositionStillRejectsTheSupersededTarget() {
        window.begin(30_000, 40_000, 0)
        window.begin(40_000, 30_000, 50)
        assertFalse(window.shouldHold(30_000, 100, 1f))
        assertTrue(window.shouldHold(40_000, 350, 1f))
    }

    @Test fun threeSecondStepDoesNotAcceptThePreviousTargetAsWithinTolerance() {
        window.begin(30_000, 33_000, 0)
        window.begin(33_000, 36_000, 50)
        assertTrue(window.shouldHold(33_000, 100, 1f))
        assertFalse(window.shouldHold(36_100, 150, 1f))
    }

    @Test fun acceptsPlaybackAtThreeTimesAndAfterBuffering() {
        burst()
        assertFalse(window.shouldHold(40_000, 100, 3f))
        assertFalse(window.shouldHold(40_000, 350, 3f))
        assertFalse(window.shouldHold(40_750, 600, 3f))
        assertFalse(window.shouldHold(43_750, 1600, 3f))
    }

    @Test fun afterFourSecondsAcceptsTheActualPositionAndStartsFresh() {
        burst()
        assertTrue(window.shouldHold(30_000, 4029, 1f))
        assertFalse(window.shouldHold(30_000, 4030, 1f))
        window.begin(30_000, 40_000, 4100)
        assertFalse(window.shouldHold(50_000, 4200, 1f))
    }

    @Test fun settledSingleSeekIsNotAnOverlap() {
        window.begin(30_000, 40_000, 0)
        assertFalse(window.shouldHold(45_000, 20, 1f))
        window.begin(45_000, 30_000, 50)
        assertFalse(window.shouldHold(23_000, 80, 1f))
    }
}
