package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.RecommendBatchPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

class RecommendLockStoreTest {
    @Test
    fun restartRestoresOrderAndPagingWithoutUsingPreviousBatchLimit() {
        val count = RecommendBatchPolicy.MAX_CARDS + 3
        val cards = (1..count).map { index ->
            VideoCard("推荐 $index", "作者", "0", "", index.toLong(), "BV$index", "video")
        }
        val snapshot = RecommendBatchStore.Snapshot(cards, 19, "next", 4, 123L)
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(RecommendLockStore.encode(snapshot)) }
        val restored = ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use {
            RecommendLockStore.decode(it.readObject())!!
        }
        assertEquals(cards.map { it.bvid }, restored.cards.map { it.bvid })
        assertEquals(19, restored.nextPage)
        assertEquals("next", restored.appCursor)
        assertEquals(4, restored.freshType)
    }

    @Test
    fun emptyLockedSnapshotDoesNotBecomeAnUnlockedRefresh() {
        val snapshot = RecommendBatchStore.Snapshot(emptyList(), 2, "cursor", 3, 0L)
        assertEquals(snapshot, RecommendLockStore.decode(RecommendLockStore.encode(snapshot)))
        assertNull(RecommendLockStore.decode(arrayOf("无效存档")))
    }
}
