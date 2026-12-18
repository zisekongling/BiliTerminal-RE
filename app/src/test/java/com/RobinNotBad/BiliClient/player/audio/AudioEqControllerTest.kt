package com.RobinNotBad.BiliClient.player.audio

import org.junit.Assert.*
import org.junit.Test

class AudioEqControllerTest {
    private val layout = AudioEqLayout(-1250, 1000, listOf(60, 1000, 8000))

    private class Device(var caps: AudioEqLayout?, val bands: MutableList<Int>) : EqDevice {
        override var hasControl = true
        private var on = false
        override val enabled get() = on
        var closed = false
        var rejectEnable = false
        var failOnce = -1
        val writes = mutableListOf<Pair<Int, Int>>()
        val enables = mutableListOf<Boolean>()
        override fun setEnabled(value: Boolean): Boolean {
            enables += value
            if (value && rejectEnable) return false
            on = value
            return true
        }
        override fun layout() = caps
        override fun readBand(index: Int) = bands[index]
        override fun writeBand(index: Int, mb: Int) {
            if (index == failOnce) { failOnce = -1; throw IllegalStateException("模拟音频路由变化") }
            writes += index to mb
            bands[index] = mb
        }
        override fun close() { closed = true }
    }

    @Test fun profileFollowsActualBandFrequenciesOnANewRouteAndClampsItsSmallerRange() {
        val profile = AudioEqCurve.from(layout, listOf(-1400, 200, 1100))!!
        assertEquals("60:-1250,1000:200,8000:1000", profile.encode())
        assertEquals(listOf(600, -500, 200), AudioEqCurve.decode(profile.encode())
            .levels(AudioEqLayout(-500, 600, listOf(9000, 80, 1200))))
        assertNull(AudioEqCurve.from(layout, listOf(3)))
        listOf("bad", "60:99999", "60:4,60:5", "0:5", "20:3,").forEach {
            assertTrue(AudioEqCurve.decode(it).isEmpty)
        }
    }

    @Test fun bypassProbeReadsCapabilitiesAndReleasesWithoutEnablingOrWriting() {
        val probe = Device(layout, mutableListOf(5, 10, 30))
        var opens = 0
        val controller = AudioEqController { opens++; probe }
        assertNull(controller.editor(0, AudioEqCurve.EMPTY))
        assertEquals(0, opens)
        val state = controller.editor(3, AudioEqCurve.EMPTY)!!
        assertEquals(listOf(0, 0, 0), state.currentLevels)
        assertEquals(layout, state.layout)
        assertTrue(probe.closed)
        assertTrue(probe.enables.isEmpty())
        assertTrue(probe.writes.isEmpty())
    }

    @Test fun appliesExactLevelsAndDisablesOnlyOwnedEffectOnBypassOrSessionReplacement() {
        val devices = mutableListOf<Device>()
        val sessions = mutableListOf<Int>()
        val controller = AudioEqController { id ->
            sessions += id
            Device(layout, mutableListOf(0, 0, 0)).also { devices += it }
        }
        val profile = AudioEqCurve.from(layout, listOf(-300, 0, 450))!!
        assertTrue(controller.apply(41, AudioEqPreset.CUSTOM, profile, layout))
        assertEquals(listOf(-300, 0, 450), devices[0].bands)
        assertEquals(listOf(-300, 0, 450), controller.editor(41, profile)!!.currentLevels)
        assertTrue(devices[0].enabled)
        assertTrue(controller.apply(42, AudioEqPreset.CUSTOM, profile))
        assertTrue(devices[0].closed)
        assertFalse(devices[0].enabled)
        assertEquals(listOf(41, 42), sessions)
        assertTrue(controller.apply(42, AudioEqPreset.ORIGINAL, profile))
        assertTrue(devices[1].closed)
        assertFalse(devices[1].enabled)
        assertEquals(AudioEqPreset.ORIGINAL, controller.applied)
    }

    @Test fun failuresDoNotPersistOrPartiallyApplyPresetAndDoNotTouchChangedLayouts() {
        val d = Device(layout, mutableListOf(0, 0, 0))
        val controller = AudioEqController { d }
        val before = listOf(-100, 0, 300)
        val profile = AudioEqCurve.from(layout, before)!!
        assertTrue(controller.apply(10, AudioEqPreset.CUSTOM, profile))
        d.failOnce = 1
        assertFalse(controller.apply(10, AudioEqPreset.BASS_BOOST, profile))
        assertTrue(d.enabled)
        assertEquals(before, d.bands)
        assertEquals(AudioEqPreset.CUSTOM, controller.applied)
        d.caps = layout.copy(frequenciesHz = listOf(110, 500, 5000))
        val n = d.writes.size
        assertFalse(controller.apply(10, AudioEqPreset.CUSTOM, profile, layout))
        assertEquals(n, d.writes.size)
        assertFalse(d.closed)
    }

    @Test fun unsupportedOrDeniedEffectNeverReportsAppliedAndReleasesNativeHandle() {
        val profile = AudioEqCurve.from(layout, listOf(10, 0, 0))!!
        val missing = AudioEqController { throw UnsupportedOperationException() }
        assertNull(missing.editor(7, profile))
        assertFalse(missing.apply(7, AudioEqPreset.BASS_BOOST, profile))
        val devices = listOf(
            Device(layout, mutableListOf(0, 0, 0)).apply { hasControl = false },
            Device(layout.copy(lowMb = 3), mutableListOf(0, 0, 0)),
            Device(layout, mutableListOf(0, 0, 0)).apply { rejectEnable = true },
        )
        for (d in devices) {
            val controller = AudioEqController { d }
            assertFalse(controller.apply(7, AudioEqPreset.CUSTOM, profile))
            assertEquals(AudioEqPreset.ORIGINAL, controller.applied)
            assertTrue(d.closed)
            assertFalse(d.enabled)
            assertEquals(listOf(0, 0, 0), d.bands)
        }
    }

    @Test fun losingControlClosesOurHandleWithoutDisablingTheNewOwner() {
        val d = Device(layout, mutableListOf(0, 0, 0))
        val controller = AudioEqController { d }
        assertTrue(controller.apply(9, AudioEqPreset.VOCAL_CLEAR, AudioEqCurve.EMPTY))
        d.hasControl = false
        val history = d.enables.toList()
        assertFalse(controller.apply(9, AudioEqPreset.BASS_BOOST, AudioEqCurve.EMPTY))
        assertTrue(d.closed)
        assertEquals(history, d.enables)
        assertEquals(AudioEqPreset.ORIGINAL, controller.applied)
    }

    @Test fun anActiveEditorReportsTheSoundItReadAndItsActualMode() {
        val d = Device(layout, mutableListOf(0, 0, 0))
        val controller = AudioEqController { d }
        val saved = AudioEqCurve.decode("60:150,1000:0,8000:-400")
        assertTrue(controller.apply(5, AudioEqPreset.VOCAL_CLEAR, saved))
        val state = controller.editor(5, saved)!!
        assertEquals(AudioEqPreset.VOCAL_CLEAR, state.activePreset)
        assertEquals(d.bands, state.currentLevels)
        assertEquals(listOf(150, 0, -400), state.savedCustom.levels(layout))
    }
}
