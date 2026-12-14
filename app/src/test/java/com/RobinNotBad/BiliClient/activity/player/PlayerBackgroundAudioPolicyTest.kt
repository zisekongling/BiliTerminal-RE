package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerBackgroundAudioPolicyTest {

    @Test
    fun switchToAudioRequiresAutoEnabledKeepAliveAndVideoPlaying() {
        assertTrue(
            PlayerBackgroundAudioPolicy.shouldSwitchToAudioOnBackground(
                autoAudioEnabled = true,
                keepAliveAction = true,
                isAudioOnly = false,
                isLocalAudioFile = false,
                isLiveMode = false,
                isPrepared = true,
                isPlaying = true
            )
        )
        assertFalse(
            PlayerBackgroundAudioPolicy.shouldSwitchToAudioOnBackground(
                autoAudioEnabled = false,
                keepAliveAction = true,
                isAudioOnly = false,
                isLocalAudioFile = false,
                isLiveMode = false,
                isPrepared = true,
                isPlaying = true
            )
        )
        assertFalse(
            PlayerBackgroundAudioPolicy.shouldSwitchToAudioOnBackground(
                autoAudioEnabled = true,
                keepAliveAction = true,
                isAudioOnly = true,
                isLocalAudioFile = false,
                isLiveMode = false,
                isPrepared = true,
                isPlaying = true
            )
        )
        assertFalse(
            PlayerBackgroundAudioPolicy.shouldSwitchToAudioOnBackground(
                autoAudioEnabled = true,
                keepAliveAction = true,
                isAudioOnly = false,
                isLocalAudioFile = false,
                isLiveMode = true,
                isPrepared = true,
                isPlaying = true
            )
        )
    }

    @Test
    fun restoreVideoRequiresBackgroundFlagAndAudioOnlyVideoMode() {
        assertTrue(
            PlayerBackgroundAudioPolicy.shouldRestoreVideoOnForeground(
                switchedByBackground = true,
                isAudioOnly = true,
                isLocalAudioFile = false,
                isLiveMode = false
            )
        )
        assertFalse(
            PlayerBackgroundAudioPolicy.shouldRestoreVideoOnForeground(
                switchedByBackground = false,
                isAudioOnly = true,
                isLocalAudioFile = false,
                isLiveMode = false
            )
        )
        assertFalse(
            PlayerBackgroundAudioPolicy.shouldRestoreVideoOnForeground(
                switchedByBackground = true,
                isAudioOnly = false,
                isLocalAudioFile = false,
                isLiveMode = false
            )
        )
    }

    @Test
    fun progressPollIntervalAdaptsToPlaybackAndForegroundState() {
        assertEquals(
            PlayerBackgroundAudioPolicy.POLL_STOP,
            PlayerBackgroundAudioPolicy.progressPollIntervalMs(
                inForeground = true,
                isPlaying = false,
                isBuffering = false
            )
        )
        assertEquals(
            PlayerBackgroundAudioPolicy.POLL_FOREGROUND_MS,
            PlayerBackgroundAudioPolicy.progressPollIntervalMs(
                inForeground = true,
                isPlaying = true,
                isBuffering = false
            )
        )
        assertEquals(
            PlayerBackgroundAudioPolicy.POLL_FOREGROUND_MS,
            PlayerBackgroundAudioPolicy.progressPollIntervalMs(
                inForeground = true,
                isPlaying = false,
                isBuffering = true
            )
        )
        assertEquals(
            PlayerBackgroundAudioPolicy.POLL_BACKGROUND_MS,
            PlayerBackgroundAudioPolicy.progressPollIntervalMs(
                inForeground = false,
                isPlaying = true,
                isBuffering = false
            )
        )
    }
}
