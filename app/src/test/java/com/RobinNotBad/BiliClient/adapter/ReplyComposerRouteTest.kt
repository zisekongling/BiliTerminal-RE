package com.RobinNotBad.BiliClient.adapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyComposerRouteTest {
    @Test fun mainListHeaderAndRootRow() {
        val route = ReplyComposerRoute(77, 0)
        assertEquals(ReplyComposerAddress(77, 0, 0), route.header())
        assertEquals(ReplyComposerAddress(77, 101, 101), route.row(false, false, 101))
    }

    @Test fun detailHeaderRootAndNestedReplies() {
        val route = ReplyComposerRoute(77, 101)
        assertEquals(ReplyComposerAddress(77, 101, 101), route.header())
        assertEquals(ReplyComposerAddress(77, 101, 101), route.row(true, true, 101))
        assertEquals(ReplyComposerAddress(77, 101, 202), route.row(true, false, 202))
        assertEquals(ReplyComposerAddress(77, 101, 303), route.row(true, false, 303))
    }

    @Test fun staleButtonsStayRetiredEvenAfterReturningToFirstEpisode() {
        val before = ReplyComposerRoute(77, 0)
        val second = ReplyComposerRoute(88, 0)
        before.retire()
        assertNull(before.header())
        assertNull(before.row(false, false, 101))
        assertEquals(ReplyComposerAddress(88, 0, 0), second.header())
        second.retire()
        val returned = ReplyComposerRoute(77, 0)
        assertNull(before.header())
        assertNull(second.header())
        assertEquals(ReplyComposerAddress(77, 0, 0), returned.header())
    }

    @Test fun noComposerForInvalidTarget() {
        val missing = ReplyComposerRoute(0, 0)
        assertNull(missing.header())
        assertNull(missing.row(false, false, 101))
    }
}
