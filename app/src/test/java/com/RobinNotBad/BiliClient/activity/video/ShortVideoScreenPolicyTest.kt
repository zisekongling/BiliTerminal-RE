package com.RobinNotBad.BiliClient.activity.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortVideoScreenPolicyTest {
    @Test fun initialActionUsesCurrentWindowRatherThanClipsAspectRatio() {
        assertTrue(ShortVideoScreenPolicy.nextLandscape(null, 240, 360, true))
        assertFalse(ShortVideoScreenPolicy.nextLandscape(null, 360, 240, false))
        assertTrue(ShortVideoScreenPolicy.nextLandscape(null, 240, 240, false))
        assertFalse(ShortVideoScreenPolicy.nextLandscape(null, 0, 0, true))
    }

    @Test fun secondTapReversesEvenWhileSystemIsStillTurning() {
        assertFalse(ShortVideoScreenPolicy.nextLandscape(true, 240, 360, false))
        assertTrue(ShortVideoScreenPolicy.nextLandscape(false, 360, 240, true))
    }

    @Test fun workaroundAloneOrNativeRotationNeverTurnsTheViews() {
        assertFalse(ShortVideoScreenPolicy.turnViewport(null, true, 240, 360, false))
        assertFalse(ShortVideoScreenPolicy.turnViewport(true, false, 240, 360, false))
        assertFalse(ShortVideoScreenPolicy.turnViewport(true, true, 0, 360, false))
    }

    @Test fun softwareTurnOnlyWhenTheRequestedOrientationIsMissing() {
        assertTrue(ShortVideoScreenPolicy.turnViewport(true, true, 240, 360, false))
        assertFalse(ShortVideoScreenPolicy.turnViewport(true, true, 360, 240, false))
        assertTrue(ShortVideoScreenPolicy.turnViewport(false, true, 360, 240, true))
        assertFalse(ShortVideoScreenPolicy.turnViewport(false, true, 240, 360, false))
    }

    @Test fun manualLandscapeOnASquareWatchUsesSystemOrientationToDecide() {
        assertTrue(ShortVideoScreenPolicy.turnViewport(true, true, 240, 240, false))
        assertFalse(ShortVideoScreenPolicy.turnViewport(true, true, 240, 240, true))
    }

    @Test fun fallbackOnlyWhenSystemIgnoredThePendingRequest() {
        assertTrue(ShortVideoScreenPolicy.needsSoftwareFallback(true, false, false))
        assertTrue(ShortVideoScreenPolicy.needsSoftwareFallback(false, false, true))
        assertFalse(ShortVideoScreenPolicy.needsSoftwareFallback(true, false, true))
        assertFalse(ShortVideoScreenPolicy.needsSoftwareFallback(true, true, false))
        assertFalse(ShortVideoScreenPolicy.needsSoftwareFallback(null, false, false))
    }
}
