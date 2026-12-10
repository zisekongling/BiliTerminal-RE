package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.RobinNotBad.BiliClient.player.audio.AudioUiSpec
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 圆屏听歌页专用的「贴表圈底部弧形进度条」。
 *
 * 几何与触控换算完全走纯函数 [AudioUiSpec]（215° → 325° 经过正下方 270°）：
 * - 不占用顶部表冠/时间区域，也不与左右翻页手势打架；
 * - 只有手指真正落在弧形触控带内才接管并禁止父级 ViewPager 拦截，其余空白区域照常横滑切屏；
 * - 拖动时弧线变粗并亮起拖动圆点，松手才触发真正 seek。
 */
class AudioArcProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var progressFraction = 0f
    private var bufferFraction = 0f
    private var dragging = false

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f
    private var touchBandPx = 0f
    private var strokeNormalPx = 0f
    private var strokeDragPx = 0f
    private var thumbRadiusPx = 0f

    private val arcRect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0x38FFFFFF
    }
    private val bufferPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0x55FFFFFF
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFFFB7299.toInt()
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }

    private var onSeekListener: ((fraction: Float, finished: Boolean) -> Unit)? = null

    fun setOnSeekListener(listener: (fraction: Float, finished: Boolean) -> Unit) {
        onSeekListener = listener
    }

    fun setAccentColor(color: Int) {
        activePaint.color = color
        invalidate()
    }

    fun setProgress(positionMs: Long, durationMs: Long, bufferedPercent: Int = 0) {
        if (dragging) return
        progressFraction = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        bufferFraction = (bufferedPercent / 100f).coerceIn(0f, 1f)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val density = resources.displayMetrics.density
        cx = w / 2f
        cy = h / 2f
        radius = (min(w, h) / 2f - AudioUiSpec.ARC_INSET_DP * density).coerceAtLeast(0f)
        touchBandPx = AudioUiSpec.ARC_TOUCH_BAND_DP * density
        strokeNormalPx = 3.2f * density
        strokeDragPx = 5.5f * density
        thumbRadiusPx = 5.5f * density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (radius <= 0f) return
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        val sw = if (dragging) strokeDragPx else strokeNormalPx
        trackPaint.strokeWidth = sw
        bufferPaint.strokeWidth = sw
        activePaint.strokeWidth = sw

        // 数学角 215° 对应 Canvas 角 360 - 215 = 145°，逆时针扫 110° 即 Canvas 负扫角 -110°
        val canvasStart = 360f - AudioUiSpec.ARC_START_DEGREE
        val canvasSweep = -AudioUiSpec.ARC_SWEEP_DEGREE

        canvas.drawArc(arcRect, canvasStart, canvasSweep, false, trackPaint)
        if (bufferFraction > 0.005f) {
            canvas.drawArc(arcRect, canvasStart, canvasSweep * bufferFraction, false, bufferPaint)
        }
        if (progressFraction > 0.001f) {
            canvas.drawArc(arcRect, canvasStart, canvasSweep * progressFraction, false, activePaint)
        }

        // 画进度端圆点（拖动时加大）
        val mathDeg = AudioUiSpec.ARC_START_DEGREE + AudioUiSpec.ARC_SWEEP_DEGREE * progressFraction
        val rad = Math.toRadians(mathDeg.toDouble())
        val tx = cx + (radius * cos(rad)).toFloat()
        val ty = cy - (radius * sin(rad)).toFloat()
        val r = if (dragging) thumbRadiusPx else strokeNormalPx * 0.85f
        canvas.drawCircle(tx, ty, r, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val frac = AudioUiSpec.arcFraction(event.x, event.y, cx, cy, radius, touchBandPx, dragging = false)
                    ?: return false
                dragging = true
                progressFraction = frac
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                onSeekListener?.invoke(frac, false)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val frac = AudioUiSpec.arcFraction(event.x, event.y, cx, cy, radius, touchBandPx, dragging = true)
                    ?: return true
                progressFraction = frac
                invalidate()
                onSeekListener?.invoke(frac, false)
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) return false
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                onSeekListener?.invoke(progressFraction, true)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
