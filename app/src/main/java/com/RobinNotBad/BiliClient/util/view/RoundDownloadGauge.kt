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
import com.RobinNotBad.BiliClient.util.ToolsUtil

/**
 * 圆屏下载总进度：紧贴物理表盘下沿的 112° 同心弧形进度条（反馈 #377，26.12.29 重绘）。
 *
 * 绘制口径参考 `RoundChoiceListOverlay.ArcScrollbarOverlayView`：
 * - 以窗口 `rootView`（decorView）短边 `min(w, h)` 为直径、窗口正中为圆心，
 *   确保与右侧弧形滚动条及物理圆表表圈严格同心；
 * - 描边宽 [RoundGaugeGeometry.STROKE_DP]（3dp），外缘距表盘边缘 [RoundGaugeGeometry.INSET_DP]（3dp），
 *   圆头描边；
 * - 只画底色轨道弧与已下载进度弧（无刻度、无圆点），保留主题强调色 `colorAccent`；
 * - 扫角 112°（34°~146°），进度从左端 146° 起逆时针向右推进（线性）。
 */
class RoundDownloadGauge @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** 总进度（0~1）：越界自动夹紧。 */
    var progress: Float = 0f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (field == clamped) return
            field = clamped
            invalidate()
        }

    private val accentColor = resolveAccentColor(context)
    private val strokePx = ToolsUtil.dp2px(RoundGaugeGeometry.STROKE_DP).toFloat()
    private val insetPx = ToolsUtil.dp2px(RoundGaugeGeometry.INSET_DP).toFloat()
    private val edgeInsetPx = RoundGaugeGeometry.edgeInsetPx(insetPx, strokePx)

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
    private val winLoc = IntArray(2)
    private val rootLoc = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val root = rootView
        val hasRoot = root != null && root.width > 0 && root.height > 0
        val refW = (if (hasRoot) root!!.width else w).toFloat()
        val refH = (if (hasRoot) root!!.height else h).toFloat()
        val diameter = minOf(refW, refH)
        val radius = RoundGaugeGeometry.arcRadiusPx(diameter, edgeInsetPx)
        if (radius <= 0f) return

        val cx: Float
        val cy: Float
        if (hasRoot) {
            getLocationInWindow(winLoc)
            root!!.getLocationInWindow(rootLoc)
            cx = RoundGaugeGeometry.centerXPx(refW) - (winLoc[0] - rootLoc[0])
            cy = RoundGaugeGeometry.centerYPx(refH) - (winLoc[1] - rootLoc[1])
        } else {
            cx = w * 0.5f
            cy = h - diameter * 0.5f
        }
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.drawArc(
            arcRect,
            RoundGaugeGeometry.START_ANGLE,
            RoundGaugeGeometry.SWEEP_ANGLE,
            false,
            trackPaint
        )
        // 起点固定在左端（END_ANGLE）、扫角取负，与普通进度条一致从左向右涨。
        val sweep = RoundGaugeGeometry.progressSweepDeg(progress)
        if (sweep > 0f) {
            canvas.drawArc(arcRect, RoundGaugeGeometry.END_ANGLE, -sweep, false, progressPaint)
        }
    }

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
