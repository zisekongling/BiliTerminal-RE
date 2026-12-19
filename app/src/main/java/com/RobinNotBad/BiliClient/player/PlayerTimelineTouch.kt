package com.RobinNotBad.BiliClient.player

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.SeekBar
import kotlin.math.abs
import kotlin.math.roundToInt

/** 直条的触点与可见轨道共用局部坐标；系统旋转、窗口偏移及父布局边距均已由 View 分发换算。 */
internal object PlayerTimelineTouch {
    fun valueAt(x: Float, width: Int, left: Int, right: Int, max: Int): Int? {
        val track = width - left - right
        if (track <= 0 || max <= 0 || !x.isFinite()) return null
        // 无右内边距时 width 本身在 View 之外，最右一个可点击像素也应能到结尾。
        if (right == 0 && width > 1 && x >= width - 1) return max
        return (((x - left).toDouble() / track).coerceIn(0.0, 1.0) * max).roundToInt()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun bind(bar: SeekBar, onStart: () -> Unit, onCommit: (Int, Boolean) -> Unit, onCancel: () -> Unit,
             canSeek: () -> Boolean = { true }) {
        val slop = ViewConfiguration.get(bar.context).scaledTouchSlop
        var tracking = false
        var downX = 0f
        var dragged = false

        fun end() {
            tracking = false
            bar.isPressed = false
            bar.parent?.requestDisallowInterceptTouchEvent(false)
        }
        fun cancel() {
            if (!tracking) return
            end()
            onCancel()
        }
        bar.setOnTouchListener { _, event ->
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_CANCEL || event.pointerCount != 1) {
                cancel()
                return@setOnTouchListener true
            }
            val value = valueAt(event.x, bar.width, bar.paddingLeft, bar.paddingRight, bar.max)
            if (!bar.isEnabled || !canSeek() || value == null) {
                cancel()
                return@setOnTouchListener true
            }
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    tracking = true
                    downX = event.x
                    dragged = false
                    bar.parent?.requestDisallowInterceptTouchEvent(true)
                    bar.isPressed = true
                    onStart()
                    bar.progress = value
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (tracking) {
                    dragged = dragged || abs(event.x - downX) > slop
                    bar.progress = value
                    if (action == MotionEvent.ACTION_UP) {
                        end()
                        if (!dragged) bar.performClick()
                        onCommit(value, dragged)
                    }
                }
            }
            true
        }
    }
}
