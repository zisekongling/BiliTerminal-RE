package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 弱网感知与预加载节流策略测试。
 *
 * 覆盖 [VideoPreloadManager.resolveShortVideoPreloadCount] 在弱网、离线、蜂窝良好、Wi-Fi 良好下的预算收敛行为。
 * （DASH 首片预算由 WeakNetworkPolicyTest.preloadBudget_throttlesOnSlowAndCellular 覆盖）
 */
class PreloadThrottleTest {

    @Test
    fun slowNetwork_disablesShortVideoPreload() {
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
    }

    @Test
    fun offline_disablesShortVideoPreload() {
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
    }

    @Test
    fun cellularGood_capsShortVideoToOne() {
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
    }

    @Test
    fun wifiGood_keepsDefaultShortVideoCount() {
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
    }
}
