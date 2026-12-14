package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CacheSubtitle] 的单测：钉住「有标记才补分隔符」与「角标与标记总时长重复时去重」两条口径，
 * 重点是多 P 合集（角标是各页之和、标记是单页时长）不能被误判成重复。
 */
class CacheSubtitleTest {

    @Test
    fun separatorAfter_addsDotOnlyWhenTagPresent() {
        assertEquals("", CacheSubtitle.separatorAfter(""))
        assertEquals(" · ", CacheSubtitle.separatorAfter("[上次看到] 12:34"))
    }

    @Test
    fun durationRepeatsBadge_singleFileSameValue() {
        // 单文件：角标 2705 秒，标记里这一页也是 2705 秒 —— 同一个数，去重
        assertTrue(CacheSubtitle.durationRepeatsBadge(2705L, 2705000L))
    }

    @Test
    fun durationRepeatsBadge_multiPageSumIsNotDuplicate() {
        // 多 P：角标是各页之和（2705 秒），标记里的第 3P 只有 754 秒 —— 两个不同的数，都留着
        assertFalse(CacheSubtitle.durationRepeatsBadge(2705L, 754000L))
    }

    @Test
    fun durationRepeatsBadge_comparesWholeSeconds() {
        // 显示层按整秒截断（DurationText.format(ms / 1000)），2705.999 秒与 2705 秒显示一样，算重复
        assertTrue(CacheSubtitle.durationRepeatsBadge(2705L, 2705999L))
        // 差一秒就是两行不同的字，不去重
        assertFalse(CacheSubtitle.durationRepeatsBadge(2706L, 2705999L))
    }

    @Test
    fun durationRepeatsBadge_unknownIsNeverDuplicate() {
        // 角标没显示（开关关掉，或合集时长没探全使 totalDurationSeconds 返回 0）→ 标记必须留着总时长
        assertFalse(CacheSubtitle.durationRepeatsBadge(0L, 754000L))
        // 标记本身没记下总时长
        assertFalse(CacheSubtitle.durationRepeatsBadge(754L, 0L))
        // 两边都未知
        assertFalse(CacheSubtitle.durationRepeatsBadge(0L, 0L))
    }
}
