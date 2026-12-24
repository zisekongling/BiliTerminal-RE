package com.RobinNotBad.BiliClient.player

import org.junit.Assert.*
import org.junit.Test

class NativePrepareSubmissionTest {
    @Test fun synchronousNativeAllocationFailureTriggersCleanupNotRetry() {
        var submits = 0
        var releases = 0
        val accepted = submitNativePrepare(
            submit = { submits++; throw OutOfMemoryError("fixture") },
            allocationFailed = { releases++ }
        )
        assertFalse(accepted)
        assertEquals(1, submits)
        assertEquals(1, releases)
    }

    @Test fun successfulPrepareKeepsNormalWatchdogPath() {
        var released = false
        assertTrue(submitNativePrepare({}, { released = true }))
        assertFalse(released)
    }

    @Test fun nonAllocationErrorsDoNotBecomeRecoverableNativeFailures() {
        for (failure in listOf(IllegalStateException("fixture"), AssertionError("fixture"))) {
            try {
                submitNativePrepare({ throw failure }, { fail("not an allocation failure") })
                fail("failure was swallowed")
            } catch (actual: Throwable) {
                assertSame(failure, actual)
            }
        }
    }
}
