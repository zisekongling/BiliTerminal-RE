package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.PlayerData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「继续播放」长按 → 详情页的目标换算。
 *
 * <p>短按续播不看这些字段，长按才需要「这条视频的详情页是什么」：投稿认 aid，番剧认
 * season_id/epid，本地与直播没有在线详情页。规则写错了用户会点进一个 404 页面，
 * 所以在纯函数这一层钉死。
 */
class ResumeDetailTargetTest {

    private fun session(
        type: Int,
        aid: Long = 0L,
        epid: Long = 0L,
        seasonId: Long = 0L,
        positionMs: Long = 0L,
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
        updatedAt = 1700000000000L,
        localMediaDir = localMediaDir,
    )

    @Test
    fun `普通投稿进视频详情页`() {
        val target = ResumeDetailTarget.from(session(type = PlayerData.TYPE_VIDEO, aid = 114514L))
        assertEquals(ResumeDetailTarget.Kind.VIDEO, target?.kind)
        assertEquals(114514L, target?.id)
    }

    @Test
    fun `投稿缺 aid 时没有可打开的详情页`() {
        assertNull(ResumeDetailTarget.from(session(type = PlayerData.TYPE_VIDEO, aid = 0L)))
    }

    @Test
    fun `番剧进番剧详情页并带上上次那一集与进度`() {
        val target = ResumeDetailTarget.from(
            session(
                type = PlayerData.TYPE_BANGUMI,
                aid = 114514L,
                epid = 7788L,
                seasonId = 9900L,
                positionMs = 65_400L,
            )
        )
        assertEquals(ResumeDetailTarget.Kind.MEDIA, target?.kind)
        assertEquals(9900L, target?.id)
        assertEquals(7788L, target?.epid)
        // 会话里是毫秒，详情页要秒
        assertEquals(65, target?.progressSec)
    }

    @Test
    fun `番剧只有 epid 时也能进详情页`() {
        val target = ResumeDetailTarget.from(
            session(type = PlayerData.TYPE_BANGUMI, epid = 7788L, seasonId = 0L)
        )
        assertEquals(ResumeDetailTarget.Kind.MEDIA, target?.kind)
        assertEquals(0L, target?.id)
        assertEquals(7788L, target?.epid)
    }

    @Test
    fun `番剧两个 id 都没有时没有可打开的详情页`() {
        assertNull(ResumeDetailTarget.from(session(type = PlayerData.TYPE_BANGUMI)))
    }

    @Test
    fun `本地缓存会话没有在线详情页`() {
        assertNull(
            ResumeDetailTarget.from(
                session(
                    type = PlayerData.TYPE_LOCAL,
                    aid = 114514L,
                    localMediaDir = "/storage/emulated/0/Android/data/x/cache/114514",
                )
            )
        )
    }

    @Test
    fun `直播没有详情页`() {
        assertNull(ResumeDetailTarget.from(session(type = PlayerData.TYPE_LIVE, aid = 114514L)))
    }
}
