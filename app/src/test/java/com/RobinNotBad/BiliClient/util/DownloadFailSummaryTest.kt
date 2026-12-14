package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.DownloadSection
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「下载列表」入口行失败计数的口径（反馈 #468）。
 *
 * 三条口径各有理由，改之前先读 [DownloadFailSummary] 的注释：
 * 错误算失败；下载中但服务没在跑算中断；等待下载与用户暂停都不算。
 */
class DownloadFailSummaryTest {

    private fun section(state: String?): DownloadSection {
        val section = DownloadSection()
        section.state = state
        return section
    }

    @Test
    fun errorCountsAsFailed() {
        val summary = DownloadFailSummary.count(listOf(section("error"), section("error")), true)
        assertEquals(2, summary.failed)
        assertEquals(0, summary.interrupted)
        assertEquals(2, summary.total)
    }

    @Test
    fun downloadingWithServiceRunningIsNotFailure() {
        val summary = DownloadFailSummary.count(listOf(section("downloading")), true)
        assertEquals(0, summary.failed)
        assertEquals(0, summary.interrupted)
    }

    @Test
    fun downloadingWithoutServiceCountsAsInterrupted() {
        val summary = DownloadFailSummary.count(listOf(section("downloading")), false)
        assertEquals(0, summary.failed)
        assertEquals(1, summary.interrupted)
    }

    @Test
    fun pausedIsNotFailure() {
        val summary = DownloadFailSummary.count(listOf(section("paused")), false)
        assertEquals(0, summary.failed)
        assertEquals(0, summary.interrupted)
        assertEquals(0, summary.total)
    }

    @Test
    fun noneIsNotFailure() {
        val summary = DownloadFailSummary.count(listOf(section("none")), false)
        assertEquals(0, summary.failed)
        assertEquals(0, summary.interrupted)
    }

    @Test
    fun emptyListGivesZero() {
        val summary = DownloadFailSummary.count(emptyList(), false)
        assertEquals(0, summary.total)
    }
}
