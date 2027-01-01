package com.RobinNotBad.BiliClient.util

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 弱网自动感知与加载优化的纯策略集合（零 Android 依赖，可 JVM 单测）。
 *
 * 所有网络层重试、DNS 缓存、预加载节流、图片降档与首屏短缓存决策都收敛于此，
 * 避免各模块各写一套阈值导致行为不一致。
 */
object WeakNetworkPolicy {

    /** 当前网络质量档位。 */
    enum class NetworkQuality {
        /** 网络良好：保持默认行为。 */
        GOOD,

        /** 弱网/慢网（高 RTT、近期频繁超时/失败，或移动网络高延迟）：收敛并发、重试与资源体积。 */
        SLOW,

        /** 明确离线：跳过无意义的后台重试、预取与图片探测，优先展示本地缓存。 */
        OFFLINE
    }

    /** 短缓存决策结果。 */
    enum class FeedCacheDecision {
        /** 缓存仍在新鲜期内：可直接展示，跳过首屏阻塞。 */
        FRESH,

        /** 缓存已过期但仍在可兜底窗口内：弱网/离线时先展示旧缓存，再后台静默刷新。 */
        STALE_REVALIDATE,

        /** 无可用缓存或超出兜底窗口：直接走网络请求。 */
        FETCH_ONLY
    }

    /** 图片降档后的目标参数。 */
    data class ImageProfile(val width: Int, val quality: Int, val skipCrossFade: Boolean)

    /** 预加载预算。 */
    data class PreloadBudget(
        val shortVideoCount: Int
    )

    // ----- 分类阈值 -----
    /** 近期平均 RTT 超过该值视为慢网（ms）。 */
    const val SLOW_RTT_MS = 1800L

    /** 近期平均 RTT 超过该值且存在蜂窝/计量特征时的保守阈值（ms）。 */
    const val SLOW_CELLULAR_RTT_MS = 1200L

    /** 近期失败率达到该比例即视为弱网（至少有一定样本数，避免单次抖动误判）。 */
    const val SLOW_ERROR_RATE = 0.35

    /** 连续超时/IO 失败达到该次数立即切入弱网档（快速响应突发断流）。 */
    const val CONSECUTIVE_FAIL_THRESHOLD = 2

    /** 统计失败率所需的最小样本数。 */
    const val MIN_SAMPLE_COUNT = 3

    /**
     * 实测媒体吞吐低于该值（KB/s）视为慢网。
     *
     * 限速链路（几十 KB/s）的 RTT 可能很低、也不丢包，仅靠 RTT/失败率会误判 GOOD，
     * 导致预取与竞速继续抢占唯一带宽。
     */
    const val SLOW_MEDIA_KBPS = 120L

    /** 极低带宽门限（KB/s）：低于此值不做 CDN 探测/换线，避免探针白耗稀缺带宽。 */
    const val CRITICAL_MEDIA_KBPS = 60L

    // ----- DNS 缓存阈值 -----
    /** 正常 DNS 解析结果内存缓存 TTL（ms）。 */
    const val DNS_POSITIVE_TTL_MS = 60_000L

    /** DNS 失败结果短负缓存 TTL（ms），避免弱网下反复阻塞系统 resolver。 */
    const val DNS_NEGATIVE_TTL_MS = 5_000L

    /** 弱网/DNS 抖动时，允许继续复用过期正缓存的宽限窗口（ms）。 */
    const val DNS_STALE_IF_ERROR_MS = 10 * 60_000L

    // ----- 重试阈值 -----
    /** 正常网络下普通 IO/超时的最大总尝试次数（含首次）。 */
    const val MAX_IO_ATTEMPTS_GOOD = 2

    /** 弱网下普通 IO/超时的最大总尝试次数（含首次）：不叠加放大等待。 */
    const val MAX_IO_ATTEMPTS_SLOW = 1

    /** 指数退避单次延迟上限（ms）。 */
    const val MAX_RETRY_DELAY_MS = 2_500L

    // ----- 预加载与图片阈值 -----
    const val SLOW_LIST_IMAGE_MAX_WIDTH = 240
    const val SLOW_LIST_IMAGE_QUALITY = 40
    const val SLOW_DETAIL_IMAGE_MAX_WIDTH = 480
    const val SLOW_DETAIL_IMAGE_QUALITY = 60

    /**
     * 综合连通性、传输特征与近期观测结果判定当前网络质量。
     */
    @JvmStatic
    fun classifyQuality(
        hasNetwork: Boolean,
        isCellular: Boolean,
        recentAvgRttMs: Long,
        recentErrorRate: Double,
        sampleCount: Int,
        consecutiveFailures: Int,
        recentMediaKbps: Long = -1L
    ): NetworkQuality {
        if (!hasNetwork) return NetworkQuality.OFFLINE
        if (recentMediaKbps in 0 until SLOW_MEDIA_KBPS) return NetworkQuality.SLOW
        if (consecutiveFailures >= CONSECUTIVE_FAIL_THRESHOLD) return NetworkQuality.SLOW
        if (sampleCount >= MIN_SAMPLE_COUNT && recentErrorRate >= SLOW_ERROR_RATE) {
            return NetworkQuality.SLOW
        }
        val rttThreshold = if (isCellular) SLOW_CELLULAR_RTT_MS else SLOW_RTT_MS
        if (recentAvgRttMs >= rttThreshold && sampleCount >= 1) {
            return NetworkQuality.SLOW
        }
        return NetworkQuality.GOOD
    }

