package com.RobinNotBad.BiliClient.util

import org.junit.Assert.*
import org.junit.Test

class FeedbackReplyPromptTest {
    private class Window(var ready: Boolean = false)
    private val hosts = ResumedHost<Window>()
    private val shown = mutableListOf<Pair<Window, Int>>()
    private val attempts = mutableListOf<Window>()
    private val prompt = FeedbackReplyPrompt(hosts) { host, count ->
        attempts += host
        if (host.ready) shown += host to count
        host.ready
    }

    @Test fun backgroundReplyWaitsForResumedFocusedWindowAndIsShownOnce() {
        val old = Window(true)
        hosts.onResumed(old)
        hosts.onPaused(old)
        prompt.onUnreadCount(2)
        // 旧页还活着，甚至可能尚未来得及失焦，但请求回包不能再调用它。
        assertNull(hosts.current)
        assertTrue(attempts.isEmpty())
        val next = Window()
        hosts.onResumed(next)
        prompt.tryDeliver()
        assertTrue(prompt.hasPending)
        assertTrue(shown.isEmpty())
        next.ready = true
        prompt.tryDeliver()
        prompt.tryDeliver()
        assertEquals(listOf(next to 2), shown)
    }

    @Test fun oldPauseDoesNotEvictNewHostOrDeliverToOldWindow() {
        val old = Window(true)
        val next = Window(true)
        hosts.onResumed(old)
        hosts.onResumed(next)
        hosts.onPaused(old)
        prompt.onUnreadCount(3)
        assertSame(next, hosts.current)
        assertEquals(listOf(next to 3), shown)
    }

    @Test fun failedShowRetriesLatestCountRatherThanAStaleCount() {
        val host = Window()
        hosts.onResumed(host)
        prompt.onUnreadCount(1)
        prompt.onUnreadCount(5)
        host.ready = true
        prompt.tryDeliver()
        assertEquals(listOf(host to 5), shown)
        assertFalse(prompt.hasPending)
    }

    @Test fun pausingAnOpenPromptRestoresNewestResultNotAnotherWindowBehindIt() {
        val first = Window(true)
        val next = Window(true)
        hosts.onResumed(first)
        prompt.onUnreadCount(4)
        hosts.onPaused(first)
        prompt.onPresentationInterrupted()
        prompt.onUnreadCount(2)
        assertEquals(listOf(first to 4), shown)
        hosts.onResumed(next)
        prompt.tryDeliver()
        assertEquals(listOf(first to 4, next to 2), shown)
        prompt.onUnreadCount(0)
        hosts.onPaused(next)
        prompt.onPresentationInterrupted()
        assertFalse(prompt.hasPending)
    }

    @Test fun zeroUnreadSupersedesBackgroundResult() {
        prompt.onUnreadCount(4)
        prompt.onUnreadCount(0)
        val host = Window(true)
        hosts.onResumed(host)
        prompt.tryDeliver()
        assertTrue(attempts.isEmpty())
    }

    @Test fun focusCallbackDuringShowCannotDeliverTwice() {
        val host = Window(true)
        hosts.onResumed(host)
        lateinit var gate: FeedbackReplyPrompt<Window>
        gate = FeedbackReplyPrompt(hosts) { current, count ->
            shown += current to count
            gate.tryDeliver()
            true
        }
        gate.onUnreadCount(7)
        assertEquals(listOf(host to 7), shown)
        assertFalse(gate.hasPending)
    }
}
