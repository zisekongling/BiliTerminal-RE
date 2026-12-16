package com.RobinNotBad.BiliClient.activity.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 短视频画面尺寸计算。
 *
 * 钉住两类真实缺陷的边界：
 * 1. **尺寸未知**（`onPrepared` 时容器元数据没带分辨率）时不能返回「铺满」，否则
 *    `TextureView` 会留在 `MATCH_PARENT`，用户看到的就是「画面被强行拉伸成全屏」；
 *    调用方会改用 [ShortVideoLayoutMath.DEFAULT_RATIO] 之类的退化比例。
 * 2. **旋转 90/270**（容器给未旋转尺寸、解码器出旋转后的帧）必须交换宽高，
 *    否则竖屏视频会按横屏比例摆框，观感同样是「拉伸」。
 */
class ShortVideoLayoutMathTest {

    // 手表方屏的典型数值：466×466
    private val area = 466

    @Test
    fun portraitVideo_letterboxesWithBlackBars() {
        // 360x640（9:16）摆进 466x466 方屏：宽 262、高 466，左右留黑边
        val size = ShortVideoLayoutMath.fit(360f / 640f, area, area)!!

        assertEquals(262, size[0])
        assertEquals(466, size[1])
    }

    @Test
    fun landscapeVideo_letterboxesTopBottom() {
        // 16:9 摆进 466x466 方屏：满宽 466、高 262
        val size = ShortVideoLayoutMath.fit(16f / 9f, area, area)!!

        assertEquals(466, size[0])
        assertEquals(262, size[1])
    }

    @Test
    fun squareVideo_fillsSquareAreaExactly() {
        val size = ShortVideoLayoutMath.fit(1f, area, area)!!

        assertArrayEquals(intArrayOf(466, 466), size)
    }

