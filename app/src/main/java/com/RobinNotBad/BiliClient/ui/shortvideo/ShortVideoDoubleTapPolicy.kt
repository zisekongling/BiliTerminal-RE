package com.RobinNotBad.BiliClient.ui.shortvideo

/**
 * 短视频「双击画面」的动作判据（纯函数，可单测）。
 *
 * 反馈 #909：短视频双指放大后双击不能恢复，只会暂停/继续。与普通播放器同口径：
 * 有缩放且允许优先恢复时先复位缩放，否则切播放/暂停。
 */
object ShortVideoDoubleTapPolicy {
    enum class Action { RESET_ZOOM, TOGGLE_PLAY_PAUSE }

    private const val ZOOM_EPSILON = 0.001f

    fun resolve(restoreZoomFirst: Boolean, scale: Float, minScale: Float = 1f): Action {
        val zoomed = scale.isFinite() && scale > minScale + ZOOM_EPSILON
        return if (restoreZoomFirst && zoomed) Action.RESET_ZOOM else Action.TOGGLE_PLAY_PAUSE
    }
}
