package com.RobinNotBad.BiliClient.activity

import org.junit.Assert.*
import org.junit.Test

class EmoteIconRequestsTest {
    @Test fun holdsUntilDestroyAndRejectsLateRequests() {
        val released = mutableListOf<Int>()
        lateinit var requests: EmoteIconRequests<Int>
        requests = EmoteIconRequests {
            assertTrue(requests.closed)
            released.add(it)
        }
        requests.start(1) {}
        requests.start(2) {}
        assertTrue(released.isEmpty())
        requests.close()
        requests.close()
        requests.start(3) { fail("退出后不能发起加载") }
        assertEquals(listOf(1, 2), released)
    }

    @Test fun failedAndInterruptedRequestsReleasedExactlyOnce() {
        val released = mutableListOf<Int>()
        val requests = EmoteIconRequests<Int> { released.add(it) }
        listOf(IllegalStateException(), InterruptedException()).forEachIndexed { index, error ->
            val result = runCatching { requests.start(index) { throw error } }
            assertSame(error, result.exceptionOrNull())
            assertEquals(index + 1, released.size)
        }
        requests.start(2) {}
        requests.close()
        assertEquals(listOf(0, 1, 2), released)
    }
}
