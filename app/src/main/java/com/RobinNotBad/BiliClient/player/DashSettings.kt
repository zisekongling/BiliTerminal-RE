package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.json.JSONObject

/**
 * DASH 相关设置（设置页「DASH 设置」组读写的同一批 key）。
 *
 * 每一项默认使用 [DashCloudPolicy.Config] 内置默认；若私有可选配置可用，
 * 会优先读取对应远端默认与熔断标记，但只要用户在本机保存过某项，仍以本机值为准。
 */
object DashSettings {
    /** 总开关：1080P 及以上走 DASH。默认开。 */
    const val KEY_ENABLED = "player_dash_enabled"
    /** 起用 DASH 的最低清晰度（qn）。默认 80 = 1080P。 */
    const val KEY_THRESHOLD_QN = "player_dash_threshold_qn"
    /** 首选 HEVC（默认 false = 首选 AVC，兼容性更好）。 */
    const val KEY_PREFER_HEVC = "player_dash_prefer_hevc"
    /** 起播时对主/备 CDN 做首包 TTFB 竞速。默认开。 */
    const val KEY_CDN_RACE = "player_dash_cdn_race"
    /** 中途切流阈值（KB/s）：低于它并连续两个窗口就换下一个 CDN。默认 200。 */
    const val KEY_SWITCH_KBPS = "player_dash_switch_kbps"
    /** 被拉黑节点的拉黑时长（秒）。默认 300。 */
    const val KEY_BLACKLIST_SEC = "player_dash_blacklist_sec"
    /** 推荐流/短视频滚动停顿预热（DNS/TLS 预连接 + 首片入内存）。默认开。 */
    const val KEY_PRELOAD = "player_dash_preload"
    /** 滚动停顿多少毫秒后开始预热。默认 300。 */
    const val KEY_PRELOAD_DELAY_MS = "player_dash_preload_delay_ms"
    /** 预热首片大小（KB）。默认 256。 */
    const val KEY_PRELOAD_CHUNK_KB = "player_dash_preload_chunk_kb"

    @Volatile
    private var lastRawJson: String? = null

    @Volatile
    private var lastParsed: DashCloudPolicy.Config = DashCloudPolicy.Config()

    @JvmStatic
    fun currentConfig(): DashCloudPolicy.Config {
        val raw = OptionalFeatures.optionalDashCloudConfigJson()
        if (raw.isNullOrEmpty()) return DashCloudPolicy.Config()
        if (raw == lastRawJson) return lastParsed
        val parsed = try {
            DashCloudPolicy.parseConfig(JSONObject(raw))
        } catch (_: Exception) {
            DashCloudPolicy.Config()
        }
        lastRawJson = raw
        lastParsed = parsed
        return parsed
    }

    fun enabled(): Boolean {
        val cloud = currentConfig()
        val hasLocal = SharedPreferencesUtil.contains(KEY_ENABLED)
        val local = SharedPreferencesUtil.getBoolean(KEY_ENABLED, cloud.defaults.enabled)
        return DashCloudPolicy.resolvedEnabled(cloud, hasLocal, local)
    }

    fun thresholdQn(): Int {
        val cloud = currentConfig()
        return storedThresholdQn() ?: cloud.defaults.thresholdQn
    }

    fun preferHevc(): Boolean {
        val cloud = currentConfig()
        return DashCloudPolicy.resolvedBoolean(
            SharedPreferencesUtil.contains(KEY_PREFER_HEVC),
            SharedPreferencesUtil.getBoolean(KEY_PREFER_HEVC, cloud.defaults.preferHevc),
            cloud.defaults.preferHevc
        )
    }

    fun cdnRace(): Boolean {
        val cloud = currentConfig()
        return DashCloudPolicy.resolvedBoolean(
            SharedPreferencesUtil.contains(KEY_CDN_RACE),
            SharedPreferencesUtil.getBoolean(KEY_CDN_RACE, cloud.defaults.cdnRace),
            cloud.defaults.cdnRace
        )
    }

    fun switchKbps(): Int {
        val cloud = currentConfig()
        return DashCloudPolicy.resolvedInt(
            SharedPreferencesUtil.contains(KEY_SWITCH_KBPS),
            SharedPreferencesUtil.getInt(KEY_SWITCH_KBPS, cloud.defaults.switchKbps),
            cloud.defaults.switchKbps
        )
    }

    fun blacklistSeconds(): Int {
        val cloud = currentConfig()
        return DashCloudPolicy.resolvedInt(
            SharedPreferencesUtil.contains(KEY_BLACKLIST_SEC),
            SharedPreferencesUtil.getInt(KEY_BLACKLIST_SEC, cloud.defaults.blacklistSec),
            cloud.defaults.blacklistSec
        )
    }

    fun preloadEnabled(): Boolean {
        val cloud = currentConfig()
        return DashCloudPolicy.resolvedBoolean(
            SharedPreferencesUtil.contains(KEY_PRELOAD),
            SharedPreferencesUtil.getBoolean(KEY_PRELOAD, cloud.defaults.preload),
            cloud.defaults.preload
        )
    }

    fun preloadDelayMs(): Int {
        val cloud = currentConfig()
        return DashCloudPolicy.resolvedInt(
            SharedPreferencesUtil.contains(KEY_PRELOAD_DELAY_MS),
            SharedPreferencesUtil.getInt(KEY_PRELOAD_DELAY_MS, cloud.defaults.preloadDelayMs),
            cloud.defaults.preloadDelayMs
        )
    }

    fun preloadChunkBytes(): Int {
        val cloud = currentConfig()
        val kb = DashCloudPolicy.resolvedInt(
            SharedPreferencesUtil.contains(KEY_PRELOAD_CHUNK_KB),
            SharedPreferencesUtil.getInt(KEY_PRELOAD_CHUNK_KB, cloud.defaults.preloadChunkKb),
            cloud.defaults.preloadChunkKb
        )
        return kb.coerceIn(16, 4096) * 1024
    }

    /**
     * 本机保存过的清晰度档位；没保存过（或存档非法）返回 null，交给云端默认。
     *
     * 旧版设置页用 list_choose 把值存成 String（"80"/"116"/"120"），这里兼容读取并就地迁移成 Int，
     * 迁移后与 Input/开关类存档类型一致，也避免每次读取都触发类型兜底日志。
     */
    private fun storedThresholdQn(): Int? {
        if (!SharedPreferencesUtil.contains(KEY_THRESHOLD_QN)) return null
        val asInt = SharedPreferencesUtil.getInt(KEY_THRESHOLD_QN, -1)
        if (asInt == 80 || asInt == 116 || asInt == 120) return asInt
        val asString = SharedPreferencesUtil.getString(KEY_THRESHOLD_QN, null)?.trim()?.toIntOrNull()
        if (asString == 80 || asString == 116 || asString == 120) {
            SharedPreferencesUtil.putInt(KEY_THRESHOLD_QN, asString)
            return asString
        }
        return null
    }
}
