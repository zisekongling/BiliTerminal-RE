package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.view.ScreenProfile.Shape
import org.junit.Assert.*
import org.junit.Test

class ScreenProfileTest {
    private val zero = RoundInsets.PaddingPercents(0, 0, 0)

    @Test fun rectangleAndLegacyPadding() {
        val p = ScreenProfile(640, 160, 0, left = 11, right = 23, bottom = 6)
        assertEquals(RoundInsets.Insets(11, 0, 23, 6), p.safe(zero))
        assertEquals(RoundInsets.Insets(32, 16, 32, 6), p.safe(RoundInsets.PaddingPercents(5, 10, 0)))
    }

    @Test fun independentCornersAndRotation() {
        val p = ScreenProfile(390, 450, 0, Shape.ROUNDED, 2, 4, 6, 8, listOf(40, 30, 0, 10))
        assertEquals(RoundInsets.Insets(42, 4, 36, 8), p.band(4, 8))
        val rotated = p.atRotation(1)
        assertEquals(ScreenProfile(450, 390, 1, Shape.ROUNDED, 4, 6, 8, 2,
            listOf(30, 0, 10, 40)), rotated)
        assertEquals(p, rotated.atRotation(0))
        assertEquals(p, ScreenProfile.decode(p.encode()))
    }

    @Test fun circleAndEllipseContainWholeBand() {
        val p = ScreenProfile(466, 466, 0, Shape.CIRCLE, 6, 3, 6, 9)
        assertEquals(RoundInsets.Insets(6, 230, 6, 236), p.band(230, 236))
        for (profile in listOf(p, ScreenProfile(378, 496, 0, Shape.ELLIPSE))) {
            val box = profile.safe(zero)
            val x = 1.0 - 2.0 * (box.left - profile.left) / profile.w
            val y = 1.0 - 2.0 * (box.top - profile.top) / profile.h
            assertTrue(x * x + y * y <= 1.0000001)
            assertTrue(x > .68 && y > .68)
        }
    }

    @Test fun malformedOrUnsafeProfilesAreIgnored() {
        val p = ScreenProfile(320, 320, 0)
        assertEquals(p, ScreenProfile.decode(p.encode()))
        for (bad in listOf("", "1,2,3", p.copy(rotation = -1).encode(),
            p.copy(left = 97).encode(), p.copy(right = -1).encode(),
            p.copy(shape = Shape.CIRCLE, top = 1).encode(),
            p.copy(radii = listOf(0, 161, 0, 0)).encode())) {
            assertNull(ScreenProfile.decode(bad))
        }
    }
}
