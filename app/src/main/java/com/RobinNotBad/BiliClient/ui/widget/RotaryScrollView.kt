package com.RobinNotBad.BiliClient.ui.widget

import com.RobinNotBad.BiliClient.ui.crown.CrownWindow
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent

/** 当前窗口统一分发表冠输入，保留圆屏布局与触摸行为。 */
class RotaryScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RoundScrollView(context, attrs, defStyleAttr) {
    internal var centeredRows = false

    /**
     * 一格一档的接管（默认 null，行为与上游一致）。
     *
     * 设置后表冠事件不再换算成像素滚动：每收到一格只问一次方向
     * （`+1` 下一项 / `-1` 上一项），由持有方决定怎么切。菜单的「聚焦」样式使用。
     */
    var rotaryStepHandler: ((direction: Int) -> Boolean)? = null

    // 独立窗口没有 Activity 入口时才补位。系统模式和普通鼠标继续走原生分发。
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        CrownWindow.fallback(this, event) || super.dispatchGenericMotionEvent(event)
}
