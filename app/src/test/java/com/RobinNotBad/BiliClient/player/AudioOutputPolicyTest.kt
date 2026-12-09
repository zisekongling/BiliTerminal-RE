package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AudioOutputPolicy]（26.12.08，反馈 #460）的纯函数单测。
 *
 * 三档 × 蓝牙通断是这块的全部行为面，另外补脏值与 0/100 两个边界。
 */
class AudioOutputPolicyTest {

    @Test
    fun normalKeepsGainWithOrWithoutBluetooth() {
        assertEquals(60, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_NORMAL, 60, false))
        assertEquals(60, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_NORMAL, 60, true))
    }

    @Test
    fun btOnlyIsSilentWithoutBluetooth() {
        assertEquals(0, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_BT_ONLY, 60, false))
    }

    @Test
    fun btOnlyKeepsGainWithBluetooth() {
        assertEquals(60, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_BT_ONLY, 60, true))
    }

    @Test
    fun muteIsSilentWithOrWithoutBluetooth() {
        assertEquals(0, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_MUTE, 60, false))
        assertEquals(0, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_MUTE, 60, true))
    }

    @Test
    fun boundariesStayAtZeroAndHundred() {
        assertEquals(0, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_NORMAL, 0, true))
        assertEquals(100, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_NORMAL, 100, false))
        assertEquals(100, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_BT_ONLY, 100, true))
    }

    @Test
    fun dirtyStoredGainIsClampedBeforeUse() {
        assertEquals(100, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_NORMAL, 999, false))
        assertEquals(0, AudioOutputPolicy.effectivePercent(AudioOutputPolicy.MODE_NORMAL, -20, false))
    }

    @Test
    fun dirtyModeFallsBackToNormal() {
        assertEquals(AudioOutputPolicy.MODE_NORMAL, AudioOutputPolicy.normalize(null))
        assertEquals(AudioOutputPolicy.MODE_NORMAL, AudioOutputPolicy.normalize(""))
        assertEquals(AudioOutputPolicy.MODE_NORMAL, AudioOutputPolicy.normalize("MUTE"))
        assertEquals(AudioOutputPolicy.MODE_NORMAL, AudioOutputPolicy.normalize("只有蓝牙"))
        assertEquals(60, AudioOutputPolicy.effectivePercent("MUTE", 60, false))
    }

    @Test
    fun knownModesRoundTripThroughNormalize() {
        AudioOutputPolicy.MODES.forEach { mode ->
            assertEquals(mode, AudioOutputPolicy.normalize(mode))
        }
    }

    @Test
    fun onlyMuteSilencesNotifications() {
        assertTrue(AudioOutputPolicy.isSilenced(AudioOutputPolicy.MODE_MUTE))
        assertFalse(AudioOutputPolicy.isSilenced(AudioOutputPolicy.MODE_BT_ONLY))
        assertFalse(AudioOutputPolicy.isSilenced(AudioOutputPolicy.MODE_NORMAL))
    }
}
