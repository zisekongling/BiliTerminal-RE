package com.RobinNotBad.BiliClient.util.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 观看报告的纯函数层：判定口径、会话累计、来源合并、汇总。
 *
 * 这些规则在真机上极难复现（要凑出「跨天」「拖动进度条」「同一天看两遍」「设备时钟被拨快」），
 * 所以全部收敛成纯函数在这里钉住。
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

    // ==================== 汇总 ====================

    @Test
    fun summarize_windowsByDay() {
        val records = listOf(
            rec(0L, seconds = 100L),   // 今天
            rec(-1L, seconds = 200L),  // 昨天：本周 + 本月
            rec(-10L, seconds = 300L), // 10 天前：只算本月
            rec(-40L, seconds = 400L)  // 40 天前：哪一档都不算
        )
        val summary = WatchReport.summarize(records, base, 0L)
        assertEquals(100L, summary.today.seconds)
        assertEquals(1, summary.today.count)
        assertEquals(300L, summary.week.seconds)
        assertEquals(2, summary.week.count)
        assertEquals(600L, summary.month.seconds)
        assertEquals(3, summary.month.count)
        assertEquals(4, summary.total)
    }

    @Test
    fun summarize_clampsFutureRecordsIntoToday() {
        // 设备时钟被拨快：这条「明天」的记录不能从所有窗口里漏掉
        val summary = WatchReport.summarize(listOf(rec(1L, seconds = 60L)), base, 0L)
        assertEquals(60L, summary.today.seconds)
        assertEquals(1, summary.today.count)
    }

    @Test
    fun summarize_hourlyBuckets() {
        val records = listOf(
            rec(0L, hour = 9, seconds = 60L),
            rec(0L, hour = 9, seconds = 60L),
            rec(0L, hour = 21, seconds = 60L)
        )
        val summary = WatchReport.summarize(records, base, 0L)
        assertEquals(24, summary.hourly.size)
        assertEquals(2, summary.hourly[9])
        assertEquals(1, summary.hourly[21])
        assertEquals(0, summary.hourly[0])
    }

    @Test
    fun summarize_topUpsOrdersByCountThenSeconds() {
        val records = listOf(
            rec(0L, upMid = 1L, seconds = 10L),
            rec(0L, upMid = 1L, seconds = 10L),
            rec(0L, upMid = 2L, seconds = 500L), // 条数少但时长长：排在 1 后面
            rec(0L, upMid = 3L, seconds = 900L)
        )
        val summary = WatchReport.summarize(records, base, 0L)
        // 先按条数降序；条数相同再按时长降序，所以 3（900 秒）排在 2（500 秒）前面
        assertEquals(listOf(1L, 3L, 2L), summary.topUps.map { it.upMid })
        assertEquals(2, summary.topUps.first().count)
        assertEquals(20L, summary.topUps.first().seconds)
    }

    @Test
    fun summarize_topUpsRespectsLimitAndSkipsUnknownUp() {
        val records = (1L..20L).map { rec(0L, upMid = it) } + rec(0L, upMid = 0L)
        val summary = WatchReport.summarize(records, base, 0L, topN = 3)
        assertEquals(3, summary.topUps.size)
        assertTrue("mid=0 无法聚合，不参与排行", summary.topUps.none { it.upMid == 0L })
    }

    @Test
    fun summarize_finishedAndQuitOnlyCountJudgedRecords() {
        val records = listOf(
            rec(0L, seconds = 100L, duration = 100L),          // 看完
            rec(0L, seconds = 5L, duration = 120L),            // 秒退
            rec(0L, seconds = 50L, duration = 0L),             // 时长未知：不参与判定
            rec(0L, seconds = 0L, duration = 0L, finished = true) // 时长未知但明确看完
        )
        val summary = WatchReport.summarize(records, base, 0L)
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
        val summary = WatchReport.summarize(records, base, 0L)
        assertEquals(2, summary.pgcCount)
        assertEquals(1, summary.archiveCount)
    }

    @Test
    fun summarize_emptyInputIsAllZero() {
        val summary = WatchReport.summarize(emptyList(), base, 0L)
        assertEquals(0, summary.total)
        assertTrue(summary.today.isEmpty)
        assertEquals(24, summary.hourly.size)
        assertTrue(summary.topUps.isEmpty())
        assertEquals(0, summary.judgedCount)
    }
}
