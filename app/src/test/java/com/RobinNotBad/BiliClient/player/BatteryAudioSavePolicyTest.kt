package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryAudioSavePolicyTest {

    @Test
    fun promptsWhenAllConditionsMet() {
        assertTrue(
            BatteryAudioSavePolicy.shouldPrompt(
                enabled = true,
                isAudioOnlyMode = false,
                isLocalAudioFile = false,
                isLiveMode = false,
                isPrepared = true,
                isLocked = false,
                batteryPercent = 20,
                charging = false,
                threshold = 20,
                alreadyPrompted = false
            )
        )
    }

    @Test
    fun blocksWhenAudioOnlyLiveLocalLockedOrDisabled() {
        fun check(
            enabled: Boolean = true,
            audioOnly: Boolean = false,
            localAudio: Boolean = false,
            live: Boolean = false,
            prepared: Boolean = true,
            locked: Boolean = false,
            percent: Int = 15,
            charging: Boolean = false,
            prompted: Boolean = false
        ) = BatteryAudioSavePolicy.shouldPrompt(
            enabled, audioOnly, localAudio, live, prepared, locked, percent, charging, 20, prompted
        )

        assertFalse(check(enabled = false))
        assertFalse(check(audioOnly = true))
        assertFalse(check(localAudio = true))
        assertFalse(check(live = true))
        assertFalse(check(prepared = false))
        assertFalse(check(locked = true))
        assertFalse(check(percent = -1))
        assertFalse(check(percent = 21))
        assertFalse(check(charging = true))
        assertFalse(check(prompted = true))
    }

    @Test
    fun rearmFollowsBatteryLowHysteresis() {
        assertFalse(BatteryAudioSavePolicy.shouldRearm(25, charging = false, threshold = 20))
        assertTrue(BatteryAudioSavePolicy.shouldRearm(26, charging = false, threshold = 20))
        assertTrue(BatteryAudioSavePolicy.shouldRearm(15, charging = true, threshold = 20))
    }
}
