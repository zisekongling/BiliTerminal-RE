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
    fun cachedQualityRecheckedAtFortyKilobytesPerSecond() {
        val cached = listOf("primary-80", "backup-80")
        val lower = WeakNetworkPolicy.shortVideoStart(cached, 80, NetworkQuality.SLOW, 40L)
        assertTrue(lower.urls.isEmpty())
        assertEquals(16, lower.qn)
        val lowUrls = listOf("primary-16", "backup-16")
        assertEquals(lowUrls, WeakNetworkPolicy.shortVideoStart(lowUrls, lower.qn, NetworkQuality.GOOD, 500L).urls)
        assertEquals(cached, WeakNetworkPolicy.shortVideoStart(cached, 80, NetworkQuality.GOOD, 500L).urls)
        for (quality in listOf(NetworkQuality.GOOD, NetworkQuality.SLOW)) {
            assertFalse(WeakNetworkPolicy.canReuseShortVideoQuality(80, quality, 40L))
            assertFalse(WeakNetworkPolicy.canReuseShortVideoQuality(32, quality, 40L))
            assertFalse(WeakNetworkPolicy.canReuseShortVideoQuality(0, quality, 40L))
            assertTrue(WeakNetworkPolicy.canReuseShortVideoQuality(16, quality, 40L))
            assertEquals(16, WeakNetworkPolicy.capShortVideoQuality(80, quality, 40L))
        }
        assertTrue(WeakNetworkPolicy.canReuseShortVideoQuality(80, NetworkQuality.GOOD, 500L))
    }

    @Test
    fun shortVideoPreloadWaitsForSufficientMediaThroughput() {
        for (speed in listOf(-1L, 0L, 40L, 119L)) {
            assertEquals(0, WeakNetworkPolicy.shortVideoPreloadCount(3, NetworkQuality.GOOD, false, speed))
        }
        assertEquals(3, WeakNetworkPolicy.shortVideoPreloadCount(3, NetworkQuality.GOOD, false, 120L))
        assertEquals(1, WeakNetworkPolicy.shortVideoPreloadCount(3, NetworkQuality.GOOD, true, 500L))
        assertEquals(0, WeakNetworkPolicy.shortVideoPreloadCount(3, NetworkQuality.SLOW, false, 500L))
    }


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
    fun classifyQuality_lowThroughputWithLowRttTriggersSlow() {
        // 限速链路 RTT 很低、无失败，仅靠吞吐才能识别为弱网
        assertEquals(
            NetworkQuality.SLOW,
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = true,
                isCellular = false,
                recentAvgRttMs = 120L,
                recentErrorRate = 0.0,
                sampleCount = 8,
                consecutiveFailures = 0,
                recentMediaKbps = 30L
            )
        )
        assertEquals(
            NetworkQuality.GOOD,
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = true,
                isCellular = false,
                recentAvgRttMs = 120L,
                recentErrorRate = 0.0,
                sampleCount = 8,
                consecutiveFailures = 0,
                recentMediaKbps = WeakNetworkPolicy.SLOW_MEDIA_KBPS
            )
        )
        assertEquals(
            NetworkQuality.GOOD,
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = true,
                isCellular = false,
                recentAvgRttMs = 120L,
                recentErrorRate = 0.0,
                sampleCount = 8,
                consecutiveFailures = 0,
                recentMediaKbps = -1L
            )
        )
    }

    @Test
    fun capShortVideoQuality_downgradesOnWeakNetwork() {
        assertEquals(80, WeakNetworkPolicy.capShortVideoQuality(80, NetworkQuality.GOOD, 500L))
        assertEquals(32, WeakNetworkPolicy.capShortVideoQuality(80, NetworkQuality.SLOW, 90L))
        assertEquals(16, WeakNetworkPolicy.capShortVideoQuality(80, NetworkQuality.SLOW, 30L))
        assertEquals(16, WeakNetworkPolicy.capShortVideoQuality(32, NetworkQuality.OFFLINE, -1L))
        assertEquals(-1, WeakNetworkPolicy.capShortVideoQuality(-1, NetworkQuality.SLOW, 30L))
    }

    @Test
    fun isFreshQualityAcceptable_allowsWeakNetworkDowngradeAndKeepsGoodStrict() {
        // 正常网络保持严格一致
        assertTrue(WeakNetworkPolicy.isFreshQualityAcceptable(80, 80, 80))
        assertFalse(WeakNetworkPolicy.isFreshQualityAcceptable(80, 80, 64))
        // 发起前已封顶为 32，返回时恢复好网（currentCappedQn=80），actual=32 仍合法
        assertTrue(WeakNetworkPolicy.isFreshQualityAcceptable(32, 80, 32))
        // 发起时好网 80，请求途中跌入弱网/极低带宽被 API 降档
        assertTrue(WeakNetworkPolicy.isFreshQualityAcceptable(80, 32, 32))
        assertTrue(WeakNetworkPolicy.isFreshQualityAcceptable(32, 16, 16))
        // 既不等于发起档也不等于当前封顶档则拒绝
        assertFalse(WeakNetworkPolicy.isFreshQualityAcceptable(80, 32, 64))
        assertFalse(WeakNetworkPolicy.isFreshQualityAcceptable(32, 16, 80))
        // 未指定清晰度直接放行
        assertTrue(WeakNetworkPolicy.isFreshQualityAcceptable(-1, -1, 16))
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
        val slow = WeakNetworkPolicy.preloadBudget(2, NetworkQuality.SLOW, false)
        assertEquals(0, slow.shortVideoCount)

        val cellular = WeakNetworkPolicy.preloadBudget(2, NetworkQuality.GOOD, true)
        assertEquals(1, cellular.shortVideoCount)

        val wifi = WeakNetworkPolicy.preloadBudget(2, NetworkQuality.GOOD, false)
        assertEquals(2, wifi.shortVideoCount)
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
