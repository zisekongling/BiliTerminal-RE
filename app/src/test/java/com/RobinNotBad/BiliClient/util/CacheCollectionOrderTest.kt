package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CacheCollectionOrderTest {
    private fun group(id: Long, vararg aids: Long) = CacheCollectionOrder.group(id, aids.toList())!!

    @Test fun `混合多个合集及未知视频只重排各自占位`() {
        val ranks = CacheCollectionOrder.ranks(listOf(group(1, 11, 12, 13), group(2, 21, 22)))
        val aids = listOf(13L, 22L, 0L, 12L, 21L, 99L, 11L)
        val original = aids.indices.toList()
        val order = CacheSortOrder.order(original, CacheSortOrder.Spec.of(CacheSortOrder.Field.COLLECTION),
            { error("不读标题") }, { error("不读时间") }, { error("不读大小") }, { error("不读时长") }) { ranks[aids[it]] }
        assertEquals(listOf(11L, 21L, 0L, 12L, 22L, 99L, 13L), order.map { aids[it] })
        assertEquals(original.toSet(), order.toSet())
        assertEquals(listOf(13L, 22L, 0L, 12L, 21L, 99L, 11L), aids)
    }

    @Test fun `原顺序缺失时保留手动顺序及下标`() {
        assertEquals(listOf(3, 1, 2), CacheCollectionOrder.order(listOf(3, 1, 2)) { null })
        val ranks = CacheCollectionOrder.ranks(listOf(group(1, 7, 8)))
        assertEquals(listOf(3, 1, 2), CacheSortOrder.order(listOf(3, 1, 2), CacheSortOrder.Spec.MANUAL,
            { "" }, { 0L }, { 0L }, { 0L }) { ranks[7L] })
    }

    @Test fun `同投稿有多P仅按首个出现位置并保留重复缓存相对次序`() {
        val group = group(1, 7, 8, 7, -1, 9)
        assertEquals(listOf(7L, 8L, 9L), group.aids)
        val ranks = CacheCollectionOrder.ranks(listOf(group))
        val aids = listOf(9L, 7L, 8L, 7L)
        assertEquals(listOf(1, 3, 2, 0), CacheCollectionOrder.order(aids.indices.toList()) { ranks[aids[it]] })
    }

    @Test fun `来源冲突不猜属于哪个合集`() {
        val ranks = CacheCollectionOrder.ranks(listOf(group(1, 7, 8), group(2, 7, 9)))
        assertNull(ranks[7L])
        assertEquals(CacheCollectionOrder.Rank(1L, 1), ranks[8L])
        assertEquals(CacheCollectionOrder.Rank(2L, 1), ranks[9L])
    }

    @Test fun `同合集请求一次并拒绝不包含被查aid的结果`() {
        val queries = ArrayList<Long>()
        val group = group(17, 3, 2, 1)
        val result = CacheCollectionOrder.fetchGroups(listOf(1L, 2L, 3L, 4L, 4L, -1L)) { aid ->
            queries.add(aid)
            if (aid <= 3) group else group(50, 8, 9)
        }
        assertEquals(listOf(1L, 4L), queries)
        assertEquals(listOf(group), result)
    }

    @Test fun `请求预算有限且网络异常停止但保留已有成功结果`() {
        val queries = ArrayList<Long>()
        val group = group(17, 1, 2)
        val result = CacheCollectionOrder.fetchGroups((1L..12L).toList()) { aid ->
            queries.add(aid)
            if (aid == 1L) group else throw java.io.IOException("offline")
        }
        assertEquals(listOf(1L, 3L), queries)
        assertEquals(listOf(group), result)
        queries.clear()
        CacheCollectionOrder.fetchGroups((1L..12L).toList(), 3) { queries.add(it); null }
        assertEquals(listOf(1L, 2L, 3L), queries)
    }

    @Test fun `自然合集顺序不会因重复点击而反转`() {
        val spec = CacheSortOrder.Spec.of(CacheSortOrder.Field.COLLECTION)
        assertEquals(true, spec.ascending)
        assertEquals(spec, CacheSortOrder.pick(spec, CacheSortOrder.Field.COLLECTION))
        assertEquals(CacheSortOrder.Field.COLLECTION, CacheSortOrder.Field.fromKey("collection"))
    }

    @Test fun `空顺序及无效合集ID不可用`() {
        assertNull(CacheCollectionOrder.group(0L, listOf(1L)))
        assertNull(CacheCollectionOrder.group(1L, listOf(0L, -1L)))
    }
    @Test fun `分类夹未选过默认合集而已有偏好及根页不被覆盖`() {
        assertEquals(CacheSortOrder.Field.COLLECTION, CacheSortOrder.fieldForScope(null, true))
        assertEquals(CacheSortOrder.Field.MANUAL, CacheSortOrder.fieldForScope(null, false))
        for (field in CacheSortOrder.Field.entries) {
            assertEquals(field, CacheSortOrder.fieldForScope(field.key, true))
            assertEquals(field, CacheSortOrder.fieldForScope(field.key, false))
        }
        assertEquals(CacheSortOrder.Field.MANUAL, CacheSortOrder.fieldForScope("invalid", true))
    }

    @Test fun `自动补查跳过已有快照并给失败和非合集条目降频`() {
        val gate = CacheCollectionOrder.LookupGate()
        assertEquals(listOf(2L, 3L), gate.candidates(listOf(1L, 2L, 3L, 3L, 0L), setOf(1L), 10))
        gate.attempted(2L, 10)
        assertEquals(listOf(3L), gate.candidates(listOf(1L, 2L, 3L), setOf(1L), 20))
        gate.networkFailed(20)
        assertEquals(emptyList<Long>(), gate.candidates(listOf(3L), emptySet(), 60_019L))
        assertEquals(listOf(3L), gate.candidates(listOf(2L, 3L), emptySet(), 60_020L))
        assertEquals(listOf(2L, 3L), gate.candidates(listOf(2L, 3L), emptySet(), 600_010L))
    }

    @Test fun `自动补查的尝试缓存有界`() {
        val gate = CacheCollectionOrder.LookupGate()
        for (aid in 1L..4097L) gate.attempted(aid, 10)
        assertEquals(listOf(1L), gate.candidates(listOf(1L, 2L, 4097L), emptySet(), 20))
    }
}
