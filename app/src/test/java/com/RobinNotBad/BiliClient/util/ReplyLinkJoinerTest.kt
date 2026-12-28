package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨行折返链接的拼接回归测试。
 *
 * <p>背景（26.11.30）：真机上看评论区，UP 主那条 `https://www.bilibili.com/toy/toytoy/index`
 * 后面紧跟换行再接 `.html`，链接只被识别到前半截，点开是个 404，玩具详情页报「解析玩具链接失败」。
 *
 * <p>[ReplyLinkJoiner] 是不碰 Android API 的纯函数，这些形状都能在这里锁住。
 */
class ReplyLinkJoinerTest {

    private fun urls(text: String): List<String> =
        ReplyLinkJoiner.find(text, StringUtil.URL_PATTERN).map { it.url }

    @Test
    fun 扩展名被甩到下一行时拼回去() {
        val text = "点开就能用 https://www.bilibili.com/toy/toytoy/index\n.html\n这是为观众准备的一个 Toy。"
        assertEquals(listOf("https://www.bilibili.com/toy/toytoy/index.html"), urls(text))
    }

    @Test
    fun 域名被换成两行时拼回去() {
        val text = "愿望单： https://store.steampowered\n.com/app/5526340/"
        assertEquals(listOf("https://store.steampowered.com/app/5526340/"), urls(text))
    }

    @Test
    fun span_覆盖到换行之后的片段() {
        val text = "看 https://a.com/x\n.html 吧"
        val link = ReplyLinkJoiner.find(text, StringUtil.URL_PATTERN).single()
        assertEquals("https://a.com/x.html", link.url)
        // 起点在第一行，终点必须越过换行、盖住 ".html"
        assertEquals(text.indexOf("https"), link.start)
        assertTrue(link.end > text.indexOf("\n"))
        // span 文本是原文（含那个换行），显示不变；去掉换行后与拼出的 url 一致
        assertEquals(link.url, text.substring(link.start, link.end).replace("\n", ""))
    }

    @Test
    fun slug_被折断时也拼回去() {
        val text = "https://www.bilibili.com/toy/\ntoytoy/index.html"
        assertEquals(listOf("https://www.bilibili.com/toy/toytoy/index.html"), urls(text))
    }

    @Test
    fun 同一行里的空格不算折断() {
        val text = "看这个 https://a.com/x 然后继续聊"
        assertEquals(listOf("https://a.com/x"), urls(text))
    }

    @Test
    fun 下一行是中文时不拼() {
        val text = "看 https://a.com/x\n然后继续说别的"
        assertEquals(listOf("https://a.com/x"), urls(text))
    }

    @Test
    fun 空行隔开的不拼() {
        val text = "https://a.com/x\n\n.html"
        assertEquals(listOf("https://a.com/x"), urls(text))
    }

    @Test
    fun 一条正文里的多个链接各自独立() {
        val text = "第一个 https://a.com/one\n.html 第二个 https://b.com/two 结束"
        assertEquals(listOf("https://a.com/one.html", "https://b.com/two"), urls(text))
    }

    @Test
    fun 斜杠结尾的地址后换行出现完整链接时各自独立() {
        val first = "https://a.com/"
        val second = "https://b.com/"
        val text = "$first\n$second"
        val links = ReplyLinkJoiner.find(text, StringUtil.URL_PATTERN)
        assertEquals(
            listOf(
                ReplyLinkJoiner.Link(0, first.length, first),
                ReplyLinkJoiner.Link(first.length + 1, text.length, second)
            ),
            links
        )
    }

    @Test
    fun 缩进换行后较长的完整链接不能当成前一条的尾巴() {
        val first = "https://a.com/"
        val second = "http://b.com/" + "x".repeat(80)
        val text = "$first\r\n  $second"
        assertEquals(listOf(first, second), urls(text))
    }

    @Test
    fun 现有正则支持的其他协议也保留独立链接() {
        val text = "https://a.com/\nftp://b.com/\nfile:///dir/a.txt"
        assertEquals(listOf("https://a.com/", "ftp://b.com/", "file:///dir/a.txt"), urls(text))
    }

    @Test
    fun 合法折行拼完后仍能识别下一条完整链接() {
        val text = "https://a.com/\npath/\nhttps://b.com/\nindex.html"
        val links = ReplyLinkJoiner.find(text, StringUtil.URL_PATTERN)
        assertEquals(listOf("https://a.com/path/", "https://b.com/index.html"), links.map { it.url })
        assertEquals(text.indexOf("\nhttps://b.com/"), links[0].end)
        assertEquals(links[0].end + 1, links[1].start)
        assertEquals(text.length, links[1].end)
    }

    @Test
    fun 续写候选含独立链接时不生成重叠区间() {
        val text = "https://a.com/\n?next=https://b.com/"
        val links = ReplyLinkJoiner.find(text, StringUtil.URL_PATTERN)
        assertEquals(listOf("https://a.com/", "https://b.com/"), links.map { it.url })
        assertTrue(links[0].end <= links[1].start)
        assertEquals("https://b.com/", text.substring(links[1].start, links[1].end))
    }

    @Test
    fun 没有链接时返回空表() {
        assertTrue(ReplyLinkJoiner.find("这段正文没有任何链接", StringUtil.URL_PATTERN).isEmpty())
        assertTrue(ReplyLinkJoiner.find("", StringUtil.URL_PATTERN).isEmpty())
    }

    @Test
    fun 普通网址照旧() {
        val text = "直达 https://www.bilibili.com/video/BV1xx411c7mD 看视频"
        assertEquals(listOf("https://www.bilibili.com/video/BV1xx411c7mD"), urls(text))
    }
}
