package com.RobinNotBad.BiliClient.util

/** Android 的右滑返回从物理左边缘开始（不随 RTL 翻转），不申请右边缘或必需的系统手势区。 */
internal data class RightSwipeEdgeBand(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        /** 所有入参均为本窗口像素；系统仍可裁剪或拒绝请求。 */
        fun calculate(
            width: Int, height: Int, gestureLeft: Int, mandatoryLeft: Int, mandatoryTop: Int,
            mandatoryRight: Int, mandatoryBottom: Int, maxHeight: Int
        ): RightSwipeEdgeBand? {
            if (width <= 0 || height <= 0 || gestureLeft <= 0 || maxHeight <= 0) return null
            val left = mandatoryLeft.coerceIn(0, width)
            val right = minOf(gestureLeft, width / 2, width - mandatoryRight.coerceIn(0, width))
            val top = mandatoryTop.coerceIn(0, height)
            val bottom = height - mandatoryBottom.coerceIn(0, height)
            if (right <= left || bottom <= top) return null
            val bandHeight = minOf(bottom - top, maxHeight)
            val y = top + (bottom - top - bandHeight) / 2
            return RightSwipeEdgeBand(left, y, right, y + bandHeight)
        }
    }
}
