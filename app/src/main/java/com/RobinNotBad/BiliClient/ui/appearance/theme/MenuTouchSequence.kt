package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.view.MotionEvent

/** Decide before ViewGroup splits a sequence into independent events for different children. */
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
