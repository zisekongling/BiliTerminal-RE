package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SeekSettleHoldPolicy] 的判据（反馈 #383「音频缓存拖动进度条还是乱跳」）。
 *
 * 关注三件事：正向/反向跳转在**落地前**都要钉住；读数贴住目标或越过目标要立刻放行；
 * 超过保持时限一律放行（seek 失败时不骗自己）。
 */
class SeekSettleHoldPolicyTest {

    private val tolerance = 3_000
    private val now = 10_000L
    private val until = 14_000L

    private fun hold(raw: Int, target: Int, from: Int, nowMs: Long = now) =
        SeekSettleHoldPolicy.shouldHold(raw, target, from, until, nowMs, tolerance)

    @Test
    fun `正向跳转落地前读数仍在起点侧 要钉住`() {
        // 8s → 300s，播放器还报着 8.2s
        assertTrue(hold(raw = 8_200, target = 300_000, from = 8_000))
    }

    @Test
    fun `读数贴住目标 立即放行`() {
        assertFalse(hold(raw = 300_400, target = 300_000, from = 8_000))
    }

    @Test
    fun `正向跳转读数越过目标 放行`() {
        // 播放器落在目标之后（或已在目标后继续前进）
        assertFalse(hold(raw = 310_000, target = 300_000, from = 8_000))
    }

    @Test
    fun `反向跳转落地前读数仍在起点侧 要钉住`() {
        // 300s → 10s，播放器还报着 299s
        assertTrue(hold(raw = 299_000, target = 10_000, from = 300_000))
    }

    @Test
    fun `反向跳转读数已退到目标之前 放行`() {
        // 关键帧比目标更早：这不是「没落地」，是落点本身偏前
        assertFalse(hold(raw = 5_000, target = 10_000, from = 300_000))
    }

    @Test
    fun `没有待落地的跳转 一律放行`() {
        assertFalse(hold(raw = 1_000, target = -1, from = 0))
    }

    @Test
    fun `超过保持时限 一律放行`() {
        assertFalse(hold(raw = 8_200, target = 300_000, from = 8_000, nowMs = until))
        assertFalse(hold(raw = 8_200, target = 300_000, from = 8_000, nowMs = until + 1_000))
    }

    @Test
    fun `起点与目标相同的原地跳 不钉住`() {
        assertFalse(hold(raw = 8_200, target = 8_000, from = 8_000))
    }
}
