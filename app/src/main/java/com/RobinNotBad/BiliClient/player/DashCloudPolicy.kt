package com.RobinNotBad.BiliClient.player

import org.json.JSONObject

/**
 * DASH 云控配置的解析与生效规则（26.12.17）。
 *
 * 策略是「云端默认值 + 紧急熔断」，不是远程强制：
 * - 每一项只在用户没在本机保存过这一项时才采用云端默认值，本机显式值永远优先；
 * - 熔断开启时无视本机设置，直接禁用 DASH（回退合流 MP4），用于线上止血。
 *
 * 解析一律逐字段兜底：字段缺失或类型 / 范围不合法只让该字段退回内置默认值，
 * 不抛异常、不整份丢弃（避免服务端某次手误把所有人的配置打回默认）。
 * 全部为纯函数，方便 JVM 单测。
 */
object DashCloudPolicy {
    /** 内置默认值（与改造前 DashSettings 手写的默认值逐项一致）。 */
    const val DEFAULT_ENABLED = true
    const val DEFAULT_THRESHOLD_QN = 80
    const val DEFAULT_PREFER_HEVC = false
    const val DEFAULT_CDN_RACE = true
    const val DEFAULT_SWITCH_KBPS = 200
    const val DEFAULT_BLACKLIST_SEC = 300
    const val DEFAULT_PRELOAD = true
    const val DEFAULT_PRELOAD_DELAY_MS = 300
    const val DEFAULT_PRELOAD_CHUNK_KB = 256

    /** 允许下发的清晰度档位（与设置页下拉一致）。 */
    private val THRESHOLD_CHOICES = intArrayOf(80, 116, 120)

    data class Defaults(
        val enabled: Boolean = DEFAULT_ENABLED,
        val thresholdQn: Int = DEFAULT_THRESHOLD_QN,
        val preferHevc: Boolean = DEFAULT_PREFER_HEVC,
        val cdnRace: Boolean = DEFAULT_CDN_RACE,
        val switchKbps: Int = DEFAULT_SWITCH_KBPS,
        val blacklistSec: Int = DEFAULT_BLACKLIST_SEC,
        val preload: Boolean = DEFAULT_PRELOAD,
        val preloadDelayMs: Int = DEFAULT_PRELOAD_DELAY_MS,
        val preloadChunkKb: Int = DEFAULT_PRELOAD_CHUNK_KB
    )

    data class Config(
        val version: Int = 0,
        val forceDisable: Boolean = false,
        val defaults: Defaults = Defaults(),
        val updatedAt: Long = 0L
    )

    /** 服务端 /terminal/dash/config 的完整响应：只有 code==0 才认，否则视为拉取失败。 */
    fun parseResponse(response: JSONObject?): Config? {
        if (response == null) return null
        // code 必须是真正的整数 0：字符串 "0"、缺失、其它值都按拉取失败处理
        val code = response.opt("code")
        if (code !is Int && code !is Long) return null
        if ((code as Number).toLong() != 0L) return null
        return parseConfig(response)
    }

    /**
     * 逐字段解析一份配置对象（顶层为 version / force_disable / defaults / updated_at）。
     * null 或非对象返回内置默认；任何单字段非法只回退该字段的内置默认。
     */
    fun parseConfig(raw: JSONObject?): Config {
        if (raw == null) return Config()
        val version = intValue(raw.opt("version"))?.takeIf { it >= 0 } ?: 0
        val forceDisable = raw.opt("force_disable") as? Boolean ?: false
        val updatedAt = longValue(raw.opt("updated_at"))?.takeIf { it >= 0L } ?: 0L
        return Config(version, forceDisable, parseDefaults(raw.opt("defaults") as? JSONObject), updatedAt)
    }

    private fun parseDefaults(raw: JSONObject?): Defaults {
        if (raw == null) return Defaults()
        val builtin = Defaults()
        return Defaults(
            enabled = raw.opt("enabled") as? Boolean ?: builtin.enabled,
            thresholdQn = intValue(raw.opt("threshold_qn"))
                ?.takeIf { it in THRESHOLD_CHOICES } ?: builtin.thresholdQn,
            preferHevc = raw.opt("prefer_hevc") as? Boolean ?: builtin.preferHevc,
            cdnRace = raw.opt("cdn_race") as? Boolean ?: builtin.cdnRace,
            switchKbps = intValue(raw.opt("switch_kbps"))
                ?.takeIf { it in 0..100000 } ?: builtin.switchKbps,
            blacklistSec = intValue(raw.opt("blacklist_sec"))
                ?.takeIf { it in 0..86400 } ?: builtin.blacklistSec,
            preload = raw.opt("preload") as? Boolean ?: builtin.preload,
            preloadDelayMs = intValue(raw.opt("preload_delay_ms"))
                ?.takeIf { it in 0..60000 } ?: builtin.preloadDelayMs,
            preloadChunkKb = intValue(raw.opt("preload_chunk_kb"))
                ?.takeIf { it in 16..4096 } ?: builtin.preloadChunkKb
        )
    }

    /** 严格整数：只认整值数字，字符串 / 布尔 / 带小数的一律不认。 */
    private fun intValue(value: Any?): Int? = when (value) {
        is Int -> value
        is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
        is Number -> {
            val d = value.toDouble()
            if (d.isFinite() && d == Math.floor(d) && d >= Int.MIN_VALUE && d <= Int.MAX_VALUE) d.toInt()
            else null
        }
        else -> null
    }

    private fun longValue(value: Any?): Long? = when (value) {
        is Long -> value
        is Int -> value.toLong()
        is Number -> {
            val d = value.toDouble()
            if (d.isFinite() && d == Math.floor(d) && d >= Long.MIN_VALUE.toDouble() && d <= Long.MAX_VALUE.toDouble()) d.toLong()
            else null
        }
        else -> null
    }

    /** 总开关：熔断最优先；否则本机显式值优先，没有本机值才用云端默认。 */
    fun resolvedEnabled(config: Config, hasLocal: Boolean, localValue: Boolean): Boolean = when {
        config.forceDisable -> false
        hasLocal -> localValue
        else -> config.defaults.enabled
    }

    /** 其余布尔项：本机显式值优先，没有本机值才用云端默认。 */
    fun resolvedBoolean(hasLocal: Boolean, localValue: Boolean, cloudDefault: Boolean): Boolean =
        if (hasLocal) localValue else cloudDefault

    /** 其余整数项：本机显式值优先，没有本机值才用云端默认。 */
    fun resolvedInt(hasLocal: Boolean, localValue: Int, cloudDefault: Int): Int =
        if (hasLocal) localValue else cloudDefault
}
