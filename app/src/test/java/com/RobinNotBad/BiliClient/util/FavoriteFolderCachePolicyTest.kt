package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.FavoriteApi
import org.junit.Assert.assertEquals
import org.junit.Test

/** 「缓存整个收藏夹」的候选过滤口径（反馈 #969：批量缓存只能缓存已加载的前 20 条）。 */
class FavoriteFolderCachePolicyTest {

    private fun fav(id: Long, type: Int) = FavoriteApi.FavId(id, type)

    @Test
    fun 只保留视频条目_音频与合集计入差额() {
        val plan = FavoriteFolderCachePolicy.plan(
            listOf(fav(1, FavoriteApi.FAV_TYPE_VIDEO), fav(2, FavoriteApi.FAV_TYPE_AUDIO),
                fav(3, FavoriteApi.FAV_TYPE_COLLECTION), fav(4, FavoriteApi.FAV_TYPE_VIDEO))
        )
        assertEquals(listOf(1L, 4L), plan.videoAids)
        assertEquals(2, plan.skippedNonVideo)
    }

    @Test
    fun 未知类型按视频处理() {
        // FavId 构造时已把未知类型归一化为视频（音频/合集除外），与解析口径一致
        val plan = FavoriteFolderCachePolicy.plan(listOf(fav(7, 0), fav(8, 99)))
        assertEquals(listOf(7L, 8L), plan.videoAids)
        assertEquals(0, plan.skippedNonVideo)
    }

    @Test
    fun 脏数据直接丢弃_不计入差额() {
        val plan = FavoriteFolderCachePolicy.plan(
            listOf(fav(0, FavoriteApi.FAV_TYPE_VIDEO), fav(-5, FavoriteApi.FAV_TYPE_VIDEO),
                fav(6, FavoriteApi.FAV_TYPE_VIDEO))
        )
        assertEquals(listOf(6L), plan.videoAids)
        assertEquals(0, plan.skippedNonVideo)
    }

    @Test
    fun 同一视频只入队一次_保持首次出现顺序() {
        val plan = FavoriteFolderCachePolicy.plan(
            listOf(fav(9, FavoriteApi.FAV_TYPE_VIDEO), fav(3, FavoriteApi.FAV_TYPE_VIDEO),
                fav(9, FavoriteApi.FAV_TYPE_VIDEO), fav(1, FavoriteApi.FAV_TYPE_VIDEO))
        )
        assertEquals(listOf(9L, 3L, 1L), plan.videoAids)
    }

    @Test
    fun 空表与null都回空计划() {
        assertEquals(FavoriteFolderCachePolicy.EMPTY, FavoriteFolderCachePolicy.plan(emptyList()))
        assertEquals(FavoriteFolderCachePolicy.EMPTY, FavoriteFolderCachePolicy.plan(null))
    }

    @Test
    fun 全是音频的夹子_视频为空但差额如实() {
        val plan = FavoriteFolderCachePolicy.plan(
            listOf(fav(2, FavoriteApi.FAV_TYPE_AUDIO), fav(21, FavoriteApi.FAV_TYPE_COLLECTION))
        )
        assertEquals(emptyList<Long>(), plan.videoAids)
        assertEquals(2, plan.skippedNonVideo)
    }
}
