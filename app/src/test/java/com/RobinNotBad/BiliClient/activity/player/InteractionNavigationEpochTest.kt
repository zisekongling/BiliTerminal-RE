package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.*
import org.junit.Test

class InteractionNavigationEpochTest {
    @Test fun newerIntentInvalidatesFirstEvenWhenItsResponseArrivesLater() {
        val epochs = InteractionNavigationEpoch<Any>()
        val player = Any()
        val requestA = epochs.begin(player)
        val requestB = epochs.begin(player)
        val applied = mutableListOf<String>()
        if (epochs.accepts(player, requestB)) applied.add("B")
        if (epochs.accepts(player, requestA)) applied.add("A")
        assertEquals(listOf("B"), applied)
        assertTrue(requestA < requestB)
    }

    @Test fun graphRequestsAndChoiceShareOneLatestIntentPerPlayer() {
        val epochs = InteractionNavigationEpoch<Any>()
        val player = Any()
        val other = Any()
        val pendingTimeline = epochs.begin(player)
        val otherRequest = epochs.begin(other)
        val actualChoice = epochs.begin(player)
        assertFalse(epochs.accepts(player, pendingTimeline))
        assertTrue(epochs.accepts(player, actualChoice))
        assertTrue(epochs.accepts(other, otherRequest))
        assertFalse(epochs.accepts(other, actualChoice))
    }

    @Test fun onlyLatestFailedNavigationWithMissingMetadataRestoresOriginalRoot() {
        val epochs = InteractionNavigationEpoch<Any>()
        val player = Any()
        val rootRequest = epochs.begin(player)
        val oldJump = epochs.begin(player)
        val latestJump = epochs.begin(player)
        fun mayRestore(request: Long, online: Boolean = true, graphVersion: Long = 9L,
                       edge: Long = 0L, hasData: Boolean = false): Boolean =
            shouldRestoreInteractionMetadata(epochs.accepts(player, request), online, graphVersion, edge, hasData)
        assertFalse(mayRestore(rootRequest))
        assertFalse(mayRestore(oldJump))
        assertTrue(mayRestore(latestJump))
        assertFalse(mayRestore(latestJump, online = false))
        assertFalse(mayRestore(latestJump, graphVersion = 0))
        assertFalse(mayRestore(latestJump, edge = 44))
        assertFalse(mayRestore(latestJump, hasData = true))
        // Restore itself claims a new generation. A duplicate failure from the jump cannot restart it.
        epochs.begin(player)
        assertFalse(mayRestore(latestJump))
    }
}
