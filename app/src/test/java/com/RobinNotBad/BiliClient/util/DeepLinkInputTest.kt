package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [DeepLinkInput] 的单测：只验「从一段文本里抠出哪条 URL」这一步。
 *
 * 背景：搜索框长按以前只认 BV 号与带协议的链接，原生 scheme、省协议的短链、整段分享文案都识别不到，
 * 而且按下去没有任何反馈。这一层是给长按入口兜底的第一步，抠错了后面 [DeepLinkRoute] 再准也没用，
 * 所以文本边界（中文、标点、括号、仿冒域）都在这里钉住。
 */
class DeepLinkInputTest {

    @Test
    fun 原生scheme的视频链接整串保留() {
        assertEquals(
            "bilibili://video/BV1xx411c7mD",
            DeepLinkInput.extractLink("bilibili://video/BV1xx411c7mD")
        )
    }

    @Test
    fun 原生scheme的空间链接整串保留() {
        assertEquals(
            "bilibili://space/4321",
            DeepLinkInput.extractLink("bilibili://space/4321")
        )
    }

    @Test
    fun 原生scheme夹在中文里也能抠出来() {
        // 分享到聊天框后常被人手工补一句「看看这个」，链接两侧没有空格
        assertEquals(
            "bilibili://video/BV1xx411c7mD",
            DeepLinkInput.extractLink("看看bilibili://video/BV1xx411c7mD好听")
        )
    }

    @Test
    fun 整段分享文案只取链接() {
        val share = "【标题也太离谱了-哔哩哔哩】 https://b23.tv/abc123 点击链接直接打开"
        assertEquals("https://b23.tv/abc123", DeepLinkInput.extractLink(share))
    }

    @Test
    fun 省掉协议的短链补上https() {
        assertEquals("https://b23.tv/abc123", DeepLinkInput.extractLink("b23.tv/abc123"))
        assertEquals("https://b23.tv/abc123", DeepLinkInput.extractLink("复制这条 b23.tv/abc123 打开"))
    }

    @Test
    fun 省掉协议的主站地址补上https() {
        assertEquals(
            "https://www.bilibili.com/video/BV1xx411c7mD",
            DeepLinkInput.extractLink("www.bilibili.com/video/BV1xx411c7mD")
        )
        assertEquals("https://bilibili.com", DeepLinkInput.extractLink("bilibili.com"))
    }

    @Test
    fun 链接后面紧跟中文不会被吃进域名() {
        assertEquals("https://b23.tv/abc", DeepLinkInput.extractLink("看这个https://b23.tv/abc好笑"))
    }

    @Test
    fun 中文标点与括号当场断句() {
        assertEquals("https://b23.tv/abc", DeepLinkInput.extractLink("链接在这（https://b23.tv/abc）"))
        assertEquals("https://b23.tv/abc", DeepLinkInput.extractLink("https://b23.tv/abc。"))
        assertEquals("https://b23.tv/abc", DeepLinkInput.extractLink("【https://b23.tv/abc】"))
    }

    @Test
    fun 句末英文标点不算链接的一部分() {
        assertEquals("https://b23.tv/abc", DeepLinkInput.extractLink("https://b23.tv/abc."))
        assertEquals("https://b23.tv/abc", DeepLinkInput.extractLink("see https://b23.tv/abc, then"))
        assertEquals("https://b23.tv/abc", DeepLinkInput.extractLink("\"https://b23.tv/abc\""))
    }

    @Test
    fun 查询串原样保留() {
        val url = "https://www.bilibili.com/video/BV1xx411c7mD?share_source=copy_web&t=12"
        assertEquals(url, DeepLinkInput.extractLink(url))
        assertEquals(url, DeepLinkInput.extractLink("【视频】 $url 转发给你"))
    }

    @Test
    fun 大小写照原样返回() {
        assertEquals("HTTPS://B23.TV/AbC", DeepLinkInput.extractLink("HTTPS://B23.TV/AbC"))
    }

    @Test
    fun 站外链接也返回由调用方决定开不开浏览器() {
        // 长按入口保持既有行为：认不出的网址仍交给系统浏览器，所以这一层不按域名过滤
        assertEquals("https://example.com/a?b=1", DeepLinkInput.extractLink("https://example.com/a?b=1"))
    }

    @Test
    fun 多个链接取第一条() {
        assertEquals(
            "https://b23.tv/aaa",
            DeepLinkInput.extractLink("https://b23.tv/aaa 还有 https://b23.tv/bbb")
        )
    }

    @Test
    fun 只有文字没有链接时返回null() {
        assertNull(DeepLinkInput.extractLink("哔哩哔哩"))
        assertNull(DeepLinkInput.extractLink("这里没有可打开的链接或 ID"))
        assertNull(DeepLinkInput.extractLink("   "))
        assertNull(DeepLinkInput.extractLink(""))
        assertNull(DeepLinkInput.extractLink(null))
    }

    @Test
    fun 裸BV号在这一层不算链接() {
        // 裸 ID 由 LinkUrlUtil.parseId 负责，这里返回 null 才会走到那条分支
        assertNull(DeepLinkInput.extractLink("BV1xx411c7mD"))
        assertNull(DeepLinkInput.extractLink("av12345"))
        assertNull(DeepLinkInput.extractLink("au12345"))
        assertNull(DeepLinkInput.extractLink("uid4321"))
    }

    @Test
    fun 仿冒域名不会被当成站内地址() {
        // evilbilibili.com 里虽然有 bilibili.com，但前面紧贴字母，不属于「省协议的站内地址」
        assertNull(DeepLinkInput.extractLink("evilbilibili.com/video/BV1xx411c7mD"))
        // 带协议时它只是「一条普通的外站链接」，交系统浏览器，同样不进站内路由
        assertEquals(
            "https://evilbilibili.com/video/BV1xx411c7mD",
            DeepLinkInput.extractLink("https://evilbilibili.com/video/BV1xx411c7mD")
        )
    }

    @Test
    fun 合法子域照常认() {
        assertEquals(
            "https://m.bilibili.com/video/BV1xx411c7mD",
            DeepLinkInput.extractLink("m.bilibili.com/video/BV1xx411c7mD")
        )
    }
}
