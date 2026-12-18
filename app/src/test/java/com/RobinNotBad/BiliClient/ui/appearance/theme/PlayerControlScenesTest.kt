package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class PlayerControlScenesTest {
    private fun check(scene: String, vararg extra: LayoutNode): List<String> {
        val controls = listOf(LayoutNode("button", action = "@player/back"), LayoutNode("button", action = "@player/toggle"))
        val nodes = (if (scene == "locked") emptyList() else controls) + extra
        val target = "player.controls.$scene"
        return PlayerHudContract.validate(LayoutDocument(2, target, LayoutNode("column", children = nodes)), target)
    }

    @Test fun scenesHaveAnUnambiguousPriority() {
        for (full in listOf(false, true)) for (more in listOf(false, true)) {
            assertEquals(PlayerControlScene.LOCKED, PlayerControlScene.current(true, more, full))
        }
        assertEquals(PlayerControlScene.MORE, PlayerControlScene.current(false, true, true))
        assertEquals(PlayerControlScene.FULLSCREEN, PlayerControlScene.current(false, false, true))
        assertEquals(PlayerControlScene.NORMAL, PlayerControlScene.current(false, false, false))
    }

    @Test fun lockedOnlyDecoratesRealNativeLock() {
        assertTrue(check("locked", LayoutNode("text", bind = "player.clock")).isEmpty())
        for (input in listOf(LayoutNode("button"), LayoutNode("seek"),
                LayoutNode("text", action = "@player/lock"), LayoutNode("slot", slot = "player"))) {
            assertTrue(check("locked", input).isNotEmpty())
        }
    }

    @Test fun fourTargetsAreAtomicAndCannotClaimAnotherTarget() {
        val all = PlayerControlScene.targets
        assertTrue(PlayerControlScene.validTargets(all))
        assertFalse(PlayerControlScene.validTargets(all - PlayerControlScene.LOCKED.target))
        assertFalse(PlayerControlScene.validTargets(all + "player.controls.other"))
        assertTrue(PlayerControlScene.validTargets(setOf("player.hud")))
        val doc = LayoutDocument(2, "player.controls.locked", LayoutNode("text", bind = "player.clock"))
        assertTrue(PlayerHudContract.validate(doc, "menu.main").isNotEmpty())
        assertTrue(PlayerHudContract.validate(doc, "player.controls.normal").isNotEmpty())
        assertTrue(PlayerHudContract.validate(doc, "player.hud").isNotEmpty())
    }

    @Test fun fixedBoundedActionsOnly() {
        assertTrue(check("normal", LayoutNode("text", bind = "player.timeDisplay")).isEmpty())
        assertTrue(check("fullscreen", LayoutNode("button", action = "@player/volume_down", gesture = "holdRepeat")).isEmpty())
        assertTrue(check("more", LayoutNode("button", action = "@player/lock", gesture = "holdRepeat")).isNotEmpty())
        assertTrue(check("normal", LayoutNode("button", action = "@player/pip")).isNotEmpty())
        assertTrue(check("more", LayoutNode("button", action = "@player/cast")).isNotEmpty())
        assertTrue(check("more", LayoutNode("row", children = List(38) { LayoutNode("text") })).isNotEmpty())
    }

    @Test fun heldStepDoesNotDoubleFireOrContinueAfterCancellation() {
        val h = PlayerStepPress()
        assertFalse(h.pulse()); h.down(); assertTrue(h.up()); assertFalse(h.up())
        h.down(); assertTrue(h.pulse()); assertTrue(h.pulse()); assertFalse(h.up())
        assertFalse(h.pulse()); h.down(); h.cancel(); assertFalse(h.pulse()); assertFalse(h.up())
        h.down(); assertTrue(h.pulse()); h.cancel(); assertFalse(h.pulse())
    }
}
