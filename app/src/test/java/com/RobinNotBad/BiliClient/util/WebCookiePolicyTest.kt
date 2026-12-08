package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WebCookiePolicy] 的纯规则单测（反馈 #482）。
 *
 * 钉的是两件事：
 * 1. Cookie 串从存档进 WebView 之前必须清洗——换行会把一条 Cookie 变成两条（等于让人往
 *    CookieManager 里塞任意内容），空段与没有等号的垃圾段没有意义；
 * 2. 只有 B 站那两个域族能拿到凭证，站外域与伪装域一律不灌。
 */
class WebCookiePolicyTest {

    // ==================== 域判定 ====================

    @Test
    fun 主干域与子域都返回两条() {
        val expectedBili = listOf("bilibili.com", ".bilibili.com")
        assertEquals(expectedBili, WebCookiePolicy.cookieDomainsFor("bilibili.com"))
        assertEquals(expectedBili, WebCookiePolicy.cookieDomainsFor("www.bilibili.com"))
        assertEquals(expectedBili, WebCookiePolicy.cookieDomainsFor("api.bilibili.com"))
        assertEquals(expectedBili, WebCookiePolicy.cookieDomainsFor("a.b.c.bilibili.com"))
        val expectedToy = listOf("bilibilitoy.com", ".bilibilitoy.com")
        assertEquals(expectedToy, WebCookiePolicy.cookieDomainsFor("bilibilitoy.com"))
        assertEquals(expectedToy, WebCookiePolicy.cookieDomainsFor("www.bilibilitoy.com"))
    }

    @Test
    fun 域判定容错大小写_末尾点_端口与空白() {
        val expected = listOf("bilibili.com", ".bilibili.com")
        assertEquals(expected, WebCookiePolicy.cookieDomainsFor("WWW.BILIBILI.COM"))
        assertEquals(expected, WebCookiePolicy.cookieDomainsFor("www.bilibili.com."))
        assertEquals(expected, WebCookiePolicy.cookieDomainsFor(".bilibili.com"))
        assertEquals(expected, WebCookiePolicy.cookieDomainsFor("www.bilibili.com:443"))
        assertEquals(expected, WebCookiePolicy.cookieDomainsFor("  www.bilibili.com  "))
    }

    @Test
    fun 站外域与伪装域不返回任何域() {
        assertTrue(WebCookiePolicy.cookieDomainsFor("evil.com").isEmpty())
        // 短链域只用来跟随 3xx，不是 Cookie 域
        assertTrue(WebCookiePolicy.cookieDomainsFor("b23.tv").isEmpty())
        // 点边界：前面粘字符、后面加后缀都不是同一族
        assertTrue(WebCookiePolicy.cookieDomainsFor("evilbilibili.com").isEmpty())
        assertTrue(WebCookiePolicy.cookieDomainsFor("bilibili.com.evil.com").isEmpty())
        assertTrue(WebCookiePolicy.cookieDomainsFor("www.bilibilitoy.com.evil.com").isEmpty())
        // userinfo 伪装
        assertTrue(WebCookiePolicy.cookieDomainsFor("www.bilibili.com@evil.com").isEmpty())
        // 空值
        assertTrue(WebCookiePolicy.cookieDomainsFor(null).isEmpty())
        assertTrue(WebCookiePolicy.cookieDomainsFor("").isEmpty())
        assertTrue(WebCookiePolicy.cookieDomainsFor("   ").isEmpty())
    }

    @Test
    fun 注入域清单是两族各两条() {
        assertEquals(
            listOf("bilibili.com", ".bilibili.com", "bilibilitoy.com", ".bilibilitoy.com"),
            WebCookiePolicy.injectableDomains()
        )
    }

    // ==================== 清洗 ====================

    @Test
    fun 正常串原样保留() {
        assertEquals("SESSDATA=abc; bili_jct=def", WebCookiePolicy.sanitize("SESSDATA=abc; bili_jct=def"))
        assertEquals(listOf("SESSDATA=abc", "bili_jct=def"), WebCookiePolicy.cookieList("SESSDATA=abc; bili_jct=def"))
    }