    /**
     * 计算 IO / 超时场景的最大总尝试次数（含首次请求）。
     *
     * 风控码（-352 / -412）与 DOCTYPE 拦截仍可走用户配置的 `api_retry_max_times`；
     * 但对纯网络层 IO 异常叠加 5 次 × 24 秒重试会把一次弱网请求拉长到 2 分钟，必须单独收敛。
     */
    @JvmStatic
    fun maxIoAttempts(configuredMax: Int, quality: NetworkQuality): Int {
        val safeConfigured = if (configuredMax < 1) 1 else configuredMax
        return when (quality) {
            NetworkQuality.OFFLINE -> 1
            NetworkQuality.SLOW -> minOf(safeConfigured, MAX_IO_ATTEMPTS_SLOW)
            NetworkQuality.GOOD -> minOf(safeConfigured, MAX_IO_ATTEMPTS_GOOD)
        }
    }

    /**
     * 计算重试前等待时间（ms），采用 capped 指数退避 + 轻量上限保护。
     *
     * @param attempt 从 1 开始的当前失败尝试序号（第 1 次失败后准备第 2 次请求时传 1）
     * @param baseDelayMs 基础间隔（毫秒）
     * @param quality 当前网络质量
     */
    @JvmStatic
    fun retryDelayMs(attempt: Int, baseDelayMs: Long, quality: NetworkQuality): Long {
        if (quality == NetworkQuality.OFFLINE) return 0L
        val safeBase = when {
            baseDelayMs > 0L -> baseDelayMs
            quality == NetworkQuality.SLOW -> 400L
            else -> 150L
        }
        val shift = (attempt - 1).coerceIn(0, 4)
        val multiplier = 1L shl shift
        val raw = if (safeBase > MAX_RETRY_DELAY_MS / multiplier) {
            MAX_RETRY_DELAY_MS
        } else {
            safeBase * multiplier
        }
        val floorSlow = if (quality == NetworkQuality.SLOW) maxOf(raw, 400L) else raw
        return minOf(floorSlow, MAX_RETRY_DELAY_MS)
    }

    /**
     * 判断一个 IO 异常是否值得在 HTTP 层做一次快速重试。
     *
     * - 主动取消、TLS 证书/协议错误不重试；
     * - 明确离线时不重试；
     * - `UnknownHostException` 在弱网下交由 DNS 缓存兜底，避免立即重复打系统 resolver；
     * - 超时、连接重置等瞬态错误只在非离线且非明显不可达时放行。
     */
    @JvmStatic
    fun isRetryableIoException(error: IOException?, quality: NetworkQuality): Boolean {
        if (error == null || quality == NetworkQuality.OFFLINE) return false
        if ("Canceled".equals(error.message, ignoreCase = true)) return false
        if (error is SSLException) return false
        if (error is UnknownHostException) return false
        if (error is NoRouteToHostException) return false
        if (error is SocketTimeoutException || error is InterruptedIOException) return true
        if (error is ConnectException || error is SocketException) return true
        return true
    }

    /**
     * DNS 缓存条目是否仍在新鲜期内。
     */
    @JvmStatic
    fun isDnsFresh(nowMs: Long, cachedAtMs: Long, ttlMs: Long): Boolean {
        if (ttlMs <= 0L || nowMs < cachedAtMs) return false
        return (nowMs - cachedAtMs) < ttlMs
    }

    /**
     * 系统 DNS 解析失败时，是否允许继续使用已过期的历史正缓存（stale-if-error）。
     */
    @JvmStatic
    fun canUseStaleDns(nowMs: Long, cachedAtMs: Long, maxStaleMs: Long = DNS_STALE_IF_ERROR_MS): Boolean {
        if (maxStaleMs <= 0L || nowMs < cachedAtMs) return false
        return (nowMs - cachedAtMs) < maxStaleMs
    }

    /**
     * 计算弱网/蜂窝感知后的图片缩放参数。
     *
     * @param isDetail 是否详情大图（否则视为列表/卡片缩略图）
     */
    @JvmStatic
    fun imageProfile(
        baseWidth: Int,
        baseQuality: Int,
        isDetail: Boolean,
        quality: NetworkQuality
    ): ImageProfile {
        if (quality == NetworkQuality.GOOD) {
            return ImageProfile(baseWidth, baseQuality, skipCrossFade = false)
        }
        val capW = if (isDetail) SLOW_DETAIL_IMAGE_MAX_WIDTH else SLOW_LIST_IMAGE_MAX_WIDTH
        val capQ = if (isDetail) SLOW_DETAIL_IMAGE_QUALITY else SLOW_LIST_IMAGE_QUALITY
        val w = if (baseWidth > 0) minOf(baseWidth, capW) else capW
        val q = if (baseQuality > 0) minOf(baseQuality, capQ) else capQ
        return ImageProfile(width = w, quality = q, skipCrossFade = true)
    }

