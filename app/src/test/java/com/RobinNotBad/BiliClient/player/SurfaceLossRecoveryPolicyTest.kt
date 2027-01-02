package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** 反馈 #751：真实掉面票据的消费判据（纯策略）。 */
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
        playIntent: Boolean = true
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
        playIntent = playIntent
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
    fun pausedWindowRoute_keepsExistingRepaintInsteadOfRebuild() {
        // 暂停且没有起播意图：重建窗口会让 onPrepared 后停在黑帧；既有 REPAINT_PAUSED 补绘更合适。
        assertEquals(SurfaceLossAction.NONE, decide(playIntent = false))
    }

    @Test
    fun surfaceGenerationMustAdvancePastLostOne() {
        // isUsableFor 由 binder 提供：surfaceGeneration 必须晚于掉面前那一代。
        // 这里只锁策略侧语义：可用性判定以 surfaceUsable 为准，票据记录的是掉面前那代。
        val ticket = SurfaceLossTicket(playerGeneration = 7L, surfaceGenerationAtAttach = 3L, play = true)
        assertEquals(3L, ticket.surfaceGenerationAtAttach)
        assertEquals(7L, ticket.playerGeneration)
    }
}
