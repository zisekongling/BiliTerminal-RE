package com.RobinNotBad.BiliClient.util.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 观看报告的纯函数层：判定口径、会话累计、来源合并、区间汇总。
 *
 * 这些规则在真机上极难复现（要凑出「跨天」「拖动进度条」「同一天看两遍」「设备时钟被拨快」
 * 「区间边界刚好卡住」），所以全部收敛成纯函数在这里钉住。
 */
class WatchReportTest {

    private val day = WatchReportPolicy.DAY_MS

    /** 基准时刻：第 1000 天的 12:00（UTC，测试统一用 offset=0）。 */
    private val base = 1000L * day + 12L * 3_600_000L

    private fun rec(
        dayOffset: Long,
        hour: Int = 12,
        seconds: Long = 60L,
        duration: Long = 0L,
        upMid: Long = 0L,
        pgc: Boolean = false,
        finished: Boolean = false,
        bvid: String = "",
        aid: Long = 0L,
        title: String = ""
    ): WatchRecord = WatchRecord(
        atMs = base + dayOffset * day + (hour - 12) * 3_600_000L,
        seconds = seconds,
        durationSeconds = duration,
        upMid = upMid,
        title = title,
        aid = aid,
        bvid = bvid,
        pgc = pgc,
        finished = finished
    )

    // ==================== 判定口径 ====================

    @Test
    fun delta_countsOnlyForwardMovementAndCapsSeeks() {
        assertEquals(15L, WatchReportPolicy.deltaSeconds(0L, 15L))
        // 往回拖：不算负，也不算看过
        assertEquals(0L, WatchReportPolicy.deltaSeconds(100L, 90L))
        assertEquals(0L, WatchReportPolicy.deltaSeconds(100L, 100L))
        // 往前拖：封顶 60 秒，否则拖一次进度条就多出几分钟「观看时长」
        assertEquals(WatchReportPolicy.MAX_DELTA_SECONDS, WatchReportPolicy.deltaSeconds(0L, 300L))
    }

    @Test
    fun dayIndex_isLocalDayAndHandlesNegativeClock() {
        assertEquals(0L, WatchReportPolicy.dayIndex(0L, 0L))
        assertEquals(0L, WatchReportPolicy.dayIndex(day - 1, 0L))
        assertEquals(1L, WatchReportPolicy.dayIndex(day, 0L))
        // 设备时钟回到 1970 之前：截断除法会把 -1ms 算成第 0 天，floorDiv 才是第 -1 天
        assertEquals(-1L, WatchReportPolicy.dayIndex(-1L, 0L))
        // 东八区：UTC 的 16:00 已经是本地第二天
        assertEquals(1L, WatchReportPolicy.dayIndex(16L * 3_600_000L, 8L * 3_600_000L))
    }

    @Test
    fun hourOf_wrapsAroundForNegativeTimestamps() {
        assertEquals(5, WatchReportPolicy.hourOf(3L * day + 5L * 3_600_000L, 0L))
        assertEquals(23, WatchReportPolicy.hourOf(-3_600_000L, 0L))
        // 东八区 +8：UTC 20 点是本地 4 点
        assertEquals(4, WatchReportPolicy.hourOf(20L * 3_600_000L, 8L * 3_600_000L))
    }

    @Test
    fun finished_usesFlagThenRatioAndNeverGuessesWithoutDuration() {
        assertTrue(WatchReportPolicy.isFinished(0L, 0L, flagged = true))
        assertFalse(WatchReportPolicy.isFinished(0L, 0L, flagged = false))
        assertTrue(WatchReportPolicy.isFinished(95L, 100L, flagged = false))
        assertFalse(WatchReportPolicy.isFinished(94L, 100L, flagged = false))
        // 超过总时长（进度条拖到尾）也算看完
        assertTrue(WatchReportPolicy.isFinished(200L, 100L, flagged = false))
    }

    @Test
    fun quitEarly_needsLongEnoughVideo() {
        assertTrue(WatchReportPolicy.isQuitEarly(5L, 120L))
        assertFalse("短视频秒退没有信息量", WatchReportPolicy.isQuitEarly(5L, 30L))
        assertFalse("总时长未知就不判", WatchReportPolicy.isQuitEarly(5L, 0L))
        assertFalse(WatchReportPolicy.isQuitEarly(30L, 120L))
    }

