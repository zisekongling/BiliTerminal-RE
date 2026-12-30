package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
 * 圆屏手表贴表圈弧形进度条（底部 112° 对称弧，支持缓冲轨、A-B 复读黄色区间高亮与触控拖拽）。
 *
 * 几何约定严格对齐 v3 设计稿：
 * - 弧起止数学角：214° → 326°（对应 Canvas 角 146° 逆时针扫 -112° 经过正下方 90° 到 34°）；
 * - 仅在弧形触控带内拦截事件，其余圆盘中央区域透传，不影响按钮点击与 ViewPager2 左右滑页。
 */
class AudioArcProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var progress: Float = 0f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var bufferedProgress: Float = 0f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    /** A-B 复读高亮区间 `[startFrac, endFrac]`；null 表示未启用。 */
    var abRange: Pair<Float, Float>? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var accentColor: Int = Color.parseColor("#FFFB7299")
        set(value) {
            field = value
            progressPaint.color = value
            invalidate()
        }

    var onSeekPreview: ((Float) -> Unit)? = null
    var onSeekCommit: ((Float) -> Unit)? = null
    /** 触摸被系统或父级取消，未提交这次拖动；业务侧据此恢复实时进度，不能留下过期的拖拽态。 */
    var onSeekCancel: (() -> Unit)? = null

    /** 是否正在拖拽。进度刷新以这里为准，不另存一份可能过期的业务侧状态。 */
    val isDragging: Boolean
        get() = dragging

    private val density = resources.displayMetrics.density
    private val insetPx = AudioUiSpec.ARC_INSET_DP * density
    private val touchBandPx = AudioUiSpec.ARC_TOUCH_BAND_DP * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.5f * density
        color = Color.argb(46, 255, 255, 255)
    }

    private val bufferPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.5f * density
        color = Color.argb(95, 255, 255, 255)
    }

    private val abPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4.6f * density
        color = Color.parseColor("#FFFFE082")
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4.2f * density
        color = accentColor
    }

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val thumbHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(85, 255, 255, 255)
    }

    private val arcRect = RectF()
    private var dragging = false
    private var dragFraction = 0f

    // 圆弧内切于安全区域底部的正方形。强制圆屏的长屏不能取整个矩形的中心，
    // 否则下方会空一截，弧线和触点却一同穿过操作行；正圆和横屏的圆心不变。
    private val centerYPx: Float get() = height - min(width, height) * 0.5f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = centerYPx
        val radius = (min(width, height) * 0.5f - insetPx).coerceAtLeast(8f)
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // 数学角 214° → Canvas 角 146°；数学角逆时针 +112° → Canvas 顺时针 -112°
        val canvasStart = 360f - AudioUiSpec.ARC_START_DEGREE // 146°
        val canvasSweep = -AudioUiSpec.ARC_SWEEP_DEGREE       // -112°

        // 1. 底轨
        canvas.drawArc(arcRect, canvasStart, canvasSweep, false, trackPaint)

        // 2. 缓冲轨
        if (bufferedProgress > 0.005f) {
            canvas.drawArc(arcRect, canvasStart, canvasSweep * bufferedProgress, false, bufferPaint)
        }

        // 3. A-B 复读高亮段
        val ab = abRange
        if (ab != null) {
            val startF = ab.first.coerceIn(0f, 1f)
            val endF = ab.second.coerceIn(startF, 1f)
            val segStart = canvasStart + canvasSweep * startF
            val segSweep = canvasSweep * (endF - startF).coerceAtLeast(0.025f)
            canvas.drawArc(arcRect, segStart, segSweep, false, abPaint)
        }

        // 4. 当前进度弧
        val shown = if (dragging) dragFraction else progress
        if (shown > 0.003f) {
            canvas.drawArc(arcRect, canvasStart, canvasSweep * shown, false, progressPaint)
        }

        // 5. 滑块光晕 + 白色圆点
        val mathDeg = AudioUiSpec.ARC_START_DEGREE + AudioUiSpec.ARC_SWEEP_DEGREE * shown
        val rad = Math.toRadians(mathDeg.toDouble())
        val tx = cx + (radius * cos(rad)).toFloat()
        val ty = cy - (radius * sin(rad)).toFloat()
        val thumbR = (if (dragging) 5.2f else 3.6f) * density
        if (dragging) {
            canvas.drawCircle(tx, ty, thumbR * 1.9f, thumbHaloPaint)
        }
        canvas.drawCircle(tx, ty, thumbR, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width * 0.5f
        val cy = centerYPx
        val radius = (min(width, height) * 0.5f - insetPx).coerceAtLeast(8f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val f = AudioUiSpec.arcFraction(event.x, event.y, cx, cy, radius, touchBandPx, dragging = false)
                if (f != null) {
                    dragging = true
                    dragFraction = f
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onSeekPreview?.invoke(f)
                    invalidate()
                    return true
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val f = AudioUiSpec.arcFraction(event.x, event.y, cx, cy, radius, touchBandPx, dragging = true)
                if (f != null) {
                    dragFraction = f
                    onSeekPreview?.invoke(f)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                val committed = dragFraction
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    onSeekCommit?.invoke(committed)
                } else {
                    onSeekCancel?.invoke()
                }
                return true
            }
        }
        return false
    }

    override fun onDetachedFromWindow() {
        // 页面销毁 / 视图摘下时未必再收到 ACTION_CANCEL；清掉拖拽态并让业务侧恢复实时进度。
        if (dragging) {
            dragging = false
            parent?.requestDisallowInterceptTouchEvent(false)
            onSeekCancel?.invoke()
        }
        super.onDetachedFromWindow()
    }
}
