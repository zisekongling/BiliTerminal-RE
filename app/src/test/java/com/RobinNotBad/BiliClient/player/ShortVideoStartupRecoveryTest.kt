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
