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
    fun shouldReplayFromStartOnResume_neverTriggersForLiveOrUnknownDuration() {
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(true, 0, 0))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(true, 5000, 0))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 0, 0))
        assertFalse(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 5000, 10_000))
        assertTrue(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 9750, 10_000))
        assertTrue(PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(false, 10_000, 10_000))
    }
}
