package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「回到上一批」的存档规则（控制台反馈 #311）。
 *
 * 这里只钉两件容易写错的事：空列表不能覆盖存档（否则刷新失败就把用户回得去的那批弄没了），
 * 以及存档条数上限（整批卡片是按 Java 序列化落盘的，不设上限会随着列表越翻越大）。
 */
class RecommendBatchPolicyTest {

    private fun card(index: Int) =
        VideoCard("标题$index", "UP$index", "1万", "", index.toLong(), "BV$index", "video")

    @Test
    fun emptyListIsNotRemembered() {
        assertFalse(RecommendBatchPolicy.shouldRemember(0))
    }

    @Test
    fun nonEmptyListIsRemembered() {
        assertTrue(RecommendBatchPolicy.shouldRemember(1))
        assertTrue(RecommendBatchPolicy.shouldRemember(30))
    }

    @Test
    fun listWithinLimitIsKeptAsIs() {
        val cards = (1..RecommendBatchPolicy.MAX_CARDS).map { card(it) }
        assertSame(cards, RecommendBatchPolicy.fit(cards))
    }

    @Test
    fun oversizedListIsTruncatedToLimit() {
        val cards = (1..(RecommendBatchPolicy.MAX_CARDS + 20)).map { card(it) }
        val fitted = RecommendBatchPolicy.fit(cards)
        assertEquals(RecommendBatchPolicy.MAX_CARDS, fitted.size)
        // 留下的是开头那批：刷新后从上往下翻，丢掉末尾比丢掉开头更不容易让用户觉得「顺序乱了」
        assertEquals("BV1", fitted.first().bvid)
        assertEquals("BV${RecommendBatchPolicy.MAX_CARDS}", fitted.last().bvid)
    }
}
