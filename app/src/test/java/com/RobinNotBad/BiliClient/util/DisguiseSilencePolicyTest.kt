package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [DisguiseSilencePolicy] 的口径单测（26.12.13 伪装时静音并隐藏通知）。
 *
 * 三条判据错一处都不会报错，只会变成「退出伪装后音量回不来」「把用户自己调的音量顶掉」或
 * 「把播放/下载的常驻通知撤掉之后再也补不回来」，所以逐条钉死。
 */
class DisguiseSilencePolicyTest {

    // ==================== shouldMute ====================

    @Test
    fun 音量大于零时要置零() {
        assertTrue(DisguiseSilencePolicy.shouldMute(1))
        assertTrue(DisguiseSilencePolicy.shouldMute(7))
        assertTrue(DisguiseSilencePolicy.shouldMute(15))
    }

    @Test
    fun 本来就是静音就不再动它() {
        // 已经 0 了还去置 0，等于把「用户原本就是静音」覆盖成「我们静的音」，
        // 退出时会把它错误地还原成进来的那个值
        assertFalse(DisguiseSilencePolicy.shouldMute(0))
    }

    // ==================== shouldRestore ====================

    @Test
    fun 进来时静的音才还原() {
        assertTrue(DisguiseSilencePolicy.shouldRestore(currentVolume = 0, savedVolume = 5))
        assertTrue(DisguiseSilencePolicy.shouldRestore(currentVolume = 0, savedVolume = 15))
    }

    @Test
    fun 用户自己把音量调回来了就别顶掉他() {
        // 伪装期间用户又按了音量键，说明他想要这个音量，退出时不能再盖回去
        assertFalse(DisguiseSilencePolicy.shouldRestore(currentVolume = 3, savedVolume = 5))
        assertFalse(DisguiseSilencePolicy.shouldRestore(currentVolume = 15, savedVolume = 5))
    }

    @Test
    fun 没记过原值就不还原() {
        assertEquals(-1, DisguiseSilencer.NO_VOLUME)
        assertFalse(DisguiseSilencePolicy.shouldRestore(currentVolume = 0, savedVolume = DisguiseSilencer.NO_VOLUME))
    }

    @Test
    fun 原值就是零时不还原() {
        // 进来时用户本来就是静音，还原成 0 没有意义，还会白白多写一次
        assertFalse(DisguiseSilencePolicy.shouldRestore(currentVolume = 0, savedVolume = 0))
    }

    // ==================== canHideNotification ====================

    @Test
    fun 普通通知可以撤() {
        assertTrue(DisguiseSilencePolicy.canHideNotification(0))
        // FLAG_ONGOING_EVENT 的「不可划掉」不是前台服务，照样撤
        assertTrue(DisguiseSilencePolicy.canHideNotification(0x2))
        assertTrue(DisguiseSilencePolicy.canHideNotification(0x2 or 0x100))
    }

    @Test
    fun 前台服务通知一律放过() {
        // 撤了前台服务通知会把系统服务状态弄脏（小米最明显），播放/下载的进度条也依赖它
        assertFalse(DisguiseSilencePolicy.canHideNotification(0x40))
        assertFalse(DisguiseSilencePolicy.canHideNotification(0x40 or 0x2))
        assertFalse(DisguiseSilencePolicy.canHideNotification(0x40 or 0x2 or 0x100))
    }
}
