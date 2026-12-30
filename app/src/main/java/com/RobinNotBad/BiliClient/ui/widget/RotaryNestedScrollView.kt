package com.RobinNotBad.BiliClient.ui.widget

import com.RobinNotBad.BiliClient.ui.crown.CrownWindow
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.core.widget.NestedScrollView

/** 当前窗口统一分发表冠输入，保留圆屏布局与触摸行为。 */
class RotaryNestedScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : NestedScrollView(context, attrs, defStyleAttr), RoundEdgeHost {
    override var roundEdges: RoundEdges? = null
        set(value) {
            field = value
            if (value != null && willNotDraw()) setWillNotDraw(false)
        }

    override fun draw(canvas: Canvas) {
        val edges = roundEdges ?: return super.draw(canvas)
        edges.draw(this, canvas) { super.draw(canvas) }
    }

    // 仅使用方设置时通知，不消费触摸/按键/表冠事件；用于让异步自动定位尊重后续手动操作。
    internal var onUserScrollInteraction: (() -> Unit)? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onUserScrollInteraction?.invoke()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) onUserScrollInteraction?.invoke()
        return super.dispatchKeyEvent(event)
    }

    // 独立窗口没有 Activity 入口时才补位。系统模式和普通鼠标继续走原生分发。
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        CrownWindow.fallback(this, event) || super.dispatchGenericMotionEvent(event)
}
