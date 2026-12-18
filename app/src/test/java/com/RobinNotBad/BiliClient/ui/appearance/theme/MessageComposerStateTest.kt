package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class MessageComposerStateTest {
    @Test fun toolsOnlyOpenInEditorAndResetOnCollapse() {
        val s = MessageComposerState(true)
        s.toggleTools(); assertFalse(s.expanded); assertFalse(s.toolsVisible)
        s.open(); s.toggleTools(); assertTrue(s.expanded); assertTrue(s.toolsVisible)
        s.collapse(); assertFalse(s.toolsVisible); s.open(); assertFalse(s.toolsVisible)
    }
    @Test fun newItemsJumpOnlyFromTheCollapsedPresentation() {
        val s = MessageComposerState(true)
        assertTrue(s.onNewItems(false)); assertTrue(s.jumpPending)
        s.reachedBottom(); assertFalse(s.jumpPending); assertFalse(s.onNewItems(true))
        s.open(); s.toggleTools()
        assertTrue(s.onNewItems(false)); assertTrue(s.expanded); assertTrue(s.toolsVisible); assertFalse(s.jumpPending)
    }
    @Test fun defaultKeepsTheNativeAutoScrollExceptDuringEditing() {
        val s = MessageComposerState(false)
        assertFalse(s.onNewItems(false)); assertFalse(s.jumpPending)
        s.open(); assertTrue(s.onNewItems(true)); assertFalse(s.jumpPending)
    }
    @Test fun restoresOnlyActionableCollapsedUnreadHints() {
        val s = MessageComposerState(true)
        s.restoreJump(true); assertTrue(s.jumpPending)
        s.onNewItems(true); assertFalse(s.jumpPending)
        s.open(); s.restoreJump(true); assertFalse(s.jumpPending)
        val disabled = MessageComposerState(false)
        disabled.restoreJump(true); assertFalse(disabled.jumpPending)
    }
    @Test fun configCannotOmitOrDuplicateANativeTool() {
        assertTrue(MessageComposerSpec().valid())
        assertTrue(MessageComposerSpec("center", "row", listOf("newline", "phrases", "image", "emote"), true).valid())
        assertFalse(MessageComposerSpec(tools = listOf("image", "emote", "newline", "send")).valid())
        assertFalse(MessageComposerSpec(tools = listOf("image", "emote", "newline", "image")).valid())
        assertFalse(MessageComposerSpec(controls = "hidden").valid())
    }
}