    @Test
    fun 丢空段并去掉多余空白() {
        assertEquals("a=1; b=2", WebCookiePolicy.sanitize("a=1;;  ;   b=2  ;"))
        assertEquals("a=1", WebCookiePolicy.sanitize("   a=1   "))
        assertEquals("a=1; b=2", WebCookiePolicy.sanitize("a=1;b=2"))
    }

    @Test
    fun 丢含换行的段() {
        // 换行会把一条 Cookie 变成两条，等于让人往 CookieManager 里塞任意内容：整段丢掉
        assertEquals("a=1; c=3", WebCookiePolicy.sanitize("a=1; b=2\r\ninjected: yes; c=3"))
        assertEquals("", WebCookiePolicy.sanitize("a=1\r\nSet-Cookie: evil=1"))
        assertEquals("a=1", WebCookiePolicy.sanitize("a=1; evil\r=1"))
    }

    @Test
    fun 丢没有等号与没有名字的段() {
        assertEquals("a=1; b=2", WebCookiePolicy.sanitize("a=1; garbage; =bad; b=2"))
        assertEquals("", WebCookiePolicy.sanitize("garbage; =bad; ;"))
        assertEquals("", WebCookiePolicy.sanitize("a 1=2"))
        // 值里的等号要保留（base64 补位很常见）；空值也是正常形态（SESSDATA= 表示已退出）
        assertEquals("a=abc==", WebCookiePolicy.sanitize("a=abc=="))
        assertEquals("SESSDATA=", WebCookiePolicy.sanitize("SESSDATA="))
    }

    @Test
    fun 空串与null清洗成空串() {
        assertEquals("", WebCookiePolicy.sanitize(null))
        assertEquals("", WebCookiePolicy.sanitize(""))
        assertEquals("", WebCookiePolicy.sanitize("   "))
        assertEquals("", WebCookiePolicy.sanitize(";;; ; ;"))
        assertTrue(WebCookiePolicy.cookieList(null).isEmpty())
    }

    @Test
    fun 超长串按64条截断且保序() {
        val raw = (1..100).joinToString("; ") { "k$it=v$it" }
        val list = WebCookiePolicy.cookieList(raw)
        assertEquals(WebCookiePolicy.MAX_COOKIES, list.size)
        assertEquals("k1=v1", list.first())
        assertEquals("k64=v64", list.last())
        val sanitized = WebCookiePolicy.sanitize(raw)
        assertEquals(WebCookiePolicy.MAX_COOKIES, sanitized.split("; ").size)
        assertFalse(sanitized.contains("k65=v65"))
    }

    // ==================== shouldInject 真值表 ====================

    @Test
    fun shouldInject真值表() {
        val cookie = "SESSDATA=abc"
        // 有 Cookie + 域命中 → 注入
        assertTrue(WebCookiePolicy.shouldInject(cookie, "www.bilibili.com"))
        assertTrue(WebCookiePolicy.shouldInject(cookie, "bilibili.com"))
        assertTrue(WebCookiePolicy.shouldInject(cookie, "www.bilibilitoy.com"))
        // 域命中但没 Cookie（未登录）→ 不注入：否则会把 WebView 里已有的游客 Cookie 覆盖成空
        assertFalse(WebCookiePolicy.shouldInject(null, "www.bilibili.com"))
        assertFalse(WebCookiePolicy.shouldInject("", "www.bilibili.com"))
        assertFalse(WebCookiePolicy.shouldInject("   ", "www.bilibili.com"))
        assertFalse(WebCookiePolicy.shouldInject("garbage; =bad", "www.bilibili.com"))
        // 有 Cookie 但域不命中 → 不注入：站外页面拿不到 B 站凭证
        assertFalse(WebCookiePolicy.shouldInject(cookie, "evil.com"))
        assertFalse(WebCookiePolicy.shouldInject(cookie, "bilibili.com.evil.com"))
        assertFalse(WebCookiePolicy.shouldInject(cookie, null))
    }

    @Test
    fun 玩具域与深链放行的玩具域同一份口径() {
        // 灌 Cookie 的域族必须与深链放行的玩具域一致，否则「能打开的玩具页」仍拿不到凭证
        assertTrue(DeepLinkPolicy.isToyHost("bilibilitoy.com"))
        assertTrue(DeepLinkPolicy.isToyHost("www.bilibilitoy.com"))
        assertFalse(WebCookiePolicy.cookieDomainsFor("bilibilitoy.com").isEmpty())
    }
}
