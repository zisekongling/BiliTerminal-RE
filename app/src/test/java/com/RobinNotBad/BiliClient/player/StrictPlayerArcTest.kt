package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.view.RoundInsets
import com.RobinNotBad.BiliClient.util.view.ScreenProfile
import org.junit.Assert.*
import org.junit.Test

class StrictPlayerArcTest {
    private val zero = RoundInsets.PaddingPercents(0, 0, 0)
    private val circle = ScreenProfile(466, 466, 0, ScreenProfile.Shape.CIRCLE)

    @Test fun onlyStrictNativeRoundWithCompatibleWindow() {
        fun choose(strict: Boolean = true, native: Boolean = true, rotated: Boolean = false,
                   p: ScreenProfile? = circle, enabled: Boolean = true, systemRound: Boolean = false,
                   explicit: Boolean? = null) =
            StrictPlayerArc.choose(strict, native, rotated, p, enabled, explicit, { systemRound }, 466, 466, zero)
        assertNull(choose(strict = false))
        assertNull(choose(native = false))
        assertNull(choose(rotated = true))
        assertNull(choose(enabled = false))
        assertNull(choose(p = circle.copy(shape = ScreenProfile.Shape.ROUNDED), systemRound = true))
        assertNull(choose(p = circle.copy(shape = ScreenProfile.Shape.RECT), systemRound = true))
        assertNull(choose(p = null))
        assertNotNull(choose(p = null, systemRound = true))
        assertNotNull(choose(p = null, explicit = true))
        assertNotNull(choose())
    }

    @Test fun explicitRoundOffWinsOverCalibratedAndSystemRound() {
        for (p in listOf(circle, circle.copy(shape = ScreenProfile.Shape.ELLIPSE), null)) {
            // 真圆屏报告为 true，或存在旧校准，也不能覆盖布局开关。
            assertNull(StrictPlayerArc.choose(true, true, false, p, true, false,
                { true }, 466, 466, zero))
            assertNotNull(StrictPlayerArc.choose(true, true, false, p, true, null,
                { true }, 466, 466, zero))
            assertNull(StrictPlayerArc.choose(true, true, false, p, true, false,
                { error("显式关闭不应继续探测圆屏") }, 466, 466, zero))
        }
    }

    @Test fun fullTargetsStayOnGlassThroughScrolling() {
        for (p in listOf(circle, ScreenProfile(378, 496, 0, ScreenProfile.Shape.ELLIPSE),
            ScreenProfile(378, 496, 0, ScreenProfile.Shape.ELLIPSE, 31, 19, 7, 27))) {
            for (cell in listOf(42, 60, 72)) {
                val arc = StrictPlayerArc(p, p.horizontalFloor(zero))
                val rise = arc.rise(cell)
                val bottom = p.height - p.bottom
                val span = arc.viewport(rise, bottom - rise - cell, bottom, 0, p.width)
                assertTrue(span.count() >= 3 * cell)
                var previous = Int.MAX_VALUE
                for (x in span.first..(span.last + 1 - cell)) {
                    val d = arc.lift(x, x + cell, bottom)
                    assertTrue(d <= rise)
                    val box = p.band(bottom - d - cell, bottom - d)
                    assertTrue("离开左边界：$x $p", x >= box.left)
                    assertTrue("离开右边界：$x $p", x + cell <= p.width - box.right)
                    if (x + cell <= p.left + p.w / 2) assertTrue(d <= previous)
                    previous = d
                }
                assertTrue(arc.lift(span.first, span.first + cell, bottom) > arc.lift(p.left + p.w / 2 - cell / 2,
                    p.left + p.w / 2 - cell / 2 + cell, bottom))
            }
        }
    }

    @Test fun insetWindowUsesWiderChordInsteadOfDoubleShrinking() {
        val arc = StrictPlayerArc(circle, circle.horizontalFloor(zero))
        val bottom = 398
        val rise = arc.rise(64)
        val span = arc.viewport(rise, bottom - rise - 64, bottom, 0, 466)
        assertTrue(span.count() > 330) // 比整页内接方框更宽
        for (x in span.first..(span.last + 1 - 64)) {
            val d = arc.lift(x, x + 64, bottom)
            val band = circle.band(bottom - d - 64, bottom - d)
            assertTrue(x >= band.left && x + 64 <= 466 - band.right)
        }
    }

    @Test fun explicitPaddingAndOffsetViewportAreNotAddedTwice() {
        val arc = StrictPlayerArc(circle, ScreenProfile.Horizontal(77, 96))
        val span = arc.viewport(76, 326, 466, 85, 420)
        assertEquals(85, span.first)
        assertEquals(466 - 96, span.last + 1)
    }
}
