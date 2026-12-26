package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSurfaceHandoffTest {
    private val handoff = PlayerSurfaceHandoff()
    private val started = mutableListOf<Int>()

    @Test fun firstPlaybackStartsImmediatelyAndReleaseCompletesOnce() {
        handoff.await { started.add(1) }
        val release = handoff.beginRelease()
        handoff.await { started.add(2) }
        assertEquals(listOf(1), started)
        release.run()
        release.run()
        assertEquals(listOf(1, 2), started)
    }

    @Test fun overlappingSwitchesOnlyStartLastPlayerAfterBothReleases() {
        val first = handoff.beginRelease()
        handoff.await { started.add(1) }
        val second = handoff.beginRelease()
        handoff.await { started.add(2) }
        second.run()
        second.run()
        assertEquals(emptyList<Int>(), started)
        first.run()
        assertEquals(listOf(2), started)
    }

    @Test fun staleTimeoutAfterDestroyCannotResumePlayback() {
        val old = handoff.beginRelease()
        handoff.await { started.add(1) }
        handoff.clear()
        old.run()
        assertEquals(emptyList<Int>(), started)
    }
}
