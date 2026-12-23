package com.RobinNotBad.BiliClient.activity.settings.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptchaViewportZoomTest {
    private val sent = mutableListOf<String>()
    private val zoom = CaptchaViewportZoom { sent.add(it) }

    // Read the actual DOM command rather than inventing a second native zoom state in the test.
    private fun scale(js: String) =
        Regex("""initial-scale=([0-9.]+)""").find(js)!!.groupValues[1].toDouble()

    @Test fun earlySelectionIsReissuedAfterFirstDocumentBecomesReady() {
        zoom.zoomOut()
        val earlyCommand = sent.single()
        zoom.documentReady()
        assertEquals(0.75, scale(sent.last()), 0.0)
        assertEquals(earlyCommand, sent.last())
        assertEquals(2, sent.size)
    }

    @Test fun reloadReappliesCurrentChoiceWithoutAnotherButtonPress() {
        zoom.documentReady()
        zoom.zoomIn()
        zoom.zoomIn()
        zoom.documentReady()
        zoom.documentReady()
        assertEquals(listOf(1.0, 1.25, 1.5, 1.5, 1.5), sent.map(::scale))
        assertEquals(1.5, scale(zoom.metaTag()), 0.0)
    }

    @Test fun aLateReadyCallbackUsesTheLatestInputNotTheOriginalSelection() {
        zoom.zoomOut()
        val old = sent.last()
        val finishOldLoad = zoom::documentReady
        zoom.zoomIn()
        val newest = sent.last()
        finishOldLoad()
        assertNotEquals(old, newest)
        assertEquals(newest, sent.last())
    }

    @Test fun buttonsAfterReadyApplyImmediatelyAndResetWins() {
        zoom.documentReady()
        zoom.zoomOut()
        zoom.zoomOut()
        zoom.reset()
        assertEquals(listOf(1.0, 0.75, 0.5, 1.0), sent.map(::scale))
        assertEquals(1.0, scale(zoom.metaTag()), 0.0)
    }

    @Test fun unchangedBoundsAndNewActivityDefault() {
        repeat(20) { zoom.zoomIn() }
        assertEquals(3.0, scale(zoom.metaTag()), 0.0)
        repeat(20) { zoom.zoomOut() }
        assertEquals(0.5, scale(zoom.metaTag()), 0.0)
        assertEquals(1.0, scale(CaptchaViewportZoom {}.metaTag()), 0.0)
    }

    @Test fun freshHtmlIsMarkedWithItsLatestRevision() {
        assertTrue(zoom.metaTag().contains("""data-re-zoom-rev="0" """))
        zoom.zoomOut()
        assertTrue(zoom.metaTag().contains("""data-re-zoom-rev="1" """))
        zoom.documentReady()
        assertTrue(zoom.metaTag().contains("""data-re-zoom-rev="1" """))
    }
}
