package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 方屏手表胶囊样式音频进度条（替换原生粗糙 SeekBar）。
 *
 * 支持：
 * - 极简半透明玻璃底轨 + 缓冲进度 + A-B 复读黄色区间段 + 强调色主进度条 + 发光白色圆点；
 * - 拖拽时主动向父级申请 `requestDisallowInterceptTouchEvent(true)`，防止 ViewPager2 抢滑页；
 * - 足够高的触控热区（默认 22dp），手表手指好点好拖。
 */
class AudioCapsuleProgressView @JvmOverloads constructor(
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
    private val barHeightPx = 4.5f * density
    private val thumbRadiusNormal = 4.5f * density
    private val thumbRadiusDrag = 6.5f * density
    private val horizPadPx = 7f * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(48, 255, 255, 255)
        style = Paint.Style.FILL
    }

    private val bufferPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 255, 255, 255)
        style = Paint.Style.FILL
    }

    private val abPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFE082")
        style = Paint.Style.FILL
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 255, 255, 255)
        style = Paint.Style.FILL
    }

    private val rect = RectF()
    private var dragging = false
    private var dragFraction = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = horizPadPx
        val right = (width - horizPadPx).coerceAtLeast(left + 1f)
        val span = right - left
        val cy = height * 0.5f
        val halfH = barHeightPx * 0.5f
        val radius = halfH

        // 1. 底轨
        rect.set(left, cy - halfH, right, cy + halfH)
        canvas.drawRoundRect(rect, radius, radius, trackPaint)

        // 2. 缓冲轨
        if (bufferedProgress > 0.005f) {
            rect.set(left, cy - halfH, left + span * bufferedProgress, cy + halfH)
            canvas.drawRoundRect(rect, radius, radius, bufferPaint)
        }

        // 3. A-B 复读高亮段
        val ab = abRange
        if (ab != null) {
            val s = ab.first.coerceIn(0f, 1f)
            val e = ab.second.coerceIn(s, 1f)
            val abL = left + span * s
            val abR = (left + span * e).coerceAtLeast(abL + 4f * density)
            rect.set(abL, cy - halfH - 0.8f * density, abR, cy + halfH + 0.8f * density)
            canvas.drawRoundRect(rect, radius, radius, abPaint)
        }

        // 4. 当前进度
        val shown = if (dragging) dragFraction else progress
        val curX = left + span * shown
        if (shown > 0.003f) {
            rect.set(left, cy - halfH, curX, cy + halfH)
            canvas.drawRoundRect(rect, radius, radius, progressPaint)
        }

        // 5. 滑块圆点
        val r = if (dragging) thumbRadiusDrag else thumbRadiusNormal
        if (dragging) {
            canvas.drawCircle(curX, cy, r * 1.85f, haloPaint)
        }
        canvas.drawCircle(curX, cy, r, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val left = horizPadPx
        val right = (width - horizPadPx).coerceAtLeast(left + 1f)
        val span = (right - left).coerceAtLeast(1f)
        val fraction = ((event.x - left) / span).coerceIn(0f, 1f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                dragFraction = fraction
                parent?.requestDisallowInterceptTouchEvent(true)
                onSeekPreview?.invoke(fraction)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                dragFraction = fraction
                onSeekPreview?.invoke(fraction)
                invalidate()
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
