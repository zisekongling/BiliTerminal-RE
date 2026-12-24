package com.RobinNotBad.BiliClient.player.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEntryRequestsTest {
    private val gate = AudioEntryRequests()
    private val work = ArrayDeque<() -> Unit>()
    private val main = ArrayDeque<() -> Unit>()
    private val results = mutableListOf<String?>()
    private var resolutions = 0

    private fun submit(resolve: () -> String?) {
        gate.submit(
            background = { work.addLast(it) },
            ui = { main.addLast(it) },
            resolve = { resolutions++; resolve() },
            complete = { results.add(it) },
        )
    }

    private fun flushMain() {
        while (main.isNotEmpty()) main.removeFirst().invoke()
    }

    @Test fun singleSelectionWorks() {
        submit { "A" }
        work.removeFirst().invoke()
        flushMain()
        assertEquals(listOf("A"), results)
    }

    @Test fun staleWorkDoesNotResolve() {
        submit { "A" }
        submit { "B" }
        work.removeFirst().invoke()
        work.removeFirst().invoke()
        flushMain()
        assertEquals(1, resolutions)
        assertEquals(listOf("B"), results)
    }

    @Test fun staleInFlightSuccessCannotReplaceNewSelection() {
        submit {
            submit { "B" }
            work.removeFirst().invoke()
            flushMain()
            "A"
        }
        work.removeFirst().invoke()
        flushMain()
        assertEquals(2, resolutions)
        assertEquals(listOf("B"), results)
    }

    @Test fun staleInFlightFailureCannotShowWarning() {
        submit {
            submit { "B" }
            work.removeFirst().invoke()
            flushMain()
            null
        }
        work.removeFirst().invoke()
        flushMain()
        assertEquals(listOf("B"), results)
    }

    @Test fun oldCompletionWaitingOnMainThreadIsDiscarded() {
        submit { "A" }
        work.removeFirst().invoke()
        submit { "B" }
        flushMain()
        assertTrue(results.isEmpty())
        work.removeFirst().invoke()
        flushMain()
        assertEquals(listOf("B"), results)
    }

    @Test fun newFailureStillPublishedAndDoesNotReviveOldSuccess() {
        submit {
            submit { null }
            work.removeFirst().invoke()
            flushMain()
            "A"
        }
        work.removeFirst().invoke()
        flushMain()
        assertEquals(listOf<String?>(null), results)
    }
}
