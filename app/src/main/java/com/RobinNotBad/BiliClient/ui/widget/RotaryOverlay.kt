package com.RobinNotBad.BiliClient.ui.widget

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import cc.star0.wear.lib.cnwearoverlay.runtime.CnWearOverlay
import com.RobinNotBad.BiliClient.R

/** 传统 View 不经过 Wear Compose 的输入插桩。只在窗口入口转换，不参与像素换算。 */
internal object RotaryOverlay {
    fun dispatch(root: View, event: MotionEvent, send: (MotionEvent) -> Boolean): Boolean {
        // 只看系统交来的原件，不能把下方的兼容副本或回退重试再算一次。
        if (CrownCapture.AVAILABLE && CrownCapture.onMotion(root, event)) return true
        if (event.actionMasked != MotionEvent.ACTION_SCROLL) return send(event)
        cancel(root)
        if (!runCatching { CnWearOverlay.isActive() }.getOrDefault(false)) return send(event)

        val mapped = runCatching { CnWearOverlay.rotaryEvent(event) }.getOrDefault(event)
        return dispatchMapped(event, mapped, send = { input ->
            // 原生编码器和库确认过的表冠才有反馈；普通鼠标仍走原有输入逻辑。
            if (!RotaryEventPolicy.isRotaryEvent(mapped.action, mapped.source)) return@dispatchMapped send(input)
            val ratio = RotaryEventPolicy.rawScrollRatio(
                mapped.getAxisValue(MotionEvent.AXIS_SCROLL), mapped.getAxisValue(MotionEvent.AXIS_VSCROLL)
            )
            if (!ratio.isFinite() || ratio == 0f) return@dispatchMapped send(input)
            val feedback = Feedback(root, ratio)
            root.setTag(R.id.tag_rotary_feedback, feedback)
            var handled = false
            try {
                handled = send(input)
                handled
            } finally {
                if (handled) feedback.checkMovement() else feedback.cancel()
            }
        }, report = { consumed ->
            runCatching { CnWearOverlay.logRotaryDispatch(event, mapped, consumed) }
        }, recycle = { CnWearOverlay.recycleRotaryEvent(event, mapped) })
    }

    fun observe(view: View) {
        (view.rootView.getTag(R.id.tag_rotary_feedback) as? Feedback)?.observe(view)
    }

    fun cancel(root: View) {
        (root.getTag(R.id.tag_rotary_feedback) as? Feedback)?.cancel()
    }

    /** 一个窗口只跟踪最近一格。异步回调不保存事件，也不替换页面自己的滚动监听。 */
    private class Feedback(private val root: View, ratio: Float) : RecyclerView.OnScrollListener() {
        private val tick = RotaryTick(ratio, SystemClock.uptimeMillis())
        private var target: View? = null
        private var initialY = 0
        private var moved = false
        private val nextFrame = Runnable { checkMovement() }

        fun observe(view: View) {
            if (target === view || moved) return
            (target as? RecyclerView)?.removeOnScrollListener(this)
            target = view
            initialY = view.scrollY
            (view as? RecyclerView)?.addOnScrollListener(this)
        }

        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            // 列表的 scrollY 常为 0；只认布局管理器实际消费的像素，不认布局刷新 (0, 0)。
            if (recyclerView === target && tick.matches(dx, dy)) moved = true
        }

        fun checkMovement() {
            val view = target ?: return cancel()
            if (!view.isShown || !view.hasWindowFocus() || !tick.isCurrent(SystemClock.uptimeMillis())) {
                return cancel()
            }
            if (view !is RecyclerView) moved = tick.matches(0, view.scrollY - initialY)
            if (!moved) {
                root.postOnAnimation(nextFrame)
                return
            }
            cancel()
            if (!com.RobinNotBad.BiliClient.util.CrownTuning.rotationHapticsEnabled()) return
            runCatching {
                CnWearOverlay.performRotaryHapticFeedback(view, CnWearOverlay.getScrollTick(), 0)
            }
        }

        fun cancel() {
            root.removeCallbacks(nextFrame)
            (target as? RecyclerView)?.removeOnScrollListener(this)
            target = null
            if (root.getTag(R.id.tag_rotary_feedback) === this) root.setTag(R.id.tag_rotary_feedback, null)
        }
    }
}

/** 只对副本记录首次分发结果、未消费时回退一次。分发异常必须原样传出。 */
internal inline fun <T : Any> dispatchMapped(
    original: T, mapped: T, send: (T) -> Boolean, report: (Boolean) -> Unit, recycle: () -> Unit
): Boolean {
    if (original === mapped) return send(original)
    try {
        val consumed = send(mapped)
        report(consumed)
        return consumed || send(original)
    } finally {
        recycle()
    }
}

/** 等待平滑滚动的首帧；不把更晚的页面刷新、反向惯性或静止边界当成本次位移。 */
internal class RotaryTick(private val ratio: Float, private val startMs: Long) {
    fun isCurrent(nowMs: Long): Boolean = nowMs - startMs in 0L..100L

    fun matches(dx: Int, dy: Int): Boolean =
        if (dy == 0) dx != 0 else if (ratio < 0f) dy > 0 else dy < 0
}
