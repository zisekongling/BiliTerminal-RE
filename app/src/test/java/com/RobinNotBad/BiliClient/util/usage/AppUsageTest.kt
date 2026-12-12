package com.RobinNotBad.BiliClient.util.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 使用时长的纯函数层：小时落格、窗口汇总、编解码。
 *
 * 这些口径错了不会崩，只会让「用 App 的时间」悄悄偏大 / 偏小（比如把 24 小时档算成 25 格、
 * 或把上周的格子算进今天），所以全部用 JVM 单测钉住。
 */
class AppUsageTest {

    private val hour = AppUsage.HOUR_MS
    private val day = AppUsage.DAY_MS

    /** 基准时刻：第 1000 天的 12:00（UTC，测试统一用 offset=0）。 */
    private val base = 1000L * day + 12L * hour

    @Test
    fun hourIndex_andDayIndex_useFloorDivision() {
        assertEquals(0L, AppUsage.hourIndex(0L, 0L))
        assertEquals(1L, AppUsage.hourIndex(hour, 0L))
        // 设备时钟回到 1970 之前：截断除法会把 -1ms 算成第 0 小时，floorDiv 才是 -1
        assertEquals(-1L, AppUsage.hourIndex(-1L, 0L))
        assertEquals(-1L, AppUsage.dayIndex(-1L, 0L))
        // 东八区 +8：UTC 16:00 是本地第二天 0 点
        assertEquals(1L, AppUsage.dayIndex(16L * hour, 8L * hour))
        assertEquals(24L, AppUsage.hourIndex(16L * hour, 8L * hour))
    }

    @Test
    fun add_mergesIntoSameHourAndIgnoresNonPositive() {
        val buckets = mapOf(10L to 60L)
        val merged = AppUsage.add(buckets, 10L, 30L)
        assertEquals(90L, merged[10L])
        // 不改入参
        assertEquals(60L, buckets[10L])
        // 0 秒 / 负数不记
        assertEquals(merged, AppUsage.add(merged, 10L, 0L))
        assertEquals(merged, AppUsage.add(merged, 10L, -5L))
        assertEquals(0L, AppUsage.add(emptyMap(), 10L, 0L).size.toLong())
    }

    @Test
    fun trim_dropsBucketsOlderThanKeepWindow() {
        val nowHour = AppUsage.hourIndex(base, 0L)
        val buckets = mapOf(
            (nowHour - AppUsage.KEEP_HOURS - 1L) to 60L, // 太旧
            (nowHour - AppUsage.KEEP_HOURS + 1L) to 60L, // 刚好在窗口内
            nowHour to 60L
        )
        val trimmed = AppUsage.trim(buckets, base, 0L)
        assertEquals(2, trimmed.size)
        assertFalse(trimmed.containsKey(nowHour - AppUsage.KEEP_HOURS - 1L))
    }

    @Test
    fun summarize_24hKeepsLast24HourCellsOnly() {
        val nowHour = AppUsage.hourIndex(base, 0L)
        val buckets = mapOf(
            (nowHour - 24L) to 600L, // 25 小时前：窗口外
            (nowHour - 23L) to 100L, // 窗口第一格
            nowHour to 50L,          // 当前这一小时
            (nowHour + 1L) to 999L   // 设备时钟被拨快：不参与
        )
        val summary = AppUsage.summarize(buckets, base, 0L, 24L)
        assertEquals(150L, summary.seconds)
        assertEquals(2, summary.activeHours)
        // 23 小时前那一格落在前一天（12:00 往前推 23 小时 = 昨天 13:00），所以是 2 个自然日
        assertEquals(2, summary.activeDays)
    }

    @Test
    fun summarize_7dSpansDaysAndCountsActiveDays() {
        val nowHour = AppUsage.hourIndex(base, 0L)
        val buckets = mapOf(
            (nowHour - 6L * 24L) to 100L, // 6 天前
            (nowHour - 6L * 24L - 1L) to 100L, // 同一个自然日的另一小时
            (nowHour - 7L * 24L) to 100L, // 7 天前：窗口外（7 天 = 168 格）
            nowHour to 100L
        )
        val summary = AppUsage.summarize(buckets, base, 0L, 168L)
        // 6 天前的两格 + 今天；7 天前那一格（正好第 169 格）在窗口外
        assertEquals(300L, summary.seconds)
        // 6 天前的两格同一天 + 今天 = 2 天
        assertEquals(2, summary.activeDays)
        assertEquals(150L, summary.averagePerActiveDay)
    }

    @Test
    fun summarize_isEmptyWhenNothingInWindow() {
        val nowHour = AppUsage.hourIndex(base, 0L)
        val summary = AppUsage.summarize(mapOf((nowHour - 100L) to 60L), base, 0L, 24L)
        assertTrue(summary.isEmpty)
        assertEquals(0L, summary.averagePerActiveDay)
        assertTrue(AppUsage.summarize(null, base, 0L, 24L).isEmpty)
        assertTrue(AppUsage.summarize(emptyMap(), base, 0L, 0L).isEmpty)
    }

    @Test
    fun encodeDecode_roundTrip() {
        val buckets = mapOf(3L to 60L, 4L to 90L)
        val decoded = AppUsage.decode(AppUsage.encode(buckets))
        assertEquals(buckets, decoded)
        // 空表编码成空串，解码回空表
        assertEquals("", AppUsage.encode(emptyMap()))
        assertTrue(AppUsage.decode("").isEmpty())
        assertTrue(AppUsage.decode(null).isEmpty())
    }

    @Test
    fun decode_survivesDirtyData() {
        // 坏 JSON：当没有记录，绝不抛
        assertTrue(AppUsage.decode("{oops").isEmpty())
        // 非数字键跳过、负数 / 0 秒丢弃、正常项保留
        val decoded = AppUsage.decode("""{"10":60,"x":30,"11":-5,"12":0,"13":120}""")
        assertEquals(2, decoded.size)
        assertEquals(60L, decoded[10L])
        assertEquals(120L, decoded[13L])
    }

    @Test
    fun encode_skipsNonPositiveValues() {
        val encoded = AppUsage.encode(mapOf(1L to 0L, 2L to -5L, 3L to 30L))
        val decoded = AppUsage.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(30L, decoded[3L])
    }
}
