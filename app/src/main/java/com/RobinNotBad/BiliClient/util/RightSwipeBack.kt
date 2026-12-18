package com.RobinNotBad.BiliClient.util

import android.annotation.TargetApi
import android.graphics.Rect
import android.os.Build
import android.view.ViewTreeObserver
import android.view.Window
import kotlin.math.roundToInt

/** 只在本页窗口申请手势区域；绝不拦截按键、无障碍返回，也不修改系统导航设置。 */
internal class RightSwipeBack {
    private var binding: Binding? = null

    fun update(window: Window, blocked: Boolean) {
        if (Build.VERSION.SDK_INT < 29) return
        if (!blocked) {
            clear()
        } else if (binding == null) {
            binding = Binding(window).also { it.start() }
        } else {
            binding?.onGlobalLayout()
        }
    }

    fun clear() {
        if (Build.VERSION.SDK_INT >= 29) binding?.stop()
        binding = null
    }

    @TargetApi(29)
    private class Binding(window: Window) : ViewTreeObserver.OnGlobalLayoutListener {
        private val decor = window.decorView
        private var requested: Rect? = null

        fun start() {
            decor.viewTreeObserver.addOnGlobalLayoutListener(this)
            onGlobalLayout()
        }

        fun stop() {
            if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnGlobalLayoutListener(this)
            applyRect(null)
        }

        @Suppress("DEPRECATION") // 这两项在 Android 10 即可用，不使用 Android 11 的 Type API。
        override fun onGlobalLayout() {
            val insets = decor.rootWindowInsets ?: return
            val mandatory = insets.mandatorySystemGestureInsets
            val band = RightSwipeEdgeBand.calculate(
                decor.width, decor.height, insets.systemGestureInsets.left,
                mandatory.left, mandatory.top, mandatory.right, mandatory.bottom,
                (200 * decor.resources.displayMetrics.density).roundToInt()
            )
            applyRect(band?.let { Rect(it.left, it.top, it.right, it.bottom) })
        }

        private fun applyRect(next: Rect?) {
            if (requested == next) return
            // 只收回自己上次申请的矩形；子控件（例如 SeekBar）的 View 级排除区不受影响。
            val rects = decor.systemGestureExclusionRects.toMutableList()
            requested?.let { rects.remove(it) }
            if (next != null) rects.add(next)
            decor.systemGestureExclusionRects = rects
            requested = next
        }
    }

    companion object {
        fun isBlocked(): Boolean = SharedPreferencesUtil.getBoolean(SettingsKeys.BLOCK_RIGHT_SWIPE_BACK, false)
    }
}
