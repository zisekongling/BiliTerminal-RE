package com.RobinNotBad.BiliClient.activity.message

import org.junit.Assert.*
import org.junit.Test

class ComposerBlankTapTest {
    private val g = ComposerBlankTap(8, 500)
    @Test fun blankTapOnlyOnce() {
        g.down(true, 100f, 100f, 10)
        assertTrue(g.up(true, 105f, 104f, 120))
        assertFalse(g.up(true, 105f, 104f, 130))
    }
    @Test fun rowLongPressCancelAndDragDoNotFold() {
        g.down(false, 0f, 0f, 0); assertFalse(g.up(true, 0f, 0f, 75))
        g.down(true, 0f, 0f, 0); assertFalse(g.up(false, 0f, 0f, 75))
        g.down(true, 0f, 0f, 0); assertFalse(g.up(true, 0f, 0f, 510))
        g.down(true, 0f, 0f, 0); g.cancel(); assertFalse(g.up(true, 0f, 0f, 70))
        g.down(true, 0f, 0f, 0); g.move(0f, 20f); assertFalse(g.up(true, 0f, 0f, 75))
    }
}
