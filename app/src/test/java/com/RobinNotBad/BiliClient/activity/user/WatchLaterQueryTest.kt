package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.model.VideoCard
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchLaterQueryTest {
    private fun card(seconds: Long, name: String? = null, author: String? = null) = VideoCard().apply {
        duration = seconds
        title = name
        upName = author
    }

    @Test fun durationUsesSecondsAndExcludesUnknownFromEveryRange() {
        val cards = listOf(0L, 1L, 300L, 301L, 1200L, 1201L, -1L).map { card(it) }
        assertEquals(cards, WatchLaterQuery().apply(cards))
        assertEquals(cards.slice(1..2), WatchLaterQuery(duration = 1).apply(cards))
        assertEquals(cards.slice(3..4), WatchLaterQuery(duration = 2).apply(cards))
        assertEquals(listOf(cards[5]), WatchLaterQuery(duration = 3).apply(cards))
    }

    @Test fun keywordMatchesTitleOrAuthorTogetherWithDurationAndTitleSort() {
        val a = card(20, "a", "UP")
        val b = card(10, "BuildUp")
        val cards = listOf(b, card(400, "up"), card(1), a)
        assertEquals(listOf(a, b), WatchLaterQuery(" up ", 1, 3).apply(cards))
    }

    @Test fun emptySearchCanBeClearedWithoutLosingOrderOrRestoringRemovedCards() {
        val cards = mutableListOf(card(120, "长"), card(60, "短"), card(360, "更长"))
        val query = WatchLaterQuery("不存在", duration = 1, sort = 1)
        assertEquals(emptyList<VideoCard>(), query.apply(cards))
        cards.removeAt(0)
        assertEquals(cards, query.copy(keyword = "", duration = 0).apply(cards))
    }

    @Test fun durationSortIsStableAndLeavesSourceUntouched() {
        val (unknown, first, short, second, missing) = listOf(0L, 20L, 10L, 20L, -1L).map { card(it) }
        val cards = mutableListOf(unknown, first, short, second, missing)
        val original = cards.toList()
        assertEquals(listOf(short, first, second, unknown, missing), WatchLaterQuery(sort = 1).apply(cards))
        assertEquals(listOf(first, second, short, unknown, missing), WatchLaterQuery(sort = 2).apply(cards))
        assertEquals(original, cards)
    }
}
