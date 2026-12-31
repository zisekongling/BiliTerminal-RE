package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.Collection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CacheCollectionOrderStoreTest {
    @Test fun `节和集按服务端数组原序不按标题aid或分节id`() {
        val collection = Collection().apply {
            id = 123
            sections = listOf(
                Collection.Section().apply {
                    season_id = 123
                    id = 10
                    episodes = listOf(Collection.Episode().apply { aid = 500; season_id = 123 }, Collection.Episode().apply { aid = 4 })
                },
                Collection.Section().apply {
                    season_id = 123
                    id = 4
                    episodes = listOf(Collection.Episode().apply { aid = 99 }, Collection.Episode().apply { aid = 4 })
                }
            )
        }
        assertEquals(CacheCollectionOrder.Group(123L, listOf(500L, 4L, 99L)), CacheCollectionOrderStore.fromCollection(collection))
        collection.sections[1].season_id = 456
        assertNull(CacheCollectionOrderStore.fromCollection(collection))
    }

    @Test fun `冷启动序列化顺序保持并拒绝损坏记录`() {
        val groups = listOf(CacheCollectionOrder.Group(2, listOf(89, 67)), CacheCollectionOrder.Group(1, listOf(6, 8)))
        val decoded = CacheCollectionOrderStore.decode(CacheCollectionOrderStore.encode(groups))
        assertEquals(groups, decoded.values.toList())
        assertEquals(emptyMap<Long, CacheCollectionOrder.Group>(), CacheCollectionOrderStore.decode("bad"))
        assertEquals(groups.first(), CacheCollectionOrderStore.decode("""[{"id":2,"aids":[89,0,67]},{"id":0,"aids":[7]},{}]""")[2])
    }

    @Test fun `快照有界不会无限持久化`() {
        val groups = (1L..130L).map { CacheCollectionOrder.Group(it, listOf(it)) }
        val decoded = CacheCollectionOrderStore.decode(CacheCollectionOrderStore.encode(groups))
        assertEquals(128, decoded.size)
        assertEquals(3L, decoded.keys.first())
        assertEquals(130L, decoded.keys.last())
    }
}
