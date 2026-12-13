package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.PlayerData
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「继续播放」入口的资格判定。
 *
 * <p>这条规则决定主页要不要出现入口：门槛写松了，看一眼就退出的视频会长期占位置；
 * 写紧了，真正没看完的会话反而不提示。所以把边界（5 秒、7 天、直播的 room_id）钉死在纯函数上。
 */
class ResumeEligibilityTest {

    private fun session(
        type: Int,
        aid: Long = 114514L,
        positionMs: Long = 60_000L,
        updatedAt: Long = NOW,
    ) = PlaySession(
        aid = aid,
        cid = 223344L,
        mid = 5566L,
        epid = 0L,
        seasonId = 0L,
        seasonType = 1,
        type = type,
        title = "【测试】",
        positionMs = positionMs,
        durationMs = 654321L,
        source = PlayQueueSource.SINGLE,
        pageIndex = 0,
        hasQueueToken = false,
        updatedAt = updatedAt,
    )

    @Test
    fun `没有会话时不给入口`() {
        assertFalse(ResumeEligibility.isResumable(null, NOW))
    }

    @Test
    fun `看过不足五秒不算没看完`() {
        assertFalse(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_VIDEO, positionMs = 4_999L), NOW
            )
        )
        assertTrue(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_VIDEO, positionMs = 5_000L), NOW
            )
        )
    }

    @Test
    fun `看完归零的视频不给入口`() {
        assertFalse(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_VIDEO, positionMs = 0L), NOW
            )
        )
    }

    @Test
    fun `七天内的会话有效`() {
        assertTrue(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_VIDEO, updatedAt = NOW - ResumeEligibility.MAX_SESSION_AGE_MS),
                NOW
            )
        )
    }

    @Test
    fun `超过七天的会话不再提示`() {
        assertFalse(
            ResumeEligibility.isResumable(
                session(
                    type = PlayerData.TYPE_VIDEO,
                    updatedAt = NOW - ResumeEligibility.MAX_SESSION_AGE_MS - 1L,
                ),
                NOW
            )
        )
    }

    @Test
    fun `旧版本没写 updatedAt 的会话按不过期处理`() {
        assertTrue(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_VIDEO, updatedAt = 0L), NOW
            )
        )
    }

    @Test
    fun `番剧与本地缓存按位置判断`() {
        assertTrue(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_BANGUMI, positionMs = 9_000L), NOW
            )
        )
        assertTrue(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_LOCAL, positionMs = 9_000L), NOW
            )
        )
    }

    @Test
    fun `直播看满五秒且 room_id 有效才给入口`() {
        // 直播的 positionMs 记的是"实际看了多久"，aid 落在 room_id 上
        assertTrue(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_LIVE, aid = 7733L, positionMs = 5_000L), NOW
            )
        )
        assertFalse(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_LIVE, aid = 7733L, positionMs = 4_999L), NOW
            )
        )
        assertFalse(
            ResumeEligibility.isResumable(
                session(type = PlayerData.TYPE_LIVE, aid = 0L, positionMs = 60_000L), NOW
            )
        )
    }

    @Test
    fun `未知类型不给入口`() {
        assertFalse(
            ResumeEligibility.isResumable(
                session(type = 99, positionMs = 60_000L), NOW
            )
        )
    }

    private companion object {
        /** 固定墙钟：2026-12-13 12:00:00 +08:00 */
        const val NOW = 1_796_000_000_000L
    }
}
