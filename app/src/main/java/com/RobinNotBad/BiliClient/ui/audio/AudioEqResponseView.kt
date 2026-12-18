package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.TypedValue
import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.audio.AudioEqCurvePlot
import com.RobinNotBad.BiliClient.player.audio.AudioEqLayout
import kotlin.math.roundToInt

/** 手表用静态增益图；不采集音频、不需要录音权限，不冒充实时频谱。 */
internal class AudioEqResponseView(
    context: Context, private val layoutSpec: AudioEqLayout,
    private val accent: Int, private val ink: Int,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trace = Path()
    private val plot = AudioEqCurvePlot(layoutSpec)
    private var points = emptyList<AudioEqCurvePlot.Point>()
    private val topLabel = context.getString(R.string.audio_eq_axis_db, layoutSpec.highMb / 100.0)
    private val tickSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
    private val bottomLabel = context.getString(R.string.audio_eq_axis_db, layoutSpec.lowMb / 100.0)
    private val leftLabel = context.getString(R.string.audio_eq_axis_hz, layoutSpec.frequenciesHz.minOrNull())
    private val rightLabel = context.getString(R.string.audio_eq_axis_hz, layoutSpec.frequenciesHz.maxOrNull())

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    fun setBands(levels: List<Int>) {
        points = plot.points(levels)
        if (points.isNotEmpty()) {
            contentDescription = context.getString(R.string.audio_eq_chart_description, points.size,
                levels.minOrNull()!! / 100.0, levels.maxOrNull()!! / 100.0)
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((148 * density).roundToInt(), widthMeasureSpec),
            resolveSize((88 * density).roundToInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty()) return
        paint.style = Paint.Style.FILL
        paint.color = ink
        paint.textSize = tickSize
        val pad = 4 * density
        val h = paint.descent() - paint.ascent()
        val left = maxOf(paint.measureText(topLabel), paint.measureText(bottomLabel)) + 2 * pad
        val right = width - pad
        val top = pad + h / 2
        val bottom = height - h * 1.5f - pad
        if (right <= left || bottom <= top) return
        fun y(value: Float) = top + value * (bottom - top)
        fun x(value: Float) = left + value * (right - left)
        val baseline = (paint.ascent() + paint.descent()) / 2
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(topLabel, 0f, top - baseline, paint)
        canvas.drawText(bottomLabel, 0f, bottom - baseline, paint)
        canvas.drawText(leftLabel, left, height - pad, paint)
        if (points.size > 1 && right - left > paint.measureText(leftLabel) + paint.measureText(rightLabel) + pad) {
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(rightLabel, right, height - pad, paint)
        }
        paint.alpha = 95
        paint.strokeWidth = density
        canvas.drawLine(left, y(plot.y(0)), right, y(plot.y(0)), paint)

        paint.color = accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        trace.rewind()
        points.forEachIndexed { i, p ->
            if (i == 0) trace.moveTo(x(p.x), y(p.y)) else trace.lineTo(x(p.x), y(p.y))
        }
        canvas.drawPath(trace, paint)
        paint.style = Paint.Style.FILL
        points.forEach { canvas.drawCircle(x(it.x), y(it.y), 2.5f * density, paint) }
    }
}
