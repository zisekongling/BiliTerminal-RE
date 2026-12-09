package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerKeepScreenOnPolicyTest {

    @Test
    fun keepsScreenOnOnlyWhenForegroundPlayingOrBufferingVideo() {
        assertTrue(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                isPlaying = true,
                isBuffering = false,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
        assertTrue(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                isPlaying = false,
                isBuffering = true,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun allowsScreenOffWhenPausedFinishedAudioOnlyOrBackground() {
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                isPlaying = false,
                isBuffering = false,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = false,
                isPlaying = true,
                isBuffering = false,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                isPlaying = true,
                isBuffering = false,
                isAudioOnly = true,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                isPlaying = true,
                isBuffering = false,
                isAudioOnly = false,
                isLocalAudioFile = true,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                isPlaying = true,
                isBuffering = false,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = true
            )
        )
    }
}
