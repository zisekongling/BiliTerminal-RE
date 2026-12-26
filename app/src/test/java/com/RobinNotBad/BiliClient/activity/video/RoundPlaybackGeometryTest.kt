package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.ui.shortvideo.ShortVideoLayoutSpec as Spec
import kotlin.math.hypot
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundPlaybackGeometryTest {
    private val sizes = listOf(320, 390, 454, 466, 480)

    private fun checkBox(diameter: Float, x: Float, y: Float, w: Float, h: Float, tolerance: Float = 0f) {
        val radius = diameter / 2
        for (cx in listOf(x - w / 2, x + w / 2)) for (cy in listOf(y - h / 2, y + h / 2)) {
            assertTrue("D=$diameter corner=($cx,$cy)", hypot(cx - radius, cy - radius) <= radius + tolerance)
        }
    }

    @Test fun fittedVideoCornersAllowOnlyPixelRounding() {
        for (size in sizes) for (ratio in listOf(16f / 9, 9f / 16, 1f, 4f / 3, 2.39f)) {
            val (w, h) = requireNotNull(ShortVideoLayoutMath.fitRound(ratio, size, size, size))
            checkBox(size.toFloat(), size / 2f, size / 2f, w.toFloat(), h.toFloat(), .5f)
        }
    }

    @Test fun topActionsAndTextStayInsideDial() {
        for (size in sizes) {
            val d = size / (if (size == 320) 1.5f else 2f)
            val m = Spec.Metrics(d, d, true)
            for (right in listOf(true, false)) {
                val (x, y) = Spec.roundTopPoint(m, right)
                checkBox(d, x, y, 24f, 24f)
            }
            for (scale in listOf(1f, 1.3f)) {
                checkBox(d, d / 2, Spec.roundTitleCenterY(m), Spec.roundTitleMaxWidth(m), Spec.roundTitleTextSize(m) * scale)
                checkBox(d, d / 2, Spec.roundViewsCenterY(m), Spec.roundViewsMaxWidth(m), Spec.roundViewsTextSize(m) * scale)
            }
        }
    }
}
