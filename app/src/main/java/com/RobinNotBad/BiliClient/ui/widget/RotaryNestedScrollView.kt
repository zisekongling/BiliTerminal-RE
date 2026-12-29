package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import androidx.core.widget.NestedScrollView
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper

/**
 * 支持表冠滚动的 `NestedScrollView`。
 *
 * 滚动逻辑与手感完全对齐 cyq114514/Re-BiliTerminal（即时 `scrollBy(0, dy)`、
 * 焦点回落与 `EditText` 保护）；保留 [RoundEdgeHost] 与本仓独有的
 * [onUserScrollInteraction] 回调。
 */
class RotaryNestedScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : NestedScrollView(context, attrs, defStyleAttr), RoundEdgeHost {
    private var scrollMultiple = 0f
    private var rotaryEnabled = false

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
        return super.dispatchGenericMotionEvent(event)
    }

    public override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        initRotaryScroll()
    }

    private fun initRotaryScroll() {
        rotaryEnabled = RotaryScrollHelper.isRotaryEnabled(context)
        scrollMultiple = RotaryScrollHelper.scrollMultiplierForContext(context)

        if (rotaryEnabled) {
            setOnGenericMotionListener { _, ev ->
                if (RotaryScrollHelper.isRotaryScroll(ev)) {
                    val dy = Math.round(
                        RotaryScrollHelper.rotaryDeltaPx(ev, context, scrollMultiple)
                    )
                    if (dy != 0) scrollBy(0, dy)
                    ensureRotaryFocus()
                    return@setOnGenericMotionListener true
                }
                false
            }
        }
    }

    /**
     * 表冠事件路由到持有焦点的视图，滚动时焦点要落在本容器上；但正在输入（EditText 持焦）
     * 时不能抢——会把输入法顶掉、丢字。
     */
    private fun ensureRotaryFocus() {
        val focused: View? = rootView?.findFocus()
        if (focused === this || focused is EditText) return
        requestFocus()
    }
}
