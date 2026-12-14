package com.RobinNotBad.BiliClient.ui.widget

import com.RobinNotBad.BiliClient.util.IslandState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandTickPolicyTest {

    @Test
    fun idleTimeAlignsToNextMinuteAndCapsAt15s() {
        assertEquals(
            15_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.TIME,
                hasBurst = false,
                downloading = false,
                charging = false,
                rotateMs = 0L,
                powerSave = false,
                nowWallMs = 60_000L * 10 + 10_000L
            )
        )
        assertEquals(
            4_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.TIME,
                hasBurst = false,
                downloading = false,
                charging = false,
                rotateMs = 0L,
                powerSave = false,
                nowWallMs = 60_000L * 10 + 56_000L
            )
        )
        assertEquals(
            1_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.TIME,
                hasBurst = false,
                downloading = false,
                charging = false,
                rotateMs = 0L,
                powerSave = false,
                nowWallMs = 60_000L * 10 + 59_800L
            )
        )
    }

    @Test
    fun playingSlowsTo3sUnlessFastRotating() {
        assertEquals(
            3_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.PLAYING,
                hasBurst = false,
                downloading = false,
                charging = false,
                rotateMs = 0L,
                powerSave = false,
                nowWallMs = 1_000L
            )
        )
        assertEquals(
            1_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.PLAYING,
                hasBurst = false,
                downloading = false,
                charging = false,
                rotateMs = 3_000L,
                powerSave = false,
                nowWallMs = 1_000L
            )
        )
    }

    @Test
    fun burstDownloadAndNonPowerSaveChargingStayAt1s() {
        assertEquals(
            1_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.TIME,
                hasBurst = true,
                downloading = false,
                charging = false,
                rotateMs = 0L,
                powerSave = false,
                nowWallMs = 1_000L
            )
        )
        assertEquals(
            1_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.BATTERY,
                hasBurst = false,
                downloading = false,
                charging = true,
                rotateMs = 0L,
                powerSave = false,
                nowWallMs = 1_000L
            )
        )
        assertEquals(
            15_000L,
            IslandTickPolicy.nextTickDelayMs(
                state = IslandState.BATTERY,
                hasBurst = false,
                downloading = false,
                charging = true,
                rotateMs = 0L,
                powerSave = true,
                nowWallMs = 10_000L
            )
        )
    }

    @Test
    fun breathFrameThrottlesTo15FpsAndSignificantAlphaDelta() {
        assertTrue(IslandTickPolicy.shouldDrawBreathFrame(100L, -1L, 140, -1))
        assertFalse(IslandTickPolicy.shouldDrawBreathFrame(130L, 100L, 200, 140))
        assertFalse(IslandTickPolicy.shouldDrawBreathFrame(180L, 100L, 142, 140))
        assertTrue(IslandTickPolicy.shouldDrawBreathFrame(180L, 100L, 145, 140))
    }
}
