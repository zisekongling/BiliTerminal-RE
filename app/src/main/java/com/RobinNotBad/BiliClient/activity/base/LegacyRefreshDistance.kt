package com.RobinNotBad.BiliClient.activity.base

import android.os.Build
import android.view.ViewConfiguration
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

// 旧系统直接拖动时，扣除触摸阈值后约一半行程计入刷新。
// 给手指留出上下各两成空间，高度恢复后也要恢复默认距离。
internal fun legacyRefreshDistance(height: Int, slop: Int, defaultDistance: Int): Int {
    val drag = height * 3 / 5 - slop
    if (drag <= 0) return defaultDistance
    return ((drag - 1) / 2).coerceIn(1, defaultDistance)
}

internal fun SwipeRefreshLayout.adaptLegacyRefreshDistance() {
    if (Build.VERSION.SDK_INT >= 21) return
    val defaultDistance = progressViewEndOffset
    val slop = ViewConfiguration.get(context).scaledTouchSlop
    addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
        val height = bottom - top
        if (height > 0 && height != oldBottom - oldTop) {
            setDistanceToTriggerSync(legacyRefreshDistance(height, slop, defaultDistance))
        }
    }
}
