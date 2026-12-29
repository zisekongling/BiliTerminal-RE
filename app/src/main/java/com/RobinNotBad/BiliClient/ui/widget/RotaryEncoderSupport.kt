package com.RobinNotBad.BiliClient.ui.widget

import android.view.MotionEvent
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper
import kotlin.math.roundToInt

/**
 * 旧表冠滑动引擎已整体替换为上游 cyq114514/Re-BiliTerminal 的 [RotaryScrollHelper]。
 *
 * 此处仅保留极简兼容方法 [crownStepDirection]（直接转发至 [RotaryScrollHelper]），
 * 供未改动的私有仓互动视频面板/画布引用。
 */
internal object RotaryEncoderSupport {
    /** 将表冠滚动事件转换为离散方向（`+1` 向下 / `-1` 向上 / `0` 非表冠或无轴值）。 */
    fun crownStepDirection(event: MotionEvent): Int {
        if (!RotaryScrollHelper.isRotaryScroll(event)) return 0
        val axis = RotaryScrollHelper.rotaryAxisValue(event)
        return when {
            axis > 0f -> -1
            axis < 0f -> 1
            else -> 0
        }
    }
}

/**
 * 表冠来源的放宽判据：把「ROM 把表冠报成鼠标滚轮」这一档认出来（供听歌页音量开关等保留功能使用）。
 *
 * 本对象只吃 int 与 float，不 import android.*，可以直接上 JVM 单测。
 */
object CrownSourcePolicy {

    /** 不是表冠事件（触屏、摇杆、未知来源）。 */
    const val NONE = 0

    /** ROM 如实报成旋转编码器（绝大多数手表）。 */
    const val ENCODER = 1

    /** ROM 把表冠报成鼠标滚轮（OPPO Watch 4 Pro、部分 Wear 机型）。 */
    const val WHEEL = 2

    private const val ACTION_SCROLL = 8
    private const val SOURCE_MOUSE = 0x00002002
    private const val SOURCE_MOUSE_RELATIVE = 0x00020002

    fun kindOf(action: Int, source: Int): Int = when {
        action != ACTION_SCROLL -> NONE
        RotaryEventPolicy.isRotaryEvent(action, source) -> ENCODER
        (source and SOURCE_MOUSE) == SOURCE_MOUSE -> WHEEL
        (source and SOURCE_MOUSE_RELATIVE) == SOURCE_MOUSE_RELATIVE -> WHEEL
        else -> NONE
    }

    fun needsCompatWheelFallback(crown: Int, axisScroll: Float): Boolean =
        crown == WHEEL && axisScroll == 0f

    fun wheelScrollDelta(ratio: Float, scrollFactor: Float, multiple: Float, maxSteps: Float): Int {
        if (ratio == 0f || multiple <= 0f || maxSteps <= 0f) return 0
        val capped = ratio.coerceIn(-maxSteps, maxSteps)
        return (-capped * scrollFactor * multiple).roundToInt()
    }
}
