package com.RobinNotBad.BiliClient.player.audio

import org.junit.Assert.*
import org.junit.Test

class AudioEqCurvePlotTest {
    private val layout = AudioEqLayout(-1500, 1000, listOf(4000, 250, 1000))
    private val saved = AudioEqCurve.decode("250:-250,1000:150,4000:600")
    private val state = AudioEqEditorState(7, layout, listOf(200, -75, 40), saved,
        activePreset = AudioEqPreset.VOCAL_CLEAR)

    @Test fun xIsLogFrequencyAndGainTracksItsNativeUnsortedBand() {
        val plot = AudioEqCurvePlot(layout)
        val points = plot.points(listOf(-2000, 1300, 0))
        assertEquals(listOf(250, 1000, 4000), points.map { it.hz })
        assertEquals(listOf(0f, 0.5f, 1f), points.map { it.x })
        assertEquals(listOf(0f, 0.4f, 1f), points.map { it.y })
        assertEquals(0.4f, plot.y(0), 0f)
    }

    @Test fun plotNeverInventsBandsForUnusableOrSingleBandLayouts() {
        assertTrue(AudioEqCurvePlot(layout).points(listOf(0)).isEmpty())
        assertTrue(AudioEqCurvePlot(layout.copy(frequenciesHz = emptyList())).points(emptyList()).isEmpty())
        assertTrue(AudioEqCurvePlot(layout.copy(frequenciesHz = listOf(60, 60))).points(listOf(0, 0)).isEmpty())
        val single = AudioEqCurvePlot(layout.copy(frequenciesHz = listOf(1400))).points(listOf(200)).single()
        assertEquals(0.5f, single.x, 0f)
        assertEquals(1400, single.hz)
    }

    @Test fun showsTheCurrentSoundFirstAndRestoresSavedCustomOnlyOnRequest() {
        val draft = AudioEqDraft(state)
        assertEquals(state.currentLevels, draft.levels)
        assertEquals(AudioEqPreset.VOCAL_CLEAR, draft.preset)
        assertTrue(draft.select(AudioEqPreset.CUSTOM))
        assertEquals(listOf(600, -250, 150), draft.levels)
        draft.editBand(0, 9999)
        assertEquals(listOf(1000, -250, 150), draft.levels)
        assertEquals(listOf(600, -250, 150), state.savedCustom.levels(layout))
        assertTrue(draft.select(AudioEqPreset.ORIGINAL))
        assertEquals(listOf(0, 0, 0), draft.levels)
        assertEquals(AudioEqPreset.ORIGINAL, draft.preset)
    }

    @Test fun presetPreviewUsesTheSameNativeTargetsAndAnActualEditOverridesThePreset() {
        val draft = AudioEqDraft(state.copy(savedCustom = AudioEqCurve.EMPTY))
        assertFalse(draft.select(AudioEqPreset.CUSTOM))
        assertTrue(draft.select(AudioEqPreset.BASS_BOOST))
        val targets = layout.frequenciesHz.map {
            AudioEqPreset.BASS_BOOST.bandLevelForHz(it, layout.lowMb.toShort(), layout.highMb.toShort()).toInt()
        }
        assertEquals(targets, draft.levels)
        draft.editBand(0, targets.first())
        assertEquals(AudioEqPreset.BASS_BOOST, draft.preset)
        draft.editBand(0, targets.first() - 100)
        assertEquals(AudioEqPreset.CUSTOM, draft.preset)
        assertEquals(targets.drop(1), draft.levels.drop(1))
        draft.flatten()
        assertEquals(listOf(0, 0, 0), draft.levels)
        assertEquals(AudioEqPreset.CUSTOM, draft.preset)
    }
}
