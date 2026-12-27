package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class RotaryFractionTest {
    @Test fun slowStepsAccumulateInBothDirections() {
        for (sign in listOf(1, -1)) {
            val input = RotaryFraction()
            assertEquals(sign * 3, (1..10).sumOf { input.take(sign * .3f, 1f, it.toLong()) })
        }
    }

    @Test fun directionScalePauseAndTargetChangesDiscardRemainder() {
        val input = RotaryFraction()
        assertEquals(0, input.take(.4f, 1f, 0))
        assertEquals(-1, input.take(-.6f, 1f, 1))
        assertEquals(-1, input.take(-.3f, 2f, 2))
        assertEquals(-1, input.take(-.3f, 2f, 400))
        input.reset()
        assertEquals(-1, input.take(-.3f, 2f, 401))
        assertEquals(0, input.take(Float.NaN, 2f, 402))
        assertEquals(-1, input.take(-.3f, 2f, 403))
    }
}
