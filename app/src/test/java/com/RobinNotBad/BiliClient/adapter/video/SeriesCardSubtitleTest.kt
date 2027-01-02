package com.RobinNotBad.BiliClient.adapter.video

import com.RobinNotBad.BiliClient.model.VideoCard
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 反馈 #1015 的回归守卫：合集卡片不再把「视频个数」顶到播放量位置。
 *
 * 两条防线：
 * 1. [SeriesCardAdapter.seriesSubtitle] 的拼接判据——计数段 / 简介段的取舍与分隔符；
 * 2. [VideoCard] 7 参构造器「第 3 参 = view（播放量）」的参数位——#1015 的错位点
 *    正是把 series.total 塞给了这个位置，换人改这块代码时最容易再踩一次。
 */
class SeriesCardSubtitleTest {

    // ------------------------------------------------------------------
    // seriesSubtitle：拼接判据
    // ------------------------------------------------------------------

    @Test
    fun seriesSubtitle_计数与简介齐全_用间隔号连接() {
        assertEquals(
            "共10个视频 · 合集简介",
            SeriesCardAdapter.seriesSubtitle("共10个视频", "合集简介")
        )
    }

    @Test
    fun seriesSubtitle_没有简介_只显示计数() {
        // 大量合集的 description 是空串，不能出现「共10个视频 · 」这种尾巴
        assertEquals("共10个视频", SeriesCardAdapter.seriesSubtitle("共10个视频", ""))
        assertEquals("共10个视频", SeriesCardAdapter.seriesSubtitle("共10个视频", null))
    }

    @Test
    fun seriesSubtitle_简介是纯空白_按没有简介处理() {
        // isNotBlank 而不是 isEmpty：接口偶尔会下发只含空格 / 换行的简介
        assertEquals("共10个视频", SeriesCardAdapter.seriesSubtitle("共10个视频", "  \n"))
    }

    @Test
    fun seriesSubtitle_计数缺失_只显示简介() {
        // 计数段理论上总有值（meta.total），但接口异常时调用方会传空串兜底；
        // 此时也不能出现「 · 简介」这种开头
        assertEquals("合集简介", SeriesCardAdapter.seriesSubtitle("", "合集简介"))
    }

    @Test
    fun seriesSubtitle_两段全空_返回空串让整行隐藏() {
        // showVideoCard 对空 upName 置 GONE：返回空串是契约的一部分，别改成占位符
        assertEquals("", SeriesCardAdapter.seriesSubtitle("", null))
        assertEquals("", SeriesCardAdapter.seriesSubtitle("", ""))
    }

    // ------------------------------------------------------------------
    // VideoCard 构造器参数位：#1015 错位点的直接守卫
    // ------------------------------------------------------------------

    @Test
    fun videoCard七参构造器_第3参落在view播放量字段() {
        // #1015 的错位点：series.total（视频数）被传给了第 3 参，而第 3 参是
        // view（播放量）不是 upName。谁再动这块，这个断言会先红。
        val card = VideoCard("标题", "副标题", "共10个视频", "封面", 0, "", "series")
        assertEquals("共10个视频", card.view)
        assertEquals("副标题", card.upName)
        assertEquals("标题", card.title)
        assertEquals("封面", card.cover)
        assertEquals("series", card.type)
    }

    @Test
    fun videoCard_view为空串_表示无播放量可显示() {
        // 修复后的合集卡片：播放量位传空串，showVideoCard 据此整行隐藏 ▷ 行；
        // 空串是「刻意不显示」的语义，不是漏填
        val card = VideoCard("标题", "副标题", "", "封面", 0, "", "series")
        assertEquals("", card.view)
    }

    @Test
    fun normalizeSeriesTotal_过滤空值与null字面量() {
        assertEquals("10", SeriesCardAdapter.normalizeSeriesTotal(" 10 "))
        assertEquals(null, SeriesCardAdapter.normalizeSeriesTotal(null))
        assertEquals(null, SeriesCardAdapter.normalizeSeriesTotal(""))
        assertEquals(null, SeriesCardAdapter.normalizeSeriesTotal("   "))
        assertEquals(null, SeriesCardAdapter.normalizeSeriesTotal("null"))
    }
}
