package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FisheyeGeometryTest {
    private val circle = ScreenProfile(466,466,0,ScreenProfile.Shape.CIRCLE)

    @Test fun unreportedRoundModeAcceptsMinorDisplayDifferencesOnly() {
        assertEquals(ScreenProfile.Shape.CIRCLE, FisheyeGeometry.fallbackShape(466,466,false))
        assertEquals(ScreenProfile.Shape.ELLIPSE, FisheyeGeometry.fallbackShape(460,466,false))
        assertNull(FisheyeGeometry.fallbackShape(390,466,false))
        assertNull(FisheyeGeometry.fallbackShape(0,0,true))
        assertEquals(ScreenProfile.Shape.ELLIPSE, FisheyeGeometry.fallbackShape(390,466,true))
    }

    @Test fun symmetricFullSizeCentreAndGradualFade() {
        assertEquals(1f, FisheyeGeometry.scale(0f), 0f)
        assertEquals(1f, FisheyeGeometry.opacity(.8f), 0f)
        assertEquals(0f, FisheyeGeometry.opacity(1.4f), 0f)
        assertEquals(FisheyeGeometry.distance(10,60,233f,466),
            FisheyeGeometry.distance(396,60,233f,466), 0f)
    }

    @Test fun differentRowHeightsPreserveGapsWhileCrossingCentre() {
        for (scroll in 0..300) {
            val tops = intArrayOf(100-scroll, 185-scroll, 312-scroll, 393-scroll)
            val heights = intArrayOf(80,122,76,100)
            val scales = tops.mapIndexed { i,y ->
                FisheyeGeometry.scale(FisheyeGeometry.distance(y,heights[i],233f,466))
            }
            var shift = tops.indices.map {
                FisheyeGeometry.lossAboveCenter(tops[it], heights[it], 233f, scales[it])
            }.sum()
            var bottom = 0f
            for (i in tops.indices) {
                val h = heights[i]
                val loss = h * (1f - scales[i])
                val translation = shift - loss * .5f
                val top = tops[i] + translation + loss * .5f
                if (i > 0) assertEquals(5f, top - bottom, .001f)
                if (233 in tops[i]..tops[i]+h)
                    assertEquals(233f, top + (233 - tops[i]) * scales[i], .001f)
                bottom = top + h * scales[i]
                shift -= loss
            }
        }
    }

    @Test fun longRowsAndLargeTypeHaveStableReadingLayout() {
        assertTrue(FisheyeGeometry.stableReading(980,466,1f))
        assertTrue(FisheyeGeometry.stableReading(35,466,1.4f))
        assertFalse(FisheyeGeometry.stableReading(80,466,1f))
    }

    @Test fun noRunwayForContentSizedOrExternallyScrollingLists() {
        assertFalse(FisheyeGeometry.boundedViewport(true, false))
        assertFalse(FisheyeGeometry.boundedViewport(false, true))
        assertFalse(FisheyeGeometry.boundedViewport(true, true))
        assertTrue(FisheyeGeometry.boundedViewport(false, false))
    }

    @Test fun proportionalCoverDoesNotOscillateBetweenFullAndStableWidth() {
        val full = 466
        val narrow = 330
        var stable = false
        val widths = mutableListOf<Int>()
        repeat(10) {
            val width = if (stable) narrow else full
            widths += width
            stable = FisheyeGeometry.stableReading(width*9/16, 466, 1f, stable)
        }
        // 第一次测量晋升到可读宽度；之后即使高度跌破阈值，不会退回全宽。
        assertEquals(listOf(full) + List(9) { narrow }, widths)
        assertTrue(stable)
    }

    @Test fun boundRowGrowthCanPromoteAndRecycledRowsStartWithoutOldHeight() {
        var stable = FisheyeGeometry.stableReading(80, 466, 1f)
        assertFalse(stable)
        stable = FisheyeGeometry.stableReading(250, 466, 1f, stable)
        assertTrue(stable)
        assertTrue(FisheyeGeometry.stableReading(190, 466, 1f, stable))
        // 回收后新行尚未测量：旧行遗留的 250px 不能误判。
        stable = FisheyeGeometry.stableReading(250, 466, 1f, alreadyStable=false, freshMeasure=false)
        assertFalse(stable)
        stable = FisheyeGeometry.stableReading(55, 466, 1f, stable, freshMeasure=true)
        assertFalse(stable)
        assertTrue(FisheyeGeometry.stableReading(0, 466, 1.4f, false, false))
    }

    @Test fun onlyCircleAndEllipseOptIn() {
        assertFalse(FisheyeGeometry.round(null))
        for (shape in ScreenProfile.Shape.values()) {
            assertEquals(shape == ScreenProfile.Shape.CIRCLE || shape == ScreenProfile.Shape.ELLIPSE,
                FisheyeGeometry.round(circle.copy(shape=shape)))
        }
    }

    @Test fun edgePreviewShrinksContinuouslyAndNeverBecomesAMiniature() {
        for (h in listOf(48, 108, 130)) {
            var last = 1f
            for (y in (466-h)/2..466) {
                val s = FisheyeGeometry.scale(FisheyeGeometry.distance(y,h,233f,466))
                assertTrue(s in .8f..last)
                assertTrue(last - s < .01f)
                last = s
            }
            assertEquals(.8f, last, 0f)
        }
    }

    @Test fun headerConsumesFirstInsetAndLastRowCanStillReachCentre() {
        val center = 233
        val start = 110; val end = 397; val h=51
        assertEquals(0, FisheyeGeometry.firstInset(circle, start))
        assertEquals(93, FisheyeGeometry.firstInset(circle, 0))
        assertEquals(13, FisheyeGeometry.firstInset(circle, 80))
        assertTrue(abs(end - FisheyeGeometry.runway(end-center,h)-h/2 - center) <= 1)
        assertEquals(0,FisheyeGeometry.runway(100,400))
    }
}
