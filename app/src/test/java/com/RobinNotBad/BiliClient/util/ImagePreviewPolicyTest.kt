package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 评论区 / 动态首图「按原比例预览」的纯策略（[ImagePreviewPolicy]）。
 *
 * 这里钉两件事：**解码框只影响清晰度、不影响比例**（宽高按同一比例推），以及**显示高度
 * 必须严格等于「宽 × 图高/图宽」**（一旦这里算错，用户看到的就是压扁的图）。
 */
class ImagePreviewPolicyTest {

    // ---------- 解码框 ----------

    @Test
    fun 解码框的宽取控件宽() {
        val box = ImagePreviewPolicy.decodeBoxPx(400)
        assertEquals(400, box[0])
        // 高 = 宽 × MAX_DECODE_ASPECT：给超高图留够空间，比例仍由 CENTER_INSIDE 保证
        assertEquals((400f * ImagePreviewPolicy.MAX_DECODE_ASPECT).toInt(), box[1])
    }

    @Test
    fun 解码框宽度过小时抬到下限() {
        val box = ImagePreviewPolicy.decodeBoxPx(10)
        assertEquals(ImagePreviewPolicy.MIN_EDGE_PX, box[0])
        assertTrue("高度也要不小于下限", box[1] >= ImagePreviewPolicy.MIN_EDGE_PX)
    }

    @Test
    fun 解码框受像素总量约束() {
        // 1080 宽按 8 倍限高会到 8640 → 9.33M px（ARGB_8888 约 37 MB），单张就够压垮手表；
        // 宽度拿不到时调用方还会回退屏幕宽，所以这里必须按总量兜一层
        val box = ImagePreviewPolicy.decodeBoxPx(1080)
        assertEquals(1080, box[0])
        assertTrue(
            "总像素要落进预算",
            box[0].toLong() * box[1].toLong() <= ImagePreviewPolicy.MAX_DECODE_PIXELS
        )
        assertTrue("只压高度，宽度保持不变", (box[0].toLong() * box[1].toLong()) < 1080L * 8640L)
    }

    @Test
    fun 拿不到宽度时不override() {
        assertEquals(0, ImagePreviewPolicy.decodeBoxPx(0)[0])
        assertEquals(0, ImagePreviewPolicy.decodeBoxPx(-5)[0])
        assertEquals(0, ImagePreviewPolicy.decodeBoxPx(0)[1])
    }

    // ---------- 按比例算显示高度 ----------

    @Test
    fun 显示高度按图片比例算() {
        // 400 宽展示 1080×1920 的竖图 → 400 × 1920 / 1080 ≈ 711
        assertEquals(711, ImagePreviewPolicy.previewHeightPx(400, 1080, 1920))
        // 横图 16:9 → 400 × 9 / 16 = 225
        assertEquals(225, ImagePreviewPolicy.previewHeightPx(400, 1920, 1080))
        // 方图 → 高度等于宽
        assertEquals(400, ImagePreviewPolicy.previewHeightPx(400, 500, 500))
        // 超长图（1:20）：按比例要 8000，但列表里封顶在 4 倍宽
        assertEquals(
            (400f * ImagePreviewPolicy.MAX_PREVIEW_ASPECT).toInt(),
            ImagePreviewPolicy.previewHeightPx(400, 500, 10000)
        )
        // 没到上限的竖图照旧按比例走（1.9 倍宽 < 4 倍）
        assertEquals(760, ImagePreviewPolicy.previewHeightPx(400, 1000, 1900))
    }

    @Test
    fun 超过四倍宽才算需要裁剪() {
        // 刚好落在上限上的图不算裁剪：FIT_CENTER 能完整显示
        assertFalse(ImagePreviewPolicy.previewCropped(400, 500, 2000))
        // 1:20 的长截图必须裁，否则列表里会缩成一条窄柱
        assertTrue(ImagePreviewPolicy.previewCropped(400, 500, 10000))
        // 参数无效时调用方本来就不钉高度，这里也不该报裁剪
        assertFalse(ImagePreviewPolicy.previewCropped(0, 500, 10000))
        assertFalse(ImagePreviewPolicy.previewCropped(400, 0, 10000))
        assertFalse(ImagePreviewPolicy.previewCropped(400, 500, 0))
    }

    @Test
    fun 显示高度至少一像素且不溢出() {
        // 极扁的横幅（1:1000）算出来是 0，至少要给 1px，否则控件高度是 0、等于看不见
        assertEquals(1, ImagePreviewPolicy.previewHeightPx(400, 100000, 100))
        // 极大尺寸相乘也不能溢出成负数
        assertTrue(ImagePreviewPolicy.previewHeightPx(Int.MAX_VALUE, 1, Int.MAX_VALUE) > 0)
    }

    @Test
    fun 参数无效时不钉高度() {
        assertEquals(0, ImagePreviewPolicy.previewHeightPx(0, 1080, 1920))
        assertEquals(0, ImagePreviewPolicy.previewHeightPx(-10, 1080, 1920))
        assertEquals(0, ImagePreviewPolicy.previewHeightPx(400, 0, 1920))
        assertEquals(0, ImagePreviewPolicy.previewHeightPx(400, 1080, 0))
        assertEquals(0, ImagePreviewPolicy.previewHeightPx(400, -1, 1920))
    }
}
