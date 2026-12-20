package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.player.PlayQueueItem
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.PlayQueueSource
import org.junit.Assert.*
import org.junit.Test

class PlayerQueueSessionTest {
    private val items = listOf(PlayQueueItem(7, 0, "A"), PlayQueueItem(9, 0, "B"))

    @Test fun restoreRejectsReorderedItemsAndConsumesStaleToken() {
        val from = PlayerQueueSession()
        from.replace(items, 0, PlayQueueMode.REVERSE, PlayQueueSource.FAVORITE)
        val into = PlayerQueueSession().apply { pendingToken = from.tokenForPersistence() }
        assertEquals(PlayerQueueSession.RestoreResult.Mismatch(2, 2), into.restore(1) { items.reversed() })
        assertNull(into.queue)
        assertEquals(PlayerQueueSession.RestoreResult.Ignored, into.restore(1) { error("stale token was reused") })
    }

    @Test fun restoresModeButSelectsTheCurrentPageNotTheSavedCursor() {
        val into = PlayerQueueSession()
        into.replace(items, 0, PlayQueueMode.REVERSE, PlayQueueSource.FAVORITE)
        into.pendingToken = into.tokenForPersistence()
        val result = into.restore(1) { items }
        assertTrue(result is PlayerQueueSession.RestoreResult.Restored)
        assertEquals(PlayQueueMode.REVERSE, into.queue?.mode)
        assertEquals(1, into.queue?.currentIndex)
        assertNull(into.manualTarget(1, forward = true) { false })
        assertEquals(1, into.queue?.currentIndex)
        assertEquals(0, into.manualTarget(1, forward = true) { true })
    }

    @Test fun distinguishesAidPlaylistFromPartsOfOneVideo() {
        val titles = listOf("A", "B")
        val ids = listOf(7L, 9L)
        assertEquals(items, PlayerQueueSession.playlistItems(titles, ids, 20, idsAreAids = true))
        assertEquals(listOf(PlayQueueItem(20, 7, "A"), PlayQueueItem(20, 9, "B")),
            PlayerQueueSession.playlistItems(titles, ids, 20, idsAreAids = false))
        assertTrue(PlayerQueueSession.playlistItems(titles, ids.take(1), 20, idsAreAids = false).isEmpty())
    }
}
