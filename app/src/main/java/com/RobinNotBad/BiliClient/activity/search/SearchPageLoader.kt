package com.RobinNotBad.BiliClient.activity.search

import com.RobinNotBad.BiliClient.util.RecommendPagePolicy
import com.RobinNotBad.BiliClient.util.SearchPaging

/** 视频、番剧和电影共用一次加载的生命周期；自动跳过的页不单独解锁触底翻页。 */
internal class SearchPageLoader(
    private val currentQuery: () -> Query,
    private val background: (Runnable) -> Unit,
    private val ui: (Runnable) -> Unit,
    private val setPage: (Int) -> Unit,
    private val setRefreshing: (Boolean) -> Unit,
    private val fail: (Exception) -> Unit,
) {
    data class Query(val generation: Int, val keyword: String, val order: String)
    data class Batch<T>(val rawCount: Int, val items: List<T>)
    enum class Kind { VIDEO, BANGUMI, MOVIE }

    /** 在主线程发起。后台只取数据；页码、列表、到底与失败态必须在同一次主线程校验后提交。 */
    fun <T> load(
        startPage: Int,
        kind: Kind,
        fetch: (Query, Int) -> Batch<T>,
        extras: ((String, List<T>) -> List<T>)? = null,
        show: (items: List<T>, end: Boolean) -> Unit,
    ) {
        val query = currentQuery()
        fun publish(action: () -> Unit) {
            ui { if (query == currentQuery()) action() }
        }

        setRefreshing(true)
        background {
            var number = startPage
            while (query == currentQuery()) {
                val page = number
                val batch = try {
                    fetch(query, page)
                } catch (e: Exception) {
                    publish {
                        // loadFail 会退一页：先记下实际失败页，重试时才不会重取前面的过滤页。
                        setPage(page)
                        fail(e)
                    }
                    return@background
                }
                val skipped = page - startPage
                val count = batch.items.size
                val movie = kind == Kind.MOVIE
                val skip = if (kind == Kind.VIDEO) {
                    RecommendPagePolicy.shouldSkipFilteredPage(batch.rawCount, count, skipped)
                } else {
                    SearchPaging.shouldAutoContinue(movie, count, batch.rawCount, skipped)
                }
                if (skip) {
                    number++
                    continue
                }

                val hitLimit = SearchPaging.hitAutoContinueLimit(movie, count, batch.rawCount, skipped)
                val supplement = extras?.takeIf { kind == Kind.BANGUMI && page == 1 }
                publish {
                    setPage(page)
                    show(batch.items, supplement == null && SearchPaging.shouldMarkEnd(count, 0, hitLimit))
                    setRefreshing(false)
                }

                // 首屏先解锁。补充回来时用户可能已经翻页，只能追加，不能重写页码或停掉新一页的刷新。
                if (supplement != null && query == currentQuery()) {
                    val extra = supplement(query.keyword, batch.items)
                    val end = SearchPaging.shouldMarkEnd(count, extra.size, hitLimit)
                    if (extra.isNotEmpty() || end) publish { show(extra, end) }
                }
                return@background
            }
        }
    }
}
