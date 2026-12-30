package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality

/**
 * 运行时弱网自动感知器。
 *
 * 结合两类低成本信号给出当前网络质量档位（[NetworkQuality.GOOD] / [NetworkQuality.SLOW] / [NetworkQuality.OFFLINE]）：
 * 1. 系统连通性与传输类型（兼容 API 19+，复用 [NetworkPlaybackQuality.detectKind]）；
 * 2. 滑动窗口内近期请求的耗时（RTT）、失败率与连续失败数（只做轻量内存统计，不发探测包、不唤醒射频）。
 *
 * 任何异常都保守回落 [NetworkQuality.GOOD]，绝不让弱网探测影响正常业务。
 */
object WeakNetworkMonitor {

    private const val WINDOW_SIZE = 12

    /** 若超过该时间没有任何样本更新，视为旧观测已过期，避免网络恢复后仍停留在慢网档。 */
    private const val SAMPLE_EXPIRE_MS = 45_000L

    /** 避免每次网络判定都高频调用 ConnectivityManager。 */
    private const val CONNECTIVITY_CACHE_MS = 1_500L

    /** 媒体吞吐观测窗口有效期（ms）；过期后不再据此判慢网，网络恢复可自动回到 GOOD。 */
    private const val MEDIA_EXPIRE_MS = 30_000L

    private class Sample {
        var rttMs: Long = 0L
        var success: Boolean = true
        var atMs: Long = 0L
    }

    private val lock = Any()
    private val samples = Array(WINDOW_SIZE) { Sample() }
    private var writeIndex = 0
    private var sampleCount = 0
    private var consecutiveFailures = 0

    @Volatile
    private var lastConnectivityCheckMs = 0L

    @Volatile
    private var cachedHasNetwork = true

    @Volatile
    private var cachedIsCellular = false

    @Volatile
    private var lastMediaKbps = -1L

    @Volatile
    private var lastMediaAtMs = 0L

    /**
     * 记录媒体流实测吞吐（KB/s）。限速链路 RTT 可能很低，必须靠吞吐才能识别。
     */
    @JvmStatic
    fun recordMediaKbps(kbps: Long) {
        lastMediaKbps = kbps
        lastMediaAtMs = elapsedMs()
    }

    /**
     * 最近有效的媒体流吞吐（KB/s）；无样本或样本过期返回 -1。
     */
    @JvmStatic
    fun recentMediaKbps(): Long {
        val at = lastMediaAtMs
        return if (at > 0L && elapsedMs() - at <= MEDIA_EXPIRE_MS) lastMediaKbps else -1L
    }

    /**
     * 记录一次请求成功及其耗时（毫秒）。
     */
    @JvmStatic
    fun recordSuccess(rttMs: Long) {
        val now = elapsedMs()
        val safeRtt = if (rttMs < 0L) 0L else rttMs
        synchronized(lock) {
            val slot = samples[writeIndex]
            slot.rttMs = safeRtt
            slot.success = true
            slot.atMs = now
            writeIndex = (writeIndex + 1) % WINDOW_SIZE
            if (sampleCount < WINDOW_SIZE) sampleCount++
            consecutiveFailures = 0
        }
    }

    /**
     * 记录一次网络请求失败（超时 / 断连 / DNS 异常等）。
     *
     * 主动取消（Canceled）或业务层 JSON 错误不应调用本方法，避免误判为弱网。
     */
    @JvmStatic
    fun recordFailure(rttMs: Long = 0L) {
        val now = elapsedMs()
        val safeRtt = if (rttMs < 0L) 0L else rttMs
        synchronized(lock) {
            val slot = samples[writeIndex]
            slot.rttMs = safeRtt
            slot.success = false
            slot.atMs = now
            writeIndex = (writeIndex + 1) % WINDOW_SIZE
            if (sampleCount < WINDOW_SIZE) sampleCount++
            consecutiveFailures++
        }
    }

