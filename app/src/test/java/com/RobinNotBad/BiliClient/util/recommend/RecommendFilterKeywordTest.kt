package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.model.VideoCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 屏蔽词的标题过滤（[RecommendFilter.withoutKeywords]）纯逻辑单测（反馈 #467）。
 *
 * 口径：只匹配标题、包含即命中、忽略大小写、多个词任一命中即剔除。
 */
class RecommendFilterKeywordTest {

    private fun card(bvid: String, title: String?): VideoCard = VideoCard().apply {
        this.bvid = bvid
        this.title = title
    }

    @Test
    fun emptyKeywords_returnSameInstance() {
        val cards = listOf(card("BV1", "随便什么标题"), card("BV2", "另一条"))
        assertSame("null 词表原样返回", cards, RecommendFilter.withoutKeywords(cards, null))
        assertSame("空词表原样返回", cards, RecommendFilter.withoutKeywords(cards, emptyList()))
        assertSame(
            "只有空白词的词表等于空",
            cards,
            RecommendFilter.withoutKeywords(cards, listOf("", "  "))
        )
    }

    @Test
    fun nullCards_returnsEmpty() {
        assertTrue(RecommendFilter.withoutKeywords(null, listOf("剧透")).isEmpty())
    }

    @Test
    fun hit_removesCard() {
        val cards = listOf(card("BV1", "【剧透】大结局真相"), card("BV2", "猫猫日常"))
        val kept = RecommendFilter.withoutKeywords(cards, listOf("剧透"))
        assertEquals(1, kept.size)
        assertEquals("BV2", kept[0].bvid)
    }

    @Test
    fun match_isContainsNotWholeWord() {
        val cards = listOf(card("BV1", "预告片花絮合集"), card("BV2", "正片"))
        val kept = RecommendFilter.withoutKeywords(cards, listOf("预告"))
        assertEquals(1, kept.size)
        assertEquals("BV2", kept[0].bvid)
    }

    @Test
    fun match_ignoresCase() {
        val cards = listOf(
            card("BV1", "BIG NEWS 大新闻"),
            card("BV2", "big news 小新闻"),
            card("BV3", "无关内容")
        )
        val kept = RecommendFilter.withoutKeywords(cards, listOf("Big News"))
        assertEquals(1, kept.size)
        assertEquals("BV3", kept[0].bvid)
    }

    @Test
    fun multiKeyword_anyHitRemoves() {
        val cards = listOf(
            card("BV1", "搞笑合集"),
            card("BV2", "剧透警告"),
            card("BV3", "技术分享")
        )
        val kept = RecommendFilter.withoutKeywords(cards, listOf("剧透", "搞笑"))
        assertEquals(1, kept.size)
        assertEquals("BV3", kept[0].bvid)
    }

    @Test
    fun blankTitle_isKept() {
        val cards = listOf(card("BV1", null), card("BV2", ""), card("BV3", "剧透"))
        val kept = RecommendFilter.withoutKeywords(cards, listOf("剧透"))
        assertEquals("没有标题的卡片不该被无故滤掉", 2, kept.size)
        assertEquals("BV1", kept[0].bvid)
        assertEquals("BV2", kept[1].bvid)
    }

    @Test
    fun keywordWithSurroundingSpacesStillMatches() {
        val cards = listOf(card("BV1", "这部剧透太多了"), card("BV2", "干净"))
        val kept = RecommendFilter.withoutKeywords(cards, listOf(" 剧透 "))
        assertEquals(1, kept.size)
        assertEquals("BV2", kept[0].bvid)
    }
}
