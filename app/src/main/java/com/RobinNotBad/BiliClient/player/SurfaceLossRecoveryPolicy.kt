package com.RobinNotBad.BiliClient.player

/**
 * 一次「真实掉面」（`surfaceDestroyed` / `onSurfaceTextureDestroyed`）的恢复票据与处置（反馈 #751）。
 *
 * ## 为什么要有票据和代际
 *
 * 遮盖息屏 → 亮屏时，`onResume` 先于 `surfaceCreated`（见 `PlayerSurfaceRebindPolicyTest` 的既有注释），
 * 主线允许在 Surface 未挂回时直接 `start()`；随后 `onSurfaceReattached` 才把新 Surface 挂回播放器。
 * 旧代码在这里对 `usesDashWindow`（32 位进程的兼容 HLS 窗口路线）**跳过 seek 且不做任何后续恢复**——
 * 该路线的 `ijkPlayer.currentPosition` 是窗口内相对位置（全局位置 = `currentPosition + dashStartMs`），
 * 不能用全局 `video_now` 直接 `seekTo`，正确入口是既有 `restartDashWindow(targetMs, play)`
 * （`seekToVideo` 对窗口路线就是这样分流的）。
 *
 * 但窗口重开（重建代理与播放器）有网络开销，不能在每次 `onSurfaceReattached`（首次开播、
 * 重复回调、模式切换）都触发。所以只对「真实掉面」记账：
 * - 票据在 `onSurfaceLost` 且**当前播放器代际确实挂过 Surface** 时创建（`PlayerSurfaceBinder.captureSurfaceLossTicket`）；
 * - 票据绑定掉面时的播放器代际与 Surface 代际：播放器换代（`playUrlOnUi` / 切 P / 切清晰度 / 销毁）即作废，
 *   旧回调和新播放器互不串扰；
 * - `onSurfaceReattached` 时只有「代际一致 + 新 Surface 代际晚于掉面前那一代且真正可用」才消费票据，
 *   否则丢弃（`NONE`）或继续等下一次 `deliver`（[SurfaceLossAction.HOLD_FOR_SURFACE]）。
 *
 * 暂停态（也没有起播意图）不重建窗口：既有 `REPAINT_PAUSED` 会在同一解码器上补绘一帧，重建反而
 * 会让 `onPrepared` 后停在黑帧。非窗口路线（DASH MPD / 合流 MP4）保持既有 `SEEK_CURRENT` /
 * `REPAINT_PAUSED` 行为，不走票据恢复：`usesDashWindow == false` 时 `dashStartMs == 0`，
 * 全局位置即原生位置，既有逻辑语义正确。
 */
data class SurfaceLossTicket(
    /** 掉面时持有 Surface 的播放器代际（[com.RobinNotBad.BiliClient.activity.player.PlayerActivity.playerGeneration]）。 */
    val playerGeneration: Long,
    /** 掉面前该播放器正在使用的那块 Surface 的代际。 */
    val surfaceGenerationAtAttach: Long,
    /** 掉面时的播放意图：重开窗口后是否直接起播（暂停态不得被恢复动作强行起播）。 */
    val play: Boolean
)

enum class SurfaceLossAction {
    /** 丢弃票据：代际不符 / 非窗口路线 / 状态不允许恢复。 */
    NONE,

    /** 保留票据：新 Surface 还没真正可用（或又掉了），等下一次 `deliver` 再判定。 */
    HOLD_FOR_SURFACE,

    /** 消费票据：调 `restartDashWindow` 重开 DASH 兼容窗口。 */
    RESTART_DASH_WINDOW
}

object SurfaceLossRecoveryPolicy {

    @JvmStatic
    fun decide(
        ticketPlayerGeneration: Long,
        currentPlayerGeneration: Long,
        surfaceUsable: Boolean,
        isPrepared: Boolean,
        isLiveMode: Boolean,
        audioLike: Boolean,
        playerError: Boolean,
        finishWatching: Boolean,
        usesDashWindow: Boolean,
        playIntent: Boolean
    ): SurfaceLossAction = when {
        ticketPlayerGeneration != currentPlayerGeneration -> SurfaceLossAction.NONE
        !isPrepared || playerError || isLiveMode || audioLike || finishWatching -> SurfaceLossAction.NONE
        !usesDashWindow -> SurfaceLossAction.NONE
        // 暂停态（也没有恢复播放的意图）不重建窗口：既有 REPAINT_PAUSED 会在同一解码器上补绘一帧，
        // 重建反而会让 onPrepared 后停在黑帧（pauseOnPrepared 不出画）。
        !playIntent -> SurfaceLossAction.NONE
        !surfaceUsable -> SurfaceLossAction.HOLD_FOR_SURFACE
        else -> SurfaceLossAction.RESTART_DASH_WINDOW
    }
}
