package com.RobinNotBad.BiliClient.activity.search

import com.RobinNotBad.BiliClient.activity.search.SearchPageLoader.Batch
import com.RobinNotBad.BiliClient.activity.search.SearchPageLoader.Kind
import com.RobinNotBad.BiliClient.activity.search.SearchPageLoader.Query
import com.RobinNotBad.BiliClient.util.RecommendPagePolicy
import com.RobinNotBad.BiliClient.util.SearchPaging
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 直接控制后台和主线程队列，不靠网络、休眠或线程调度碰运气。 */
class SearchPageLoaderTest {
    private val work = ArrayDeque<Runnable>()
    private val main = ArrayDeque<Runnable>()
    private var query = Query(1, "甲", "totalrank")
    private var page = 1
    private var refreshing = false
    private var bottom = false
    private val rows = mutableListOf<String>()
    private val failures = mutableListOf<String?>()
    private val loader = SearchPageLoader(
        currentQuery = { query },
        background = { work.addLast(it) },
        ui = { main.addLast(it) },
        setPage = { page = it },
        setRefreshing = { refreshing = it },
        fail = {
            // 与 SearchFragment.loadFail 一样，退一页，下次滚动重试失败页。
            if (page > 1) page--
            failures.add(it.message)
            refreshing = false
        },
    )

    private fun load(
        kind: Kind,
        extras: ((String, List<String>) -> List<String>)? = null,
        fetch: (Query, Int) -> Batch<String> = { q, _ -> Batch(1, listOf(q.keyword)) },
    ) {
        loader.load(page, kind, fetch, extras) { items, end ->
            rows.addAll(items)
            if (end) bottom = true
        }
    }

    private fun refresh(keyword: String) {
        query = query.copy(generation = query.generation + 1, keyword = keyword)
        rows.clear()
        page = 1
        bottom = false
        load(Kind.BANGUMI)
    }

    private fun flushMain() {
        while (main.isNotEmpty()) main.removeFirst().run()
    }

    @Test fun videoManualPageFollowsTheLastAutomaticallyLoadedPage() {
        val requests = mutableListOf<Int>()
        val fetch = { _: Query, n: Int ->
            requests.add(n)
            Batch(1, if (n == 1) emptyList() else listOf("第$n"))
        }
        load(Kind.VIDEO, fetch = fetch)
        work.removeFirst().run()
        assertEquals(1, page)
        assertTrue(refreshing)
        flushMain()
        assertEquals(2, page)
        assertFalse(refreshing)
        page++ // 触底前基类会先递增成员页码。
        load(Kind.VIDEO, fetch = fetch)
        work.removeFirst().run()
        flushMain()
        assertEquals(listOf(1, 2, 3), requests)
        assertEquals(listOf("第2", "第3"), rows)
        assertFalse(bottom)
    }

    @Test fun filteredLimitsKeepSeparateEndRules() {
        load(Kind.VIDEO) { _, _ -> Batch(1, emptyList()) }
        work.removeFirst().run()
        flushMain()
        assertEquals(1 + RecommendPagePolicy.FILTER_SKIP_MAX, page)
        assertTrue(bottom)
        page = 1
        bottom = false
        load(Kind.MOVIE) { _, _ -> Batch(1, emptyList()) }
        work.removeFirst().run()
        flushMain()
        assertEquals(1 + SearchPaging.MAX_AUTO_CONTINUE_PAGES, page)
        assertFalse(bottom)
        assertFalse(refreshing)
    }

    @Test fun oldMovieSuccessOrEndWaitingOnMainCannotChangeNewSearch() {
        for (items in listOf(listOf("旧卡"), emptyList())) {
            load(Kind.MOVIE) { _, n -> if (n == 1) Batch(1, emptyList()) else Batch(items.size, items) }
            work.removeFirst().run()
            refresh("乙") // 第二轮也是同词刷新，必须按代次而不是仅按关键词作废。
            flushMain()
            assertTrue(refreshing)
            assertFalse(bottom)
            assertTrue(rows.isEmpty())
            assertEquals(1, page)
            work.removeFirst().run()
            flushMain()
            assertEquals(listOf("乙"), rows)
        }
    }

    @Test fun lateFailureCannotRollBackOrStopNewPage() {
        load(Kind.BANGUMI) { _, _ -> throw IllegalStateException("旧失败") }
        work.removeFirst().run()
        refresh("乙")
        work.removeFirst().run()
        main.removeLast().run() // 新首屏先落地，随即手动翻页。
        page++
        load(Kind.BANGUMI)
        flushMain()
        assertEquals(2, page)
        assertTrue(refreshing)
        assertTrue(failures.isEmpty())
        assertEquals(listOf("乙"), rows)
    }

    @Test fun failureDuringAutoContinueRetriesTheFailedPage() {
        load(Kind.VIDEO) { _, n ->
            if (n == 3) throw IllegalStateException("第3页")
            Batch(1, emptyList())
        }
        work.removeFirst().run()
        flushMain()
        assertEquals(listOf("第3页"), failures)
        assertEquals(2, page)
        assertFalse(refreshing)
        assertFalse(bottom)
    }

    @Test fun oldQueuedWorkCannotBorrowNewKeyword() {
        load(Kind.BANGUMI) { _, _ -> error("不应发出旧请求") }
        refresh("乙")
        work.removeFirst().run()
        assertTrue(main.isEmpty())
        work.removeFirst().run()
        flushMain()
        assertEquals(listOf("乙"), rows)
    }

    @Test fun newSearchDuringExtraLookupKeepsOnlyNewResults() {
        load(Kind.BANGUMI, extras = { word, _ ->
            flushMain()
            assertEquals(listOf("甲"), rows)
            assertFalse(refreshing)
            refresh("乙")
            work.removeFirst().run()
            flushMain()
            listOf("补充$word")
        })
        work.removeFirst().run()
        flushMain()
        assertEquals(listOf("乙"), rows)
        assertFalse(bottom)
    }

    @Test fun supplementsAloneCountAsResults() {
        load(Kind.BANGUMI, extras = { word, _ -> listOf("补充$word") }) { _, _ -> Batch(0, emptyList()) }
        work.removeFirst().run()
        flushMain()
        assertEquals(listOf("补充甲"), rows)
        assertFalse(bottom)
        assertFalse(refreshing)
    }
}
