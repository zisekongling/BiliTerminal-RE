package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundChoiceListMathTest {

    @Test
    fun centerPlateauStaysUnscaledAndOpaque() {
        val tCenter = RoundChoiceListMath.transformFor(225f, 225f, 225f)
        assertEquals(1f, tCenter.scale, 0.0001f)
        assertEquals(1f, tCenter.alpha, 0.0001f)

        // 半径 22% 以内（225 * 0.20 = 45px）仍保持原大原透明度
        val tInner = RoundChoiceListMath.transformFor(270f, 225f, 225f)
        assertEquals(1f, tInner.scale, 0.0001f)
        assertEquals(1f, tInner.alpha, 0.0001f)
    }

    @Test
    fun edgeConvergesToConfiguredFloors() {
        val tTop = RoundChoiceListMath.transformFor(0f, 225f, 225f)
        val tBot = RoundChoiceListMath.transformFor(450f, 225f, 225f)
        val tBeyond = RoundChoiceListMath.transformFor(600f, 225f, 225f)

        assertEquals(RoundChoiceListMath.MIN_SCALE, tTop.scale, 0.0001f)
        assertEquals(RoundChoiceListMath.MIN_ALPHA, tTop.alpha, 0.0001f)
        assertEquals(tTop, tBot)
        assertEquals(tTop, tBeyond)
    }

    @Test
    fun curveDecreasesSmoothlyTowardEdge() {
        var prevScale = 1.0001f
        var prevAlpha = 1.0001f
        for (y in 225..450 step 15) {
            val t = RoundChoiceListMath.transformFor(y.toFloat(), 225f, 225f)
            assertTrue("缩放应单调不增 y=$y", t.scale <= prevScale + 0.0001f)
            assertTrue("透明度应单调不增 y=$y", t.alpha <= prevAlpha + 0.0001f)
            prevScale = t.scale
            prevAlpha = t.alpha
        }
    }

    @Test
    fun rowSpacingClosesScaledGapsUniformly() {
        val spacing = RoundChoiceListMath.RowSpacing()
        val height = 80
        val gap = 10
        val scales = listOf(1f, 0.9f, 0.72f)
        val visualTops = ArrayList<Float>()
        val visualBottoms = ArrayList<Float>()
        spacing.reset()
        for (i in scales.indices) {
            val layoutTop = i * (height + gap)
            val shift = spacing.offset(height, scales[i])
            val center = layoutTop + height * 0.5f - shift
            val half = height * scales[i] * 0.5f
            visualTops.add(center - half)
            visualBottoms.add(center + half)
        }
        for (i in 1 until scales.size) {
            assertEquals(gap.toFloat(), visualTops[i] - visualBottoms[i - 1], 0.001f)
        }
    }

    @Test
    fun arcScrollbarHidesWhenNotScrollableAndTracksEnds() {
        assertFalse(RoundChoiceListMath.hasScrollableRange(450, 450))
        assertNull(RoundChoiceListMath.arcThumb(0, 450, 300))

        val topThumb = RoundChoiceListMath.arcThumb(0, 450, 900)
        assertNotNull(topThumb)
        assertEquals(RoundChoiceListMath.SCROLLBAR_START_DEG, topThumb!!.startDeg, 0.001f)

        val bottomThumb = RoundChoiceListMath.arcThumb(450, 450, 900)
        assertNotNull(bottomThumb)
        assertEquals(
            RoundChoiceListMath.SCROLLBAR_END_DEG,
            bottomThumb!!.startDeg + bottomThumb.sweepDeg,
            0.001f
        )
    }

    @Test
    fun nearestEdgeKeepsTallCardsSharpAndScalesEdgeCards() {
        // 跨过圆心的高卡片：最近边距离为 0，保持原大不透明
        val spanning = RoundChoiceListMath.transformForNearest(100f, 180, 225f, 225f)
        assertEquals(1f, spanning.scale, 0.0001f)
        assertEquals(1f, spanning.alpha, 0.0001f)

        // 接近整屏高的内容：不缩小不淡化
        val full = RoundChoiceListMath.transformForNearest(0f, 450, 225f, 225f)
        assertEquals(1f, full.scale, 0.0001f)
        assertEquals(1f, full.alpha, 0.0001f)

        // 真正贴近底边的小卡片：仍收敛到 72% / 45%
        val edge = RoundChoiceListMath.transformForNearest(450f, 60, 225f, 225f)
        assertEquals(RoundChoiceListMath.MIN_SCALE, edge.scale, 0.0001f)
        assertEquals(RoundChoiceListMath.MIN_ALPHA, edge.alpha, 0.0001f)
    }

    @Test
    fun arcScrollbarShrinksAndLeavesBottomAfterLoadMore() {
        val before = RoundChoiceListMath.arcThumb(offset = 450, extent = 450, range = 900)!!
        assertEquals(
            RoundChoiceListMath.SCROLLBAR_END_DEG,
            before.startDeg + before.sweepDeg,
            0.001f
        )

        // 触底加载更多后 range 翻倍，当前 offset/extent 不变，滑块应变短并离开底端
        val after = RoundChoiceListMath.arcThumb(offset = 450, extent = 450, range = 1800)!!
        assertTrue("加载更多后滑块应变短", after.sweepDeg < before.sweepDeg)
        assertTrue(
            "加载更多后滑块应离开底端",
            after.startDeg + after.sweepDeg < RoundChoiceListMath.SCROLLBAR_END_DEG - 1f
        )
    }

    @Test
    fun topbarStyleSelectsScrimModeAndContrastingInk() {
        // 纯色浅底：用主题底色渐变，顶栏深字
        val solidLight = RoundChoiceListMath.resolveTopbarStyle(
            themeBackground = 0xFFF5F6FA.toInt(),
            hasBackdrop = false,
            sampledTopColor = null
        )
        assertEquals(RoundChoiceListMath.ScrimMode.SOLID_THEME, solidLight.scrimMode)
        assertFalse(solidLight.isDarkTop)
        assertEquals(0xFF162030.toInt(), solidLight.textColor)

        // 纯色深底：用主题底色渐变，顶栏白字
        val solidDark = RoundChoiceListMath.resolveTopbarStyle(
            themeBackground = 0xFF000000.toInt(),
            hasBackdrop = false,
            sampledTopColor = null
        )
        assertEquals(RoundChoiceListMath.ScrimMode.SOLID_THEME, solidDark.scrimMode)
        assertTrue(solidDark.isDarkTop)
        assertEquals(0xFFFFFFFF.toInt(), solidDark.textColor)

        // 浅色主题下配深蓝壁纸：透明渐隐 + 顶栏白字
        val darkPhoto = RoundChoiceListMath.resolveTopbarStyle(
            themeBackground = 0xFFFFFFFF.toInt(),
            hasBackdrop = true,
            sampledTopColor = 0xFF1A3A6E.toInt()
        )
        assertEquals(RoundChoiceListMath.ScrimMode.TRANSPARENT_FADE, darkPhoto.scrimMode)
        assertTrue(darkPhoto.isDarkTop)
        assertEquals(0xFFFFFFFF.toInt(), darkPhoto.textColor)

        // 深色主题下配浅色壁纸：透明渐隐 + 顶栏深字
        val lightPhoto = RoundChoiceListMath.resolveTopbarStyle(
            themeBackground = 0xFF101014.toInt(),
            hasBackdrop = true,
            sampledTopColor = 0xFFE8EEF5.toInt()
        )
        assertEquals(RoundChoiceListMath.ScrimMode.TRANSPARENT_FADE, lightPhoto.scrimMode)
        assertFalse(lightPhoto.isDarkTop)
        assertEquals(0xFF162030.toInt(), lightPhoto.textColor)
    }

    @Test
    fun compositeArgbBlendsScrimCorrectly() {
        // 黑底 + 50% 白蒙版 ≈ 灰
        val mid = RoundChoiceListMath.compositeArgb(0xFF000000.toInt(), 0x80FFFFFF.toInt())
        val r = (mid shr 16) and 0xFF
        assertTrue("期望混合后灰度接近 128，实际=$r", r in 126..130)
        // 纯白底 + 0% 黑蒙版保持纯白
        val unchanged = RoundChoiceListMath.compositeArgb(0xFFFFFFFF.toInt(), 0x00000000)
        assertEquals(0xFFFFFFFF.toInt(), unchanged)
    }

    @Test
    fun smoothFadeCurveHasNoSharpKinkAndSealsBothEnds() {
        val topColors = RoundChoiceListMath.buildFadeColors(0x001B1B24, RoundChoiceListMath.TOP_FADE_MAX_ALPHA, fromEdge = true)
        val botColors = RoundChoiceListMath.buildFadeColors(0x001B1B24, RoundChoiceListMath.BOTTOM_FADE_MAX_ALPHA, fromEdge = false)
        assertEquals(RoundChoiceListMath.FADE_STOP_POSITIONS.size, topColors.size)
        assertEquals(RoundChoiceListMath.FADE_STOP_POSITIONS.size, botColors.size)

        // 端点与 RGB 完整性：顶部 0xEB -> 0x00，底部 0x00 -> 0xE6（告别旧版半途硬切）
        assertEquals(RoundChoiceListMath.TOP_FADE_MAX_ALPHA, (topColors.first() ushr 24) and 0xFF)
        assertEquals(0, (topColors.last() ushr 24) and 0xFF)
        assertEquals(0x1B1B24, topColors[2] and 0x00FFFFFF)
        assertEquals(0, (botColors.first() ushr 24) and 0xFF)
        assertEquals(RoundChoiceListMath.BOTTOM_FADE_MAX_ALPHA, (botColors.last() ushr 24) and 0xFF)

        // 全程单调递减/递增且无突变折角（中段斜率连续柔和）
        for (i in 1 until topColors.size) {
            val prevTop = (topColors[i - 1] ushr 24) and 0xFF
            val curTop = (topColors[i] ushr 24) and 0xFF
            assertTrue("顶部渐隐应单调递减 i=$i prev=$prevTop cur=$curTop", curTop <= prevTop)

            val prevBot = (botColors[i - 1] ushr 24) and 0xFF
            val curBot = (botColors[i] ushr 24) and 0xFF
            assertTrue("底部渐隐应单调递增 i=$i prev=$prevBot cur=$curBot", curBot >= prevBot)
        }

        // 旧版在 0.58 处前/后段斜率比高达 3.2×；smoothstep 在 0.5 附近过渡平滑
        val midTop = RoundChoiceListMath.smoothEdgeAlpha(0.5f, RoundChoiceListMath.TOP_FADE_MAX_ALPHA, fromEdge = true)
        assertTrue("顶部中点应接近半透（实际=$midTop）", midTop in 110..125)
    }

    @Test
    fun scrollFadeFactorRampsSmoothlyWithoutOnePixelPop() {
        assertEquals(0f, RoundChoiceListMath.scrollFadeFactor(0, 40), 0.0001f)
        assertEquals(0f, RoundChoiceListMath.scrollFadeFactor(-10, 40), 0.0001f)

        // 滑离 1px 时系数应极小，杜绝遮罩瞬间弹出
        val at1px = RoundChoiceListMath.scrollFadeFactor(1, 40)
        assertTrue("1px 处系数应小于 0.01，实际=$at1px", at1px > 0f && at1px < 0.01f)

        val mid = RoundChoiceListMath.scrollFadeFactor(20, 40)
        assertEquals(0.5f, mid, 0.001f)

        assertEquals(1f, RoundChoiceListMath.scrollFadeFactor(40, 40), 0.0001f)
        assertEquals(1f, RoundChoiceListMath.scrollFadeFactor(120, 40), 0.0001f)

        var prev = -1f
        for (d in 0..40) {
            val cur = RoundChoiceListMath.scrollFadeFactor(d, 40)
            assertTrue("缓入曲线应单调不减 d=$d", cur >= prev)
            prev = cur
        }
    }
}
