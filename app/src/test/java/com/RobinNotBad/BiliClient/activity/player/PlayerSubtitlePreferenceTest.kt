package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.*
import org.junit.Test

class PlayerSubtitlePreferenceTest {
    @Test fun selectedLanguageFollowsBranchesInsteadOfMatchingOldIndex() {
        val p = PlayerSubtitlePreference()
        assertTrue(p.mayPromptAutomatically)
        p.notePickerShown()
        p.choose(" 简体中文 ", false, false)
        p.resetSource(true)
        val picked = p.carriedChoice as PlayerSubtitlePreference.Choice.Track
        assertTrue(picked.matches("简体中文", false))
        assertFalse(picked.matches("简体中文", true))
        assertFalse(picked.matches("English", false))
        assertFalse(p.mayPromptAutomatically)
        // If a branch has no matching track the choice survives to the next one.
        p.resetSource(true)
        assertEquals(picked, p.carriedChoice)
    }

    @Test fun offSurvivesBranchButManualSelectionCanReplaceIt() {
        val p = PlayerSubtitlePreference()
        p.choose(null, false, true)
        p.resetSource(true)
        assertEquals(PlayerSubtitlePreference.Choice.Off, p.carriedChoice)
        assertFalse(p.mayPromptAutomatically)
        p.choose("English", false, false)
        p.resetSource(true)
        assertEquals(PlayerSubtitlePreference.Choice.Track("English", false), p.carriedChoice)
    }

    @Test fun dismissedAutoPickerDoesNotAppearAgainOnBranch() {
        val p = PlayerSubtitlePreference()
        p.notePickerShown()
        p.resetSource(true)
        assertNull(p.carriedChoice)
        assertFalse(p.mayPromptAutomatically)
    }

    @Test fun firstTrackMayPromptWhenPreviousSegmentHadNone() {
        val p = PlayerSubtitlePreference()
        p.resetSource(true)
        assertNull(p.carriedChoice)
        assertTrue(p.mayPromptAutomatically)
    }

    @Test fun newVideoOrOrdinaryPartResetsPreference() {
        val p = PlayerSubtitlePreference()
        p.notePickerShown()
        p.choose("English", true, false)
        p.resetSource(true)
        assertNotNull(p.carriedChoice)
        p.resetSource(false)
        assertNull(p.choice)
        assertNull(p.carriedChoice)
        assertTrue(p.mayPromptAutomatically)
    }
    @Test
    fun manualChoiceWinsDelayedOpeningDefaultsButCanBeResolvedAgainOnNewBranch() {
        val preference = PlayerSubtitlePreference()
        assertFalse(preference.hasExplicitChoiceOnSource)
        assertTrue(preference.mayPromptAutomatically)
        preference.choose("English", isAi = false, off = false)
        assertTrue(preference.hasExplicitChoiceOnSource)
        assertFalse(preference.mayPromptAutomatically)
        preference.resetSource(interactionBranch = true)
        assertFalse(preference.hasExplicitChoiceOnSource)
        assertEquals(PlayerSubtitlePreference.Choice.Track("English", false), preference.carriedChoice)
        assertFalse(preference.mayPromptAutomatically)
    }

}
