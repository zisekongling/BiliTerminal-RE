package com.RobinNotBad.BiliClient.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 段落字号缩放的判定（反馈 #379「长文本动态无法显示」）。
 *
 * <p>线上那条「圆周率」动态整段三万多字符带着 {@code font_size: 0}，B 站用它表示
 * 「跟随默认字号」；旧实现当成「缩放到 0 倍」，每个字形宽高都算成 0，三万字符挤进一行、
 * 正文高度只剩几个像素，用户看到的就是一片空白。这里把判定钉死，不要再退回 0。
 */
public class OpusParagraphFontSizeTest {

    private static final float DELTA = 0.0001f;

    @Test
    public void 零号字按默认字号处理() {
        assertEquals(1.0f, OpusParagraph.fontSizeScale(0), DELTA);
    }

    @Test
    public void 负号字同样按默认字号处理() {
        assertEquals(1.0f, OpusParagraph.fontSizeScale(-3), DELTA);
    }

    @Test
    public void 默认字号不缩放() {
        assertEquals(1.0f, OpusParagraph.fontSizeScale(OpusParagraph.FONT_SIZE_BILI_DEFAULT), DELTA);
    }

    @Test
    public void 专栏小标题按比例放大() {
        // 专栏正文 17px、小标题 24px（实测），放大 1.41 倍，这条是既有行为，不能改坏
        float expected = 24f / OpusParagraph.FONT_SIZE_BILI_DEFAULT;
        assertEquals(expected, OpusParagraph.fontSizeScale(24), DELTA);
        assertEquals(2.0f, OpusParagraph.fontSizeScale(OpusParagraph.FONT_SIZE_BILI_DEFAULT * 2), DELTA);
    }
}
