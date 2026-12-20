package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 标题胶囊文字解析的回归守卫（反馈 #632）。
 *
 * 小天才 Z5A（Android 7.1.1 / SDK 25）的播放页顶栏里，`RadiusBackgroundSpan` 区间整段被画成
 * 虚线框「OBJ」——那是 U+FFFC 的兜底字形，「 含广告 」5 个字符正好 5 个框。修法是 span 自备明文、
 * 用 `drawText(String, …)` 绘制，不再依赖框架回传的 `text[start, end)`。这里守两件事：
 * 1) 给了自备明文时，哪怕框架回传的是一串 U+FFFC，也只用明文；
 * 2) 没给明文时（详情页等普通调用方）行为与原来一致，取 text[start, end)。
 *
 * 纯 JVM 单测：解析函数不碰任何 android.* 类型，工作目录是 `app/`。
 */
class RadiusBackgroundSpanLabelTest {

    private val spanSource =
        File("src/main/java/com/RobinNotBad/BiliClient/ui/widget/RadiusBackgroundSpan.kt")

    @Test
    fun 给了明文就不看框架回传的字符() {
        // 播放页实测现象：框架回传的 5 个字符全是 U+FFFC（渲染成 OBJ 虚线框）
        val corrupted = "\uFFFC\uFFFC\uFFFC\uFFFC\uFFFC 世界"
        assertEquals(
            " 含广告 ",
            resolveRadiusSpanLabel(" 含广告 ", corrupted, 0, 5),
        )
    }

    @Test
    fun 没给明文时取区间原文与旧行为一致() {
        val text = " 广告 标题"
        assertEquals(" 广告 ", resolveRadiusSpanLabel(null, text, 0, 4))
        assertEquals("广告", resolveRadiusSpanLabel(null, text, 1, 3))
    }

    @Test
    fun 胶囊明文与详情页盖住的区间逐字相同() {
        // 与 VideoInfoFragment.getTitleSpan 同口径：span 盖住「前导空格 + 标签 + 后一个空格」
        val badge = "含广告"
        val raw = " $badge 标题"
        val end = badge.length + 2
        assertEquals(" 含广告 ", raw.substring(0, end))
        assertEquals(raw.substring(0, end), resolveRadiusSpanLabel(raw.substring(0, end), raw, 0, end))
    }

    @Test
    fun 绘制走字符串重载而不是框架回传的字符序列() {
        assertTrue(spanSource.isFile)
        val src = spanSource.readText()
        assertFalse(
            "draw 里不能再把框架回传的 text 交给 drawText(CharSequence, start, end, …)",
            src.contains("canvas.drawText(text, start, end"),
        )
        assertTrue(src.contains("canvas.drawText(drawn,"))
        assertTrue(src.contains("newPaint.measureText(drawn)"))
    }
}