    /**
     * 计算短视频地址预取的运行时预算。
     *
     * - 弱网/离线：0（跳过预取，避免抢占主播放带宽）
     * - 蜂窝良好：最多 1 条
     * - Wi-Fi 良好：保持 [defaultShortVideoCount]
     */
    @JvmStatic
    fun preloadBudget(
        defaultShortVideoCount: Int,
        quality: NetworkQuality,
        isCellular: Boolean
    ): PreloadBudget {
        val safeCount = defaultShortVideoCount.coerceAtLeast(0)
        return when (quality) {
            NetworkQuality.OFFLINE, NetworkQuality.SLOW -> PreloadBudget(shortVideoCount = 0)
            NetworkQuality.GOOD -> PreloadBudget(
                shortVideoCount = if (isCellular) minOf(safeCount, 1) else safeCount
            )
        }
    }

    /** 媒体吞吐尚未采样时先让主播放独占带宽，避免低延迟限速链路被误判为畅通。 */
    fun shortVideoPreloadCount(defaultCount: Int, quality: NetworkQuality, isCellular: Boolean,
                               recentMediaKbps: Long): Int =
        if (recentMediaKbps < SLOW_MEDIA_KBPS) 0
        else preloadBudget(defaultCount, quality, isCellular).shortVideoCount

    /** 起播只决策一次；降档时整组丢弃旧线路，不与低档响应拼接。 */
    internal data class ShortVideoStart(val urls: List<String>, val qn: Int)

    internal fun shortVideoStart(urls: List<String>, qn: Int, quality: NetworkQuality,
                                 recentMediaKbps: Long): ShortVideoStart {
        val reuse = canReuseShortVideoQuality(qn, quality, recentMediaKbps)
        val target = if (qn > 0) capShortVideoQuality(qn, quality, recentMediaKbps) else -1
        return ShortVideoStart(if (reuse) urls else emptyList(), target)
    }

    /** 预取完成到实际播放之间网络可能变化，弱网时未知画质也需重新取流。 */
    fun canReuseShortVideoQuality(qn: Int, quality: NetworkQuality, recentMediaKbps: Long): Boolean {
        if (qn <= 0) return quality == NetworkQuality.GOOD && recentMediaKbps !in 0 until SLOW_MEDIA_KBPS
        return qn == capShortVideoQuality(qn, quality, recentMediaKbps)
    }

    /**
     * 弱网下短视频清晰度封顶（qn：16=360P，32=480P）。
     *
     * 几十 KB/s 连 360P 都吃紧，若按用户设置的 1080P 取流，首帧会被大码率拖死。
     */
    @JvmStatic
    fun capShortVideoQuality(
        qn: Int,
        quality: NetworkQuality,
        recentMediaKbps: Long
    ): Int {
        if (qn <= 0) return qn
        return when {
            quality == NetworkQuality.OFFLINE -> minOf(qn, 16)
            recentMediaKbps in 0..CRITICAL_MEDIA_KBPS -> minOf(qn, 16)
            quality == NetworkQuality.SLOW || recentMediaKbps in 0 until SLOW_MEDIA_KBPS -> minOf(qn, 32)
            else -> qn
        }
    }

    /**
     * 刷新播放源（fresh=true）时判定返回清晰度是否可接受。
     *
     * 正常网络保持严格相等（防止混用不同清晰度）；弱网触发清晰度封顶时，
     * 允许返回发起时封顶档或当前封顶档，避免降清恢复反而被校验拦截。
     */
    @JvmStatic
    fun isFreshQualityAcceptable(
        requestedQn: Int,
        currentCappedQn: Int,
        actualQn: Int
    ): Boolean {
        if (requestedQn <= 0) return true
        return actualQn == requestedQn || (currentCappedQn > 0 && actualQn == currentCappedQn)
    }

    /**
     * 首屏列表短缓存的读取策略决策。
     *
     * @param ageMs 缓存年龄（当前时间 - 写入时间），若未知或负数返回 [FeedCacheDecision.FETCH_ONLY]
     * @param ttlMs 缓存新鲜期
     * @param maxStaleMs 允许作为旧数据兜底展示的最大年龄
     * @param quality 当前网络质量
     */
    @JvmStatic
    fun feedCacheDecision(
        ageMs: Long,
        ttlMs: Long,
        maxStaleMs: Long,
        quality: NetworkQuality
    ): FeedCacheDecision {
        if (ageMs < 0L || maxStaleMs <= 0L) return FeedCacheDecision.FETCH_ONLY
        if (ageMs <= ttlMs) {
            // 新鲜缓存：良好网络下也可先秒开展示，或由调用方决定是否后台静默刷新
            return FeedCacheDecision.FRESH
        }
        if (ageMs <= maxStaleMs) {
            return if (quality == NetworkQuality.GOOD) {
                FeedCacheDecision.FETCH_ONLY
            } else {
                FeedCacheDecision.STALE_REVALIDATE
            }
        }
        return FeedCacheDecision.FETCH_ONLY
    }
}
