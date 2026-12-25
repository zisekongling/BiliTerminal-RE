package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FisheyeGeometryTest {
    private val circle = ScreenProfile(466,466,0,ScreenProfile.Shape.CIRCLE)

    @Test fun centreUsesDiameterRatherThanInscribedSquare() {
        val s = FisheyeGeometry.scale(circle, 8, 209, 450, 48)
        assertEquals(1f,s,0f)
        val widths = listOf(209,270,310,350,390).map { 450*FisheyeGeometry.scale(circle,8,it,450,48) }
        assertTrue(widths.zipWithNext().all { (a,b) -> a > b })
        assertTrue(widths.first() > circle.w*.95)
        assertEquals(450*.8f, widths.last(), .01f)
    }

    @Test fun fittedScaleKeepsAllCornersInsideBeforeEdgePreview() {
        val p = ScreenProfile(512, 580, 0, ScreenProfile.Shape.ELLIPSE, 30, 24, 12, 40)
        for (x in listOf(35, 52, 86)) for (h in listOf(30, 54, 82, 124)) {
            val w = 438 - x
            for (y in 35..430 step 5) {
                val s = FisheyeGeometry.fittedScale(p,x,y,w,h)
                assertTrue(s > 0 && s <= 1)
                val cx = x+w*.5; val cy=y+h*.5
                for (i in listOf(-1,1)) for (j in listOf(-1,1)) {
                    val nx=2*((cx+i*w*s*.5)-p.left)/p.w-1
                    val ny=2*((cy+j*h*s*.5)-p.top)/p.h-1
                    assertTrue(nx*nx+ny*ny <= 1.000001)
                }
            }
        }
    }

    @Test fun upperAndLowerArcAreSymmetricAndTinyRowsRemainFinite() {
        assertEquals(FisheyeGeometry.scale(circle,6,60,454,50),
            FisheyeGeometry.scale(circle,6,356,454,50),1e-6f)
        assertTrue(FisheyeGeometry.scale(circle,30,-90,390,60).isFinite())
        assertEquals(1f,FisheyeGeometry.scale(circle,0,0,0,0),0f)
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
                val s = FisheyeGeometry.scale(circle, 8, y, 450, h)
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
