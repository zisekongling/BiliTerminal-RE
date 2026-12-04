package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [CollectionAutoPlayPolicy] 的判据（反馈 #399「自动连播不按合集顺序」）。 */
class CollectionAutoPlayPolicyTest {

    private fun shouldFollow(
        isOnline: Boolean = true,
        isLive: Boolean = false,
        isPgc: Boolean = false,
        inCollection: Boolean = false,
        episodeCount: Int = 12,
        currentAid: Long = 100L
    ) = CollectionAutoPlayPolicy.shouldFollowCollection(
        isOnline, isLive, isPgc, inCollection, episodeCount, currentAid
    )

    @Test
    fun `普通在线投稿属于多集合集 要按合集顺序连播`() {
        assertTrue(shouldFollow())
    }

    @Test
    fun `已经在合集里 不再重复进入`() {
        assertFalse(shouldFollow(inCollection = true))
    }

    @Test
    fun `单集合集不值得换播放列表`() {
        assertFalse(shouldFollow(episodeCount = 1))
    }

    @Test
    fun `本地缓存 直播 番剧都不按 UGC 合集连播`() {
        assertFalse(shouldFollow(isOnline = false))
        assertFalse(shouldFollow(isLive = true))
        assertFalse(shouldFollow(isPgc = true))
    }

    @Test
    fun `拿不到 aid 时不动播放列表`() {
        assertFalse(shouldFollow(currentAid = 0L))
    }


    private fun shouldLookup(
        isOnline: Boolean = true,
        isLive: Boolean = false,
        isPgc: Boolean = false,
        inCollection: Boolean = false
    ) = CollectionAutoPlayPolicy.shouldLookupCollection(isOnline, isLive, isPgc, inCollection)

    @Test
    fun `查询判据 不看集数 只看能不能查`() {
        // 集数要查完才知道，所以这一步必须放行；查回来只有一集时再由 shouldFollow 否掉
        assertTrue(shouldLookup())
    }

    @Test
    fun `本地 直播 番剧 以及已在合集里 都不去查合集`() {
        assertFalse(shouldLookup(isOnline = false))
        assertFalse(shouldLookup(isLive = true))
        assertFalse(shouldLookup(isPgc = true))
        assertFalse(shouldLookup(inCollection = true))
    }
    @Test
    fun `有序列表里找下一集`() {
        val aids = listOf(11L, 22L, 33L, 44L)
        assertEquals(1, CollectionAutoPlayPolicy.episodeIndex(aids, 22L))
        assertEquals(2, CollectionAutoPlayPolicy.nextEpisodeIndex(aids, 22L))
    }

    @Test
    fun `最后一集与不在合集里的视频都没有下一集`() {
        val aids = listOf(11L, 22L, 33L)
        assertEquals(CollectionAutoPlayPolicy.NO_INDEX, CollectionAutoPlayPolicy.nextEpisodeIndex(aids, 33L))
        assertEquals(CollectionAutoPlayPolicy.NO_INDEX, CollectionAutoPlayPolicy.nextEpisodeIndex(aids, 99L))
        assertEquals(CollectionAutoPlayPolicy.NO_INDEX, CollectionAutoPlayPolicy.nextEpisodeIndex(aids, 0L))
    }
}
