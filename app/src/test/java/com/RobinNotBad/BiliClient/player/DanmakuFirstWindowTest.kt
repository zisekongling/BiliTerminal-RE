package com.RobinNotBad.BiliClient.player

import org.junit.Assert.*
import org.junit.Test

class DanmakuFirstWindowTest {
    private val requested = mutableListOf<Int>()
    private val loaded = mutableListOf<Int>()
    private val published = mutableListOf<List<String>>()
    private var stopped: FirstWindowResult? = null

    private fun load(
        span: IntRange = 1..3,
        gateAtPublish: () -> FirstWindowResult? = { null },
        fetch: (Int) -> String?
    ) = DanmakuFirstWindow.load(span, { stopped }, {
        requested += it
        fetch(it)
    }, String::isNotEmpty) { indices, data ->
        gateAtPublish() ?: run { loaded += indices; published += listOf(data); null }
    }

    @Test fun validEmptyWindowInstallsEmptyParserAndLaterWindowCanSupplyData() {
        assertEquals(FirstWindowResult.EMPTY, load { "" })
        assertEquals(listOf(1, 2, 3), loaded)
        assertEquals(listOf(emptyList<String>()), published)
        assertEquals(FirstWindowResult.READY, load(4..4) { "第四段弹幕" })
        assertEquals(listOf("第四段弹幕"), published.last())
    }

    @Test fun genuineFailureOnlyScansRequestedWindowAndNeverPublishes() {
        assertEquals(FirstWindowResult.FAILED, load { null })
        assertEquals(listOf(1, 2, 3), requested)
        assertTrue(published.isEmpty())
    }

    @Test fun suppressBeforeFirstRequest() {
        stopped = FirstWindowResult.SUPPRESSED
        assertEquals(stopped, load { fail("不应请求"); null })
    }

    @Test fun releaseWhileFirstRequestInFlightDoesNotPublishOrFetchNext() {
        assertEquals(FirstWindowResult.STALE, load { stopped = FirstWindowResult.STALE; "上一P弹幕" })
        assertEquals(listOf(1), requested)
        assertTrue(loaded.isEmpty())
    }

    @Test fun suppressWhileLastFailureInFlightDoesNotTriggerFallback() {
        assertEquals(FirstWindowResult.SUPPRESSED, load(1..1) { stopped = FirstWindowResult.SUPPRESSED; null })
        assertTrue(published.isEmpty())
    }

    @Test fun generationCheckedAgainAtPublish() {
        assertEquals(FirstWindowResult.STALE, load(gateAtPublish = { FirstWindowResult.STALE }) { "旧内容" })
        assertTrue(loaded.isEmpty())
    }

    @Test fun partialFailureDoesNotRefetchSuccessfulEmptyOrNonemptySegments() {
        assertEquals(FirstWindowResult.READY, load { mapOf(1 to "", 3 to "弹幕")[it] })
        assertEquals(listOf(1, 3), loaded)
        assertEquals(listOf("弹幕"), published.single())
    }

    @Test fun partialFailureWithOnlyEmptySuccessStillKeepsWindow() {
        assertEquals(FirstWindowResult.EMPTY, load { if (it == 2) "" else null })
        assertEquals(listOf(2), loaded)
    }
}
