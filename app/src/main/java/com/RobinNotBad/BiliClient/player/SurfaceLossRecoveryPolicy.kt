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
 * - 票据在 `onSurfaceLost` 且**当前播放器代际确实挂过 Surface** 时创建（[SurfaceGenerationTracker] /
 *   `PlayerSurfaceBinder.captureSurfaceLossTicket`）；
 * - 票据只绑定掉面时的播放器代际与 Surface 代际，**不缓存掉面瞬间的 `isPlaying`**：
 *   - 默认 `PAUSE` 模式下 `onPause` 先于 `surfaceDestroyed` 把 `isPlaying` 置 `false`；若亮屏时
 *     `surfaceCreated` 先于 `onResume` 到达，需返回 [SurfaceLossAction.HOLD_FOR_RESUME] 保留票据，
 *     等 `onResume` 完成否决与音频焦点判定后再消费（避免漏恢复或抢焦点）；
 *   - `KEEP_ALIVE` 模式下若用户在后台通过通知栏/媒体键/睡眠定时/焦点丢失暂停，消费时 `isPlaying == false`
 *     且无待定后台续播，应直接丢弃票据，绝不能拿旧快照强行起播。
 * - `onSurfaceReattached` 时只有「代际一致 + 新 Surface 代际晚于掉面前那一代且真正可用」才消费票据，
 *   否则丢弃（`NONE`）或保留（[SurfaceLossAction.HOLD_FOR_SURFACE] / [SurfaceLossAction.HOLD_FOR_RESUME]）。
 *
 * 暂停态（也没有后台待续播意图）不重建窗口：既有 `REPAINT_PAUSED` 会在同一解码器上补绘一帧，重建反而
 * 会让 `onPrepared` 后停在黑帧。非窗口路线（DASH MPD / 合流 MP4）保持既有 `SEEK_CURRENT` /
 * `REPAINT_PAUSED` 行为，不走票据恢复：`usesDashWindow == false` 时 `dashStartMs == 0`，
 * 全局位置即原生位置，既有逻辑语义正确。
 */
data class SurfaceLossTicket(
    /** 掉面时持有 Surface 的播放器代际（[com.RobinNotBad.BiliClient.activity.player.PlayerActivity.playerGeneration]）。 */
    val playerGeneration: Long,
    /** 掉面前该播放器正在使用的那块 Surface 的代际。 */
    val surfaceGenerationAtAttach: Long
)

enum class SurfaceLossAction {
    /** 丢弃票据：代际不符 / 非窗口路线 / 状态不允许恢复 / 已明确暂停。 */
    NONE,

    /** 保留票据：新 Surface 还没真正可用（或又掉了），等下一次 `deliver` 再判定。 */
    HOLD_FOR_SURFACE,

    /** 保留票据：后台策略暂停后 `surfaceCreated` 先于 `onResume` 到达，等 `onResume` 判定是否续播。 */
    HOLD_FOR_RESUME,

    /** 消费票据：调 `restartDashWindow` 重开 DASH 兼容窗口。 */
    RESTART_DASH_WINDOW
}

/**
 * 纯状态跟踪器（无 Android 依赖，可 JVM 单测）：记录 Surface 代际、真实掉面代际与最近一次 attach 快照。
 */
class SurfaceGenerationTracker {
    /** 每生成一块新的可用 Surface +1（`surfaceCreated` / `onSurfaceTextureAvailable` / `bind` 时已可用）。 */
    var surfaceGeneration: Long = 0L
        private set

    /** 每发生一次真实的 Surface 销毁 +1；[clearAttachment]（`release()` 清理）不计。 */
    var lossGeneration: Long = 0L
        private set

    private var attachedPlayerGeneration: Long = -1L
    private var attachedSurfaceGeneration: Long = -1L
    private var attachedLossGeneration: Long = -1L

    fun noteSurfaceAvailable() {
        surfaceGeneration++
    }

    fun noteSurfaceLost() {
        lossGeneration++
    }

    fun noteAttached(playerGeneration: Long) {
        attachedPlayerGeneration = playerGeneration
        attachedSurfaceGeneration = surfaceGeneration
        attachedLossGeneration = lossGeneration
    }

    /** 页面销毁 / `release()` 清理时调用：不递增 [lossGeneration]，也不允许再开票据。 */
    fun clearAttachment() {
        attachedPlayerGeneration = -1L
        attachedSurfaceGeneration = -1L
        attachedLossGeneration = -1L
    }

    /** 该播放器代际 attach 之后是否发生过真实掉面。 */
    fun hasRealLossFor(playerGeneration: Long): Boolean =
        playerGeneration == attachedPlayerGeneration && lossGeneration > attachedLossGeneration

    /** 真实掉面时生成票据；未 attach 过、代际不符或没有真实掉面时返回 null。 */
    fun captureTicket(playerGeneration: Long): SurfaceLossTicket? =
        if (hasRealLossFor(playerGeneration)) {
            SurfaceLossTicket(playerGeneration, attachedSurfaceGeneration)
        } else {
            null
        }

    /** 当前 Surface 是否可用，且代际晚于票据记录的掉面前那一代。 */
    fun isUsableFor(surfaceUsable: Boolean, knownSurfaceGeneration: Long?): Boolean =
        surfaceUsable && (knownSurfaceGeneration == null || surfaceGeneration > knownSurfaceGeneration)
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
        playIntent: Boolean,
        waitingForBackgroundResume: Boolean = false
    ): SurfaceLossAction = when {
        ticketPlayerGeneration != currentPlayerGeneration -> SurfaceLossAction.NONE
        !isPrepared || playerError || isLiveMode || audioLike || finishWatching -> SurfaceLossAction.NONE
        !usesDashWindow -> SurfaceLossAction.NONE
        // 暂停态且没有待定的后台自动续播：丢弃票据，沿既有 REPAINT_PAUSED 补绘，
        // 避免重建后停在黑帧或违背用户暂停意图强行起播。
        !playIntent && !waitingForBackgroundResume -> SurfaceLossAction.NONE
        // PAUSE 模式下 surfaceCreated 先于 onResume 到达：先保留票据，等 onResume 跑完
        // autoResumeVetoed 与音频焦点检查后再决定重建或丢弃。
        !playIntent -> SurfaceLossAction.HOLD_FOR_RESUME
        !surfaceUsable -> SurfaceLossAction.HOLD_FOR_SURFACE
        else -> SurfaceLossAction.RESTART_DASH_WINDOW
    }
}
