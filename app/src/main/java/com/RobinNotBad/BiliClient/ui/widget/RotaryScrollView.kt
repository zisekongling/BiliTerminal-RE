package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent

import com.RobinNotBad.BiliClient.util.SettingsKeys

/**
 * 支持表冠滚动的 `ScrollView`。
 * 表冠判定与滚动逻辑见 [RotaryEncoderSupport]（三份重复实现已合并到那里）。
 *
 * 开关与灵敏度改为每次事件现读（26.10.17）：旧写法在 `onAttachedToWindow` 里判 `> 0` 才挂，
 * 用户在别的页面把灵敏度从 0 调上来后，已在返回栈里的页面永远不会再挂一次，
 * 表现就是「设置改了不生效」。
 *
 * 26.11.07.1 起覆写 `onGenericMotionEvent`：「系统优先、App 补位」需要先跑 `super`，
 * 再用 `scrollY` 的变化量量出框架滚了多少（详情见 [RotaryEncoderSupport.handleSystemFirst]）。
 * 26.11.09 起这个变化量还要用来抵扣补位距离（框架滚不够时补足差额，修反馈 #132）。
 */
class RotaryScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RoundScrollView(context, attrs, defStyleAttr) {
    internal var centeredRows = false

    /**
     * 一格一档的接管（默认 null，行为与从前一致）。
     *
     * 设置后表冠事件不再换算成像素去 `smoothScrollBy`：每收到一格只问一次方向
     * （`+1` 下一项 / `-1` 上一项），由持有方决定怎么切。菜单的「聚焦」样式靠它做到
     * 表冠滚一格切一个按钮、焦点固定在中央（反馈 #651 二轮）。
     */
    var rotaryStepHandler: ((direction: Int) -> Boolean)? = null

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (com.RobinNotBad.BiliClient.util.OptionalFeatures.dispatchOptionalMotion(rootView, event)) return true
        // 同 [RotaryRecyclerView]：ViewPager 离屏页里的控件不接这一格（反馈 #228），事件交回上层，
        // 由 DecorView 兜底按当前页重新选目标。
        if (RotaryEncoderSupport.isOffscreenPageWidget(this)) return false
        val stepHandler = rotaryStepHandler
        if (stepHandler != null) {
            val direction = RotaryEncoderSupport.crownStepDirection(event)
            if (direction != 0 && stepHandler(direction)) return true
        }
        if (RotaryEncoderSupport.isSystemFirstMode()) {
            return RotaryEncoderSupport.handleSystemFirst(
                this, event,
                RotaryEncoderSupport.sensitivityOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_SCROLL, this),
                { scrollY },
                { super.onGenericMotionEvent(event) }
            ) { smoothScrollBy(0, it) }
        }
        if (RotaryEncoderSupport.handle(
                this, event,
                RotaryEncoderSupport.multipleOf(com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_SCROLL, this),
                requestFocus = true
            ) { smoothScrollBy(0, it) }
        ) return true
        return super.onGenericMotionEvent(event)
    }
}
