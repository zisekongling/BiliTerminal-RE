package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** 只是背景；下面的宿主按钮继续提供键盘焦点和原生无障碍节点。 */
internal class MenuFanBlades(context: Context, private val fill: Int, private val accent: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bounds = RectF()
    var band: MenuFanBand? = null
        set(value) { if (value != field) { field = value; invalidate() } }
    var highlight: Int? = null
        set(value) { if (value != field) { field = value; invalidate() } }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val g = band ?: return
        if (!g.valid) return
        val r = (g.inner + g.outer) / 2f
        bounds.set(g.cx - r, g.cy - r, g.cx + r, g.cy + r)
        paint.strokeWidth = g.outer - g.inner
        for (i in 0 until g.count) {
            if (!g.occupied(i)) continue
            paint.color = if (i == highlight) accent else fill
            canvas.drawArc(bounds, -90f + (i - 0.5f) * g.step + g.gap / 2,
                g.step - g.gap, false, paint)
        }
    }
}
