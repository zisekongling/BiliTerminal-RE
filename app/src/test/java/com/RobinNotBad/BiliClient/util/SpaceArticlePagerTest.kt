package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.ArticleCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceArticlePagerTest {
    private fun source(count: Int, page: Int): SpaceArticlePager.SourcePage {
        val cards = (count downTo 1).drop((page - 1) * 30).take(30).map { n ->
            ArticleCard().apply {
                id = n.toLong()
                title = if (n % 2 == 0) "专栏 $n" else "随笔 $n"
            }
        }
        return SpaceArticlePager.SourcePage(cards, count)
    }

    @Test fun oldestFirstStartsAtRealLastPageAndContinuesAcrossBatches() {
        val requests = mutableListOf<Int>()
        val pager = SpaceArticlePager(true) { pn -> requests += pn; source(95, pn) }
        val first = ArticleSearchScanner.collect("", 1) { pager.page(it) }
        assertEquals((1L..35L).toList(), first.articles.map { it.id })
        assertEquals(listOf(1, 4, 3), requests)
        assertFalse(first.exhausted)
        val next = ArticleSearchScanner.collect("", first.nextPage) { pager.page(it) }
        val last = ArticleSearchScanner.collect("", next.nextPage) { pager.page(it) }
        assertEquals((36L..95L).toList(), (next.articles + last.articles).map { it.id })
        assertTrue(last.exhausted)
        // 总数探测得到的第一页留到最后使用，不重复联网。
        assertEquals(listOf(1, 4, 3, 2), requests)
    }

    @Test fun latestFirstKeepsServerOrderAndDoesNotProbeAnything() {
        val requests = mutableListOf<Int>()
        val pager = SpaceArticlePager(false) { pn -> requests += pn; source(70, pn) }
        val first = ArticleSearchScanner.collect("", 1) { pager.page(it) }
        assertEquals((70L downTo 41L).toList(), first.articles.map { it.id })
        assertEquals(listOf(1), requests)
        val middle = ArticleSearchScanner.collect("", first.nextPage) { pager.page(it) }
        val last = ArticleSearchScanner.collect("", middle.nextPage) { pager.page(it) }
        assertEquals((40L downTo 1L).toList(), (middle.articles + last.articles).map { it.id })
        assertTrue(last.exhausted)
        assertEquals(listOf(1, 2, 3), requests)
    }

    @Test fun searchFiltersInSelectedOrderEvenAcrossManyPages() {
        for (oldest in listOf(true, false)) {
            val pager = SpaceArticlePager(oldest) { source(91, it) }
            val first = ArticleSearchScanner.collect("专栏", 1) { pager.page(it) }
            val next = ArticleSearchScanner.collect("专栏", first.nextPage) { pager.page(it) }
            val wanted = (2L..90L step 2).toList()
            assertEquals(if (oldest) wanted else wanted.reversed(), (first.articles + next.articles).map { it.id })
            assertTrue(next.exhausted)
        }
    }

    @Test fun emptySinglePageAndExactBoundaryHaveNoSpuriousLastRequest() {
        for (count in listOf(0, 1, 29, 30, 60)) {
            val requests = mutableListOf<Int>()
            val pager = SpaceArticlePager(true) { pn -> requests += pn; source(count, pn) }
            val batch = ArticleSearchScanner.collect("", 1, 100) { pager.page(it) }
            assertEquals((1L..count.toLong()).toList(), batch.articles.map { it.id })
            assertTrue(batch.exhausted)
            assertEquals(if (count <= 30) listOf(1) else listOf(1, 2), requests)
        }
    }

    @Test fun failureKeepsSameReverseCursorForRetry() {
        var fail = true
        val requests = mutableListOf<Int>()
        val pager = SpaceArticlePager(true) { pn ->
            requests += pn
            if (pn == 2 && fail) null else source(65, pn)
        }
        val first = ArticleSearchScanner.collect("", 1) { pager.page(it) }
        assertTrue(first.failed)
        assertEquals((1L..5L).toList(), first.articles.map { it.id })
        assertEquals(2, first.nextPage)
        fail = false
        val retried = ArticleSearchScanner.collect("", first.nextPage) { pager.page(it) }
        assertEquals((6L..35L).toList(), retried.articles.map { it.id })
        assertEquals(listOf(1, 3, 2, 2), requests)
    }

    @Test fun missingCountIsNotTreatedAsOnePageWhenFirstPageIsFull() {
        val short = SpaceArticlePager(true) { pn -> source(3, pn).copy(count = -1) }
        assertEquals(listOf(1L, 2L, 3L), short.page(1).articles.map { it.id })
        val ambiguous = SpaceArticlePager(true) { pn -> source(40, pn).copy(count = -1) }
        assertTrue(ambiguous.page(1).failed)
        assertTrue(SpaceArticlePager(false) { pn -> source(40, pn).copy(count = -1) }.page(1).articles.isNotEmpty())
    }

    @Test fun cancelAfterReadingCountSkipsTailRequestAndChangingTotalsAreNotMixed() {
        val requests = mutableListOf<Int>()
        val pager = SpaceArticlePager(true) { pn ->
            requests += pn
            source(if (pn == 1) 61 else 62, pn)
        }
        assertTrue(pager.page(1) { true }.failed)
        assertEquals(listOf(1), requests)
        assertTrue(pager.page(1).failed)
        assertEquals(listOf(1, 3), requests)
    }
}
