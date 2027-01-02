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
    /** 沿用原 key：开启则按同网络已验证播放历史排序，关闭则保留服务端原序。 */
    const val KEY_CDN_RACE = "player_dash_cdn_race"
    /** 兼容已存档及旧云控字段。主动换线阈值不再用于播放。 */
    const val KEY_SWITCH_KBPS = "player_dash_switch_kbps"
    /** 兼容已存档及旧云控字段；新评分使用有界衰减，不再主动拉黑。 */
    const val KEY_BLACKLIST_SEC = "player_dash_blacklist_sec"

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

    fun hasThresholdOverride(): Boolean =
        storedThresholdQn() != null || currentConfig().defaults.thresholdQn != DashCloudPolicy.DEFAULT_THRESHOLD_QN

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

    fun cdnPreference(): Boolean {
        val cloud = currentConfig()
        return DashCloudPolicy.resolvedBoolean(
            SharedPreferencesUtil.contains(KEY_CDN_RACE),
            SharedPreferencesUtil.getBoolean(KEY_CDN_RACE, cloud.defaults.cdnRace),
            cloud.defaults.cdnRace
        )
    }

    /** Binary/source compatibility: the old toggle now means passive preference. */
    fun cdnRace(): Boolean = cdnPreference()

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
