package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 封禁公示裁决正文的 HTML → 纯文本单测（26.12.12）。
 *
 * 钉住的是「网页正文里实际会出现的几种写法」：`<p>` 段落、`<br/>` 折行、
 * `<ol><li>` 列表、`<span style=…>` 行内标签、以及 `&nbsp;` / `&amp;` 这类实体。
 * 这些在快照的响应示例里全都有，写错了用户在手表上看到的就是一堆尖括号。
 */
class BlockedHtmlTextTest {

    @Test
    fun toPlainText_returnsEmptyForNullAndBlank() {
        assertEquals("", BlockedHtmlText.toPlainText(null))
        assertEquals("", BlockedHtmlText.toPlainText(""))
        assertEquals("", BlockedHtmlText.toPlainText("   \n  "))
    }

    @Test
    fun toPlainText_turnsBrIntoNewline() {
        assertEquals("第一行\n第二行", BlockedHtmlText.toPlainText("第一行<br>第二行"))
        assertEquals("第一行\n第二行", BlockedHtmlText.toPlainText("第一行<br/>第二行"))
        assertEquals("第一行\n第二行", BlockedHtmlText.toPlainText("第一行<br />第二行"))
    }

    @Test
    fun toPlainText_turnsParagraphEndIntoBlankLine() {
        assertEquals("第一段\n\n第二段", BlockedHtmlText.toPlainText("<p>第一段</p><p>第二段</p>"))
    }

    @Test
    fun toPlainText_marksListItems() {
        val html = "<ol><li><p>刷屏</p></li><li><p>引战</p></li></ol>"
        val text = BlockedHtmlText.toPlainText(html)
        assertTrue("列表项要有圆点前缀：$text", text.contains("· 刷屏"))
        assertTrue("列表项要有圆点前缀：$text", text.contains("· 引战"))
    }

    @Test
    fun toPlainText_stripsInlineTagsAndKeepsText() {
        val html = """经查实确认，该账号<span style="text-decoration: underline">从未申请</span>亦从未担任过风纪委员。"""
        assertEquals("经查实确认，该账号从未申请亦从未担任过风纪委员。", BlockedHtmlText.toPlainText(html))
    }

    @Test
    fun toPlainText_unescapesCommonEntities() {
        assertEquals("a b", BlockedHtmlText.toPlainText("a&nbsp;b"))
        assertEquals("<b>", BlockedHtmlText.toPlainText("&lt;b&gt;"))
        assertEquals("a & b", BlockedHtmlText.toPlainText("a &amp; b"))
        assertEquals("\"引号\"", BlockedHtmlText.toPlainText("&quot;引号&quot;"))
        assertEquals("it's", BlockedHtmlText.toPlainText("it&#39;s"))
    }

    @Test
    fun toPlainText_doesNotDoubleUnescapeAmp() {
        // 先替换 &amp; 会把 &amp;lt; 变成 <，所以 &amp; 必须最后替换
        assertEquals("&lt;", BlockedHtmlText.toPlainText("&amp;lt;"))
    }

    @Test
    fun toPlainText_collapsesExcessBlankLines() {
        val html = "<p>第一段</p><p></p><p></p><p>第二段</p>"
        val text = BlockedHtmlText.toPlainText(html)
        assertFalse("不能留下三个以上连续换行：$text", text.contains("\n\n\n"))
        assertTrue(text.startsWith("第一段"))
        assertTrue(text.endsWith("第二段"))
    }

    @Test
    fun toPlainText_trimsLineTrailingSpaces() {
        val html = "<p>第一段   </p><p>第二段</p>"
        val text = BlockedHtmlText.toPlainText(html)
        assertFalse("行尾空白要清掉：$text", text.contains("第一段   "))
    }

    @Test
    fun toPlainText_handlesRealWorldSnapshotBody() {
        // 快照里那条「大量刷屏 / 人身攻击」的正文，取一小段拼起来
        val html = "<p>案情：</p><p>1、大量刷屏/引战</p>" +
            "<p>【BV16g4y187he，2020-4-21 10：46：23～10：46：47】</p>" +
            "<p>2、大量人身攻击</p><p>批注：</p><p>（案例感想请发布在小黑屋评论区讨论）</p>"
        val text = BlockedHtmlText.toPlainText(html)
        assertTrue("正文要完整保留：$text", text.contains("案情："))
        assertTrue("正文要完整保留：$text", text.contains("大量刷屏/引战"))
        assertTrue("正文要完整保留：$text", text.contains("案例感想请发布在小黑屋评论区讨论"))
        assertFalse("不能残留标签：$text", text.contains("<"))
        assertFalse("不能残留标签：$text", text.contains(">"))
    }
}
