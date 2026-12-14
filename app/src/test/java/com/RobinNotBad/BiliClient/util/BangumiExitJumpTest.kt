package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「播放器退出后要不要跳番剧详情页」的判据测试（反馈 #516）。
 *
 * 只有「历史卡片 → 番剧 → 直接播放」这一条来路该跳；详情页里点播放、拿不到剧集身份、
 * 反查 media_id 失败时都不该跳（多开一个空详情页，或者把用户从详情页赶走）。
 * 只测纯判断，不发请求、不碰界面。
 */
class BangumiExitJumpTest {

    @Test
    fun shouldOpenDetail_历史卡片来路且身份齐全_跳详情页() {
        assertTrue(BangumiExitJump.shouldOpenDetail(fromHistoryCard = true, epid = 500L, mediaId = 777L))
    }

    @Test
    fun shouldOpenDetail_详情页里点播放_不跳() {
        assertFalse(BangumiExitJump.shouldOpenDetail(fromHistoryCard = false, epid = 500L, mediaId = 777L))
    }

    @Test
    fun shouldOpenDetail_拿不到剧集身份_不跳() {
        assertFalse(BangumiExitJump.shouldOpenDetail(fromHistoryCard = true, epid = 0L, mediaId = 777L))
        assertFalse(BangumiExitJump.shouldOpenDetail(fromHistoryCard = true, epid = -1L, mediaId = 777L))
    }

    @Test
    fun shouldOpenDetail_反查media_id失败_不跳() {
        assertFalse(BangumiExitJump.shouldOpenDetail(fromHistoryCard = true, epid = 500L, mediaId = 0L))
    }
}
