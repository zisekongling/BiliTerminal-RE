package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.view.RoundSnackbarGeometry.Frame
import com.RobinNotBad.BiliClient.util.view.RoundSnackbarGeometry.Margins
import org.junit.Assert.*
import org.junit.Test

class RoundSnackbarGeometryTest {
    @Test fun fullScreenSafeCornersForCommonWatchSizes() {
        for (d in listOf(240, 300, 320, 436, 450, 466, 467)) {
            val m = RoundSnackbarGeometry.margins(d, d, Frame(0, 0, d, d))!!
            assertTrue(m.left > 0 && m.bottom > 0)
            assertEquals(m.left, m.right)
            assertEquals(m.top, m.bottom)
            for (x in listOf(m.left, d - m.right)) for (y in listOf(m.top, d - m.bottom)) {
                val dx = x - d / 2.0
                val dy = y - d / 2.0
                assertTrue("$d: ($x,$y)", dx * dx + dy * dy <= d.toDouble() * d / 4)
            }
        }
    }

    @Test fun feedbackSizeHasUsableBottomBand() {
        assertEquals(Margins(74, 74, 74, 74),
            RoundSnackbarGeometry.margins(466, 466, Frame(0, 0, 466, 466)))
    }

    @Test fun offsetWindowOnlyAddsMissingMargin() {
        val m = RoundSnackbarGeometry.margins(466, 466, Frame(50, 80, 390, 390))
        assertEquals(Margins(24, 0, 0, 0), m)
    }

    @Test fun alreadyInsetWindowDoesNotShrinkTwice() {
        assertEquals(Margins(0, 0, 0, 0),
            RoundSnackbarGeometry.margins(466, 466, Frame(90, 100, 370, 380)))
    }

    @Test fun rectangleUsesPhysicalShortEdgeAndCenter() {
        val m = RoundSnackbarGeometry.margins(378, 496, Frame(0, 0, 378, 496))!!
        assertEquals(m.left, m.right)
        assertEquals(m.top, m.bottom)
        assertEquals(378 - m.left - m.right, 496 - m.top - m.bottom)
    }

    @Test fun missingSizeAndNoIntersectionAreNotApplied() {
        assertNull(RoundSnackbarGeometry.margins(0, 0, Frame(0, 0, 466, 466)))
        assertNull(RoundSnackbarGeometry.margins(466, 466, Frame(0, 0, 0, 0)))
        assertNull(RoundSnackbarGeometry.margins(466, 466, Frame(0, 0, 50, 50)))
    }
}
