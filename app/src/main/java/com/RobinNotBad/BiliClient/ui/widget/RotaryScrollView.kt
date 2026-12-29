package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper

/**
 * 支持表冠滚动的 `ScrollView`。
 *
 * 滚动逻辑与手感完全对齐 cyq114514/Re-BiliTerminal（即时 `scrollBy(0, dy)`、
 * 焦点回落与 `EditText` 保护）；保留 [RoundScrollView] 基类与本仓独有的
 * [centeredRows] / [rotaryStepHandler] 属性。
 */
class RotaryScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RoundScrollView(context, attrs, defStyleAttr) {
    private var scrollMultiple = 0f
    private var rotaryEnabled = false

    internal var centeredRows = false

    /**
     * 一格一档的接管（默认 null，行为与上游一致）。
     *
     * 设置后表冠事件不再换算成像素滚动：每收到一格只问一次方向
     * （`+1` 下一项 / `-1` 上一项），由持有方决定怎么切。菜单的「聚焦」样式使用。
     */
    var rotaryStepHandler: ((direction: Int) -> Boolean)? = null

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (OptionalFeatures.dispatchOptionalMotion(rootView, event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        initRotaryScroll()
    }

    private fun initRotaryScroll() {
        rotaryEnabled = RotaryScrollHelper.isRotaryEnabled(context)
        scrollMultiple = RotaryScrollHelper.scrollMultiplierForContext(context)

        if (rotaryEnabled) {
            setOnGenericMotionListener { _, ev ->
                if (RotaryScrollHelper.isRotaryScroll(ev)) {
                    val stepHandler = rotaryStepHandler
                    if (stepHandler != null) {
                        val axis = RotaryScrollHelper.rotaryAxisValue(ev)
                        val direction = if (axis > 0f) -1 else if (axis < 0f) 1 else 0
                        if (direction != 0 && stepHandler(direction)) return@setOnGenericMotionListener true
                    }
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
