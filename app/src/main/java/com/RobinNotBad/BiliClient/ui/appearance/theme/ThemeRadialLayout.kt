package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import kotlin.math.hypot

/** Shared by card, page/menu and player renderers; no screen pixels, button IDs or theme IDs baked in. */
internal class ThemeRadialLayout(context: Context, private val node: LayoutNode) : FrameLayout(context) {
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = (right - left - paddingLeft - paddingRight).coerceAtLeast(0)
        val height = (bottom - top - paddingTop - paddingBottom).coerceAtLeast(0)
        var largest = 0.0
        var visible = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility != View.GONE) {
                largest = maxOf(largest, hypot(v.measuredWidth.toDouble(), v.measuredHeight.toDouble()))
                visible++
            }
        }
        var index = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == View.GONE) continue
            val (x, y) = RadialGeometry.center(index++, visible, width, height, largest,
                node.radialRadius, node.radialStart, node.radialSweep)
            val l = paddingLeft + x - v.measuredWidth / 2
            val t = paddingTop + y - v.measuredHeight / 2
            v.layout(l, t, l + v.measuredWidth, t + v.measuredHeight)
        }
    }
}
