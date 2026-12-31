package com.RobinNotBad.BiliClient.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.google.android.material.R as MaterialR
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 应用窗口的最后一个子视图。只有三轮引导占满触摸区域，平时浮钮外的操作仍交给原页面。 */
internal class CrownCapturePanel(context: Context, private val position: Position) : FrameLayout(context) {
    class Position(var x: Float = 0.5f, var y: Float = 0.82f)

    private val primary = ThemeAttrs.color(context, MaterialR.attr.colorPrimary, Color.WHITE)
    private val onPrimary = ThemeAttrs.color(context, MaterialR.attr.colorOnPrimary, Color.BLACK)
    private val surface = ThemeAttrs.color(context, MaterialR.attr.colorSurfaceContainer, Color.BLACK)
    private val onSurface = ThemeAttrs.color(context, MaterialR.attr.colorOnSurface, Color.WHITE)
    private val wrap = LayoutParams.WRAP_CONTENT
    private val card = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun label(size: Int, color: Int) = TextView(context).apply {
        gravity = Gravity.CENTER
        textSize = size.toFloat()
        setTextColor(color)
        includeFontPadding = false
    }

    private fun pill(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(28).toFloat()
    }

    private val round = label(12, onSurface)
    private val cue = label(16, primary)
    private val count = label(11, onSurface)
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
    }

    init {
        if (Build.VERSION.SDK_INT >= 21) elevation = dp(16).toFloat()
        addView(card, LayoutParams(wrap, wrap, Gravity.CENTER))
    }

    fun button(title: Int, onClick: () -> Unit, onHold: (() -> Unit)?, close: (() -> Unit)?) {
        card.background = pill(surface).apply { setStroke(dp(1), primary) }
        val main = label(12, onPrimary).apply {
            background = pill(primary)
            minHeight = dp(34)
            setPadding(dp(9), dp(3), dp(9), dp(3))
            setText(title)
            if (title == R.string.crown_capture_open) {
                append("\n" + context.getString(R.string.crown_capture_short_hint))
                contentDescription = context.getString(R.string.crown_capture_hint)
            }
            setOnClickListener { onClick() }
            if (onHold != null) setOnLongClickListener { onHold(); true }
        }
        card.addView(main)
        draggable(main)
        if (close != null) card.addView(label(19, onSurface).apply {
            setText(R.string.crown_capture_dismiss)
            contentDescription = context.getString(R.string.crown_capture_close)
            setOnClickListener { close() }
        }, dp(32), dp(34))
    }

    fun guide(cancel: () -> Unit) {
        isClickable = true
        keepScreenOn = true
        setBackgroundColor(surface)
        card.orientation = LinearLayout.VERTICAL
        card.addView(round)
        card.addView(cue.apply { setPadding(0, dp(5), 0, 0) })
        card.addView(progress, dp(110), dp(16))
        card.addView(count)
        card.addView(label(12, onSurface).apply {
            setText(R.string.crown_capture_cancel)
            minHeight = dp(32)
            setOnClickListener { cancel() }
        })
    }

    fun update(elapsed: Long, index: Int, samples: Int) {
        val duration = CrownCapturePlan.durationMs(index)
        val time = elapsed - CrownCapturePlan.startMs(index)
        round.text = context.getString(R.string.crown_capture_progress, index, duration / 1000)
        cue.text = if (time < 0) context.getString(R.string.crown_capture_ready, (999 - time) / 1000)
                   else context.getString(R.string.crown_capture_turn)
        count.text = context.getString(R.string.crown_capture_count, samples)
        progress.progress = ((if (time < 0) 3000 + time else time) * 1000 /
            (if (time < 0) 3000 else duration)).toInt()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (!isClickable) move(position.x * width, position.y * height)
    }

    private fun move(cx: Float, cy: Float) {
        if (width == 0 || height == 0) return
        var x = (cx - card.width / 2f).coerceIn(0f, (width - card.width).coerceAtLeast(0).toFloat())
        var y = (cy - card.height / 2f).coerceIn(0f, (height - card.height).coerceAtLeast(0).toFloat())
        // 约束胶囊两端的圆心，避免圆屏上把关闭键拖出可见区。
        if (Build.VERSION.SDK_INT >= 23 && resources.configuration.isScreenRound) {
            val radius = ((minOf(width, height) - card.height) / 2f).coerceAtLeast(0f)
            val edge = (card.width - card.height).coerceAtLeast(0) / 2f
            val maxY = kotlin.math.sqrt((radius * radius - edge * edge).coerceAtLeast(0f))
            val dy = (y + card.height / 2f - height / 2f).coerceIn(-maxY, maxY)
            val maxX = (kotlin.math.sqrt((radius * radius - dy * dy).coerceAtLeast(0f)) - edge).coerceAtLeast(0f)
            x = (width - card.width) / 2f + (x - (width - card.width) / 2f).coerceIn(-maxX, maxX)
            y = (height - card.height) / 2f + dy
        }
        card.x = x
        card.y = y
        position.x = (x + card.width / 2f) / width
        position.y = (y + card.height / 2f) / height
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun draggable(button: View) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var cx = 0f
        var cy = 0f
        var dragged = false
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    cx = position.x * width
                    cy = position.y * height
                    dragged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragged && hypot(dx, dy) > slop) {
                        dragged = true
                        view.cancelLongPress()
                        view.isPressed = false
                    }
                    if (dragged) move(cx + dx, cy + dy)
                }
            }
            // 没拖动时使用系统自己的点击、长按和无障碍动作。
            dragged
        }
    }
}
