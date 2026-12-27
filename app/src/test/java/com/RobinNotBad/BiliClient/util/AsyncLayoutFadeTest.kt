package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

class AsyncLayoutFadeTest {
    @Test
    fun normalFramesFinishWithoutWaitingForTimeout() {
        assertEquals(1f / 3, AsyncLayoutInflaterX.fadeAlpha(1, 16), 0.001f)
        assertEquals(2f / 3, AsyncLayoutInflaterX.fadeAlpha(2, 33), 0.001f)
        assertEquals(1f, AsyncLayoutInflaterX.fadeAlpha(3, 50), 0f)
    }

    @Test
    fun slowFrameCompletesWhenTimeLimitIsReached() {
        assertEquals(1f, AsyncLayoutInflaterX.fadeAlpha(2, 300), 0f)
        assertEquals(1f, AsyncLayoutInflaterX.fadeAlpha(1, 450), 0f)
    }
}
