package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryDisplayPolicyTest {

    @Test
    fun textFormatsPercentOrNullWhenUnknown() {
        assertEquals("0%", BatteryDisplayPolicy.text(0))
        assertEquals("86%", BatteryDisplayPolicy.text(86))
        assertEquals("100%", BatteryDisplayPolicy.text(100))
        assertNull(BatteryDisplayPolicy.text(-1))
    }

    @Test
    fun toneIsNormalAboveThreshold() {
        assertEquals(BatteryDisplayPolicy.Tone.NORMAL, BatteryDisplayPolicy.tone(21, false))
        assertEquals(BatteryDisplayPolicy.Tone.NORMAL, BatteryDisplayPolicy.tone(100, false))
    }

    @Test
    fun toneIsLowAtOrBelowThreshold() {
        assertEquals(BatteryDisplayPolicy.Tone.LOW, BatteryDisplayPolicy.tone(20, false))
        assertEquals(BatteryDisplayPolicy.Tone.LOW, BatteryDisplayPolicy.tone(0, false))
    }

    @Test
    fun chargingWinsOverLow() {
        assertEquals(BatteryDisplayPolicy.Tone.CHARGING, BatteryDisplayPolicy.tone(10, true))
        assertEquals(BatteryDisplayPolicy.Tone.CHARGING, BatteryDisplayPolicy.tone(90, true))
    }

    @Test
    fun unknownPercentIsNormalUnlessCharging() {
        assertEquals(BatteryDisplayPolicy.Tone.NORMAL, BatteryDisplayPolicy.tone(-1, false))
        assertEquals(BatteryDisplayPolicy.Tone.CHARGING, BatteryDisplayPolicy.tone(-1, true))
    }
}
