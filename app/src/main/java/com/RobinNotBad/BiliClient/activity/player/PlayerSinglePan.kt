package com.RobinNotBad.BiliClient.activity.player

import kotlin.math.sqrt

/** 过滤本次落指的轻微抖动；双指重心、缩放和进度手势不经过这里。 */
internal class PlayerSinglePan(private val slop: Float, private val panBy: PanDelta) {
    // 原始 Float 签名，连续 MOVE 不为每个坐标装箱。
    fun interface PanDelta { fun apply(dx: Float, dy: Float) }

    private var tracking = false
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f

    fun begin(x: Float, y: Float) {
        tracking = true
        dragging = false
        lastX = x
        lastY = y
    }

    fun cancel() {
        tracking = false
        dragging = false
    }

    fun move(x: Float, y: Float): Boolean {
        if (!tracking) return false
        var dx = x - lastX
        var dy = y - lastY
        if (!dragging) {
            val distanceSquared = dx * dx + dy * dy
            if (distanceSquared <= slop * slop) return false
            // 越线首帧只走门槛以外的距离，避免小屏画面突然跳过整段门槛。
            val beyondSlop = 1f - slop / sqrt(distanceSquared)
            dx *= beyondSlop
            dy *= beyondSlop
            dragging = true
        }
        lastX = x
        lastY = y
        if (dx != 0f || dy != 0f) panBy.apply(dx, dy)
        return true
    }
}