    @Test
    fun splitDuration_splitsIntoThreeParts() {
        val parts = WatchReport.splitDuration(3661L)
        assertEquals(1L, parts.hours)
        assertEquals(1L, parts.minutes)
        assertEquals(1L, parts.seconds)
        assertFalse(parts.isZero)
        assertTrue(WatchReport.splitDuration(0L).isZero)
        // 负数按 0 处理，不出现「-1 小时」
        assertTrue(WatchReport.splitDuration(-5L).isZero)
    }

    // ==================== 区间 ====================

    @Test
    fun range_ofParsesNameAndFallsBackToDefault() {
        assertEquals(WatchReport.Range.LAST_24_HOURS, WatchReport.Range.of("LAST_24_HOURS"))
        assertEquals(WatchReport.Range.LAST_30_DAYS, WatchReport.Range.of("LAST_30_DAYS"))
        // 空 / 不认识 / 旧版本残留的值一律回落默认档，绝不抛
        assertEquals(WatchReport.Range.DEFAULT, WatchReport.Range.of(null))
        assertEquals(WatchReport.Range.DEFAULT, WatchReport.Range.of(""))
        assertEquals(WatchReport.Range.DEFAULT, WatchReport.Range.of("LAST_90_DAYS"))
        assertEquals(WatchReport.Range.DEFAULT, WatchReport.Range.of("0"))
    }

    @Test
    fun range_windowLengths() {
        assertEquals(24L * 3_600_000L, WatchReport.Range.LAST_24_HOURS.windowMs)
        assertEquals(7L * 24L * 3_600_000L, WatchReport.Range.LAST_7_DAYS.windowMs)
        assertEquals(30L * 24L * 3_600_000L, WatchReport.Range.LAST_30_DAYS.windowMs)
    }

    // ==================== 会话累计 ====================

    @Test
    fun session_firstReportOnlySetsBaseline() {
        val state = advanceSession(null, "BV1", 10L, base, 20L, existingSeconds = 0L)
        assertEquals(0L, state.pendingSeconds)
        assertEquals(20L, state.lastPosition)
        assertEquals(0L, state.totalSeconds)
    }

    @Test
    fun session_continuesAndAccumulates() {
        var state = advanceSession(null, "BV1", 10L, base, 20L, 0L)
        state = advanceSession(state, "BV1", 10L, base + 15_000L, 35L, 999L)
        assertEquals(15L, state.pendingSeconds)
        state = advanceSession(state, "BV1", 10L, base + 30_000L, 50L, 999L)
        assertEquals(30L, state.pendingSeconds)
    }

    @Test
    fun session_sameVideoSameDayStartsFromExistingSeconds() {
        // 同一天看第二遍：上一场已经记了 300 秒，这一场要从 300 起累加
        val state = advanceSession(null, "BV1", 10L, base, 0L, existingSeconds = 300L)
        assertEquals(300L, state.totalSeconds)
        val next = advanceSession(state, "BV1", 10L, base + 15_000L, 15L, 300L)
        assertEquals(315L, next.totalSeconds)
    }

    @Test
    fun session_newSessionAfterLongGapOrDifferentVideo() {
        val first = advanceSession(null, "BV1", 10L, base, 20L, existingSeconds = 100L)
        val continued = advanceSession(first, "BV1", 10L, base + 15_000L, 35L, 100L)
        assertEquals(15L, continued.pendingSeconds)

        // 隔了 31 分钟：另起一场，基数还是当天那条记录的秒数
        val afterGap = advanceSession(continued, "BV1", 10L, base + 31L * 60_000L, 900L, existingSeconds = 115L)
        assertEquals(0L, afterGap.pendingSeconds)
        assertEquals(115L, afterGap.baseSeconds)

        // 换了一个视频：同样另起一场
        val other = advanceSession(afterGap, "BV2", 10L, base + 32L * 60_000L, 5L, existingSeconds = 0L)
        assertEquals("BV2", other.key)
        assertEquals(0L, other.pendingSeconds)
    }

    @Test
    fun session_backwardSeekAddsNothing() {
        var state = advanceSession(null, "BV1", 10L, base, 300L, 0L)
        state = advanceSession(state, "BV1", 10L, base + 15_000L, 100L, 0L)
        assertEquals(0L, state.pendingSeconds)
        assertEquals(100L, state.lastPosition)
    }

