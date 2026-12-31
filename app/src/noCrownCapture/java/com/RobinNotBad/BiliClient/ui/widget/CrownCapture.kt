package com.RobinNotBad.BiliClient.ui.widget

import android.app.Activity
import android.view.MotionEvent
import android.view.View

internal typealias CrownCapture = DisabledCaptureHooks

/** 默认源码集只有编译期关闭的挂点，不持有窗口、读写设置或监听输入。 */
@Suppress("UNUSED_PARAMETER")
internal object DisabledCaptureHooks {
    const val AVAILABLE = false
    const val title = 0
    const val description = 0

    fun resume(activity: Activity) = Unit
    fun pause(activity: Activity) = Unit
    fun background() = Unit
    fun applySetting(activity: Activity, enabled: Boolean) = Unit
    fun onMotion(root: View, event: MotionEvent) = false
    fun dialogStarted(root: View) = Unit
    fun dialogStopped(root: View) = Unit
}
