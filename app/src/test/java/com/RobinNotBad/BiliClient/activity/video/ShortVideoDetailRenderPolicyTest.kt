package com.RobinNotBad.BiliClient.activity.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortVideoDetailRenderPolicyTest {
    @Test
    fun stateSaved_skipsCommitAndKeepsAnchorPending() {
        assertFalse(ShortVideoDetailRenderPolicy.shouldCommit(42L, 0L, stateSaved = true))
    }

    @Test
    fun stateRestored_allowsPendingAnchorToRender() {
        assertTrue(ShortVideoDetailRenderPolicy.shouldCommit(42L, 0L, stateSaved = false))
    }

    @Test
    fun sameAnchor_doesNotRebuildExistingChild() {
        assertFalse(ShortVideoDetailRenderPolicy.shouldCommit(42L, 42L, stateSaved = false))
    }

    @Test
    fun missingAnchor_neverCommits() {
        assertFalse(ShortVideoDetailRenderPolicy.shouldCommit(0L, 0L, stateSaved = false))
        assertFalse(ShortVideoDetailRenderPolicy.shouldCommit(-1L, 0L, stateSaved = false))
    }
}
