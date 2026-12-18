package com.RobinNotBad.BiliClient.player

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DASH 云控纯解析 / 生效规则单测（26.12.17）。 */
class DashCloudPolicyTest {
    private fun fullResponse() = JSONObject()
        .put("code", 0)
        .put("version", 7)
        .put("force_disable", false)
        .put("updated_at", 1797490000L)
        .put(
            "defaults", JSONObject()
                .put("enabled", false)
                .put("threshold_qn", 116)
                .put("prefer_hevc", true)
                .put("cdn_race", false)
                .put("switch_kbps", 350)
                .put("blacklist_sec", 60)
                .put("preload", false)
                .put("preload_delay_ms", 500)
                .put("preload_chunk_kb", 512)
        )

    @Test
    fun `内置默认值与改造前 DashSettings 一致`() {
        val d = DashCloudPolicy.Config().defaults
        assertEquals(true, d.enabled)
        assertEquals(80, d.thresholdQn)
        assertEquals(false, d.preferHevc)
        assertEquals(true, d.cdnRace)
        assertEquals(200, d.switchKbps)
        assertEquals(300, d.blacklistSec)
        assertEquals(true, d.preload)
        assertEquals(300, d.preloadDelayMs)
        assertEquals(256, d.preloadChunkKb)
    }

    @Test
    fun `完整响应逐项解析`() {
        val cfg = DashCloudPolicy.parseResponse(fullResponse())
        assertEquals(DashCloudPolicy.Config(
            version = 7,
            forceDisable = false,
            defaults = DashCloudPolicy.Defaults(
                enabled = false,
                thresholdQn = 116,
                preferHevc = true,
                cdnRace = false,
                switchKbps = 350,
                blacklistSec = 60,
                preload = false,
                preloadDelayMs = 500,
                preloadChunkKb = 512
            ),
            updatedAt = 1797490000L
        ), cfg)
    }

    @Test
    fun `非零 code 或空响应视为拉取失败`() {
        assertNull(DashCloudPolicy.parseResponse(null))
        assertNull(DashCloudPolicy.parseResponse(JSONObject().put("code", 500)))
        assertNull(DashCloudPolicy.parseResponse(JSONObject().put("msg", "no code")))
        assertNull(DashCloudPolicy.parseResponse(JSONObject().put("code", "0")))
    }

    @Test
    fun `单字段非法只回退该字段的内置默认其余字段照常生效`() {
        val raw = JSONObject()
            .put("version", -3)
            .put("force_disable", 1)
            .put("updated_at", "yesterday")
            .put(
                "defaults", JSONObject()
                    .put("enabled", "false")       // 字符串不是布尔 → 默认 true
                    .put("threshold_qn", 999)      // 不在档位枚举 → 80
                    .put("prefer_hevc", true)      // 合法，保留
                    .put("cdn_race", false)        // 合法，保留
                    .put("switch_kbps", -1)        // 越界 → 200
                    .put("blacklist_sec", 61.5)    // 带小数 → 300
                    .put("preload", 0)             // 数字不是布尔 → 默认 true
                    .put("preload_delay_ms", 500)  // 合法，保留
                    .put("preload_chunk_kb", 8)    // 低于下限 → 256
            )
        val cfg = DashCloudPolicy.parseConfig(raw)
        assertEquals(0, cfg.version)
        assertFalse(cfg.forceDisable)
        assertEquals(0L, cfg.updatedAt)
        val d = cfg.defaults
        assertTrue(d.enabled)
        assertEquals(80, d.thresholdQn)
        assertTrue(d.preferHevc)
        assertFalse(d.cdnRace)
        assertEquals(200, d.switchKbps)
        assertEquals(300, d.blacklistSec)
        assertTrue(d.preload)
        assertEquals(500, d.preloadDelayMs)
        assertEquals(256, d.preloadChunkKb)
    }

    @Test
    fun `阈值只认三档 整数形式的浮点数也接受`() {
        fun thresholdOf(v: Any?): Int = DashCloudPolicy.parseConfig(
            JSONObject().put("defaults", JSONObject().put("threshold_qn", v))
        ).defaults.thresholdQn
        assertEquals(80, thresholdOf(80))
        assertEquals(116, thresholdOf(116))
        assertEquals(120, thresholdOf(120))
        assertEquals(116, thresholdOf(116.0))
        assertEquals(80, thresholdOf(116.5))
        assertEquals(80, thresholdOf("120"))
        assertEquals(80, thresholdOf(true))
        assertEquals(80, thresholdOf(119))
        // defaults 缺失 / 类型不对 → 整组内置默认
        assertEquals(DashCloudPolicy.Defaults(), DashCloudPolicy.parseConfig(JSONObject().put("defaults", "oops")).defaults)
    }

    @Test
    fun `熔断无视本机设置强制关闭总开关`() {
        val forced = DashCloudPolicy.Config(forceDisable = true)
        assertFalse(DashCloudPolicy.resolvedEnabled(forced, hasLocal = true, localValue = true))
        assertFalse(DashCloudPolicy.resolvedEnabled(forced, hasLocal = false, localValue = true))
    }

    @Test
    fun `未熔断时总开关本机显式值优先否则云端默认`() {
        val cfg = DashCloudPolicy.Config(defaults = DashCloudPolicy.Defaults(enabled = false))
        assertFalse(DashCloudPolicy.resolvedEnabled(cfg, hasLocal = false, localValue = true))
        assertTrue(DashCloudPolicy.resolvedEnabled(cfg, hasLocal = true, localValue = true))
        assertTrue(DashCloudPolicy.resolvedEnabled(DashCloudPolicy.Config(), hasLocal = false, localValue = false))
        assertFalse(DashCloudPolicy.resolvedEnabled(DashCloudPolicy.Config(), hasLocal = true, localValue = false))
    }

    @Test
    fun `其余设置本机显式值优先否则云端默认`() {
        assertTrue(DashCloudPolicy.resolvedBoolean(false, false, true))
        assertFalse(DashCloudPolicy.resolvedBoolean(true, false, true))
        assertTrue(DashCloudPolicy.resolvedBoolean(true, true, false))
        assertEquals(350, DashCloudPolicy.resolvedInt(false, 999, 350))
        assertEquals(999, DashCloudPolicy.resolvedInt(true, 999, 350))
    }
}
