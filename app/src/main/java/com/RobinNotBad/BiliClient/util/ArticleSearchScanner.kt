package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.ArticleCard

/**
 * 空间专栏的本地搜索。
 *
 * <p>B 站空间专栏接口没有服务端 keyword 参数（实测传了也被忽略，返回与不传完全相同），
 * 只能按显示顺序逐页拉取该 UP 的专栏、按标题过滤，凑满一批再交给界面。
 * 把「翻页—过滤—凑批」抽成纯逻辑，方便 JVM 单测覆盖跨页、触底、失败与取消边界；
 * 网络请求由调用方通过 `fetch` 提供。
 */
object ArticleSearchScanner {

    /** 每批至少凑多少条命中才停（与接口单页上限 30 一致，一屏够用；命中所在整页一起收，实际可能略多） */
    const val BATCH_SIZE = 30

    /** 一页的结果（显示顺序由调用方提供）：failed = 接口没给 data；exhausted = 已到底（返回空列表或接口标记到底） */
    data class Page(val articles: List<ArticleCard>, val exhausted: Boolean, val failed: Boolean)

    /** 一批扫描结果：articles = 本批命中（不过滤时就是整页）；nextPage = 下次继续的页码；failed = 中途失败 */
    data class Batch(
        val articles: List<ArticleCard>,
        val nextPage: Int,
        val exhausted: Boolean,
        val failed: Boolean
    )

    /**
     * 判断标题是否命中关键词：keyword 为空（或全空白）= 不过滤，恒为 true；
     * 关键词非空时标题缺失或不包含它 = false。不区分大小写。
     */
    @JvmStatic
    fun matches(title: String?, keyword: String?): Boolean {
        val needle = keyword?.trim().orEmpty()
        if (needle.isEmpty()) return true
        return title?.contains(needle, ignoreCase = true) == true
    }

    /**
     * 从 [startPage] 起拉取并过滤，直到命中数达到 [batchSize]、服务端到底、失败或被取消。
     * 命中按整页一起收，不会为了凑整而截断某一页（截断会丢掉已经拉到的命中）；
     * 因此实际返回条数可能略多于 [batchSize]，下一页游标已越过本次拉过的所有页。
     *
     * <p>取消检查在每次请求前做。失败时游标不前进（[Batch.nextPage] 仍指向失败的那一页，
     * 下次从同一页重试，不会跳页丢数据）；取消或失败前已凑到的条目照常带回，
     * 由调用方按代次决定要不要用。
     */
    @JvmStatic
    @JvmOverloads
    fun collect(
        keyword: String,
        startPage: Int,
        batchSize: Int = BATCH_SIZE,
        isCancelled: () -> Boolean = { false },
        fetch: (Int) -> Page
    ): Batch {
        val matched = ArrayList<ArticleCard>()
        val needle = keyword.trim()
        var cursor = startPage
        var exhausted = false
        var failed = false
        while (matched.size < batchSize) {
            if (isCancelled()) break
            val page = fetch(cursor)
            if (page.failed) {
                failed = true
                break
            }
            cursor++
            if (needle.isEmpty()) {
                matched.addAll(page.articles)
            } else {
                for (card in page.articles) {
                    if (matches(card.title, needle)) matched.add(card)
                }
            }
            if (page.exhausted || page.articles.isEmpty()) {
                exhausted = true
                break
            }
        }
        return Batch(matched, cursor, exhausted, failed)
    }
}
