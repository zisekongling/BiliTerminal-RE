package com.RobinNotBad.BiliClient.util

/**
 * 搜索结果分页的判定（纯函数，不碰 UI 与网络）。
 *
 * 起因：电影页的搜索走影视接口（`search_type=media_ft`），一页 20 条里可能只有一两条是电影，
 * 其余番剧 / 电视剧 / 纪录片 / 综艺都要客户端滤掉。整页被滤空是常态，这时：
 *
 * - 不能置 `bottom`——基类一置位就弹「已经到底啦」，还会挡住后续翻页；
 * - 但也不能无限往后翻——万一对端忽略 `page`、永远返回同一页，就会一直请求下去。
 *
 * 于是「要不要自动续翻」「能不能宣布到底」各拆成一个函数，行为由单测钉住。
 */
object SearchPaging {

    /** 过滤后整页为空时，一次加载最多连续自动往后翻多少页（保险丝）。 */
    const val MAX_AUTO_CONTINUE_PAGES = 20

    /**
     * 电影页这一页还要不要自动往后翻。
     *
     * @param moviesOnly  本次搜索只要电影（电影页）
     * @param keptCount   过滤后剩下的卡片数
     * @param rawCount    原始条目数（0 表示对端真的没有这一页了）
     * @param autoContinued 本次加载已经自动翻过的页数
     */
    fun shouldAutoContinue(moviesOnly: Boolean, keptCount: Int, rawCount: Int, autoContinued: Int): Boolean =
        moviesOnly && keptCount == 0 && rawCount > 0 && autoContinued < MAX_AUTO_CONTINUE_PAGES

    /**
     * 这一页过滤空了、而且已经翻到自动续翻上限：后面还有没取过的页，只是这一次先停下。
     * 停下时**不能**置 `bottom`，否则「已经到底啦」是假的。
     */
    fun hitAutoContinueLimit(moviesOnly: Boolean, keptCount: Int, rawCount: Int, autoContinued: Int): Boolean =
        moviesOnly && keptCount == 0 && rawCount > 0 && autoContinued >= MAX_AUTO_CONTINUE_PAGES

    /**
     * 本次加载结束时能不能置 `bottom`（宣布「没有更多」）。
     *
     * 只有一条路可以：这一页什么都没上屏（含私有补充的条目），并且不是「到上限先停」。
     * 有卡片上屏就说明后面可能还有，交给下一次滑到底继续翻。
     */
    fun shouldMarkEnd(keptCount: Int, extrasCount: Int, hitAutoContinueLimit: Boolean): Boolean =
        keptCount == 0 && extrasCount == 0 && !hitAutoContinueLimit
}
