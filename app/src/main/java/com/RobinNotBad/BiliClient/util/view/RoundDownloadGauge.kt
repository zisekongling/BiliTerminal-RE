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

/**
 * 圆屏下载总进度：贴着表盘下沿的弧形进度条（反馈 #377）。
 *
 * 只画两道弧——底色轨道弧、已下载进度弧，弧上不加任何装饰：用户 26.12.03 看过第一版后要求
 * 「去掉圆球和竖线，仅保留进度条」，原先弧内侧那圈刻度线和末端那颗白色圆点就都删了。
 *
 * 走条口径与普通进度条一致：[progress] 0~1 线性换算成扫角，0 时只有轨道、1 时铺满整段弧；
 * 方向也一致——**从弧的左端起涨、往右推进**（用户 26.12.03 看真机时指出原先画反了）。
 *
 * 几何全部交给 [RoundGaugeGeometry]，这里只管取色和落笔。
 *
 * 用法：底栏里 `addView` 一个实例，高度取 [RoundGaugeGeometry.viewHeightPx]；之后每次刷新只改
 * [progress]，视图自己 invalidate，不碰线程。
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

        canvas.drawArc(
            arcRect,
            RoundGaugeGeometry.START_ANGLE,
            RoundGaugeGeometry.SWEEP_ANGLE,
            false,
            trackPaint
        )
        // 扫角直接由进度换算，跟普通进度条一样是线性的：progress=1 时铺满整段弧。
        // 起点固定在左端（END_ANGLE）、扫角取负，于是进度是从左边往右涨的；若从 START_ANGLE
        // 正着画，填出来的那头会停在右端，看起来就是「走反了」。
        val sweep = RoundGaugeGeometry.progressSweepDeg(progress)
        if (sweep > 0f) {
            canvas.drawArc(arcRect, RoundGaugeGeometry.END_ANGLE, -sweep, false, progressPaint)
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
