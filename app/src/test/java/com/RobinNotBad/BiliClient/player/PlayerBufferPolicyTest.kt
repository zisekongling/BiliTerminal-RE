package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerBufferPolicyTest {

    @Test
    fun longVideoBufferScalesWithPowerSaveAndPerfTier() {
        assertEquals(30 * 1024 * 1024, PlayerBufferPolicy.VOD_READ_AHEAD_BYTES)
        assertEquals(3L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesLongVideo(powerSave = true, lowPerf = false, highPerf = true))
        assertEquals(5L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesLongVideo(powerSave = false, lowPerf = true, highPerf = false))
        assertEquals(8L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesLongVideo(powerSave = false, lowPerf = false, highPerf = false))
        assertEquals(15L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesLongVideo(powerSave = false, lowPerf = false, highPerf = true))
    }

    @Test
    fun shortVideoBufferScalesWithPowerSaveAndPerfTier() {
        assertEquals(2L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesShortVideo(powerSave = true, lowPerf = false, highPerf = true))
        assertEquals(3L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesShortVideo(powerSave = false, lowPerf = true, highPerf = false))
        assertEquals(5L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesShortVideo(powerSave = false, lowPerf = false, highPerf = false))
        assertEquals(8L * 1024 * 1024, PlayerBufferPolicy.maxBufferBytesShortVideo(powerSave = false, lowPerf = false, highPerf = true))
    }
}
