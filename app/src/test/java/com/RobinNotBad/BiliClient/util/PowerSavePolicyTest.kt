package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerSavePolicyTest {

    @Test
    fun marqueeRespectsUserAndPowerSave() {
        assertTrue(PowerSavePolicy.allowMarquee(userEnabled = true, powerSave = false))
        assertFalse(PowerSavePolicy.allowMarquee(userEnabled = false, powerSave = false))
        assertFalse(PowerSavePolicy.allowMarquee(userEnabled = true, powerSave = true))
        assertFalse(PowerSavePolicy.allowMarquee(userEnabled = false, powerSave = true))
    }

    @Test
    fun islandRhythmDisabledOnlyInPowerSave() {
        assertTrue(PowerSavePolicy.allowIslandRhythm(powerSave = false))
        assertFalse(PowerSavePolicy.allowIslandRhythm(powerSave = true))
    }

    @Test
    fun roundListEffectRequiresUserAndRoundAndNoPowerSave() {
        assertTrue(PowerSavePolicy.allowRoundListEffect(userEnabled = true, roundEnabled = true, powerSave = false))
        assertFalse(PowerSavePolicy.allowRoundListEffect(userEnabled = false, roundEnabled = true, powerSave = false))
        assertFalse(PowerSavePolicy.allowRoundListEffect(userEnabled = true, roundEnabled = false, powerSave = false))
        assertFalse(PowerSavePolicy.allowRoundListEffect(userEnabled = true, roundEnabled = true, powerSave = true))
    }
}
