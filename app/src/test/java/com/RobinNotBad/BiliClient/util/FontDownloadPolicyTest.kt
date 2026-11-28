package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字体链接下载的纯逻辑边界（反馈 #272）。
 *
 * 关注点不是「能下就行」，而是不能下的必须被拒：http、空、超长、只有协议头这四类
 * 一旦漏放，用户会得到一次莫名其妙的失败，或者更糟——把明文 http 当成可接受输入。
 */
class FontDownloadPolicyTest {

    @Test
    fun httpsLinkIsAccepted() {
        assertNull(FontDownloadPolicy.check("https://example.com/font.ttf"))
        assertNull(FontDownloadPolicy.check("  https://example.com/a/b/c.otf  "))
        // 大小写不敏感：从别处复制来的链接可能写成大写协议头
        assertNull(FontDownloadPolicy.check("HTTPS://example.com/font.ttc"))
        // 带查询串与锚点也要能过
        assertNull(FontDownloadPolicy.check("https://example.com/f?x=1#y"))
    }

    @Test
    fun emptyInputIsRejected() {
        assertEquals(FontDownloadPolicy.Reject.EMPTY, FontDownloadPolicy.check(null))
        assertEquals(FontDownloadPolicy.Reject.EMPTY, FontDownloadPolicy.check(""))
        assertEquals(FontDownloadPolicy.Reject.EMPTY, FontDownloadPolicy.check("   "))
    }

    @Test
    fun httpIsRejected() {
        // 用户口径：只收 https，http 直接拒绝并提示
        assertEquals(FontDownloadPolicy.Reject.NOT_HTTPS, FontDownloadPolicy.check("http://example.com/font.ttf"))
        assertEquals(FontDownloadPolicy.Reject.NOT_HTTPS, FontDownloadPolicy.check("ftp://example.com/font.ttf"))
        assertEquals(FontDownloadPolicy.Reject.NOT_HTTPS, FontDownloadPolicy.check("file:///sdcard/font.ttf"))
        // 裸域名同样不算：没协议就没法保证是 https
        assertEquals(FontDownloadPolicy.Reject.NOT_HTTPS, FontDownloadPolicy.check("example.com/font.ttf"))
    }

    @Test
    fun tooLongIsRejected() {
        val head = "https://e.com/"
        val exact = head + "a".repeat(FontDownloadPolicy.MAX_URL_LENGTH - head.length)
        // 恰好等于上限要放行（边界值本身不算超）
        assertEquals(FontDownloadPolicy.MAX_URL_LENGTH, exact.length)
        assertNull(FontDownloadPolicy.check(exact))
        assertEquals(FontDownloadPolicy.Reject.TOO_LONG, FontDownloadPolicy.check(exact + "a"))
    }

    @Test
    fun protocolOnlyIsRejected() {
        assertEquals(FontDownloadPolicy.Reject.NO_HOST, FontDownloadPolicy.check("https://"))
        assertEquals(FontDownloadPolicy.Reject.NO_HOST, FontDownloadPolicy.check("https:///font.ttf"))
        assertEquals(FontDownloadPolicy.Reject.NO_HOST, FontDownloadPolicy.check("https://?x=1"))
    }

    @Test
    fun percentHandlesUnknownTotal() {
        // 服务器没给 Content-Length 时 OkHttp 返回 -1：界面只显示「正在下载…」，不显示假百分比
        assertEquals(-1, FontDownloadPolicy.percent(0, -1))
        assertEquals(-1, FontDownloadPolicy.percent(1024, 0))
        assertEquals(0, FontDownloadPolicy.percent(0, 1000))
        assertEquals(50, FontDownloadPolicy.percent(500, 1000))
        assertEquals(100, FontDownloadPolicy.percent(1000, 1000))
        // 服务器少报了总长也不能溢出成 101
        assertEquals(100, FontDownloadPolicy.percent(2000, 1000))
    }

    @Test
    fun limitIsInclusiveBoundary() {
        assertFalse(FontDownloadPolicy.exceedsLimit(0))
        assertFalse(FontDownloadPolicy.exceedsLimit(FontDownloadPolicy.MAX_BYTES))
        assertTrue(FontDownloadPolicy.exceedsLimit(FontDownloadPolicy.MAX_BYTES + 1))
        assertEquals(32L * 1024 * 1024, FontDownloadPolicy.MAX_BYTES)
    }
}
