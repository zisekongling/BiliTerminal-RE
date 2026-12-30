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
}
