package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class PlayerHudContractTest {
    private val buttons = listOf(LayoutNode("button", action="@player/back"), LayoutNode("button", action="@player/toggle"))
    private fun hud(vararg nodes: LayoutNode) = LayoutDocument(2, "player.hud", LayoutNode("stack", children=buttons + nodes))

    @Test fun targetIsCheckedByImporterNotOnlyByDocument() {
        val doc = hud(LayoutNode("seek"))
        assertTrue(PlayerHudContract.validate(doc, "player.hud").isEmpty())
        assertTrue(PlayerHudContract.validate(doc, "menu.main").isNotEmpty())
        assertTrue(PlayerHudContract.validate(hud(LayoutNode("slot", slot="page_body")), "player.hud").isNotEmpty())
        assertTrue(PlayerHudContract.validate(hud(LayoutNode("text", bind="player.credential")), "player.hud").isNotEmpty())
        assertTrue(PlayerHudContract.validate(hud(LayoutNode("button", action="@action/open_search")), "player.hud").isNotEmpty())
        assertTrue(ThemeLayoutParser.parse("""{"type":"radial","startDeg":0,"sweepDeg":270}""").isValid)
        assertFalse(ThemeLayoutParser.parse("""{"type":"radial","radiusFraction":2}""").isValid)
        assertFalse(ThemeLayoutParser.parse("""{"target":"menu.main","root":{"type":"button","action":"@player/toggle"}}""").isValid)
        val missingPlay = LayoutDocument(2,"player.hud", LayoutNode("row", children=listOf(buttons[0], buttons[1].copy(visibleWhen="expanded"))))
        assertTrue(PlayerHudContract.validate(missingPlay, "player.hud").isNotEmpty())
    }

    @Test fun shortcutsAreIndependentAndBothPanelsReadOneOrdering() {
        val a = LayoutNode("button", id="left", action="@player/speed", actionSetting="key_a")
        val b = a.copy(id="right", actionSetting="key_b")
        val x = a.copy(id="x", orderSetting="x_rank", visibleSetting="x_show")
        val y = b.copy(id="y", orderSetting="y_rank", visibleSetting="y_show")
        val p = LayoutNode("radial", visibleWhen="collapsed", children=listOf(x,y))
        val q = p.copy(visibleWhen="expanded")
        val settings = mapOf("key_a" to "@player/quality","key_b" to "@player/loop","x_rank" to "4","y_rank" to "1")
        val out = PlayerHudContract.configure(LayoutNode("stack",children=listOf(a,b,p,q)), settings).children
        assertEquals(listOf("@player/quality","@player/loop"),out.take(2).map { it.action })
        assertEquals(listOf("y","x"),out[2].children.map { it.id })
        assertEquals(out[2].children, out[3].children)
        assertEquals(listOf("x"),PlayerHudContract.configure(q, settings + ("y_show" to "false")).children.map { it.id })
        assertEquals("@player/speed",PlayerHudContract.configure(a, mapOf("key_a" to "@action/open_settings")).action)
    }

    @Test fun fullWheelAndFanUseRealBoundsAndNoDuplicateEndpoint() {
        val points = (0 until 4).map { RadialGeometry.center(it,4,180,220,20.0,1f,0f,360f) }
        assertEquals(listOf(90 to 30,170 to 110,90 to 190,10 to 110), points)
        assertEquals(90 to 190,RadialGeometry.center(2,3,180,220,20.0,1f,0f,180f))
        assertEquals(90 to 110,RadialGeometry.center(0,1,180,220,20.0,0f,0f,180f))
    }

    @Test fun seekOnlyCommitsOnceAndWrapsBothDirections() {
        val dial = PlayerDial()
        dial.begin(359.0, 20000, 60000)
        assertEquals(20333L, dial.move(1.0))
        assertEquals(20000L, dial.move(359.0))
        assertEquals(20000L, dial.release())
        assertNull(dial.release())
        dial.begin(10.0, 500, 1000); assertEquals(1000L,dial.move(160.0)); dial.cancel()
        assertNull(dial.move(165.0)); assertNull(dial.release())
        assertNull(PlayerHudContract.clampedSeek(10,20,true,true))
        assertNull(PlayerHudContract.clampedSeek(10,20,false,false))
        assertEquals(20L,PlayerHudContract.clampedSeek(111,20,true,false))
    }

    @Test fun touchSequenceHasOnlyOneTerminalOutcome() {
        val r = HudPressRouter()
        r.down(); assertEquals(HudPressResult.Toggle, r.up(0.0)); assertEquals(HudPressResult.None,r.up(0.0))
        r.down(); r.move(null,true); assertFalse(r.arm(0.0,12000,60000)); assertEquals(HudPressResult.None,r.up(1.0))
        r.down(); assertTrue(r.arm(359.0,12000,60000)); assertEquals(12333L,r.move(1.0,true))
        assertEquals(HudPressResult.Seek(12333L),r.up(1.0)); assertEquals(HudPressResult.None,r.up(1.0))
        r.down(); r.arm(359.0,12000,60000); r.move(1.0,true); r.cancel(); assertEquals(HudPressResult.None,r.up(2.0))
        r.down(); r.arm(null,12000,60000); assertEquals(12000L,r.move(5.0,true)); assertEquals(HudPressResult.None,r.up(5.0))
    }

    @Test fun publishedRevisionsRefreshWithoutUndoingUserEscapeOrLock() {
        assertFalse(PlayerHudContract.shouldReload(-1,1,false,false))
        assertFalse(PlayerHudContract.shouldReload(1,1,false,false))
        assertTrue(PlayerHudContract.shouldReload(1,2,false,false))
        assertFalse(PlayerHudContract.shouldReload(1,2,true,false))
        assertFalse(PlayerHudContract.shouldReload(1,2,false,true))
    }

    @Test fun unsupportedProfilesRetainStock() {
        val p = ScreenProfile.defaultRoundWatch()
        assertTrue(PlayerHudContract.roundSupported(p))
        assertFalse(PlayerHudContract.roundSupported(p.copy(shape=ScreenShape.SQUARE, roundAdaptEnabled=true)))
        assertTrue(PlayerHudContract.roundSupported(p.copy(shape=ScreenShape.SQUARE, apiLevel=19, roundAdaptEnabled=true)))
        assertFalse(PlayerHudContract.roundSupported(p.copy(shape=ScreenShape.RECT, apiLevel=19, roundAdaptEnabled=true)))
    }
}
