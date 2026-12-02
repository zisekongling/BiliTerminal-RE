package com.RobinNotBad.BiliClient.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 列表项前缀（反馈 #379 那一轮补的排版能力）。
 *
 * <p>线上 opus 的列表是「一个 para_type=5 里塞全部项」，我们把它拆成每项一段、各自带前缀，
 * 才能一项一个 TextView 做悬挂缩进。前缀本身是纯函数，这里钉住它的口径。
 *
 * <p>注意：{@link OpusParagraph#expandListParagraphs} 依赖 SpannableStringBuilder，纯 JVM 单测跑不了，
 * 那部分靠设备侧验证（列表项是否分行、是否缩进）；这里只钉前缀。
 */
public class OpusParagraphListPrefixTest {

    @Test
    public void 无序列表用圆点() {
        assertEquals("· ", OpusParagraph.listItemPrefix(OpusParagraph.LIST_STYLE_DOT, 3));
    }

    @Test
    public void 有序列表用序号加点() {
        assertEquals("1. ", OpusParagraph.listItemPrefix(OpusParagraph.LIST_STYLE_NUMBER, 1));
        assertEquals("12. ", OpusParagraph.listItemPrefix(OpusParagraph.LIST_STYLE_NUMBER, 12));
    }

    @Test
    public void 未知样式不加前缀() {
        assertEquals("", OpusParagraph.listItemPrefix(0, 1));
    }
}
