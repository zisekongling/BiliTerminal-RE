package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.*
import org.junit.Test

class SmartCachePolicyTest {
    @Test fun foregroundRequiredEvenWithBothOverrides() {
        assertFalse(SmartCachePolicy.allowed(false, true, true, false, true, true))
        assertFalse(SmartCachePolicy.allowed(true, false, false, true, true, false))
        assertFalse(SmartCachePolicy.allowed(true, false, false, true, false, true))
        assertTrue(SmartCachePolicy.allowed(true, false, false, true, true, true))
        assertTrue(SmartCachePolicy.allowed(true, true, true, false, false, false))
    }

    @Test fun evictOnlyEnoughOrNothing() {
        assertEquals(2, SmartCachePolicy.victims(30, listOf(10L, 20L, 40L)))
        assertEquals(0, SmartCachePolicy.victims(71, listOf(10L, 20L, 40L)))
    }

    @Test fun selectionSharesManualUidsAndNeverDropsOverflow() {
        assertEquals("9,2,5", SmartCachePolicy.toggleAuthor("9，2 9", 5))
        assertEquals("2", SmartCachePolicy.toggleAuthor("9，2 9", 9))
        assertEquals("", SmartCachePolicy.toggleAuthor("9", 9))
        assertEquals("1,2,3,4,5,6", SmartCachePolicy.toggleAuthor("1,2,3,4,5", 6))
        assertEquals("1,2,4,5,6", SmartCachePolicy.toggleAuthor("1,2,3,4,5,6", 3))
    }

    @Test fun batchesReachEveryoneAndWrapAfterRestart() {
        val ids = (1L..13L).toList()
        assertEquals(ids.toSet(), listOf(0, 5, 10).flatMap { SmartCachePolicy.batch(ids, it) }.toSet())
        assertEquals(listOf(11L, 12L, 13L, 1L, 2L), SmartCachePolicy.batch(ids, 10))
        assertTrue(SmartCachePolicy.batch(emptyList(), 10).isEmpty())
        assertEquals(listOf(2L, 1L), SmartCachePolicy.batch(ids.take(2), 11))
    }

    @Test fun authorsIgnoreInvalidAndDuplicateIds() {
        assertEquals(listOf(9L, 2L, 3L, 4L, 5L, 6L),
            SmartCachePolicy.authors("9，2,9,0,-1,abc 3 4 5 6"))
        assertTrue(SmartCachePolicy.authors("").isEmpty())
    }

    @Test fun rotationWrapsFromCursorAndHandlesEmpty() {
        assertEquals(listOf(2, 3, 4, 0, 1), SmartCachePolicy.rotation(5, 2))
        assertEquals(listOf(0, 1), SmartCachePolicy.rotation(2, 4))
        assertEquals(listOf(1, 0), SmartCachePolicy.rotation(2, -1))
        assertTrue(SmartCachePolicy.rotation(0, 3).isEmpty())
    }

    @Test fun planTriesAuthorsBeforeWatchLater() {
        // UP 两条、稍后再看十条、旧游标停在稍后再看中段：本轮前两次仍必须给 UP 来源
        assertEquals(
            listOf(0 to 1, 0 to 0, 1 to 7, 1 to 8, 1 to 9),
            SmartCachePolicy.plan(2, 1, 10, 7, 5)
        )
        assertEquals(
            listOf(0 to 0, 0 to 1, 0 to 2, 1 to 0, 1 to 1),
            SmartCachePolicy.plan(3, 0, 4, 0, 5)
        )
    }

    @Test fun planFallsBackAndRespectsLimit() {
        assertEquals(listOf(1 to 0, 1 to 1), SmartCachePolicy.plan(0, 0, 2, 0, 5))
        assertEquals(listOf(1 to 1, 1 to 0), SmartCachePolicy.plan(0, 3, 2, 1, 5))
        assertTrue(SmartCachePolicy.plan(3, 0, 4, 0, 0).isEmpty())
        assertTrue(SmartCachePolicy.plan(0, 0, 0, 0, 5).isEmpty())
        assertEquals(listOf(0 to 0), SmartCachePolicy.plan(3, 0, 4, 0, 1))
    }

    @Test fun capacityRejectsUnknownAndOverflow() {
        assertTrue(SmartCachePolicy.fits(1, 1048575, 1))
        assertFalse(SmartCachePolicy.fits(1, 1048575, 2))
        assertFalse(SmartCachePolicy.fits(512, 0, -1))
        assertFalse(SmartCachePolicy.fits(512, Long.MAX_VALUE, 2))
        assertFalse(SmartCachePolicy.fits(0, 0, 1))
    }

    @Test fun onlyLastSevenDays() {
        assertTrue(SmartCachePolicy.recent(1000000 - 604800, 1000000))
        assertFalse(SmartCachePolicy.recent(1000000 - 604801, 1000000))
        assertFalse(SmartCachePolicy.recent(1000001, 1000000))
    }

    @Test fun resumeRespectsCooldownAndRequiredBytes() {
        assertFalse(SmartCachePolicy.canResume(1000L, 2000L, 1, 0L, 10L))
        assertTrue(SmartCachePolicy.canResume(2000L, 2000L, 1, 1048575L, 1L))
        assertFalse(SmartCachePolicy.canResume(2000L, 2000L, 1, 1048575L, 2L))
        assertTrue(SmartCachePolicy.canResume(2000L, 0L, 1, 1048575L, 0L))
    }

    @Test fun automaticTaskNeedsMatchingIdAidAndOwner() {
        assertTrue(SmartCachePolicy.isAutomaticTask(7L, 100L, 7L, 100L, 9L, 9L))
        // 任务 id 被 SQLite 复用、aid 不同：属于手动任务
        assertFalse(SmartCachePolicy.isAutomaticTask(7L, 101L, 7L, 100L, 9L, 9L))
        // 换账号后旧认领不算当前自动任务
        assertFalse(SmartCachePolicy.isAutomaticTask(7L, 100L, 7L, 100L, 9L, 10L))
        // 尚未认领（-1）或非法 id
        assertFalse(SmartCachePolicy.isAutomaticTask(7L, 100L, -1L, -1L, 9L, 9L))
        assertFalse(SmartCachePolicy.isAutomaticTask(0L, 100L, 0L, 100L, 9L, 9L))
        // 未登录（owner 0）时仍能认出自己认领的任务
        assertTrue(SmartCachePolicy.isAutomaticTask(7L, 100L, 7L, 100L, 0L, 0L))
    }
}
