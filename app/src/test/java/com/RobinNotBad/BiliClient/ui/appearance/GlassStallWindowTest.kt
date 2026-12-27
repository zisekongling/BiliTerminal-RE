package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.*
import org.junit.Test

class GlassStallWindowTest {
    @Test fun oneSustainedForegroundStallTripsWithoutWaitingForASecondFailure() {
        val monitor = GlassStallWindow()
        for (t in listOf(0L, 2_000L, 4_000L, 6_000L)) assertFalse(monitor.sample(t, true))
        assertTrue(monitor.sample(8_000, true))
    }
    @Test fun deliveredMainHeartbeatSeparatesBriefStalls() {
        val monitor = GlassStallWindow()
        for (t in 0L..24_000L step 2_000) assertFalse(monitor.sample(t, t % 8_000 != 0L))
    }
    @Test fun screenOffOrBackgroundCannotBuildCreditTowardsTheNextStall() {
        val monitor = GlassStallWindow()
        for (t in 0L..6_000L step 2_000) assertFalse(monitor.sample(t, true))
        assertFalse(monitor.sample(8_000, false))
        for (t in 10_000L..16_000L step 2_000) assertFalse(monitor.sample(t, true))
        assertTrue(monitor.sample(18_000, true))
    }
    @Test fun sleepingDeviceSuspendedProcessAndNormalRelaunchAreNotEvidence() {
        val monitor = GlassStallWindow()
        for (t in 0L..6_000L step 2_000) assertFalse(monitor.sample(t, true))
        for (t in 500_000L..506_000L step 2_000) assertFalse(monitor.sample(t, true))
        assertFalse(GlassStallWindow().sample(508_000, true))
    }
}
