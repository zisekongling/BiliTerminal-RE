package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerKeepScreenOnPolicyTest {

    @Test
    fun keepsForegroundVideoAwakeIncludingLoadingAndPause() {
        assertTrue(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                playerError = false,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
    }

    @Test
    fun allowsScreenOffWhenErrorFinishedAudioOnlyOrBackground() {
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                playerError = true,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = false,
                playerError = false,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                playerError = false,
                isAudioOnly = true,
                isLocalAudioFile = false,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                playerError = false,
                isAudioOnly = false,
                isLocalAudioFile = true,
                finishWatching = false
            )
        )
        assertFalse(
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
                inForeground = true,
                playerError = false,
                isAudioOnly = false,
                isLocalAudioFile = false,
                finishWatching = true
            )
        )
    }
}
