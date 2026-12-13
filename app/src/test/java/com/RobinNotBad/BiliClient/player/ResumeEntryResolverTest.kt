package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.PlayerData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「继续播放」按类型分流：投稿/本地续播、PGC 进详情页、直播回直播间。
 *
 * <p>分流错了的表现是「点了没反应」或「进了不对的页面」，而菜单的显隐又依赖同一份判定，
 * 所以在纯函数这一层把每种会话的目的地钉死。
 */
class ResumeEntryResolverTest {

    private fun session(
        type: Int,
        aid: Long = 0L,
        epid: Long = 0L,
        seasonId: Long = 0L,
        positionMs: Long = 60_000L,
        localMediaDir: String = "",
    ) = PlaySession(
        aid = aid,
        cid = 223344L,
        mid = 5566L,
        epid = epid,
        seasonId = seasonId,
        seasonType = 1,
        type = type,
        title = "【测试】",
        positionMs = positionMs,
        durationMs = 654321L,
        source = PlayQueueSource.SINGLE,
        pageIndex = 0,
        hasQueueToken = false,
        updatedAt = 1_796_000_000_000L,
        localMediaDir = localMediaDir,
    )

    @Test
    fun `投稿直接续播`() {
        assertEquals(
            ResumeRoute.PLAY,
            ResumeEntryResolver.routeOf(session(type = PlayerData.TYPE_VIDEO, aid = 114514L))
        )
    }

    @Test
    fun `本地缓存直接续播`() {
        assertEquals(
            ResumeRoute.PLAY,
            ResumeEntryResolver.routeOf(
                session(
                    type = PlayerData.TYPE_LOCAL,
                    aid = 114514L,
                    localMediaDir = "/storage/emulated/0/Android/data/x/cache/114514",
                )
            )
        )
    }

    @Test
    fun `番剧电影纪录片都先进详情页`() {
        // 三者在内部分类上都是 PGC（TYPE_BANGUMI），靠 epid/season_id 定位
        assertEquals(
            ResumeRoute.MEDIA_DETAIL,
            ResumeEntryResolver.routeOf(
                session(type = PlayerData.TYPE_BANGUMI, aid = 114514L, epid = 7788L, seasonId = 9900L)
            )
        )
        // 只有 epid（multi-season 的旧会话）也能换算出 media_id，仍走详情
        assertEquals(
            ResumeRoute.MEDIA_DETAIL,
            ResumeEntryResolver.routeOf(session(type = PlayerData.TYPE_BANGUMI, epid = 7788L))
        )
    }

    @Test
    fun `番剧缺 season_id 与 epid 时降级成续播`() {
        assertEquals(
            ResumeRoute.PLAY,
            ResumeEntryResolver.routeOf(session(type = PlayerData.TYPE_BANGUMI, aid = 114514L))
        )
    }

    @Test
    fun `直播回直播间页面`() {
        assertEquals(
            ResumeRoute.LIVE_ROOM,
            ResumeEntryResolver.routeOf(session(type = PlayerData.TYPE_LIVE, aid = 7733L))
        )
    }

    @Test
    fun `直播缺 room_id 时没有目的地`() {
        assertNull(ResumeEntryResolver.routeOf(session(type = PlayerData.TYPE_LIVE, aid = 0L)))
    }
}
