package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.model.ApiResult
import org.junit.Assert.*
import org.junit.Test

class HistoryPageRequestsTest {
    private fun page(number: Long, bottom: Boolean = false) = ApiResult().apply {
        offset = number
        timestamp = 1000L - number
        business = "archive"
        isBottom = bottom
    }

    @Test fun scansOverTwentyPagesUntilServerEnd() {
        val pages = HistoryPageRequests()
        assertEquals(HistoryPageRequests.Outcome.ACCEPTED, pages.finish(pages.begin(true)!!, page(1)))
        for (i in 2L..52L) {
            assertFalse(pages.bottom)
            val req = pages.begin()!!
            assertEquals(i - 1, req.cursor.offset)
            assertNull(pages.begin())
            assertEquals(HistoryPageRequests.Outcome.ACCEPTED, pages.finish(req, page(i, i == 52L)))
        }
        assertTrue(pages.bottom)
        assertNull(pages.begin())
    }

    @Test fun staleRefreshAndResetCannotOverwriteCurrentPage() {
        val pages = HistoryPageRequests()
        val old = pages.begin(true)!!
        val newest = pages.begin(true)!!
        assertEquals(HistoryPageRequests.Outcome.STALE, pages.finish(old, page(1)))
        assertTrue(pages.busy)
        assertEquals(HistoryPageRequests.Outcome.ACCEPTED, pages.finish(newest, page(2)))
        val pending = pages.begin()!!
        pages.reset()
        assertEquals(HistoryPageRequests.Outcome.STALE, pages.finish(pending, page(3)))
        assertFalse(pages.hasPage)
    }

    @Test fun failureAndRepeatedCursorKeepLastGoodCursorForRetry() {
        val pages = HistoryPageRequests()
        pages.finish(pages.begin(true)!!, page(1))
        pages.finish(pages.begin()!!, page(2))
        val errored = page(9).apply { code = -1 }
        assertEquals(HistoryPageRequests.Outcome.ERROR, pages.finish(pages.begin()!!, errored))
        assertEquals(HistoryPageRequests.Outcome.REPEATED_CURSOR, pages.finish(pages.begin()!!, page(1)))
        assertEquals(HistoryPageRequests.Outcome.REPEATED_CURSOR, pages.finish(pages.begin()!!, page(2)))
        assertFalse(pages.bottom)
        assertEquals(2L, pages.begin()!!.cursor.offset)
    }

    @Test fun emptyTerminalPageWithSameCursorIsRealEnd() {
        val pages = HistoryPageRequests()
        pages.finish(pages.begin(true)!!, page(1))
        assertEquals(HistoryPageRequests.Outcome.ACCEPTED, pages.finish(pages.begin()!!, page(1, true)))
        assertTrue(pages.bottom)
    }

    @Test fun failedFirstRefreshCanBeRetried() {
        val pages = HistoryPageRequests()
        val request = pages.begin(true)!!
        assertTrue(pages.fail(request))
        assertFalse(pages.hasPage)
        assertNotNull(pages.begin(true))
    }
}