    // ==================== 来源合并 ====================

    @Test
    fun merge_localWinsOverHistoryForSameVideoSameDay() {
        val local = listOf(rec(0L, seconds = 200L, bvid = "BV1"))
        val history = listOf(
            rec(0L, seconds = 999L, bvid = "BV1"), // 同一视频同一天：本地优先
            rec(0L, seconds = 50L, bvid = "BV2")   // 本地没记过：补进来
        )
        val merged = WatchReport.merge(local, history, 0L)
        assertEquals(2, merged.size)
        assertEquals(200L, merged.first { it.bvid == "BV1" }.seconds)
        assertEquals(50L, merged.first { it.bvid == "BV2" }.seconds)
    }

    @Test
    fun merge_sameVideoOnDifferentDaysKeepsBoth() {
        val merged = WatchReport.merge(
            listOf(rec(0L, bvid = "BV1")),
            listOf(rec(-1L, bvid = "BV1")),
            0L
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun merge_dedupesWithinHistoryItself() {
        val merged = WatchReport.merge(
            emptyList(),
            listOf(rec(0L, bvid = "BV1"), rec(0L, bvid = "BV1")),
            0L
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun merge_handlesNullInputs() {
        assertTrue(WatchReport.merge(null, null, 0L).isEmpty())
        assertEquals(1, WatchReport.merge(listOf(rec(0L, bvid = "BV1")), null, 0L).size)
    }

    // ==================== 区间汇总 ====================

    private fun summarize(records: List<WatchRecord>, range: WatchReport.Range, topN: Int = 10) =
        WatchReport.summarize(records, base, 0L, range, topN)

    @Test
    fun summarize_24hKeepsOnlyRollingDay() {
        val records = listOf(
            rec(0L, hour = 13, seconds = 100L),  // 1 小时前
            rec(-1L, hour = 12, seconds = 200L), // 正好 24 小时前：边界含
            rec(-1L, hour = 11, seconds = 400L)  // 25 小时前：窗口外
        )
        val summary = summarize(records, WatchReport.Range.LAST_24_HOURS)
        assertEquals(2, summary.total)
        assertEquals(300L, summary.seconds)
    }

    @Test
    fun summarize_7dKeepsOnlyRollingWeek() {
        val records = listOf(
            rec(0L, seconds = 100L),
            rec(-7L, hour = 12, seconds = 200L), // 正好 7 天前：边界含
            rec(-7L, hour = 11, seconds = 400L), // 7 天零 1 小时前：窗口外
            rec(-10L, seconds = 800L)            // 10 天前：窗口外
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(2, summary.total)
        assertEquals(300L, summary.seconds)
    }

    @Test
    fun summarize_30dIsTheWidestWindow() {
        val records = listOf(
            rec(-10L, seconds = 100L),
            rec(-30L, hour = 12, seconds = 200L), // 正好 30 天前：边界含
            rec(-30L, hour = 11, seconds = 400L)  // 窗口外
        )
        val summary = summarize(records, WatchReport.Range.LAST_30_DAYS)
        assertEquals(2, summary.total)
        assertEquals(300L, summary.seconds)
    }

    @Test
    fun summarize_includesFutureRecords() {
        // 设备时钟被拨快：这条「明天」的记录仍在窗口内，不能漏
        val summary = summarize(listOf(rec(1L, seconds = 60L)), WatchReport.Range.LAST_24_HOURS)
        assertEquals(1, summary.total)
        assertEquals(60L, summary.seconds)
    }

    @Test
    fun buckets_24hHas24HourlyCellsOldestFirst() {
        val nowMs = base
        // 23 小时前 → 第 0 格；1 小时前 → 第 22 格；现在 → 第 23 格
        val records = listOf(
            WatchRecord(nowMs - 23L * 3_600_000L, 60L, 0L, 0L, "", 0L, "", false, false),
            WatchRecord(nowMs - 1L * 3_600_000L, 60L, 0L, 0L, "", 0L, "", false, false),
            WatchRecord(nowMs, 60L, 0L, 0L, "", 0L, "", false, false)
        )
        val summary = WatchReport.summarize(records, nowMs, 0L, WatchReport.Range.LAST_24_HOURS)
        assertEquals(24, summary.buckets.size)
        assertEquals(1, summary.buckets[0].count)
        assertEquals(60L, summary.buckets[0].seconds)
        assertEquals(1, summary.buckets[22].count)
        assertEquals(1, summary.buckets[23].count)
        assertTrue(summary.buckets[12].isEmpty)
    }

    @Test
    fun buckets_7dHas7DailyCellsAnd30dHas30() {
        val nowMs = base
        val records = listOf(
            WatchRecord(nowMs - 6L * 24L * 3_600_000L, 60L, 0L, 0L, "", 0L, "", false, false), // 6 天前 → 第 0 格
            WatchRecord(nowMs - 3L * 24L * 3_600_000L, 60L, 0L, 0L, "", 0L, "", false, false), // 3 天前 → 第 3 格
            WatchRecord(nowMs, 60L, 0L, 0L, "", 0L, "", false, false)                              // 今天 → 最后一格
        )
        val week = WatchReport.summarize(records, nowMs, 0L, WatchReport.Range.LAST_7_DAYS)
        assertEquals(7, week.buckets.size)
        assertEquals(1, week.buckets[0].count)
        assertEquals(60L, week.buckets[0].seconds)
        assertEquals(1, week.buckets[3].count)
        assertEquals(1, week.buckets[6].count)

        val month = WatchReport.summarize(records, nowMs, 0L, WatchReport.Range.LAST_30_DAYS)
        assertEquals(30, month.buckets.size)
        assertEquals(1, month.buckets[23].count) // 6 天前：29 - 144/24 = 23
        assertEquals(1, month.buckets[26].count) // 3 天前：29 - 72/24 = 26
        assertEquals(1, month.buckets[29].count) // 今天
    }

    @Test
    fun bucketIndex_clampsFutureRecordIntoLastCell() {
        val nowMs = base
        // 设备时钟被拨快：atMs > nowMs，ageHours 为负，必须夹到最后一格而不是越界
        assertEquals(6, WatchReport.Range.LAST_7_DAYS.bucketIndex(nowMs + 3_600_000L, nowMs))
        assertEquals(23, WatchReport.Range.LAST_24_HOURS.bucketIndex(nowMs + 3_600_000L, nowMs))
    }

    @Test
    fun summarize_topUpsOrdersByCountThenSeconds() {
        val records = listOf(
            rec(0L, upMid = 1L, seconds = 10L),
            rec(0L, upMid = 1L, seconds = 10L),
            rec(0L, upMid = 2L, seconds = 500L),
            rec(0L, upMid = 3L, seconds = 900L)
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        // 先按条数降序；条数相同再按时长降序，所以 3（900 秒）排在 2（500 秒）前面
        assertEquals(listOf(1L, 3L, 2L), summary.topUps.map { it.upMid })
        assertEquals(2, summary.topUps.first().count)
        assertEquals(20L, summary.topUps.first().seconds)
    }

    @Test
    fun summarize_topUpsRespectsLimitAndSkipsUnknownUp() {
        val records = (1L..20L).map { rec(0L, upMid = it) } + rec(0L, upMid = 0L)
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS, topN = 3)
        assertEquals(3, summary.topUps.size)
        assertTrue("mid=0 无法聚合，不参与排行", summary.topUps.none { it.upMid == 0L })
    }

    @Test
    fun summarize_finishedAndQuitOnlyCountJudgedRecords() {
        val records = listOf(
            rec(0L, seconds = 100L, duration = 100L),            // 看完
            rec(0L, seconds = 5L, duration = 120L),              // 秒退
            rec(0L, seconds = 50L, duration = 0L),               // 时长未知：不参与判定
            rec(0L, seconds = 0L, duration = 0L, finished = true) // 时长未知但明确看完
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(2, summary.judgedCount)
        assertEquals(2, summary.finishedCount)
        assertEquals(1, summary.quitCount)
    }

    @Test
    fun summarize_splitsPgcAndArchive() {
        val records = listOf(
            rec(0L, pgc = true),
            rec(0L, pgc = true),
            rec(0L, pgc = false)
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(2, summary.pgcCount)
        assertEquals(1, summary.archiveCount)
    }

    @Test
    fun summarize_emptyInputIsEmpty() {
        val summary = summarize(emptyList(), WatchReport.Range.LAST_30_DAYS)
        assertTrue(summary.isEmpty)
        assertEquals(0, summary.total)
        assertEquals(0L, summary.seconds)
        assertEquals(30, summary.buckets.size)
        assertTrue(summary.topUps.isEmpty())
        assertEquals(0, summary.judgedCount)
        assertEquals(WatchReport.Range.LAST_30_DAYS, summary.range)
    }

    @Test
    fun summarize_allOutsideWindowIsEmpty() {
        // 有记录、但都在 24 小时之外：这一档应当是空态（页面上保留区间条让用户换档）
        val records = listOf(rec(-2L, seconds = 500L), rec(-5L, seconds = 500L))
        assertTrue(summarize(records, WatchReport.Range.LAST_24_HOURS).isEmpty)
        assertFalse(summarize(records, WatchReport.Range.LAST_7_DAYS).isEmpty)
    }

    // ==================== 26.12.12 报告页重做时新增的指标 ====================

    @Test
    fun percentOf_guardsZeroAndClamps() {
        assertEquals(50, WatchReport.percentOf(50L, 100L))
        assertEquals(33, WatchReport.percentOf(1L, 3L))
        assertEquals(100, WatchReport.percentOf(300L, 200L))
        // 分母为 0 时不能除零、也不能凭空算出 100%
        assertEquals(0, WatchReport.percentOf(0L, 0L))
        assertEquals(0, WatchReport.percentOf(5L, 0L))
        assertEquals(0, WatchReport.percentOf(-5L, 100L))
    }

    @Test
    fun summarize_previousWindowIsTheAdjacentOne() {
        val records = listOf(
            rec(0L, seconds = 100L),                 // 当前档
            rec(-7L, hour = 12, seconds = 200L),     // 正好 7 天前：窗口边界含在当前档
            rec(-8L, hour = 12, seconds = 400L),     // 上一档
            rec(-14L, hour = 12, seconds = 800L),    // 上一档的另一端（边界含）
            rec(-14L, hour = 11, seconds = 1600L)    // 上一档之外，两边都不算
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(1200L, summary.previousSeconds)
        assertEquals(2, summary.previousCount)
        assertEquals(300L, summary.seconds)
    }

    @Test
    fun summarize_previousWindowMayBeEmpty() {
        val summary = summarize(listOf(rec(0L, seconds = 100L)), WatchReport.Range.LAST_7_DAYS)
        assertEquals(0L, summary.previousSeconds)
        assertEquals(0, summary.previousCount)
    }

    @Test
    fun summarize_activeDaysCountsDistinctLocalDays() {
        val records = listOf(
            rec(0L, hour = 9, seconds = 10L),
            rec(0L, hour = 20, seconds = 10L),  // 同一天两条只算一天
            rec(-1L, seconds = 10L),
            rec(-3L, seconds = 10L),
            rec(-10L, seconds = 10L)            // 7 天档之外
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(3, summary.activeDays)
        assertEquals(4, summary.total)
        // 条均：40 秒 / 4 条
        assertEquals(10L, summary.averageSeconds)
    }

    @Test
    fun summarize_activeDaysCappedByWindowDays() {
        // 滚动窗口横跨 8 个自然日：今天 12:00 往前到 7 天前 12:00，两端各占一天边角
        val records = (0L downTo -7L).map { rec(it, seconds = 10L) }
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(8, summary.total)
        // 8 个自然日都落在窗口里，但「近 7 天」不该显示「活跃 8 天」
        assertEquals(7, summary.activeDays)
        // 24 小时档折合 1 天：跨两个自然日也只算 1
        val daySummary = summarize(
            listOf(rec(0L, hour = 13, seconds = 10L), rec(-1L, hour = 12, seconds = 10L)),
            WatchReport.Range.LAST_24_HOURS
        )
        assertEquals(1, daySummary.activeDays)
    }

    @Test
    fun summarize_hourlyDistributionIgnoresDateAndFindsPeak() {
        val records = listOf(
            rec(0L, hour = 21, seconds = 100L),
            rec(-1L, hour = 21, seconds = 200L),
            rec(0L, hour = 9, seconds = 50L)
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(24, summary.hourly.size)
        assertEquals(2, summary.hourly[21].count)
        assertEquals(300L, summary.hourly[21].seconds)
        assertEquals(1, summary.hourly[9].count)
        assertTrue(summary.hourly[3].isEmpty)
        assertEquals(21, summary.peakHour)
        assertEquals(300L, summary.peakHourSeconds)
        assertEquals(2, summary.activeHours)
    }

    @Test
    fun summarize_peakHourIsMinusOneWhenNothingWatched() {
        val summary = summarize(emptyList(), WatchReport.Range.LAST_24_HOURS)
        assertEquals(-1, summary.peakHour)
        assertEquals(0L, summary.peakHourSeconds)
        assertEquals(0, summary.activeHours)
    }

    @Test
    fun summarize_longestPicksBySecondsThenByRecency() {
        val records = listOf(
            rec(0L, hour = 10, seconds = 100L, title = "短的"),
            rec(0L, hour = 11, seconds = 300L, title = "今天最久"),
            rec(-1L, seconds = 300L, title = "昨天同样久"),  // 秒数并列时取更近的
            rec(0L, hour = 12, seconds = 0L, title = "刚点开没看") // 0 秒不参与
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals("今天最久", summary.longest?.title)
    }

    @Test
    fun summarize_recentDedupesByVideoAndSortsNewestFirst() {
        val records = listOf(
            rec(-1L, hour = 9, seconds = 60L, title = "同一视频（昨天）", bvid = "BV1"),
            rec(0L, hour = 13, seconds = 60L, title = "同一视频（今天）", bvid = "BV1"),
            rec(0L, hour = 11, seconds = 60L, title = "另一个视频", bvid = "BV2"),
            rec(0L, hour = 12, seconds = 60L, title = "") // 没标题，进不了「最近在看」
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        assertEquals(listOf("同一视频（今天）", "另一个视频"), summary.recent.map { it.title })
    }

    @Test
    fun summarize_recentRespectsLimit() {
        val records = (0..6).map { rec(0L, hour = 10 + it, seconds = 60L, title = "v$it", bvid = "BV$it") }
        val summary = WatchReport.summarize(records, base, 0L, WatchReport.Range.LAST_7_DAYS, recentLimit = 3)
        assertEquals(3, summary.recent.size)
        assertEquals("v6", summary.recent.first().title)
    }

    @Test
    fun summarize_streakCountsBackFromToday() {
        val threeDays = summarize(
            listOf(rec(0L), rec(-1L), rec(-2L), rec(-4L)),
            WatchReport.Range.LAST_30_DAYS
        )
        assertEquals(3, threeDays.streakDays)

        // 今天还没看：从昨天往前数，连续记录仍然成立
        val upToYesterday = summarize(
            listOf(rec(-1L), rec(-2L)),
            WatchReport.Range.LAST_30_DAYS
        )
        assertEquals(2, upToYesterday.streakDays)

        // 昨天没看：连续断在今天，不再往前数
        assertEquals(1, summarize(listOf(rec(0L), rec(-2L)), WatchReport.Range.LAST_30_DAYS).streakDays)
        assertEquals(0, summarize(emptyList(), WatchReport.Range.LAST_30_DAYS).streakDays)
    }

    @Test
    fun summarize_finishPercentOnlyCountsJudgedRecords() {
        val records = listOf(
            rec(0L, seconds = 100L, duration = 100L),               // 看完（可判定）
            rec(0L, seconds = 5L, duration = 120L),                 // 秒退（可判定）
            rec(0L, seconds = 0L, duration = 0L, finished = true)    // 看完但没有总时长
        )
        val summary = summarize(records, WatchReport.Range.LAST_7_DAYS)
        // 3 条都算「看完」的两条里，只有 1 条进得了可判定分母 → 50%
        assertEquals(2, summary.finishedCount)
        assertEquals(2, summary.judgedCount)
        assertEquals(50, summary.finishPercent)
        assertEquals(1, summary.quitCount)
    }

    @Test
    fun summarize_finishPercentIsMinusOneWhenNothingJudged() {
        val summary = summarize(listOf(rec(0L, seconds = 30L, duration = 0L)), WatchReport.Range.LAST_7_DAYS)
        assertEquals(-1, summary.finishPercent)
    }
}
