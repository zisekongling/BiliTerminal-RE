package com.RobinNotBad.BiliClient.player

import org.junit.Assert.*
import org.junit.Test

class ShortVideoStartupRecoveryTest {
    @Test fun sameExpiredResponseDoesNotLoopAndFreshUrlCanPlay() {
        val retry = ShortVideoStartupRecovery()
        val expired = listOf("first", "backup")
        assertTrue(retry.shouldRefresh(true, expired))
        assertEquals(emptyList<String>(), retry.remaining(expired))
        assertEquals(listOf("new"), retry.remaining(listOf("first", "new", "backup")))
        assertFalse(retry.shouldRefresh(true, listOf("new")))
    }

    @Test fun switchingItemDoesNotInheritExpiredUrlsOrConsumeNewBudget() {
        val state = ShortVideoStartupRecovery()
        val urls = listOf("cdn-a", "cdn-b")
        assertTrue(state.shouldRefresh(true, urls))
        assertTrue(state.remaining(urls).isEmpty())
        state.reset()
        assertEquals(urls, state.remaining(urls))
        assertTrue(state.shouldRefresh(true, listOf("cdn-b")))
        assertEquals(listOf("cdn-a"), state.remaining(urls))
    }

    @Test fun playbackAfterFirstFrameNeverRefreshesAutomatically() {
        val retry = ShortVideoStartupRecovery()
        assertFalse(retry.shouldRefresh(false, listOf("working")))
    }

    @Test fun eachManualRetryObtainsNewResponseWithoutAnotherAutomaticRequest() {
        val retry = ShortVideoStartupRecovery()
        assertTrue(retry.shouldRefresh(true, listOf("expired")))
        retry.beginManualRefresh()
        assertEquals(listOf("expired"), retry.remaining(listOf("expired")))
        assertFalse(retry.shouldRefresh(true, listOf("expired")))
        retry.reset()
        assertTrue(retry.shouldRefresh(true, listOf("other")))
    }

    @Test fun pendingQualityChangeCannotBeCancelledByLateOldPlayerError() {
        // Same generation is not sufficient: a new quality request has not opened its
        // new relay yet, so the old player can report errors with that current generation.
        assertFalse(acceptShortVideoNativeFailure(4L, 4L, sourceLoading = true, hasItem = true))
        assertFalse(acceptShortVideoNativeFailure(4L, 5L, sourceLoading = false, hasItem = true))
        assertFalse(acceptShortVideoNativeFailure(4L, 4L, sourceLoading = false, hasItem = false))
        assertTrue(acceptShortVideoNativeFailure(5L, 5L, sourceLoading = false, hasItem = true))
    }

    @Test fun retainsOnlySameFileSafeBackupsAndDeduplicatesCanonicalUrl() {
        val primary = "http://cdn.bilivideo.com/video.mp4?fixture=signed"
        val out = shortVideoMediaCandidates(primary, listOf(
            "https://cdn.bilivideo.com/video.mp4?fixture=signed",
            "//backup.bilivideo.com/video.mp4?fixture=backup",
            "https://untrusted.invalid/v",
            "https://user:password@backup.bilivideo.com/v",
            "https://backup.bilivideo.com:9999/v",
            "https://backup.bilivideo.com/v#ignore",
            "file:///tmp/test"
        )) { it.endsWith(".bilivideo.com") }
        assertEquals(listOf("https://cdn.bilivideo.com/video.mp4?fixture=signed",
            "https://backup.bilivideo.com/video.mp4?fixture=backup"), out)
    }
}
