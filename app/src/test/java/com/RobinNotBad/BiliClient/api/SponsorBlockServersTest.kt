package com.RobinNotBad.BiliClient.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SponsorBlockServers] 的纯 JVM 单测：只测解析与规范化，不发请求、不碰 SharedPreferences。
 *
 * 三件事必须钉住：
 * 1. 内置快照永远非空、且每条都是规范化后的 https 根地址（这是"取源永不空列表"的底）；
 * 2. 社区目录有四五种历史形状，都得能解析出可用地址，坏输入则返回空表让上层保留旧清单；
 * 3. 只收 https、无凭据、无 query/fragment 的地址——不能因为目录里出现一条 http 就把明文请求发出去。
 */
class SponsorBlockServersTest {

    // ---------- 内置快照 ----------

    @Test
    fun `内置快照非空且都是规范化地址`() {
        assertTrue("内置快照不能被清空", SponsorBlockServers.BUILT_IN.size >= 3)
        for (address in SponsorBlockServers.BUILT_IN) {
            assertEquals(
                "内置地址必须是规范化形态（https、无尾斜杠）: " + address,
                address,
                SponsorBlockServers.normalizeServerUrl(address)
            )
        }
    }

    // ---------- 地址规范化 ----------

    @Test
    fun `合法地址去尾斜杠保端口`() {
        assertEquals("https://bsb.prts.cc", SponsorBlockServers.normalizeServerUrl("https://bsb.prts.cc"))
        assertEquals("https://bsb.nkbe.top", SponsorBlockServers.normalizeServerUrl("  https://bsb.nkbe.top/  "))
        assertEquals("https://bsb.prts.cc:8443", SponsorBlockServers.normalizeServerUrl("https://bsb.prts.cc:8443/"))
        assertEquals("https://example.com/bsb", SponsorBlockServers.normalizeServerUrl("https://example.com/bsb/"))
    }

    @Test
    fun `非法地址一律丢弃而不是修一修再用`() {
        val bad = listOf(
            null,
            "",
            "   ",
            "http://bsb.prts.cc", // 只走 https
            "bsb.prts.cc",
            "ftp://bsb.prts.cc",
            "https://user:pass@bsb.prts.cc", // 带凭据
            "https://bsb.prts.cc?token=1", // 带 query
            "https://bsb.prts.cc/#x", // 带 fragment
            "https://",
            "javascript:alert(1)",
        )
        for (raw in bad) {
            assertNull("应当拒绝: " + raw, SponsorBlockServers.normalizeServerUrl(raw))
        }
    }

    @Test
    fun `超长地址直接丢弃`() {
        val long = "https://" + "a".repeat(3000) + ".com"
        assertNull(SponsorBlockServers.normalizeServerUrl(long))
    }

    // ---------- 缓存文本 ----------

    @Test
    fun `缓存文本逐条解析脏行只丢自己`() {
        val stored = """
            https://a.example
            http://b.example

              https://c.example/
            https://a.example
            not a url
        """.trimIndent()
        assertEquals(listOf("https://a.example", "https://c.example"), SponsorBlockServers.parseAddressList(stored))
        assertTrue(SponsorBlockServers.parseAddressList(null).isEmpty())
        assertTrue(SponsorBlockServers.parseAddressList("").isEmpty())
    }

    @Test
    fun `缓存不足三台就退回内置快照`() {
        assertEquals(SponsorBlockServers.BUILT_IN, SponsorBlockServers.chooseCached(null))
        assertEquals(SponsorBlockServers.BUILT_IN, SponsorBlockServers.chooseCached("https://a.example"))
        assertEquals(
            "只解析出两台不采信，宁可回到内置清单",
            SponsorBlockServers.BUILT_IN,
            SponsorBlockServers.chooseCached("https://a.example\nhttps://b.example")
        )
        val three = "https://a.example\nhttps://b.example\nhttps://c.example"
        assertEquals(listOf("https://a.example", "https://b.example", "https://c.example"), SponsorBlockServers.chooseCached(three))
    }

    // ---------- 社区目录 ----------

    @Test
    fun `解析标准 v4 目录且 primary 排在 mirror 前面`() {
        val body = """
            {
              "schemaVersion": 4,
              "updatedAt": "2026-12-07T00:00:00Z",
              "servers": [
                {"owner": "x", "url": "https://m1.example/", "role": "mirror", "region": "HK"},
                {"owner": "y", "url": "https://p1.example", "role": "primary", "region": "SG"},
                {"owner": "z", "url": "https://p2.example", "role": "primary"},
                {"owner": "w", "url": "https://m2.example", "role": "mirror"}
              ]
            }
        """.trimIndent()
        assertEquals(
            listOf("https://p1.example", "https://p2.example", "https://m1.example", "https://m2.example"),
            SponsorBlockServers.parseCatalog(body)
        )
    }

    @Test
    fun `解析裸数组与裸字符串数组`() {
        val objects = """
            [
              {"url": "https://p.example", "role": "PRIMARY"},
              {"address": "https://m.example"}
            ]
        """.trimIndent()
        assertEquals(listOf("https://p.example", "https://m.example"), SponsorBlockServers.parseCatalog(objects))

        val strings = """
            ["https://x.example", "http://bad.example", "https://y.example/"]
        """.trimIndent()
        assertEquals(listOf("https://x.example", "https://y.example"), SponsorBlockServers.parseCatalog(strings))
    }

    @Test
    fun `解析老式 primary mirrors 形状`() {
        val body = """
            {"primary": ["https://p.example"], "mirrors": [{"url": "https://m.example"}]}
        """.trimIndent()
        assertEquals(listOf("https://p.example", "https://m.example"), SponsorBlockServers.parseCatalog(body))
    }

    @Test
    fun `解析 data nodes 形状`() {
        val body = """
            {"data": {"nodes": [{"address": "https://n1.example"}, {"host": "https://n2.example"}]}}
        """.trimIndent()
        assertEquals(listOf("https://n1.example", "https://n2.example"), SponsorBlockServers.parseCatalog(body))
    }

    @Test
    fun `重复地址只留一份`() {
        val body = """
            {"servers": [
              {"url": "https://p.example", "role": "primary"},
              {"url": "https://p.example/", "role": "mirror"},
              {"url": "https://m.example", "role": "mirror"}
            ]}
        """.trimIndent()
        assertEquals(listOf("https://p.example", "https://m.example"), SponsorBlockServers.parseCatalog(body))
    }

    @Test
    fun `坏目录返回空表让上层保留旧清单`() {
        val bad = listOf("", "   ", "<html>502 Bad Gateway</html>", "not json", "{}}", "[]", "{}", "{\"servers\": []}")
        for (body in bad) {
            assertTrue("应当当作不可用: " + body, SponsorBlockServers.parseCatalog(body).isEmpty())
        }
    }

    @Test
    fun `目录里全是非法地址时也算不可用`() {
        val body = """
            {"servers": [{"url": "http://a.example", "role": "primary"}, {"url": "https://u:p@b.example"}]}
        """.trimIndent()
        assertTrue(SponsorBlockServers.parseCatalog(body).isEmpty())
    }
}
