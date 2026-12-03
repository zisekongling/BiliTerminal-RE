package com.RobinNotBad.BiliClient.util.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.cos
import kotlin.math.sin

/**
 * 圆屏下载总进度：贴着表盘下沿的弧形进度条（反馈 #377 第二轮，参照用户给的图）。
 *
 * 画三样东西：弧内侧一圈小刻度、底弧（底色轨道 + 已下载部分）、末端一个白色圆点滑块。
 * 几何全部交给 [RoundGaugeGeometry]，这里只管取色和落笔。
 *
 * 用法：底栏里 `addView` 一个实例，高度取 [RoundGaugeGeometry.viewHeightPx]（等于表盘直径），
 * 之后每次刷新只改 [progress]（0~1）。视图自己 invalidate，不碰线程。
 */
class RoundDownloadGauge @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** 总进度（0~1）：越界自动夹紧；值不变时也会重画一次，代价可以忽略。 */
    var progress: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    private val accentColor = resolveAccentColor(context)
    private val strokePx = dp(3.5f)
    private val tickOuterPx = strokePx / 2f + dp(2.5f)
    private val tickInnerPx = tickOuterPx + dp(4f)
    private val knobRadiusPx = dp(5.5f)

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokePx
        color = accentColor
        alpha = 56
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokePx
        color = accentColor
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(1f)
        color = accentColor
        alpha = 110
    }

    private val knobFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val knobStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        color = accentColor
    }

    private val arcRect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val radius = RoundGaugeGeometry.arcRadiusPx(w, h)
        if (radius <= 0f) return

        val cx = RoundGaugeGeometry.centerXPx(w)
        val cy = RoundGaugeGeometry.centerYPx(h, radius)
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        drawTicks(canvas, cx, cy, radius)
        canvas.drawArc(arcRect, RoundGaugeGeometry.START_ANGLE, RoundGaugeGeometry.SWEEP_ANGLE, false, trackPaint)
        val sweep = RoundGaugeGeometry.SWEEP_ANGLE * progress
        if (sweep > 0f) {
            canvas.drawArc(arcRect, RoundGaugeGeometry.START_ANGLE, sweep, false, progressPaint)
        }

        val knobAngle = RoundGaugeGeometry.angleAt(progress)
        val knobX = RoundGaugeGeometry.knobXPx(w, radius, knobAngle)
        val knobY = RoundGaugeGeometry.knobYPx(h, radius, knobAngle)
        canvas.drawCircle(knobX, knobY, knobRadiusPx, knobFillPaint)
        canvas.drawCircle(knobX, knobY, knobRadiusPx, knobStrokePaint)
    }

    /** 弧内侧的一圈小刻度：从起始角到终点每 [RoundGaugeGeometry.TICK_STEP_DEG] 度一根。 */
    private fun drawTicks(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        var angle = RoundGaugeGeometry.START_ANGLE
        val end = RoundGaugeGeometry.START_ANGLE + RoundGaugeGeometry.SWEEP_ANGLE
        while (angle <= end + 0.01f) {
            val rad = Math.toRadians(angle.toDouble())
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            canvas.drawLine(
                cx + (radius - tickOuterPx) * c,
                cy + (radius - tickOuterPx) * s,
                cx + (radius - tickInnerPx) * c,
                cy + (radius - tickInnerPx) * s,
                tickPaint
            )
            angle += RoundGaugeGeometry.TICK_STEP_DEG
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private companion object {
        /** 跟随主题强调色（与 App 其它进度条同源）；主题里没定义时退回白色。 */
        fun resolveAccentColor(context: Context): Int {
            val value = TypedValue()
            val resolved = context.theme.resolveAttribute(android.R.attr.colorAccent, value, true)
            if (!resolved) return Color.WHITE
            return if (value.resourceId != 0) ContextCompat.getColor(context, value.resourceId) else value.data
        }
    }
}
