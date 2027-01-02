package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 反馈 #751：真实掉面票据的代际跟踪与消费判据（纯策略）。 */
class SurfaceLossRecoveryPolicyTest {

    private fun decide(
        ticketPlayerGeneration: Long = 7L,
        currentPlayerGeneration: Long = 7L,
        surfaceUsable: Boolean = true,
        isPrepared: Boolean = true,
        isLiveMode: Boolean = false,
        audioLike: Boolean = false,
        playerError: Boolean = false,
        finishWatching: Boolean = false,
        usesDashWindow: Boolean = true,
        playIntent: Boolean = true,
        waitingForBackgroundResume: Boolean = false
    ): SurfaceLossAction = SurfaceLossRecoveryPolicy.decide(
        ticketPlayerGeneration = ticketPlayerGeneration,
        currentPlayerGeneration = currentPlayerGeneration,
        surfaceUsable = surfaceUsable,
        isPrepared = isPrepared,
        isLiveMode = isLiveMode,
        audioLike = audioLike,
        playerError = playerError,
        finishWatching = finishWatching,
        usesDashWindow = usesDashWindow,
        playIntent = playIntent,
        waitingForBackgroundResume = waitingForBackgroundResume
    )

    @Test
    fun realLoss_dashWindow_usable_returnsRestartDashWindow() {
        assertEquals(SurfaceLossAction.RESTART_DASH_WINDOW, decide())
    }

    @Test
    fun playerGenerationChanged_dropsTicket() {
        // playUrlOnUi / 切 P / 切清晰度 / 销毁都会换代：旧票据绝不作用于新播放器。
        assertEquals(
            SurfaceLossAction.NONE,
            decide(ticketPlayerGeneration = 6L, currentPlayerGeneration = 7L)
        )
    }

    @Test
    fun notPrepared_returnsNone() {
        assertEquals(SurfaceLossAction.NONE, decide(isPrepared = false))
    }

    @Test
    fun playerError_returnsNone() {
        assertEquals(SurfaceLossAction.NONE, decide(playerError = true))
    }

    @Test
    fun liveMode_returnsNone_existingReconnectPathHandlesIt() {
        assertEquals(SurfaceLossAction.NONE, decide(isLiveMode = true))
    }

    @Test
    fun audioOnlyOrLocalAudio_returnsNone() {
        assertEquals(SurfaceLossAction.NONE, decide(audioLike = true))
    }

    @Test
    fun finishWatching_returnsNone() {
        assertEquals(SurfaceLossAction.NONE, decide(finishWatching = true))
    }

    @Test
    fun nonWindowRoute_keepsExistingSeekOrRepaintBehavior() {
        // usesDashWindow=false 时全局位置 == 原生位置：沿既有 SEEK_CURRENT / REPAINT_PAUSED，不走票据恢复。
        assertEquals(SurfaceLossAction.NONE, decide(usesDashWindow = false))
    }

    @Test
    fun surfaceNotUsableYet_holdsTicketForNextDeliver() {
        assertEquals(SurfaceLossAction.HOLD_FOR_SURFACE, decide(surfaceUsable = false))
    }

    @Test
    fun pausedWindowRoute_withoutPendingResume_dropsTicket() {
        // 暂停（含 KEEP_ALIVE 后台主动暂停）且无待定后台续播：丢弃票据，避免强行起播或停在黑帧。
        assertEquals(SurfaceLossAction.NONE, decide(playIntent = false, waitingForBackgroundResume = false))
    }

    @Test
    fun pauseMode_surfaceCreatedBeforeOnResume_holdsForResume() {
        // PAUSE 模式下 surfaceCreated 先于 onResume 到达：保留票据等 onResume 完成否决与焦点检查。
        assertEquals(
            SurfaceLossAction.HOLD_FOR_RESUME,
            decide(playIntent = false, waitingForBackgroundResume = true)
        )
    }

    @Test
    fun tracker_requiresAttachedPlayerAndRealLoss() {
        val tracker = SurfaceGenerationTracker()
        // 未 attach 过：即使掉面也不开票据
        tracker.noteSurfaceLost()
        assertFalse(tracker.hasRealLossFor(1L))
        assertNull(tracker.captureTicket(1L))

        tracker.noteSurfaceAvailable()
        tracker.noteAttached(1L)
        // 没有新掉面：不开票据
        assertFalse(tracker.hasRealLossFor(1L))
        assertNull(tracker.captureTicket(1L))

        // 真实掉面：代际匹配才开票据，且记录掉面前那一代 Surface
        tracker.noteSurfaceLost()
        assertTrue(tracker.hasRealLossFor(1L))
        assertFalse(tracker.hasRealLossFor(2L))
        val ticket = tracker.captureTicket(1L)
        assertNotNull(ticket)
        assertEquals(1L, ticket!!.playerGeneration)
        assertEquals(1L, ticket.surfaceGenerationAtAttach)
    }

    @Test
    fun tracker_clearAttachment_doesNotCountAsRealLoss() {
        val tracker = SurfaceGenerationTracker()
        tracker.noteSurfaceAvailable()
        tracker.noteAttached(3L)
        val lossBeforeRelease = tracker.lossGeneration

        tracker.clearAttachment()

        assertEquals(lossBeforeRelease, tracker.lossGeneration)
        assertFalse(tracker.hasRealLossFor(3L))
        assertNull(tracker.captureTicket(3L))
    }

    @Test
    fun tracker_isUsableFor_requiresNewerAvailableSurface() {
        val tracker = SurfaceGenerationTracker()
        tracker.noteSurfaceAvailable() // gen = 1
        tracker.noteAttached(5L)
        tracker.noteSurfaceLost()
        val ticket = tracker.captureTicket(5L)!!

        // 同一代 Surface（即使报告 usable）不可消费
        assertFalse(tracker.isUsableFor(surfaceUsable = true, knownSurfaceGeneration = ticket.surfaceGenerationAtAttach))
        // 新代出现但当前不可用（又掉了）不可消费
        tracker.noteSurfaceAvailable() // gen = 2
        assertFalse(tracker.isUsableFor(surfaceUsable = false, knownSurfaceGeneration = ticket.surfaceGenerationAtAttach))
        // 新代出现且可用：允许消费
        assertTrue(tracker.isUsableFor(surfaceUsable = true, knownSurfaceGeneration = ticket.surfaceGenerationAtAttach))
    }
}
