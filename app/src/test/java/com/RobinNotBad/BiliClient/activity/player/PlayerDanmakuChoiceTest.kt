package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.*
import org.junit.Test

class PlayerDanmakuChoiceTest {
    private val choice = PlayerDanmakuChoice()

    @Test fun manualOffSurvivesTwoInteractiveChoicesAgainstFixedOn() {
        assertTrue(choice.forPrepare(default = true, interactive = true, suppressed = false))
        choice.choose(false)
        repeat(2) { assertFalse(choice.forPrepare(true, interactive = true, suppressed = false)) }
    }

    @Test fun manualOnSurvivesFixedOffAndLatestClickWins() {
        assertFalse(choice.forPrepare(false, interactive = true, suppressed = false))
        choice.choose(true)
        assertTrue(choice.forPrepare(false, interactive = true, suppressed = false))
        choice.choose(false)
        assertFalse(choice.forPrepare(true, interactive = true, suppressed = false))
    }

    @Test fun earlyClickWorksWhenInteractiveMetadataArrivesLater() {
        choice.choose(false)
        assertTrue(choice.forPrepare(true, interactive = false, suppressed = false))
        assertFalse(choice.forPrepare(true, interactive = true, suppressed = false))
    }

    @Test fun ordinaryPagesAndUnrelatedInteractiveVideosDoNotInherit() {
        choice.choose(true)
        assertFalse(choice.forPrepare(false, interactive = false, suppressed = false))
        choice.resetForNewVideo()
        assertFalse(choice.forPrepare(false, interactive = true, suppressed = false))
        assertTrue(choice.forPrepare(true, interactive = true, suppressed = false))
    }

    @Test fun loadGuardCanSuppressButDoesNotBecomeANewUserChoice() {
        choice.choose(true)
        assertFalse(choice.forPrepare(true, interactive = true, suppressed = true))
        assertTrue(choice.forPrepare(false, interactive = true, suppressed = false))
        choice.choose(false)
        assertFalse(choice.forPrepare(true, interactive = true, suppressed = true))
        assertFalse(choice.forPrepare(true, interactive = true, suppressed = false))
    }

    @Test fun overlayClosingDoesNotSilentlyTurnOnAHiddenDanmakuView() {
        choice.choose(false)
        choice.panelOpen = true
        assertFalse(choice.shouldDraw(enabled = true))
        choice.panelOpen = false
        assertFalse(choice.shouldDraw(choice.forPrepare(true, interactive = true, suppressed = false)))
        choice.choose(true)
        assertTrue(choice.shouldDraw(choice.forPrepare(false, interactive = true, suppressed = false)))
    }
}
