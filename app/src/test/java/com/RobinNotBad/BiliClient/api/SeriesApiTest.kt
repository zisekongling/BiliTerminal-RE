package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.Series
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 反馈 #1015 相关的解析口径守卫：[SeriesApi.getSeriesByJson] 从
 * `seasons_series_list` 的列表元素里取数。
 *
 * 关键口径（单测用真实 org.json，build.gradle 已注入 `org.json:json`）：
 * - `meta.total` 是合集内的**视频个数**，不是播放量——接口根本没有合集级播放量字段；
 *   修复方案是把它显示成「共N个视频」，所以这里锁死「total 原样落进 Series.total」，
 *   防止将来有人在这个字段上动手脚。
 * - season / series 两类的 id 字段名不同（season_id / series_id），取错会点开空合集。
 * - 真实接口的 total 是**数字**（"total": 10），解析必须走 optString：
 *   Android 平台的 org.json.getString 能容错数字，但 Maven 版（单测）直接抛
 *   "not a string"——这条用例就是那次真红引出来的。
 */
class SeriesApiTest {

    /** 文档 `bilibili-API/docs/video/collection.md` 的响应示例（season）。 */
    private fun seasonJson(total: Int = 10): JSONObject = JSONObject(
        """
        {
          "meta": {
            "category": 0,
            "cover": "https://archive.biliimg.com/bfs/archive/cover.jpg",
            "description": "合集简介",
            "mid": 37737161,
            "name": "合集·拾枝杂谈",
            "ptime": 1694682652,
            "season_id": 587216,
            "total": $total
          }
        }
        """.trimIndent()
    )

    private fun seriesJson(total: Int = 2): JSONObject = JSONObject(
        """
        {
          "meta": {
            "category": 0,
            "cover": "",
            "description": "系列简介",
            "mid": 37737161,
            "name": "系列·某系列",
            "series_id": 123456,
            "total": $total
          }
        }
        """.trimIndent()
    )

    @Test
    fun getSeriesByJson_season_取season_id并原样保留total() {
        val series: Series = SeriesApi.getSeriesByJson(seasonJson(total = 10))
        assertEquals("season", series.type)
        assertEquals(587216, series.id)
        // total 是视频个数（meta.total），原样落进 Series.total；它会被渲染成
        // 「共10个视频」，不许再被当成播放量塞进 VideoCard.view（#1015）
        assertEquals("10", series.total)
        assertEquals("合集·拾枝杂谈", series.title)
        assertEquals("合集简介", series.intro)
        assertEquals(37737161L, series.mid)
    }

    @Test
    fun getSeriesByJson_series_取series_id() {
        val series: Series = SeriesApi.getSeriesByJson(seriesJson(total = 2))
        assertEquals("series", series.type)
        assertEquals(123456, series.id)
        assertEquals("2", series.total)
        assertEquals("系列·某系列", series.title)
    }

    @Test
    fun getSeriesByJson_total缺失_兜底0不抛() {
        // meta 里没有 total 字段（异常数据）时也要能解析出列表，兜底 "0"
        val series: Series = SeriesApi.getSeriesByJson(
            JSONObject("{\"meta\":{\"season_id\":1,\"mid\":2,\"name\":\"n\",\"description\":\"d\"}}")
        )
        assertEquals("0", series.total)
    }

    @Test
    fun getSeriesByJson_total是数字时不能炸() {
        // 真实接口下发数字形态（"total": 10，见 collection.md 示例与实测）。
        // getString 对数字：Android 平台容错、Maven 版抛 JSONException——
        // 解析必须走 optString，两种 JSON 实现行为一致。
        val series: Series = SeriesApi.getSeriesByJson(seasonJson(total = 43096))
        assertEquals("43096", series.total)
    }

    @Test
    fun getSeriesByJson_total为null_兜底0() {
        val series: Series = SeriesApi.getSeriesByJson(
            JSONObject("{\"meta\":{\"season_id\":1,\"mid\":2,\"name\":\"n\",\"description\":\"d\",\"total\":null}}")
        )
        assertEquals("0", series.total)
    }
}
