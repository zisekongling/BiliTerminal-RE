package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundScreenCompatTest {
    @Test
    fun brandWatchWithSquareSmallScreenFallsBack() {
        assertTrue(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 480,
                heightPx = 480,
                density = 2f,
                watchUi = false,
                brandHints = "OPPO Watch 4 Pro"
            )
        )
    }

    @Test
    fun wearUiWithUnknownBrandFallsBack() {
        assertTrue(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 454,
                heightPx = 454,
                density = 2f,
                watchUi = true,
                brandHints = "acme"
            )
        )
    }

    @Test
    fun rectangularWatchIsNotForcedRound() {
        assertFalse(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 402,
                heightPx = 476,
                density = 2f,
                watchUi = true,
                brandHints = "OPPO Watch"
            )
        )
    }

    @Test
    fun unknownSquareDeviceIsNotForcedRound() {
        assertFalse(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 480,
                heightPx = 480,
                density = 2f,
                watchUi = false,
                brandHints = "acme"
            )
        )
    }

    @Test
    fun largeRoundScreenIsNotTreatedAsWatchFallback() {
        assertFalse(
            RoundScreenCompat.isLikelyRoundWatch(
                widthPx = 800,
                heightPx = 800,
                density = 2f,
                watchUi = true,
                brandHints = "oppo"
            )
        )
    }

    @Test
    fun invalidDisplayMetricsAreRejected() {
        assertFalse(RoundScreenCompat.isLikelyRoundWatch(0, 0, 2f, true, "oppo"))
        assertFalse(RoundScreenCompat.isLikelyRoundWatch(480, 480, 0f, true, "oppo"))
    }
}
