package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.junit.Assert.*
import org.junit.Test

class NoticeShakeTest {
    @Test fun requiresTwoSeparatePulses() {
        val d = NoticeShake()
        for (t in 0L..300L step 50) assertFalse(d.sample(t, 25f, 0f, 0f))
        assertFalse(d.sample(330, 0f, 9.81f, 0f))
        assertTrue(d.sample(440, -26f, 0f, 0f))
        assertFalse(d.sample(460, 26f, 0f, 0f))
    }
    @Test fun normalWristMovementAndSpacedPulsesDoNotDismiss() {
        val d = NoticeShake()
        for (i in 0L..3) {
            assertFalse(d.sample(i * 1200, 0f, 25f, 0f))
            assertFalse(d.sample(i * 1200 + 120, 9.8f, 0f, 0f))
            assertFalse(d.sample(i * 1200 + 200, 0f, 15f, 1f))
        }
    }
    @Test fun ignoresNonfiniteSamplesAndRapidBounces() {
        val d = NoticeShake()
        assertFalse(d.sample(0, Float.NaN, 9f, 0f))
        assertFalse(d.sample(10, 25f, 0f, 0f))
        assertFalse(d.sample(25, 9f, 0f, 0f))
        assertFalse(d.sample(80, 26f, 0f, 0f))
        assertFalse(d.sample(150, 26f, 0f, 0f))
    }
}
