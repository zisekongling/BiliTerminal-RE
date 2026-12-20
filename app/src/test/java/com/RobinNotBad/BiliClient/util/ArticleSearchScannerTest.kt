package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.ArticleCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleSearchScannerTest {

    private fun card(id: Long, title: String?): ArticleCard = ArticleCard().apply {
        this.id = id
        this.title = title
    }

    @Test
    fun matches_emptyOrBlankKeywordAlwaysTrue() {
        assertTrue(ArticleSearchScanner.matches("任意标题", ""))
        assertTrue(ArticleSearchScanner.matches("任意标题", "   "))
        assertTrue(ArticleSearchScanner.matches(null, ""))
        assertTrue(ArticleSearchScanner.matches(null, null))
    }

    @Test
    fun matches_titleMissingOrNotContainingIsFalse() {
        assertFalse(ArticleSearchScanner.matches(null, "日报"))
        assertFalse(ArticleSearchScanner.matches("本周番组", "日报"))
    }

    @Test
    fun matches_substringAndCaseInsensitive() {
        assertTrue(ArticleSearchScanner.matches("2026 年度日报总结", "日报"))
        assertTrue(ArticleSearchScanner.matches("Weekly LOG", "weekly"))
        // 关键词两端空白会先 trim
        assertTrue(ArticleSearchScanner.matches("Weekly Daily", "  daily  "))
    }

    @Test
    fun collect_unfilteredKeepsWholePagesUntilExhausted() {
        val pages = mapOf(
            1 to listOf(card(1, "A"), card(2, "B")),
            2 to listOf(card(3, "C"))
        )
        val fetched = ArrayList<Int>()
        val batch = ArticleSearchScanner.collect(
            keyword = "",
            startPage = 1,
            batchSize = 30
        ) { p ->
            fetched.add(p)
            ArticleSearchScanner.Page(pages[p].orEmpty(), exhausted = p == 2, failed = false)
        }
        assertEquals(listOf(1, 2), fetched)
        assertEquals(listOf(1L, 2L, 3L), batch.articles.map { it.id })
        assertEquals(3, batch.nextPage)
        assertTrue(batch.exhausted)
        assertFalse(batch.failed)
    }

    @Test
    fun collect_filteredSkipsNonMatchesAcrossPagesAndStopsAtThreshold() {
        val pages = mapOf(
            1 to listOf(card(1, "随笔"), card(2, "周记")),
            2 to listOf(card(3, "日报 第一期")),
            3 to listOf(card(4, "日报 第二期"), card(5, "日报 第三期")),
            4 to listOf(card(6, "日报 第四期"))
        )
        val fetched = ArrayList<Int>()
        val batch = ArticleSearchScanner.collect(
            keyword = "日报",
            startPage = 1,
            batchSize = 2
        ) { p ->
            fetched.add(p)
            ArticleSearchScanner.Page(pages[p].orEmpty(), exhausted = false, failed = false)
        }
        // 第 3 页命中 2 条、总量达到阈值即停，不再为第 4 页发请求；命中所在整页一起收，不截断第 5 条
        assertEquals(listOf(1, 2, 3), fetched)
        assertEquals(listOf(3L, 4L, 5L), batch.articles.map { it.id })
        assertEquals(4, batch.nextPage)
        assertFalse("凑满一批但还没到底，不能标记 exhausted", batch.exhausted)
        assertFalse(batch.failed)
    }

    @Test
    fun collect_exhaustedWithFewerMatchesReturnsAllHits() {
        val pages = mapOf(
            1 to listOf(card(1, "日报 一")),
            2 to listOf(card(2, "无关")),
            3 to emptyList<ArticleCard>()
        )
        val batch = ArticleSearchScanner.collect(keyword = "日报", startPage = 1, batchSize = 30) { p ->
            ArticleSearchScanner.Page(pages[p].orEmpty(), exhausted = p == 3, failed = false)
        }
        assertEquals(listOf(1L), batch.articles.map { it.id })
        assertEquals(4, batch.nextPage)
        assertTrue(batch.exhausted)
        assertFalse(batch.failed)
    }

    @Test
    fun collect_emptyPageCountsAsExhaustedEvenWithoutFlag() {
        val batch = ArticleSearchScanner.collect(keyword = "", startPage = 1, batchSize = 30) { _ ->
            ArticleSearchScanner.Page(emptyList(), exhausted = false, failed = false)
        }
        assertTrue(batch.articles.isEmpty())
        assertEquals(2, batch.nextPage)
        assertTrue(batch.exhausted)
        assertFalse(batch.failed)
    }

    @Test
    fun collect_keepsPartialHitsAndDoesNotAdvancePastFailedPage() {
        val pages = mapOf(
            1 to listOf(card(1, "日报 一")),
            2 to listOf(card(2, "日报 二"))
        )
        val batch = ArticleSearchScanner.collect(keyword = "日报", startPage = 1, batchSize = 30) { p ->
            if (p == 2) {
                ArticleSearchScanner.Page(emptyList(), exhausted = false, failed = true)
            } else {
                ArticleSearchScanner.Page(pages[p].orEmpty(), exhausted = false, failed = false)
            }
        }
        assertEquals(listOf(1L), batch.articles.map { it.id })
        assertEquals("失败的页码要留下次重试", 2, batch.nextPage)
        assertTrue(batch.failed)
        assertFalse(batch.exhausted)
    }

    @Test
    fun collect_cancelledBeforeNextFetchStopsImmediately() {
        var fetches = 0
        val batch = ArticleSearchScanner.collect(
            keyword = "",
            startPage = 5,
            batchSize = 30,
            isCancelled = { fetches > 0 }
        ) { p ->
            fetches++
            ArticleSearchScanner.Page(listOf(card(p.toLong(), "标题$p")), exhausted = false, failed = false)
        }
        assertEquals(1, fetches)
        assertEquals(listOf(5L), batch.articles.map { it.id })
        assertEquals(6, batch.nextPage)
        assertFalse(batch.exhausted)
        assertFalse(batch.failed)
    }

    @Test
    fun collect_pageMarkedExhaustedKeepsItsArticles() {
        val batch = ArticleSearchScanner.collect(keyword = "", startPage = 1, batchSize = 30) { _ ->
            ArticleSearchScanner.Page(listOf(card(1, "A"), card(2, "B")), exhausted = true, failed = false)
        }
        assertEquals(listOf(1L, 2L), batch.articles.map { it.id })
        assertEquals(2, batch.nextPage)
        assertTrue(batch.exhausted)
    }
}
