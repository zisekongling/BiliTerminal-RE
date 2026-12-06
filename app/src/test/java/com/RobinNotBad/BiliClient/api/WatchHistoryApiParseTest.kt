package com.RobinNotBad.BiliClient.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 观看记录 → [com.RobinNotBad.BiliClient.util.watch.WatchRecord] 的字段口径。
 *
 * 这段解析有两个极易写反的点，光看代码看不出来：
 * - 投稿的 `progress` 是**秒数**（看到第几秒）；
 * - 番剧的 `progress = -1` 是**已看完**，不是「负一秒」，此时要按整段时长记。
 */
class WatchHistoryApiParseTest {

    private val viewAtMs = 1_700_000_000_000L

    private fun archive(
        progress: Long = 120L,
        duration: Long = 600L,
        business: String = "archive"
    ): JSONObject = JSONObject()
        .put("view_at", 1_700_000_000L)
        .put("progress", progress)
        .put("duration", duration)
        .put("author_mid", 42L)
        .put("author_name", "某个UP")
        .put("title", "投稿标题")
        .put("business", business)
        .put("oid", 7L)
        .put("bvid", "BV1xx411c7mD")

    @Test
    fun archiveRecord_takesProgressAsSeconds() {
        val record = WatchHistoryApi.parse(archive(progress = 120L, duration = 600L), viewAtMs)
        assertNotNull(record)
        record!!
        assertEquals(120L, record.seconds)
        assertEquals(600L, record.durationSeconds)
        assertEquals(42L, record.upMid)
        assertEquals("投稿标题", record.title)
        assertEquals(7L, record.aid)
        assertEquals("BV1xx411c7mD", record.bvid)
        assertFalse(record.pgc)
        assertFalse(record.finished)
        assertEquals(viewAtMs, record.atMs)
    }

    @Test
    fun pgcFinished_usesFullDurationAndMarksFinished() {
        val item = JSONObject()
            .put("view_at", 1_700_000_000L)
            .put("progress", -1)
            .put("duration", 1440L)
            .put("author_mid", 9L)
            .put("title", "某番")
            .put("long_title", "第 3 话")
            .put("business", "pgc")
            .put("oid", 111L)
            .put("bvid", "")
        val record = WatchHistoryApi.parse(item, viewAtMs)
        assertNotNull(record)
        record!!
        assertTrue(record.finished)
        assertTrue(record.pgc)
        // 已看完时接口不给位置：按整段记，否则「看完的番」在时长统计里会变成 0
        assertEquals(1440L, record.seconds)
        // 番剧标题要拼上第几话，否则分不清看的是哪一集
        assertEquals("某番 第 3 话", record.title)
    }

    @Test
    fun historyObjectOverridesTopLevelBusiness() {
        val item = archive(business = "archive")
        item.put(
            "history",
            JSONObject().put("business", "pgc").put("oid", 555L).put("bvid", "BV1pgc")
        )
        val record = WatchHistoryApi.parse(item, viewAtMs)
        assertNotNull(record)
        record!!
        assertTrue("history.business 优先", record.pgc)
        assertEquals(555L, record.aid)
        assertEquals("BV1pgc", record.bvid)
    }

    @Test
    fun unknownBusiness_isIgnored() {
        // 直播 / 专栏等业务不进观看报告
        assertNull(WatchHistoryApi.parse(archive(business = "live"), viewAtMs))
        assertNull(WatchHistoryApi.parse(archive(business = "article"), viewAtMs))
    }

    @Test
    fun missingTimestamp_isIgnored() {
        assertNull(WatchHistoryApi.parse(archive(), 0L))
        assertNull(WatchHistoryApi.parse(archive(), -1L))
        assertNull(WatchHistoryApi.parse(null, viewAtMs))
    }

    @Test
    fun zeroDurationAndZeroProgress_stillParse() {
        val record = WatchHistoryApi.parse(archive(progress = 0L, duration = 0L), viewAtMs)
        assertNotNull(record)
        record!!
        assertEquals(0L, record.seconds)
        assertEquals(0L, record.durationSeconds)
        assertFalse(record.finished)
    }

    @Test
    fun noBvid_fallsBackToAidIdentity() {
        val item = archive().put("bvid", "")
        val record = WatchHistoryApi.parse(item, viewAtMs)!!
        assertEquals("a7", record.identity)
    }
}
