package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音频焦点判据的单测。
 *
 * 焦点丢失的分支只能在真机（来电/导航）复现，这里把「什么时候暂停、什么时候放弃焦点」钉死，
 * 避免以后改播放器生命周期时不小心破坏后台播放。
 */
class AudioFocusPolicyTest {

    @Test
    fun `长期丢失焦点要暂停`() {
        assertTrue(AudioFocusPolicy.shouldPause(AudioFocusPolicy.LOSS))
        assertEquals(AudioFocusPolicy.Action.PAUSE, AudioFocusPolicy.actionFor(AudioFocusPolicy.LOSS))
    }

    @Test
    fun `短暂丢失焦点要暂停并在拿回焦点后自动续播`() {
        assertTrue(AudioFocusPolicy.shouldPause(AudioFocusPolicy.LOSS_TRANSIENT))
        // 反馈 #411：短暂让路必须与「长期被占」区分，否则放弃焦点后收不到 GAIN，永远不续播
        assertEquals(
            AudioFocusPolicy.Action.PAUSE_AND_RESUME_ON_GAIN,
            AudioFocusPolicy.actionFor(AudioFocusPolicy.LOSS_TRANSIENT)
        )
        assertTrue(AudioFocusPolicy.shouldResumeOnGain(AudioFocusPolicy.LOSS_TRANSIENT))
        // 拿回焦点这个事件本身不改动作——续不续播由 PlayerActivity 按标记决定
        assertEquals(AudioFocusPolicy.Action.NONE, AudioFocusPolicy.actionFor(AudioFocusPolicy.GAIN))
    }

    @Test
    fun `长期丢失焦点与可降级场景都不自动续播`() {
        assertFalse(AudioFocusPolicy.shouldResumeOnGain(AudioFocusPolicy.LOSS))
        assertFalse(AudioFocusPolicy.shouldResumeOnGain(AudioFocusPolicy.LOSS_TRANSIENT_CAN_DUCK))
        assertFalse(AudioFocusPolicy.shouldResumeOnGain(AudioFocusPolicy.GAIN))
    }

    @Test
    fun `允许降音量的场景不做duck也不暂停`() {
        assertFalse(AudioFocusPolicy.shouldPause(AudioFocusPolicy.LOSS_TRANSIENT_CAN_DUCK))
        assertEquals(
            AudioFocusPolicy.Action.NONE,
            AudioFocusPolicy.actionFor(AudioFocusPolicy.LOSS_TRANSIENT_CAN_DUCK)
        )
    }

    @Test
    fun `未知焦点值按不动作处理`() {
        assertEquals(AudioFocusPolicy.Action.NONE, AudioFocusPolicy.actionFor(0))
        assertEquals(AudioFocusPolicy.Action.NONE, AudioFocusPolicy.actionFor(99))
    }

    @Test
    fun `后台播放中离开页面要保留焦点`() {
        assertFalse(
            AudioFocusPolicy.shouldAbandonOnStop(
                backgroundPlaybackEnabled = true,
                isPlaying = true,
                isFinishing = false
            )
        )
    }

    @Test
    fun `没开后台播放时离开页面要放弃焦点`() {
        assertTrue(
            AudioFocusPolicy.shouldAbandonOnStop(
                backgroundPlaybackEnabled = false,
                isPlaying = true,
                isFinishing = false
            )
        )
    }

    @Test
    fun `后台播放开关开着但已暂停也要放弃焦点`() {
        assertTrue(
            AudioFocusPolicy.shouldAbandonOnStop(
                backgroundPlaybackEnabled = true,
                isPlaying = false,
                isFinishing = false
            )
        )
    }

    @Test
    fun `正在退出时一定放弃焦点`() {
        assertTrue(
            AudioFocusPolicy.shouldAbandonOnStop(
                backgroundPlaybackEnabled = true,
                isPlaying = true,
                isFinishing = true
            )
        )
    }

    @Test
    fun `回前台自动续播前必须别的应用没在出声且焦点申请成功`() {
        assertTrue(AudioFocusPolicy.shouldAutoResumeAfterFocusProbe(false, true))
        // 别的应用正在出声：不续播，也别去抢焦点
        assertFalse(AudioFocusPolicy.shouldAutoResumeAfterFocusProbe(true, true))
        // 焦点申请被拒（通话中 / 被长期占用）：不续播
        assertFalse(AudioFocusPolicy.shouldAutoResumeAfterFocusProbe(false, false))
        assertFalse(AudioFocusPolicy.shouldAutoResumeAfterFocusProbe(true, false))
    }
}
