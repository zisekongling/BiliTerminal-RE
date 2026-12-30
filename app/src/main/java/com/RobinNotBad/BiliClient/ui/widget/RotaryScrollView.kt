package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent

/** 保留圆屏布局，表冠处理见 [RotaryEncoderSupport]。 */
class RotaryScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RoundScrollView(context, attrs, defStyleAttr) {
    internal var centeredRows = false

    /** 可选输入扩展的逐格回调；默认不接管。 */
    var rotaryStepHandler: ((direction: Int) -> Boolean)? = null

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (com.RobinNotBad.BiliClient.util.OptionalFeatures.dispatchOptionalMotion(rootView, event)) return true
        // 同 [RotaryRecyclerView]：ViewPager 离屏页里的控件不接这一格（反馈 #228），事件交回上层，
        // 由 DecorView 兜底按当前页重新选目标。
        if (RotaryEncoderSupport.isOffscreenPageWidget(this)) return false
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
