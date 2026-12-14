package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.RecommendPagePolicy
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索页解析与分页的纯函数验收。
 *
 * [SearchApi] 的 parseVideoEntry 必须把条目的 `mid` 取进 [VideoCard.upMid]，
 * 否则搜索结果的 `upMid` 恒为 0，所有按作者判定的入口都会对它失效。这里钉住三件事：
 * ①两条搜索链路都拿到 mid；②缺 mid 时按 0 处理（不能误判成别的作者）；
 * ③一页被本地条件整页滤空时要继续翻页，不能判到底。
 */
class SearchBlockedAuthorTest {

    private fun entry(midField: String): String =
        """{"type":"video","title":"某个视频","pic":"//i0.hdslb.com/x.jpg","author":"某个UP","play":12345,"aid":111,"bvid":"BV1xx411c7mD"$midField}"""

    /** 分类搜索（search_type=video）：data.result 直接就是条目数组。 */
    private fun typeResult(json: String): List<VideoCard> {
        val list = ArrayList<VideoCard>()
        SearchApi.getVideosFromTypeResult(JSONArray(json), list)
        return list
    }

    /** 聚合搜索（all/v2）：外层按 result_type 分类，视频在 data 里。 */
    private fun aggregateResult(json: String): List<VideoCard> {
        val list = ArrayList<VideoCard>()
        SearchApi.getVideosFromSearchResult(JSONArray(json), list, true)
        return list
    }

    @Test
    fun typeSearch_cardCarriesAuthorMid() {
        val cards = typeResult("[" + entry(""","mid":12345""") + "]")
        assertEquals(1, cards.size)
        assertEquals(12345L, cards[0].upMid)
    }

    @Test
    fun typeSearch_missingMidKeepsZero() {
        // 缺 mid 的条目不能崩，也不能被当成「已屏蔽」误伤——upMid 保持 0，
        // 菜单据此不显示「屏蔽作者」这一项。
        val cards = typeResult("[" + entry("") + "]")
        assertEquals(1, cards.size)
        assertEquals(0L, cards[0].upMid)
    }

    @Test
    fun aggregateSearch_cardCarriesAuthorMid() {
        // 聚合与分类两条链路共用 parseVideoEntry，改字段只改一处，这里两条都钉住
        val json = """[{"result_type":"video","data":[""" + entry(""","mid":67890""") + """]}]"""
        val cards = aggregateResult(json)
        assertEquals(1, cards.size)
        assertEquals(67890L, cards[0].upMid)
    }

    @Test
    fun filteredPage_keepsPaging() {
        // 一页 20 条全被滤掉：服务端没给「到底」信号，下一页可能全是正常内容，必须继续翻
        assertTrue(RecommendPagePolicy.shouldSkipFilteredPage(20, 0, 0))
    }

    @Test
    fun filteredPage_stopsAtSkipMax() {
        // 连跳封顶之后不再无限往下拉，宁可停在原地也不空转
        assertFalse(
            RecommendPagePolicy.shouldSkipFilteredPage(
                20, 0, RecommendPagePolicy.FILTER_SKIP_MAX
            )
        )
        assertFalse(RecommendPagePolicy.shouldSkipFilteredPage(20, 0, 3, 2))
    }

    @Test
    fun emptyServerPage_isBottom() {
        // 服务端这页本来就没给结果，本地过滤不是原因——该判到底
        assertFalse(RecommendPagePolicy.shouldSkipFilteredPage(0, 0, 0))
    }

    @Test
    fun partiallyVisiblePage_doesNotSkip() {
        // 还剩内容就正常上屏，不触发自动跳页
        assertFalse(RecommendPagePolicy.shouldSkipFilteredPage(20, 5, 0))
    }
}
