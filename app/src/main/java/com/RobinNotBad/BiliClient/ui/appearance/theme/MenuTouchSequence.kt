package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.view.MotionEvent

/** 在 ViewGroup 把同一触摸序列拆分给不同子控件之前，先决定整段手势的归属。 */
internal class MenuTouchSequence {
    enum class Dispatch { FORWARD, CANCEL_CHILDREN, CONSUME }
    private var ignoring = false

    fun route(action: Int, pointers: Int): Dispatch {
        if (action == MotionEvent.ACTION_DOWN) ignoring = false
        if (ignoring) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) ignoring = false
            return Dispatch.CONSUME
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || (pointers > 1 && action != MotionEvent.ACTION_CANCEL)) {
            ignoring = true
            return Dispatch.CANCEL_CHILDREN
        }
        return Dispatch.FORWARD
    }
}
