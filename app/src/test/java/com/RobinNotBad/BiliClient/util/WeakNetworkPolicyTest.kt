package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.FeedCacheDecision
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class WeakNetworkPolicyTest {

    @Test
    fun classifyQuality_offlineWins() {
        assertEquals(
            NetworkQuality.OFFLINE,
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = false,
                isCellular = false,
                recentAvgRttMs = 50L,
                recentErrorRate = 0.0,
                sampleCount = 10,
                consecutiveFailures = 0
            )
        )
    }

    @Test
    fun classifyQuality_consecutiveFailuresTriggerSlow() {
        assertEquals(
            NetworkQuality.SLOW,
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = true,
                isCellular = false,
                recentAvgRttMs = 100L,
                recentErrorRate = 0.2,
                sampleCount = 5,
                consecutiveFailures = WeakNetworkPolicy.CONSECUTIVE_FAIL_THRESHOLD
            )
        )
    }

    @Test
    fun classifyQuality_cellularUsesLowerRttThreshold() {
        assertEquals(
            NetworkQuality.GOOD,
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = true,
                isCellular = false,
                recentAvgRttMs = 1400L,
                recentErrorRate = 0.0,
                sampleCount = 3,
                consecutiveFailures = 0
            )
        )
        assertEquals(
            NetworkQuality.SLOW,
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = true,
                isCellular = true,
                recentAvgRttMs = 1400L,
                recentErrorRate = 0.0,
                sampleCount = 3,
                consecutiveFailures = 0
            )
        )
    }

    @Test
    fun maxIoAttempts_capsRetryAmplification() {
        assertEquals(2, WeakNetworkPolicy.maxIoAttempts(5, NetworkQuality.GOOD))
        assertEquals(1, WeakNetworkPolicy.maxIoAttempts(5, NetworkQuality.SLOW))
        assertEquals(1, WeakNetworkPolicy.maxIoAttempts(5, NetworkQuality.OFFLINE))
        assertEquals(1, WeakNetworkPolicy.maxIoAttempts(1, NetworkQuality.GOOD))
    }

    @Test
    fun retryDelayMs_exponentialBackoffWithCap() {
        assertEquals(0L, WeakNetworkPolicy.retryDelayMs(1, 200L, NetworkQuality.OFFLINE))
        assertEquals(100L, WeakNetworkPolicy.retryDelayMs(1, 100L, NetworkQuality.GOOD))
        assertEquals(200L, WeakNetworkPolicy.retryDelayMs(2, 100L, NetworkQuality.GOOD))
        assertEquals(400L, WeakNetworkPolicy.retryDelayMs(3, 100L, NetworkQuality.GOOD))
        assertEquals(
            WeakNetworkPolicy.MAX_RETRY_DELAY_MS,
            WeakNetworkPolicy.retryDelayMs(10, 1000L, NetworkQuality.SLOW)
        )
    }

    @Test
    fun isRetryableIoException_filtersFatalAndCanceled() {
        assertFalse(WeakNetworkPolicy.isRetryableIoException(IOException("Canceled"), NetworkQuality.GOOD))
        assertFalse(WeakNetworkPolicy.isRetryableIoException(SSLHandshakeException("bad cert"), NetworkQuality.GOOD))
        assertFalse(WeakNetworkPolicy.isRetryableIoException(UnknownHostException("dns"), NetworkQuality.GOOD))
        assertFalse(WeakNetworkPolicy.isRetryableIoException(SocketTimeoutException("timeout"), NetworkQuality.OFFLINE))
        assertTrue(WeakNetworkPolicy.isRetryableIoException(SocketTimeoutException("timeout"), NetworkQuality.GOOD))
        assertTrue(WeakNetworkPolicy.isRetryableIoException(SocketTimeoutException("timeout"), NetworkQuality.SLOW))
    }

    @Test
    fun dnsTtlAndStaleChecks() {
        assertTrue(WeakNetworkPolicy.isDnsFresh(10_000L, 5_000L, 60_000L))
        assertFalse(WeakNetworkPolicy.isDnsFresh(70_000L, 5_000L, 60_000L))
        assertTrue(WeakNetworkPolicy.canUseStaleDns(70_000L, 5_000L, 120_000L))
        assertFalse(WeakNetworkPolicy.canUseStaleDns(200_000L, 5_000L, 120_000L))
    }

    @Test
    fun imageProfile_downgradesOnlyWhenWeak() {
        val good = WeakNetworkPolicy.imageProfile(512, 60, isDetail = false, quality = NetworkQuality.GOOD)
        assertEquals(512, good.width)
        assertEquals(60, good.quality)
        assertFalse(good.skipCrossFade)

        val slowList = WeakNetworkPolicy.imageProfile(512, 60, isDetail = false, quality = NetworkQuality.SLOW)
        assertEquals(WeakNetworkPolicy.SLOW_LIST_IMAGE_MAX_WIDTH, slowList.width)
        assertEquals(WeakNetworkPolicy.SLOW_LIST_IMAGE_QUALITY, slowList.quality)
        assertTrue(slowList.skipCrossFade)

        val slowDetail = WeakNetworkPolicy.imageProfile(1024, 80, isDetail = true, quality = NetworkQuality.SLOW)
        assertEquals(WeakNetworkPolicy.SLOW_DETAIL_IMAGE_MAX_WIDTH, slowDetail.width)
        assertEquals(WeakNetworkPolicy.SLOW_DETAIL_IMAGE_QUALITY, slowDetail.quality)
        assertTrue(slowDetail.skipCrossFade)
    }

    @Test
    fun preloadBudget_throttlesOnSlowAndCellular() {
        val slow = WeakNetworkPolicy.preloadBudget(2, true, 256 * 1024, NetworkQuality.SLOW, false)
        assertEquals(0, slow.shortVideoCount)
        assertFalse(slow.allowDashPreload)
        assertEquals(0, slow.maxDashChunkBytes)

        val cellular = WeakNetworkPolicy.preloadBudget(2, true, 256 * 1024, NetworkQuality.GOOD, true)
        assertEquals(1, cellular.shortVideoCount)
        assertTrue(cellular.allowDashPreload)
        assertEquals(WeakNetworkPolicy.CELLULAR_DASH_PRELOAD_CHUNK_BYTES, cellular.maxDashChunkBytes)

        val wifi = WeakNetworkPolicy.preloadBudget(2, true, 256 * 1024, NetworkQuality.GOOD, false)
        assertEquals(2, wifi.shortVideoCount)
        assertTrue(wifi.allowDashPreload)
        assertEquals(256 * 1024, wifi.maxDashChunkBytes)
    }

    @Test
    fun feedCacheDecision_handlesFreshAndStaleByQuality() {
        assertEquals(
            FeedCacheDecision.FRESH,
            WeakNetworkPolicy.feedCacheDecision(10_000L, 60_000L, 600_000L, NetworkQuality.GOOD)
        )
        assertEquals(
            FeedCacheDecision.FETCH_ONLY,
            WeakNetworkPolicy.feedCacheDecision(120_000L, 60_000L, 600_000L, NetworkQuality.GOOD)
        )
        assertEquals(
            FeedCacheDecision.STALE_REVALIDATE,
            WeakNetworkPolicy.feedCacheDecision(120_000L, 60_000L, 600_000L, NetworkQuality.SLOW)
        )
        assertEquals(
            FeedCacheDecision.STALE_REVALIDATE,
            WeakNetworkPolicy.feedCacheDecision(120_000L, 60_000L, 600_000L, NetworkQuality.OFFLINE)
        )
        assertEquals(
            FeedCacheDecision.FETCH_ONLY,
            WeakNetworkPolicy.feedCacheDecision(900_000L, 60_000L, 600_000L, NetworkQuality.OFFLINE)
        )
    }
}
