package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.player.DashPreloadTrigger
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 弱网感知与预加载节流策略测试。
 *
 * 覆盖 [VideoPreloadManager.resolveShortVideoPreloadCount] 与
 * [DashPreloadTrigger.resolvePreloadBudget] 在弱网、离线、蜂窝良好、Wi-Fi 良好下的预算收敛行为。
 */
class PreloadThrottleTest {

    @Test
    fun slowNetwork_disablesShortVideoAndDashPreload() {
        assertEquals(
            0,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 2,
                quality = NetworkQuality.SLOW,
                isCellular = false
            )
        )
        assertEquals(
            0,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 2,
                quality = NetworkQuality.SLOW,
                isCellular = true
            )
        )

        val wifiSlowBudget = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = true,
            defaultChunkBytes = 256 * 1024,
            quality = NetworkQuality.SLOW,
            isCellular = false
        )
        assertFalse(wifiSlowBudget.allowDashPreload)
        assertEquals(0, wifiSlowBudget.maxDashChunkBytes)

        val cellularSlowBudget = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = true,
            defaultChunkBytes = 256 * 1024,
            quality = NetworkQuality.SLOW,
            isCellular = true
        )
        assertFalse(cellularSlowBudget.allowDashPreload)
        assertEquals(0, cellularSlowBudget.maxDashChunkBytes)
    }

    @Test
    fun offline_disablesShortVideoAndDashPreload() {
        assertEquals(
            0,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 3,
                quality = NetworkQuality.OFFLINE,
                isCellular = false
            )
        )
        assertEquals(
            0,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 3,
                quality = NetworkQuality.OFFLINE,
                isCellular = true
            )
        )

        val offlineBudget = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = true,
            defaultChunkBytes = 256 * 1024,
            quality = NetworkQuality.OFFLINE,
            isCellular = false
        )
        assertFalse(offlineBudget.allowDashPreload)
        assertEquals(0, offlineBudget.maxDashChunkBytes)
    }

    @Test
    fun cellularGood_capsShortVideoToOneAndDashChunkToCellularLimit() {
        assertEquals(
            1,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 2,
                quality = NetworkQuality.GOOD,
                isCellular = true
            )
        )
        assertEquals(
            1,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 4,
                quality = NetworkQuality.GOOD,
                isCellular = true
            )
        )
        assertEquals(
            0,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 0,
                quality = NetworkQuality.GOOD,
                isCellular = true
            )
        )

        val capped = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = true,
            defaultChunkBytes = 256 * 1024,
            quality = NetworkQuality.GOOD,
            isCellular = true
        )
        assertTrue(capped.allowDashPreload)
        assertEquals(WeakNetworkPolicy.CELLULAR_DASH_PRELOAD_CHUNK_BYTES, capped.maxDashChunkBytes)

        val smallerDefault = 64 * 1024
        val uncapped = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = true,
            defaultChunkBytes = smallerDefault,
            quality = NetworkQuality.GOOD,
            isCellular = true
        )
        assertTrue(uncapped.allowDashPreload)
        assertEquals(smallerDefault, uncapped.maxDashChunkBytes)
    }

    @Test
    fun wifiGood_keepsDefaultShortVideoCountAndDashChunk() {
        assertEquals(
            2,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 2,
                quality = NetworkQuality.GOOD,
                isCellular = false
            )
        )
        assertEquals(
            4,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = 4,
                quality = NetworkQuality.GOOD,
                isCellular = false
            )
        )
        assertEquals(
            0,
            VideoPreloadManager.resolveShortVideoPreloadCount(
                defaultCount = -1,
                quality = NetworkQuality.GOOD,
                isCellular = false
            )
        )

        val defaultChunk = 512 * 1024
        val budget = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = true,
            defaultChunkBytes = defaultChunk,
            quality = NetworkQuality.GOOD,
            isCellular = false
        )
        assertTrue(budget.allowDashPreload)
        assertEquals(defaultChunk, budget.maxDashChunkBytes)
    }

    @Test
    fun dashPreloadDisabled_respectsUserSwitchEvenOnGoodWifi() {
        val wifiBudget = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = false,
            defaultChunkBytes = 256 * 1024,
            quality = NetworkQuality.GOOD,
            isCellular = false
        )
        assertFalse(wifiBudget.allowDashPreload)

        val cellularBudget = DashPreloadTrigger.resolvePreloadBudget(
            dashPreloadEnabled = false,
            defaultChunkBytes = 256 * 1024,
            quality = NetworkQuality.GOOD,
            isCellular = true
        )
        assertFalse(cellularBudget.allowDashPreload)
    }
}
