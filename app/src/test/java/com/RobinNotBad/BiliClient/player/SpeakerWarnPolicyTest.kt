package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [SpeakerWarnPolicy] 纯逻辑单测（覆盖触发判据、耳机设备识别、音量换算与选项映射）。 */
class SpeakerWarnPolicyTest {

    @Test
    fun shouldWarn_disabled_returnsFalse() {
        assertFalse(
            SpeakerWarnPolicy.shouldWarn(
                enabled = false,
                alreadyPrompted = false,
                headsetConnected = false,
                systemVolume = 5,
                effectiveGainPercent = 100,
                silentStart = false
            )
        )
    }

    @Test
    fun shouldWarn_alreadyPrompted_returnsFalse() {
        assertFalse(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = true,
                headsetConnected = false,
                systemVolume = 5,
                effectiveGainPercent = 100,
                silentStart = false
            )
        )
    }

    @Test
    fun shouldWarn_headsetConnected_returnsFalse() {
        assertFalse(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = false,
                headsetConnected = true,
                systemVolume = 5,
                effectiveGainPercent = 100,
                silentStart = false
            )
        )
    }

    @Test
    fun shouldWarn_silentStart_returnsFalse() {
        assertFalse(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = false,
                headsetConnected = false,
                systemVolume = 5,
                effectiveGainPercent = 100,
                silentStart = true
            )
        )
    }

    @Test
    fun shouldWarn_systemVolumeZero_returnsFalse() {
        assertFalse(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = false,
                headsetConnected = false,
                systemVolume = 0,
                effectiveGainPercent = 100,
                silentStart = false
            )
        )
    }

    @Test
    fun shouldWarn_gainZeroOrNegative_returnsFalse() {
        assertFalse(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = false,
                headsetConnected = false,
                systemVolume = 5,
                effectiveGainPercent = 0,
                silentStart = false
            )
        )
        assertFalse(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = false,
                headsetConnected = false,
                systemVolume = 5,
                effectiveGainPercent = -10,
                silentStart = false
            )
        )
    }

    @Test
    fun shouldWarn_systemVolumeReadFailed_stillWarns() {
        assertTrue(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = false,
                headsetConnected = false,
                systemVolume = -1,
                effectiveGainPercent = 80,
                silentStart = false
            )
        )
    }

    @Test
    fun shouldWarn_unmutedSpeakerOutput_returnsTrue() {
        assertTrue(
            SpeakerWarnPolicy.shouldWarn(
                enabled = true,
                alreadyPrompted = false,
                headsetConnected = false,
                systemVolume = 8,
                effectiveGainPercent = 100,
                silentStart = false
            )
        )
    }

    @Test
    fun hasHeadsetOutput_detectsAllHeadsetTypesAndRejectsSpeakerOnly() {
        assertFalse(SpeakerWarnPolicy.hasHeadsetOutput(emptyList()))
        assertFalse(SpeakerWarnPolicy.hasHeadsetOutput(listOf(1, 2))) // earpiece / speaker

        val headsetTypes = listOf(
            SpeakerWarnPolicy.TYPE_WIRED_HEADSET,
            SpeakerWarnPolicy.TYPE_WIRED_HEADPHONES,
            SpeakerWarnPolicy.TYPE_BLUETOOTH_SCO,
            SpeakerWarnPolicy.TYPE_BLUETOOTH_A2DP,
            SpeakerWarnPolicy.TYPE_USB_DEVICE,
            SpeakerWarnPolicy.TYPE_USB_HEADSET,
            SpeakerWarnPolicy.TYPE_HEARING_AID,
            SpeakerWarnPolicy.TYPE_BLE_HEADSET,
            SpeakerWarnPolicy.TYPE_BLE_SPEAKER
        )
        for (type in headsetTypes) {
            assertTrue("type=$type should count as headset", SpeakerWarnPolicy.hasHeadsetOutput(listOf(2, type)))
        }
    }

    @Test
    fun volumePercentOrNull_calculatesAndClampsOrReturnsNull() {
        assertEquals(0, SpeakerWarnPolicy.volumePercentOrNull(0, 15))
        assertEquals(50, SpeakerWarnPolicy.volumePercentOrNull(5, 10))
        assertEquals(100, SpeakerWarnPolicy.volumePercentOrNull(15, 15))
        assertEquals(100, SpeakerWarnPolicy.volumePercentOrNull(20, 15))

        assertNull(SpeakerWarnPolicy.volumePercentOrNull(-1, 15))
        assertNull(SpeakerWarnPolicy.volumePercentOrNull(5, 0))
        assertNull(SpeakerWarnPolicy.volumePercentOrNull(5, -1))
    }

    @Test
    fun choiceAt_mapsIndicesCorrectly() {
        assertEquals(SpeakerWarnPolicy.Choice.MUTE_PLAY, SpeakerWarnPolicy.choiceAt(0))
        assertEquals(SpeakerWarnPolicy.Choice.CONTINUE, SpeakerWarnPolicy.choiceAt(1))
        assertEquals(SpeakerWarnPolicy.Choice.CANCEL, SpeakerWarnPolicy.choiceAt(2))
        assertEquals(SpeakerWarnPolicy.Choice.CANCEL, SpeakerWarnPolicy.choiceAt(-1))
        assertEquals(SpeakerWarnPolicy.Choice.CANCEL, SpeakerWarnPolicy.choiceAt(99))
    }
}
