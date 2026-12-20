package com.RobinNotBad.BiliClient.util.recommend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendLockSessionsTest {
    @Test
    fun oldPageCannotEnqueueAfterNewPageUnlocked() {
        val sessions = RecommendLockSessions()
        val queued = mutableListOf<String>()
        val old = sessions.open(123L)
        sessions.ifCurrent(old) { queued += "save" }
        val new = sessions.open(123L)
        sessions.ifCurrent(new) { queued += "unlock" }
        sessions.ifCurrent(old) { queued += "late pagination save" }

        assertEquals(listOf("save", "unlock"), queued)
        assertFalse(sessions.isCurrent(old))
        assertTrue(sessions.isCurrent(new))
    }

    @Test
    fun guestAndAccountsHaveIndependentOwners() {
        val sessions = RecommendLockSessions()
        val first = sessions.open(1L)
        val guest = sessions.open(0L)
        val second = sessions.open(2L)
        assertEquals(listOf(1L, 0L, 2L), listOf(first.owner, guest.owner, second.owner))
        sessions.open(2L)
        assertTrue(sessions.isCurrent(first))
        assertTrue(sessions.isCurrent(guest))
        assertFalse(sessions.isCurrent(second))
    }
}
