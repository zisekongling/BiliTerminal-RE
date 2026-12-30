package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.core.widget.NestedScrollView

/** 保留圆屏布局，表冠处理见 [RotaryEncoderSupport]。 */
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

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) onUserScrollInteraction?.invoke()
        if (com.RobinNotBad.BiliClient.util.OptionalFeatures.dispatchOptionalMotion(rootView, event)) return true
        // 26.11.23 修反馈 #279（同一台 OPPO：设置页能滚、视频详情-简介整页转不动）：
        // 兼容模式把滚轮源整段让给框架，可本容器的框架实现（androidx NestedScrollView）只读
        // AXIS_SCROLL，把表冠报成滚轮的 ROM 把量放在 AXIS_VSCROLL 上——交过去等于交给一个不处理的人。
        // 判据与「为什么不会与框架叠加」见 [RotaryEncoderSupport.handleCompatWheelFallback]；
        // 不在兼容模式、或框架这次真的会处理时它返回 false，下面两条老路径一点不变。
        if (RotaryEncoderSupport.handleCompatWheelFallback(
                this, event,
                RotaryEncoderSupport.sensitivityOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_SCROLL, this)
            ) { smoothScrollBy(0, it) }
        ) return true
        if (RotaryEncoderSupport.isSystemFirstMode()) {
            return RotaryEncoderSupport.handleSystemFirst(
                this, event,
                RotaryEncoderSupport.sensitivityOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_SCROLL, this),
                { scrollY },
                { super.dispatchGenericMotionEvent(event) }
            ) { smoothScrollBy(0, it) }
        }
        val handled = RotaryEncoderSupport.handle(
            this, event,
            RotaryEncoderSupport.multipleOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_SCROLL, this),
            requestFocus = false
        ) { smoothScrollBy(0, it) }
        if (handled) return true
        return super.dispatchGenericMotionEvent(event)
    }
}
