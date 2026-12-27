package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSurfaceRebindPolicyTest {

    // --- decideOnSurfaceReattached ---

    @Test
    fun reattach_notPrepared_returnsAttachOnly() {
        assertEquals(
            SurfaceReattachAction.ATTACH_ONLY,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = false,
                isLiveMode = false,
                isAudioOnly = false,
                isPlaying = false,
                playerError = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun reattach_playerError_returnsAttachOnly() {
        assertEquals(
            SurfaceReattachAction.ATTACH_ONLY,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                isPlaying = false,
                playerError = true,
                finishWatching = false
            )
        )
    }

    @Test
    fun reattach_audioOnly_returnsAttachOnly() {
        assertEquals(
            SurfaceReattachAction.ATTACH_ONLY,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = true,
                isPlaying = true,
                playerError = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun reattach_liveMode_returnsReconnectLiveWhetherPlayingOrPaused() {
        assertEquals(
            SurfaceReattachAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                isPlaying = true,
                playerError = false,
                finishWatching = false
            )
        )
        assertEquals(
            SurfaceReattachAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                isPlaying = false,
                playerError = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun reattach_finishedVod_returnsAttachOnly() {
        assertEquals(
            SurfaceReattachAction.ATTACH_ONLY,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                isPlaying = false,
                playerError = false,
                finishWatching = true
            )
        )
    }

    @Test
    fun reattach_playingVod_returnsSeekCurrent() {
        assertEquals(
            SurfaceReattachAction.SEEK_CURRENT,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                isPlaying = true,
                playerError = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun reattach_pausedVod_returnsRepaintPaused() {
        assertEquals(
            SurfaceReattachAction.REPAINT_PAUSED,
            PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                isPlaying = false,
                playerError = false,
                finishWatching = false
            )
        )
    }

    // --- decideOnResume ---

    @Test
    fun resume_nonLive_returnsNone() {
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = true,
                surfaceDetached = true,
                pausedByBackground = true,
                isBuffering = true,
                liveReconnectDeferred = true
            )
        )
    }

    @Test
    fun resume_liveDeferredReconnect_reconnectsEvenIfNotPrepared() {
        assertEquals(
            ForegroundResumeAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = false,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = true
            )
        )
    }

    @Test
    fun resume_liveSurfaceDetached_returnsReconnectLive() {
        assertEquals(
            ForegroundResumeAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = true,
                surfaceDetached = true,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false
            )
        )
    }

    @Test
    fun resume_livePausedByBackground_returnsReconnectLive() {
        assertEquals(
            ForegroundResumeAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = true,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false
            )
        )
    }

    @Test
    fun resume_liveBackgroundAndBuffering_returnsReconnectLive() {
        assertEquals(
            ForegroundResumeAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = true,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = true,
                liveReconnectDeferred = false
            )
        )
    }

    @Test
    fun resume_liveWentBackground_returnsReconnectEvenWhenTextureKeepAlive() {
        assertEquals(
            ForegroundResumeAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = true,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false
            )
        )
    }

    @Test
    fun resume_liveNotWentBackgroundAndHealthy_returnsNone() {
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false
            )
        )
    }

    @Test
    fun resume_vodPausedTextureViewWentBackground_returnsRepaintPaused() {
        assertEquals(
            ForegroundResumeAction.REPAINT_PAUSED,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = true
            )
        )
    }

    @Test
    fun resume_vodPausedSurfaceViewOrFinishedOrPlayingOrDetached_returnsNone() {
        // SurfaceView 交由 onSurfaceReattached 处理，不在 onResume 重复触发
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                usesTextureView = false,
                vodWentBackgroundWhilePaused = true
            )
        )
        // 已播完不重绘
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = true,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = true
            )
        )
        // 正在播不走暂停重绘
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = true,
                finishWatching = false,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = true
            )
        )
        // surfaceDetached 时等 onSurfaceReattached
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = true,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = true
            )
        )
    }

    // --- decideOnResume：点播回前台续播（反馈 #524）---

    @Test
    fun resume_vodPausedByBackground_returnsResumeVod() {
        // 默认 SurfaceView（API 26 起默认）：退后台时正在播、被后台策略暂停 → 回前台续播。
        // 这里不传 autoResumeVetoed / audioFocusAvailable，顺带验证默认值（false / true）不拦续播。
        assertEquals(
            ForegroundResumeAction.RESUME_VOD,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false
            )
        )
        // TextureView 同理
        assertEquals(
            ForegroundResumeAction.RESUME_VOD,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = false,
                autoResumeVetoed = false
            )
        )
        // onResume 时 Surface 还没挂回来（回前台顺序是 onResume → surfaceCreated）也照样续播，
        // 迟迟没画面由出帧看门狗兜底，不停在黑屏
        assertEquals(
            ForegroundResumeAction.RESUME_VOD,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = true,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun resume_vodUserPaused_keepsPausedBehavior() {
        // 用户自己按过暂停（onPause 时没在播 → pausedByBackground=false）：SurfaceView 不动
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false
            )
        )
        // 用户自己按过暂停 + TextureView 退后台：维持现状补绘一帧
        assertEquals(
            ForegroundResumeAction.REPAINT_PAUSED,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = false,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = true
            )
        )
    }

    @Test
    fun resume_vodAutoResumeVetoed_doesNotForceResume() {
        // 退后台期间用户/别的应用主动暂停过（通知栏暂停、来电、别的应用起播）：不硬续播，SurfaceView 保持暂停
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                autoResumeVetoed = true
            )
        )
        // 焦点打断 + TextureView 退后台：退回既有的补绘一帧
        assertEquals(
            ForegroundResumeAction.REPAINT_PAUSED,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = true,
                autoResumeVetoed = true
            )
        )
    }

    @Test
    fun resume_vodAudioFocusUnavailable_doesNotForceResume() {
        // 续播前实测焦点：别的应用正在出声 / 通话中申请被拒 → 不硬续播、不抢焦点，SurfaceView 保持暂停
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                audioFocusAvailable = false
            )
        )
        // 拿不到焦点 + TextureView 退后台：退回既有的补绘一帧
        assertEquals(
            ForegroundResumeAction.REPAINT_PAUSED,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                usesTextureView = true,
                vodWentBackgroundWhilePaused = true,
                audioFocusAvailable = false
            )
        )
        // 拿不到焦点不影响直播重连（直播路径不看这个参数）
        assertEquals(
            ForegroundResumeAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = true,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false,
                audioFocusAvailable = false
            )
        )
    }

    @Test
    fun resume_vodNotResumable_returnsNone() {
        // 已播完
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = true
            )
        )
        // 回前台时已经在播（后台播放保活等）
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = true,
                finishWatching = false
            )
        )
        // 播放器报错
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = true,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false
            )
        )
        // 还没 prepared
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = false,
                isLiveMode = false,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun resume_audioOnly_neverResumesVod() {
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = false,
                isAudioOnly = true,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun resume_livePausedByBackground_stillReconnectsNotResumeVod() {
        // 直播路径不变：被后台暂停仍然走重连
        assertEquals(
            ForegroundResumeAction.RECONNECT_LIVE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = false,
                liveWentBackground = false,
                surfaceDetached = false,
                pausedByBackground = true,
                isBuffering = false,
                liveReconnectDeferred = false,
                isPlaying = false,
                finishWatching = false
            )
        )
    }

    // --- decideVodResumeWatchdog ---

    @Test
    fun vodResumeWatchdog_surfaceStillDetached_rebuilds() {
        assertEquals(
            VodResumeWatchdogAction.REBUILD,
            PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                surfaceDetached = true,
                frameRendered = false,
                positionAdvanced = false,
                isBuffering = false
            )
        )
        // Surface 没挂回来就算出过帧、正在缓冲也要重建（新实例会等 Surface 再起播）
        assertEquals(
            VodResumeWatchdogAction.REBUILD,
            PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                surfaceDetached = true,
                frameRendered = true,
                positionAdvanced = true,
                isBuffering = true
            )
        )
    }

    @Test
    fun vodResumeWatchdog_noFrameNoAdvance_rebuilds() {
        assertEquals(
            VodResumeWatchdogAction.REBUILD,
            PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                surfaceDetached = false,
                frameRendered = false,
                positionAdvanced = false,
                isBuffering = false
            )
        )
    }

    @Test
    fun vodResumeWatchdog_buffering_waitsInsteadOfRebuilding() {
        // 弱网下重新缓冲：既不出帧也不推进位置是正常的，重建会丢掉已缓冲的数据、
        // 还绕过既有停滞看门狗的重试预算 → 不重建，再等一轮
        assertEquals(
            VodResumeWatchdogAction.WAIT_BUFFERING,
            PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                surfaceDetached = false,
                frameRendered = false,
                positionAdvanced = false,
                isBuffering = true
            )
        )
    }

    @Test
    fun vodResumeWatchdog_frameOrAdvance_keepsPlayer() {
        assertEquals(
            VodResumeWatchdogAction.KEEP_PLAYER,
            PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                surfaceDetached = false,
                frameRendered = true,
                positionAdvanced = false,
                isBuffering = false
            )
        )
        assertEquals(
            VodResumeWatchdogAction.KEEP_PLAYER,
            PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                surfaceDetached = false,
                frameRendered = false,
                positionAdvanced = true,
                isBuffering = false
            )
        )
        // 缓冲中但已经出过帧：同样不动
        assertEquals(
            VodResumeWatchdogAction.KEEP_PLAYER,
            PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                surfaceDetached = false,
                frameRendered = true,
                positionAdvanced = true,
                isBuffering = true
            )
        )
    }

    @Test
    fun resume_liveError_returnsNone() {
        assertEquals(
            ForegroundResumeAction.NONE,
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = true,
                isLiveMode = true,
                isAudioOnly = false,
                playerError = true,
                liveWentBackground = true,
                surfaceDetached = true,
                pausedByBackground = true,
                isBuffering = true,
                liveReconnectDeferred = true
            )
        )
    }

    // --- clampPausedRepaintPositionMs ---

    @Test
    fun clampPausedRepaintPosition_handlesBoundaries() {
        assertEquals(0L, PlayerSurfaceRebindPolicy.clampPausedRepaintPositionMs(-100L, 10_000L))
        assertEquals(4_000L, PlayerSurfaceRebindPolicy.clampPausedRepaintPositionMs(4_000L, 10_000L))
        assertEquals(9_500L, PlayerSurfaceRebindPolicy.clampPausedRepaintPositionMs(9_900L, 10_000L))
        assertEquals(5_000L, PlayerSurfaceRebindPolicy.clampPausedRepaintPositionMs(5_000L, 0L))
        assertEquals(0L, PlayerSurfaceRebindPolicy.clampPausedRepaintPositionMs(300L, 400L))
    }

    // --- shouldClearStaleBuffering ---

    @Test
    fun shouldClearStaleBuffering_requiresBufferingTicksAndAdvance() {
        assertFalse(PlayerSurfaceRebindPolicy.shouldClearStaleBuffering(false, 2000, 1000, 3))
        assertFalse(PlayerSurfaceRebindPolicy.shouldClearStaleBuffering(true, 2000, 1000, 1))
        assertFalse(PlayerSurfaceRebindPolicy.shouldClearStaleBuffering(true, 1250, 1000, 2))
        assertTrue(PlayerSurfaceRebindPolicy.shouldClearStaleBuffering(true, 1300, 1000, 2))
    }

    // --- shouldReplayFromStartOnResume ---

    @Test
    fun completedVodReplaysEvenWhenLastProgressTickIsBehind() {
        assertTrue(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 9300, 10_000, true))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 9300, 10_000, false))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(true, 9300, 10_000, true))
    }

    @Test
    fun shouldReplayFromStartOnResume_neverTriggersForLiveOrUnknownDuration() {
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(true, 0, 0))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(true, 5000, 0))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 0, 0))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 5000, 10_000))
        assertTrue(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 9750, 10_000))
        assertTrue(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 10_000, 10_000))
    }
}
