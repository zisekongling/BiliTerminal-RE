package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.*
import org.junit.Test

class ReadingBandTest {
    private val circle = ScreenProfile(466, 466, 0, ScreenProfile.Shape.CIRCLE)
    private val zero = RoundInsets.PaddingPercents(0, 0, 0)
    private fun calc(p: ScreenProfile = circle, t: Int, b: Int, vt: Int = 110, vb: Int = 397,
                     x: Int = 0, end: Int = 466, pad: RoundInsets.PaddingPercents = zero) =
        ReadingBand.local(p, p.safe(pad), p.horizontalFloor(pad), vt, vb, t, b, x, end)

    @Test fun roundReadingDoesNotReuseRetiredAsymmetricBounds() {
        val stale = ScreenProfile(466,466,0,ScreenProfile.Shape.ROUNDED,left=23,right=12,radii=listOf(23,12,4,8))
        assertEquals(circle, ReadingBand.physicalContour(stale))
        assertEquals(ScreenProfile.Shape.ELLIPSE, ReadingBand.physicalContour(ScreenProfile(378,496,1))?.shape)
        assertNull(ReadingBand.physicalContour(ScreenProfile(0,0,0)))
    }

    @Test fun longDocumentUsesViewportNotTotalHeightOrScrollOffset() {
        val broken = circle.band(110, 770)
        assertEquals(0, 466 - broken.left - broken.right)
        val expected = circle.band(110, 397)
        for (y in listOf(110, 0, -1200)) {
            val fixed = calc(t = y, b = y + 2500)!!
            assertEquals(expected.left, fixed.left)
            assertEquals(expected.right, fixed.right)
            assertTrue(466 - fixed.left - fixed.right > 300)
        }
    }

    @Test fun stationaryViewportAndMovingRowsUseDifferentBands() {
        val middle = calc(t=200, b=240)!!
        val nearBottom = calc(t=370, b=700)!!
        assertEquals(460, 466 - middle.left - middle.right)
        assertTrue(middle.left < nearBottom.left)
        assertEquals(circle.band(370,397).left, nearBottom.left)
        assertNull(calc(t=500,b=700))
        assertNull(calc(t=-100,b=0))
    }

    @Test fun stableSafeCornersWhenViewportTouchesTangents() {
        val fixed = calc(t=-200, b=700, vt=0, vb=466)!!
        val safe = circle.safe(zero)
        assertEquals(safe.left, fixed.left)
        assertEquals(safe.right, fixed.right)
        assertNull(calc(t=0,b=2,vt=0,vb=2))
    }

    @Test fun nestedAndOffsetHostsDoNotDoubleInset() {
        val original=calc(t=370,b=397)!!
        assertEquals(ScreenProfile.Horizontal(original.left - 13, original.right - 19),
            calc(t=370,b=397,x=13,end=447))
        assertEquals(ScreenProfile.Horizontal(0,0),calc(t=200,b=240,x=50,end=400))
        assertNull(calc(t=370,b=397,x=5,end=15))
    }

    @Test fun asymmetricEllipseAndPercentageFloorUsePhysicalCoordinates() {
        val p=ScreenProfile(466,520,0,ScreenProfile.Shape.ELLIPSE,25,8,41,25)
        val pad=RoundInsets.PaddingPercents(15,0,0)
        val atCenter=calc(p,235,250,100,400,36,440,pad)!!
        val floor=p.horizontalFloor(pad)
        assertEquals(floor.left-36, atCenter.left)
        assertEquals(440-(466-floor.right), atCenter.right)
    }
}
