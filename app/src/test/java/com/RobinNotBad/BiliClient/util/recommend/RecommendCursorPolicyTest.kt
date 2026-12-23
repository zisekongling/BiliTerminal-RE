package com.RobinNotBad.BiliClient.util.recommend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecommendCursorPolicyTest {

    @Test
    fun acceptsForwardCursorEvenWhenBatchWasFilteredEmpty() {
        assertEquals("20", RecommendCursorPolicy.advanceCandidate("10", "20", "0"))
    }

    @Test
    fun rejectsEmptyBlankAndSameCursor() {
        assertNull(RecommendCursorPolicy.advanceCandidate("10", null, "0"))
        assertNull(RecommendCursorPolicy.advanceCandidate("10", "", "0"))
        assertNull(RecommendCursorPolicy.advanceCandidate("10", "   ", "0"))
        assertNull(RecommendCursorPolicy.advanceCandidate("10", "10", "0"))
    }

    @Test
    fun rejectsStartCursorReturnedAsFallback() {
        assertNull(RecommendCursorPolicy.advanceCandidate("10", "0", "0"))
    }
}
