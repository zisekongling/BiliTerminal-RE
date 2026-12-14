package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.model.FeedbackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FeedbackStats.summarize 纯 JVM 单测（26.12.05 新增）。
 * 口径：resolved 只算 FeedbackState.CLOSED（用户裁定「已解决」=「已结束」）；
 * 分类固定 bug → suggestion → content → performance → other，未知分类按条数降序补后。
 */
class FeedbackStatsTest {

    private fun item(id: Int, category: String?, state: String?): FeedbackItem = FeedbackItem(
        id, category, "正文$id", "", "2026-12-05 10:00", false, ArrayList(), state
    )

    @Test
    fun summarize_empty_isZero() {
        val summary = FeedbackStats.summarize(emptyList())
        assertEquals(0, summary.total)
        assertEquals(0, summary.resolved)
        assertEquals(0, summary.unresolved)
        assertTrue(summary.byCategory.isEmpty())
    }

    @Test
    fun summarize_null_isZero() {
        val summary = FeedbackStats.summarize(null)
        assertEquals(0, summary.total)
        assertTrue(summary.byCategory.isEmpty())
    }

    @Test
    fun summarize_onlyClosedCountsAsResolved() {
        val summary = FeedbackStats.summarize(
            listOf(
                item(1, TerminalApi.CATEGORY_BUG, FeedbackState.CLOSED),
                item(2, TerminalApi.CATEGORY_BUG, FeedbackState.REPLIED),
                item(3, TerminalApi.CATEGORY_SUGGESTION, FeedbackState.WAITING_DEV),
                item(4, TerminalApi.CATEGORY_CONTENT, FeedbackState.CLOSED)
            )
        )
        assertEquals(4, summary.total)
        assertEquals(2, summary.resolved)
        assertEquals(2, summary.unresolved)
    }

    @Test
    fun summarize_nullState_fallsBackAndIsNotResolved() {
        // 老服务端不返回 state：FeedbackState.resolve 回落成 waiting_dev，不该算已解决
        val summary = FeedbackStats.summarize(listOf(item(1, TerminalApi.CATEGORY_BUG, null)))
        assertEquals(1, summary.total)
        assertEquals(0, summary.resolved)
        assertEquals(1, summary.unresolved)
    }

    @Test
    fun summarize_ordersKnownCategoriesFixed() {
        val summary = FeedbackStats.summarize(
            listOf(
                item(1, TerminalApi.CATEGORY_OTHER, FeedbackState.REPLIED),
                item(2, TerminalApi.CATEGORY_PERFORMANCE, FeedbackState.REPLIED),
                item(3, TerminalApi.CATEGORY_BUG, FeedbackState.CLOSED),
                item(4, TerminalApi.CATEGORY_BUG, FeedbackState.CLOSED),
                item(5, TerminalApi.CATEGORY_CONTENT, FeedbackState.CLOSED)
            )
        )
        assertEquals(
            listOf(
                TerminalApi.CATEGORY_BUG,
                TerminalApi.CATEGORY_CONTENT,
                TerminalApi.CATEGORY_PERFORMANCE,
                TerminalApi.CATEGORY_OTHER
            ),
            summary.byCategory.map { it.category }
        )
        assertEquals(2, summary.byCategory.first().count)
    }

    @Test
    fun summarize_unknownCategoryAppendedByCountDesc() {
        val summary = FeedbackStats.summarize(
            listOf(
                item(1, "custom_b", FeedbackState.REPLIED),
                item(2, TerminalApi.CATEGORY_BUG, FeedbackState.REPLIED),
                item(3, "custom_a", FeedbackState.REPLIED),
                item(4, "custom_b", FeedbackState.REPLIED)
            )
        )
        assertEquals(
            listOf(TerminalApi.CATEGORY_BUG, "custom_b", "custom_a"),
            summary.byCategory.map { it.category },
        )
    }

    @Test
    fun summarize_blankCategoryBecomesOther() {
        val summary = FeedbackStats.summarize(listOf(item(1, null, FeedbackState.REPLIED)))
        assertEquals(TerminalApi.CATEGORY_OTHER, summary.byCategory.single().category)
        assertEquals(1, summary.byCategory.single().count)
    }
}