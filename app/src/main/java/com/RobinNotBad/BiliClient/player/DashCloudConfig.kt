package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONObject

/**
 * DASH 云控的本地缓存与刷新（26.12.17）。
 *
 * - 拉取走匿名 HTTPS（[TerminalApi.fetchDashCloudConfig]，不带账号 / 设备 / Cookie）；
 * - 成功时把服务端原始响应整份缓存，失败沿用上一次成功缓存，从未成功过用内置默认值；
 * - 30 分钟节流：上次尝试（不论成败）距今不足 30 分钟直接返回，避免每次进页面都打接口；
 * - 只在后台线程调用（启动、进入播放页时经 CenterThreadPool.run 触发）。
 */
object DashCloudConfig {
    private const val KEY_CACHE = "player_dash_cloud_cache"
    private const val KEY_LAST_ATTEMPT_MS = "player_dash_cloud_last_attempt_ms"
    private const val THROTTLE_MS = 30L * 60L * 1000L

    @Volatile
    private var cached: DashCloudPolicy.Config? = null

    /** 当前生效配置：进程内缓存 → 磁盘缓存 → 内置默认。任意时刻不返回 null。 */
    @JvmStatic
    fun current(): DashCloudPolicy.Config {
        cached?.let { return it }
        val config = readDiskCache()
        cached = config
        return config
    }

    /** 仅给测试 / 调试用：让下一次 current() 重新读磁盘缓存。 */
    @JvmStatic
    fun invalidateMemoryCache() {
        cached = null
    }

    /**
     * 距上次尝试超过 30 分钟才去拉取；同步阻塞，必须在后台线程调用。
     * 任何失败静默保留旧缓存，不抛出。
     */
    @JvmStatic
    @Synchronized
    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        val last = SharedPreferencesUtil.getLong(KEY_LAST_ATTEMPT_MS, 0L)
        if (last > 0L && now >= last && now - last < THROTTLE_MS) return
        SharedPreferencesUtil.putLong(KEY_LAST_ATTEMPT_MS, now)
        try {
            val response = TerminalApi.fetchDashCloudConfig() ?: return
            val config = DashCloudPolicy.parseResponse(response) ?: return
            SharedPreferencesUtil.putString(KEY_CACHE, response.toString())
            cached = config
        } catch (e: Exception) {
            // 沿用缓存 / 内置默认，不打扰用户
        }
    }

    private fun readDiskCache(): DashCloudPolicy.Config {
        val raw = SharedPreferencesUtil.getString(KEY_CACHE, null)
        if (raw.isNullOrEmpty()) return DashCloudPolicy.Config()
        return try {
            DashCloudPolicy.parseConfig(JSONObject(raw))
        } catch (e: Exception) {
            DashCloudPolicy.Config()
        }
    }
}
