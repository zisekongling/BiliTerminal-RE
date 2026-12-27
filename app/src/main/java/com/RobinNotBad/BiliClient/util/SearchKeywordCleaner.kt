package com.RobinNotBad.BiliClient.util

/**
 * 搜索关键词清洗：剥掉默认搜索内容里附带的「·16小时前更新」这类更新时间尾巴。
 *
 * 背景（26.12.03 修的老 bug）：搜索框的占位词来自 `x/web-interface/wbi/search/default` 的
 * `data.show_name`，它有时是「UP 主名·16小时前更新」这种**给提示看**的形式。输入框为空时
 * [com.RobinNotBad.BiliClient.activity.search.SearchActivity.searchKeyword] 会把整段当成搜索词，
 * 于是「·16小时前更新」既参与了搜索（搜不出东西）、又被原样记进了搜索历史。
 *
 * 这里只回答「这段文本里可搜的那部分是什么」：不碰 Android API、不联网，可被
 * SearchKeywordCleanerTest 全覆盖。
 */
object SearchKeywordCleaner {

    /**
     * 结尾的「·<时间>前更新」/「·刚刚更新」。
     *
     * 只认这一种形态、且必须落在**结尾**：UP 主昵称本身常带「·」（如 `A·B`），也可能以
     * 「…更新」收尾（比如某个系列名），这些都不该被切；因此不用「取最后一个 · 之前」那种粗切法。
     *
     * 分隔符按 B 站实际用过的几种中点都收（`·` U+00B7 为主，另兼容日文中点与项目符号）；
     * 仅在后缀中兼容繁体时间单位、全角数字与全角空格（「·　３　小時前更新」），保留关键词本身的写法。
     * 中点之前和整串末尾的空白由 clean 的 trimEnd 和 trim 处理。
     */
    private val RECENT_UPDATE_SUFFIX = Regex(
        "[\\u00B7\\u30FB\\u2022\\u2027\\u2219][\\s\\u3000]*" +
            "(?:刚刚|剛剛|[\\d０-９]+[\\s\\u3000]*" +
            "(?:秒|秒钟|秒鐘|分钟|分鐘|分|小时|小時|天|周|週|星期|个月|個月|月|年)前)更新\$"
    )

    /**
     * 返回可用来搜索的部分：有「·…前更新」尾巴就切掉，没有就原样返回（只去掉首尾空白）。
     *
     * 切完为空（整串就是个更新时间后缀）时返回空串，交给调用方走「还没输入内容」那条既有路径。
     */
    @JvmStatic
    fun clean(text: String?): String {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return raw
        val match = RECENT_UPDATE_SUFFIX.find(raw) ?: return raw
        return raw.substring(0, match.range.first).trimEnd()
    }
}
