package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 电影页搜索的翻页判定（[SearchPaging]）。
 *
 * 背景：电影页走影视接口 media_ft，一页 20 条里可能只有一两条电影，整页被过滤空是常态。
 * 要保证两件事：过滤空页仍会继续往后翻；到自动翻页上限时不当成「没有更多」。
 */
class SearchPagingTest {

    // ---- 要不要自动续翻 ----

    @Test
    fun movieFilteredEmptyPage_continuesToNextPage() {
        // 原始 20 条、过滤后 0 条：整页都是番剧/电视剧，必须往后翻
        assertTrue(SearchPaging.shouldAutoContinue(true, 0, 20, 0))
    }

    @Test
    fun nonMoviePage_keepsOriginalBehavior() {
        // 番剧页没有过滤，空页就是真的没有更多，别替它乱翻
        assertFalse(SearchPaging.shouldAutoContinue(false, 0, 20, 0))
    }

    @Test
    fun pageWithKeptCards_stops() {
        // 这一页已经上屏了电影，先让用户看，剩下的等下次滑到底再翻
        assertFalse(SearchPaging.shouldAutoContinue(true, 1, 20, 0))
    }

    @Test
    fun emptyRawPage_stops() {
        // 对端这一页确实没东西了（raw=0），再翻也没意义
        assertFalse(SearchPaging.shouldAutoContinue(true, 0, 0, 0))
    }

    @Test
    fun autoContinueHasAHardLimit() {
        // 保险丝：连续翻到上限就停，防止对端忽略 page 参数时无限请求
        assertTrue(SearchPaging.shouldAutoContinue(true, 0, 20, SearchPaging.MAX_AUTO_CONTINUE_PAGES - 1))
        assertFalse(SearchPaging.shouldAutoContinue(true, 0, 20, SearchPaging.MAX_AUTO_CONTINUE_PAGES))
    }

    // ---- 能不能宣布「没有更多」 ----

    @Test
    fun emptyRawPage_marksEnd() {
        assertTrue(SearchPaging.shouldMarkEnd(0, 0, false))
    }

    @Test
    fun cardsOnScreen_doesNotMarkEnd() {
        // 有卡片上屏就说明后面可能还有，交给下一次滑到底
        assertFalse(SearchPaging.shouldMarkEnd(3, 0, false))
    }

    @Test
    fun privateExtrasCountAsContent() {
        // 番剧页靠私有补充也能上屏：补充了就不算空页
        assertFalse(SearchPaging.shouldMarkEnd(0, 2, false))
    }

    @Test
    fun hitAutoContinueLimit_isNotTheEnd() {
        // 到上限先停下：后面还有没取过的页，报「已经到底啦」就是假消息
        assertFalse(SearchPaging.shouldMarkEnd(0, 0, true))
    }

    @Test
    fun limitTakesPrecedenceOverEmptyResult() {
        val limit = SearchPaging.hitAutoContinueLimit(true, 0, 20, SearchPaging.MAX_AUTO_CONTINUE_PAGES)
        assertTrue(limit)
        assertFalse(SearchPaging.shouldMarkEnd(0, 0, limit))
    }
}