    /**
     * 当前是否处于弱网或离线状态。
     */
    @JvmStatic
    @JvmOverloads
    fun isWeakOrOffline(context: Context? = BiliTerminal.context): Boolean =
        currentQuality(context) != NetworkQuality.GOOD

    /**
     * 当前是否明确离线。
     */
    @JvmStatic
    @JvmOverloads
    fun isOffline(context: Context? = BiliTerminal.context): Boolean =
        currentQuality(context) == NetworkQuality.OFFLINE

    /**
     * 当前是否处于蜂窝移动网络（VPN 场景按 [NetworkPlaybackQuality] 口径回落 false）。
     */
    @JvmStatic
    @JvmOverloads
    fun isCellular(context: Context? = BiliTerminal.context): Boolean {
        refreshConnectivity(context)
        return cachedIsCellular
    }

    /**
     * 获取当前网络质量档位。
     */
    @JvmStatic
    @JvmOverloads
    fun currentQuality(context: Context? = BiliTerminal.context): NetworkQuality {
        return try {
            refreshConnectivity(context)
            val now = elapsedMs()
            var validCount = 0
            var failCount = 0
            var rttSum = 0L
            var rttCount = 0
            var localConsecutiveFail: Int
            synchronized(lock) {
                for (i in 0 until sampleCount) {
                    val s = samples[i]
                    if (s.atMs <= 0L || now - s.atMs > SAMPLE_EXPIRE_MS) continue
                    validCount++
                    if (!s.success) {
                        failCount++
                    } else if (s.rttMs > 0L) {
                        rttSum += s.rttMs
                        rttCount++
                    }
                }
                if (validCount == 0) {
                    consecutiveFailures = 0
                }
                localConsecutiveFail = consecutiveFailures
            }
            val avgRtt = if (rttCount > 0) rttSum / rttCount else 0L
            val errorRate = if (validCount > 0) failCount.toDouble() / validCount.toDouble() else 0.0
            WeakNetworkPolicy.classifyQuality(
                hasNetwork = cachedHasNetwork,
                isCellular = cachedIsCellular,
                recentAvgRttMs = avgRtt,
                recentErrorRate = errorRate,
                sampleCount = validCount,
                consecutiveFailures = localConsecutiveFail,
                recentMediaKbps = recentMediaKbps()
            )
        } catch (_: Throwable) {
            NetworkQuality.GOOD
        }
    }

    /**
     * 重置观测窗口（供网络切换回调或单测使用）。
     */
    @JvmStatic
    fun reset() {
        synchronized(lock) {
            for (s in samples) {
                s.rttMs = 0L
                s.success = true
                s.atMs = 0L
            }
            writeIndex = 0
            sampleCount = 0
            consecutiveFailures = 0
        }
        lastConnectivityCheckMs = 0L
        lastMediaKbps = -1L
        lastMediaAtMs = 0L
    }

    private fun refreshConnectivity(context: Context?) {
        if (context == null) {
            cachedHasNetwork = true
            cachedIsCellular = false
            return
        }
        val now = elapsedMs()
        if (lastConnectivityCheckMs > 0L && now - lastConnectivityCheckMs < CONNECTIVITY_CACHE_MS) {
            return
        }
        lastConnectivityCheckMs = now
        val connected = detectConnected(context)
        cachedHasNetwork = connected
        cachedIsCellular = connected &&
            NetworkPlaybackQuality.detectKind(context) == NetworkPlaybackQuality.NetworkKind.MOBILE
    }

    private fun detectConnected(context: Context): Boolean {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val active = manager.activeNetwork ?: return false
                val caps = manager.getNetworkCapabilities(active) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                val info = manager.activeNetworkInfo ?: return false
                @Suppress("DEPRECATION")
                info.isConnected
            }
        } catch (_: Throwable) {
            true
        }
    }

    private fun elapsedMs(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: Throwable) {
        System.currentTimeMillis()
    }
}
