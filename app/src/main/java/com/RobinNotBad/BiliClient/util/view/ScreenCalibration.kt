package com.RobinNotBad.BiliClient.util.view

import android.content.Context

/** 旧扩展的只读兼容接口：不暴露已退役的手工轮廓，不清除用户留在设备上的数据。 */
@Deprecated("手工屏幕校准已撤下")
object ScreenCalibration {
    val raw: String get() = ""
    val pending: Boolean get() = false
    fun screen(context: Context): ScreenProfile = ReadingContour.display(context)
    @Suppress("UNUSED_PARAMETER")
    fun current(context: Context): ScreenProfile? = null
}
