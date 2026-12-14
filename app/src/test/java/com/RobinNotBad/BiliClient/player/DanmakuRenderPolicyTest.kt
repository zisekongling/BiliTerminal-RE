package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

class DanmakuRenderPolicyTest {

    @Test
    fun autoModeSelectsFpsByTierAndPowerSave() {
        assertEquals(30, DanmakuRenderPolicy.resolveTargetFps(DanmakuRenderPolicy.MODE_AUTO, powerSave = false, highPerf = false))
        assertEquals(60, DanmakuRenderPolicy.resolveTargetFps(DanmakuRenderPolicy.MODE_AUTO, powerSave = false, highPerf = true))
        assertEquals(24, DanmakuRenderPolicy.resolveTargetFps(DanmakuRenderPolicy.MODE_AUTO, powerSave = true, highPerf = false))
        assertEquals(24, DanmakuRenderPolicy.resolveTargetFps(null, powerSave = true, highPerf = true))
    }

    @Test
    fun explicitModeOverridesAutoTier() {
        assertEquals(60, DanmakuRenderPolicy.resolveTargetFps(DanmakuRenderPolicy.MODE_60, powerSave = true, highPerf = false))
        assertEquals(30, DanmakuRenderPolicy.resolveTargetFps(DanmakuRenderPolicy.MODE_30, powerSave = false, highPerf = true))
        assertEquals(24, DanmakuRenderPolicy.resolveTargetFps(DanmakuRenderPolicy.MODE_24, powerSave = false, highPerf = true))
    }

    @Test
    fun frameIntervalsMatchTargetFps() {
        assertEquals(16L, DanmakuRenderPolicy.frameIntervalMsForFps(60))
        assertEquals(33L, DanmakuRenderPolicy.frameIntervalMsForFps(30))
        assertEquals(41L, DanmakuRenderPolicy.frameIntervalMsForFps(24))
    }

    @Test
    fun cacheBytesCapByPowerSaveAndPerfTier() {
        assertEquals(3 * 1024 * 1024, DanmakuRenderPolicy.maxCacheBytes(powerSave = true, lowPerf = false, highPerf = true))
        assertEquals(4 * 1024 * 1024, DanmakuRenderPolicy.maxCacheBytes(powerSave = false, lowPerf = true, highPerf = false))
        assertEquals(8 * 1024 * 1024, DanmakuRenderPolicy.maxCacheBytes(powerSave = false, lowPerf = false, highPerf = false))
        assertEquals(24 * 1024 * 1024, DanmakuRenderPolicy.maxCacheBytes(powerSave = false, lowPerf = false, highPerf = true))
    }

    @Test
    fun maxLinesOnlyClampedInPowerSave() {
        assertEquals(15, DanmakuRenderPolicy.effectiveMaxLines(15, powerSave = false))
        assertEquals(6, DanmakuRenderPolicy.effectiveMaxLines(15, powerSave = true))
        assertEquals(4, DanmakuRenderPolicy.effectiveMaxLines(4, powerSave = true))
        assertEquals(1, DanmakuRenderPolicy.effectiveMaxLines(0, powerSave = true))
    }
}