    @Test
    fun illegalRatio_fallsBackToDefaultRatio() {
        // 0 / 负数 / NaN / Infinity 都不能参与除法，按 DEFAULT_RATIO（16:9）退化
        for (bad in listOf(0f, -1.5f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(
                "非法比例 $bad 必须退化",
                ShortVideoLayoutMath.DEFAULT_RATIO,
                ShortVideoLayoutMath.sanitizeRatio(bad),
                0.0001f
            )
            val size = ShortVideoLayoutMath.fit(bad, area, area)!!
            assertEquals("16:9 退化后应满宽", 466, size[0])
            assertEquals("16:9 退化后高 262", 262, size[1])
        }
    }

    @Test
    fun illegalArea_returnsNullInsteadOfStretching() {
        // 区域还没测量出来（0 或负）：返回 null，调用方保持原样等下一次布局，
        // 绝不能自己编一个「铺满整屏」的尺寸
        assertNull(ShortVideoLayoutMath.fit(360f / 640f, 0, 466))
        assertNull(ShortVideoLayoutMath.fit(360f / 640f, 466, 0))
        assertNull(ShortVideoLayoutMath.fit(360f / 640f, -1, 466))
    }

    @Test
    fun swapOnlyForQuarterTurns() {
        assertTrue(ShortVideoLayoutMath.swapsWidthHeight(90))
        assertTrue(ShortVideoLayoutMath.swapsWidthHeight(270))
        assertFalse(ShortVideoLayoutMath.swapsWidthHeight(0))
        assertFalse(ShortVideoLayoutMath.swapsWidthHeight(180))
        assertFalse(ShortVideoLayoutMath.swapsWidthHeight(360))
    }

    @Test
    fun roundScreen_portraitVideoUsesInscribedCircleRectangle() {
        // 圆屏 466 方屏 + 9:16：内接圆矩形的宽 = sqrt(466² / ((16/9)²+1)) ≈ 228，高 ≈ 406
        val size = ShortVideoLayoutMath.fitRound(360f / 640f, area, area, area)!!

        assertEquals(228, size[0])
        assertEquals(406, size[1])
        // 比例必须保持（±1px 取整误差）
        val ratio = size[0].toFloat() / size[1].toFloat()
        assertEquals(360f / 640f, ratio, 0.01f)
    }

    @Test
    fun roundScreen_landscapeVideoNotWiderThanScreen() {
        // 圆屏 + 16:9：内接圆矩形给 406x228；不能因为取长边当直径而算出比屏还宽
        val size = ShortVideoLayoutMath.fitRound(16f / 9f, area, area, area)!!

        assertEquals(406, size[0])
        assertEquals(228, size[1])
        assertTrue("宽度不能超过屏幕", size[0] <= area)
        assertTrue("高度不能超过屏幕", size[1] <= area)
    }

    @Test
    fun roundScreen_clampedIntoSmallArea() {
        // 极端长宽比 + 很小的可用区域：必须等比夹进区域，不能溢出被裁掉
        val size = ShortVideoLayoutMath.fitRound(21f / 9f, area, 300, area)!!

        assertNotNull(size)
        assertTrue("宽度不能超过可用区域", size[0] <= 300)
        assertTrue("高度不能超过可用区域", size[1] <= area)
        val ratio = size[0].toFloat() / size[1].toFloat()
        assertEquals(21f / 9f, ratio, 0.02f)
    }

    @Test
    fun roundScreen_illegalDiameter_returnsNull() {
        assertNull(ShortVideoLayoutMath.fitRound(16f / 9f, 0, area, area))
        assertNull(ShortVideoLayoutMath.fitRound(16f / 9f, area, 0, area))
    }

    // 缩放 / 平移的上限：可视区是整页，不是视频内接矩形。
    // 钉住「放大后被视频自己的黑边框住」这个缺陷：可拖动余量必须按整页算，
    // 否则 16:9 视频放大后仍被锁在 466x262 里面。

    @Test
    fun zoomAtOriginalScale_hasNoPanRoom() {
        // 1 倍时画面就是内接矩形：横竖都不该能动，否则会把留黑拖得不均匀
        assertEquals(0f, ShortVideoLayoutMath.maxTranslate(1f, 466f, 466f), 0.001f)
        assertEquals(0f, ShortVideoLayoutMath.maxTranslate(1f, 262f, 466f), 0.001f)
    }

    @Test
    fun zoomBeyondArea_computesHalfOfOverflow() {
        // 9:16 视频（宽 262）放大 2 倍后宽 524，比整页 466 多 58，左右各 29 的可拖余量
        assertEquals(29f, ShortVideoLayoutMath.maxTranslate(2f, 262f, 466f), 0.001f)
        // 满宽 / 满高的画面放大后同样会溢出：16:9 视频的宽 466 放大 2 倍后多出 466，
        // 左右各 233——这正是「放大后要能盖住留黑」的余量
        assertEquals(233f, ShortVideoLayoutMath.maxTranslate(2f, 466f, 466f), 0.001f)
    }

    @Test
    fun zoomStillSmallerThanArea_keepsCentered() {
        // 放大到 1.5 倍还没盖满整页（262 * 1.5 = 393 < 466）：不许平移
        assertEquals(0f, ShortVideoLayoutMath.maxTranslate(1.5f, 262f, 466f), 0.001f)
    }

    @Test
    fun clampTranslate_stopsAtAreaEdge() {
        val scale = 2f
        val content = 262f
        val viewport = 466f
        val max = ShortVideoLayoutMath.maxTranslate(scale, content, viewport)

        assertEquals(max, ShortVideoLayoutMath.clampTranslate(10_000f, scale, content, viewport), 0.001f)
        assertEquals(-max, ShortVideoLayoutMath.clampTranslate(-10_000f, scale, content, viewport), 0.001f)
        // 中间值原样保留
        assertEquals(7f, ShortVideoLayoutMath.clampTranslate(7f, scale, content, viewport), 0.001f)
        // 拖到上限（正方向）时画面左边缘正好贴住可视区左边缘：center - 半宽 + 位移 = 0
        assertEquals(0f, viewport / 2f - scale * content / 2f + max, 0.001f)
    }

    @Test
    fun clampTranslate_neverThrowsForIllegalInputs() {
        // 区域没量出来 / 缩到 1 以下：一律归零，不能出现 min > max 的区间
        assertEquals(0f, ShortVideoLayoutMath.clampTranslate(50f, 2f, 262f, 0f), 0.001f)
        assertEquals(0f, ShortVideoLayoutMath.clampTranslate(50f, 2f, 0f, 466f), 0.001f)
        assertEquals(0f, ShortVideoLayoutMath.clampTranslate(50f, 0.5f, 262f, 466f), 0.001f)
    }

    @Test
    fun toggledRotation_turns90OnFirstTapAndRestoresOnSecond() {
        assertEquals(90, ShortVideoLayoutMath.toggledRotation(0))
        assertEquals(0, ShortVideoLayoutMath.toggledRotation(90))
        // 连续点两下回到原状，不会循环到 180 / 270
        assertEquals(0, ShortVideoLayoutMath.toggledRotation(ShortVideoLayoutMath.toggledRotation(0)))
        assertEquals(90, ShortVideoLayoutMath.toggledRotation(ShortVideoLayoutMath.toggledRotation(90)))
        // 360 ≡ 0 视为未旋转 → 转 90°；其它残留角度一律还原成 0°
        assertEquals(90, ShortVideoLayoutMath.toggledRotation(360))
        assertEquals(0, ShortVideoLayoutMath.toggledRotation(180))
        assertEquals(0, ShortVideoLayoutMath.toggledRotation(-90))
    }

    @Test
    fun isQuarterTurn_onlyForOddMultiplesOf90() {
        assertFalse(ShortVideoLayoutMath.isQuarterTurn(0))
        assertTrue(ShortVideoLayoutMath.isQuarterTurn(90))
        assertFalse(ShortVideoLayoutMath.isQuarterTurn(180))
        assertTrue(ShortVideoLayoutMath.isQuarterTurn(270))
        assertFalse(ShortVideoLayoutMath.isQuarterTurn(360))
        assertTrue(ShortVideoLayoutMath.isQuarterTurn(-90))
    }

    @Test
    fun rotatedLayoutSize_onlySwapsForQuarterTurns() {
        // 16:9 画面在方屏上 fit 成 466x262；转 90° 后按 9:16 适配得视觉 262x466，
        // 但 View 还没转，布局宽高轴要相反对调，转完才正好占 262x466。
        val visualWidth = 262
        val visualHeight = 466
        assertArrayEquals(intArrayOf(262, 466), ShortVideoLayoutMath.rotatedLayoutSize(visualWidth, visualHeight, 0))
        assertArrayEquals(intArrayOf(466, 262), ShortVideoLayoutMath.rotatedLayoutSize(visualWidth, visualHeight, 90))
        assertArrayEquals(intArrayOf(262, 466), ShortVideoLayoutMath.rotatedLayoutSize(visualWidth, visualHeight, 180))
        assertArrayEquals(intArrayOf(466, 262), ShortVideoLayoutMath.rotatedLayoutSize(visualWidth, visualHeight, 270))
    }

    @Test
    fun rotationAndFit_agreeOnVisualRect() {
        // 端到端：竖屏 9:16 视频装进 466 方屏 → fit 得 262x466；
        // 旋转 90° 后视觉比例变成 16:9 → 适配得 466x262，布局宽高对调回 262x466。
        val normal = ShortVideoLayoutMath.fit(9f / 16f, area, area)!!
        assertEquals(262, normal[0])
        assertEquals(466, normal[1])
        val visual = ShortVideoLayoutMath.fit(16f / 9f, area, area)!!
        assertEquals(466, visual[0])
        assertEquals(262, visual[1])
        val layout = ShortVideoLayoutMath.rotatedLayoutSize(visual[0], visual[1], 90)
        // View 转 90° 后占位的视觉宽 = 布局高、视觉高 = 布局宽，正好等于 visual
        assertEquals(visual[0], layout[1])
        assertEquals(visual[1], layout[0])
    }
}
