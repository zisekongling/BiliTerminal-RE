package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.ArticleCard

/** 用户主页专栏的时间顺序。服务端只按最新发布分页；正序要同时倒转页序和页内顺序。 */
class SpaceArticlePager(
    private val oldestFirst: Boolean,
    private val fetch: (Int) -> SourcePage?
) {
    /** 总数取自 data.count，缺失时为 -1，不把它误当成空空间。 */
    data class SourcePage(val articles: List<ArticleCard>, val count: Int)

    companion object {
        const val PAGE_SIZE = 30
        private val failed = ArticleSearchScanner.Page(emptyList(), exhausted = false, failed = true)
        private val end = ArticleSearchScanner.Page(emptyList(), exhausted = true, failed = false)
    }

    // 每轮刷新独享。第一页既提供总数，也正是按最早发布浏览时的最后一页，不要重复请求。
    private var newestPage: SourcePage? = null

    /** [ordinal] 是当前显示顺序里从 1 开始的页码，不是服务端的 pn。 */
    fun page(ordinal: Int, isCancelled: () -> Boolean = { false }): ArticleSearchScanner.Page {
        require(ordinal >= 1)
        if (!oldestFirst) {
            val result = fetch(ordinal) ?: return failed
            val last = result.articles.size < PAGE_SIZE ||
                (result.count >= 0 && ordinal.toLong() * PAGE_SIZE >= result.count)
            return ArticleSearchScanner.Page(result.articles, last, failed = false)
        }

        val first = newestPage ?: (fetch(1) ?: return failed).also { newestPage = it }
        if (first.articles.isEmpty()) return if (first.count > 0) failed else end
        // 只有不足一整页时，可在没有总数的情况下断定它是唯一一页。
        val count = if (first.count >= first.articles.size) first.count
            else if (first.count < 0 && first.articles.size < PAGE_SIZE) first.articles.size
            else return failed
        val lastPage = 1 + (count - 1) / PAGE_SIZE
        if (ordinal > lastPage) return end
        val servicePage = lastPage - ordinal + 1
        if (isCancelled()) return failed
        val source = if (servicePage == 1) first else fetch(servicePage) ?: return failed
        // 总数在两次请求间变化时，原页边界已不可靠，不把错位的文章拼进当前列表；下拉刷新会重新定位。
        if (source.articles.isEmpty() || (source.count >= 0 && source.count != count)) return failed
        return ArticleSearchScanner.Page(source.articles.asReversed(), servicePage == 1, failed = false)
    }
}
