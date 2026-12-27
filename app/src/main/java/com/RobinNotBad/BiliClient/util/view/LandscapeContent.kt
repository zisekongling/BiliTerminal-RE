package com.RobinNotBad.BiliClient.util.view

import android.view.View
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import kotlin.math.roundToInt

/** 横屏单列正文在宽窗口居中，小窗口把已扣除校准和用户边距后的空间交给内容。 */
internal object LandscapeContent {
    fun insetPx(widthPx: Int, density: Float): Int {
        if (widthPx <= 0 || density <= 0f) return 0
        val minimum = (480f * density).roundToInt()
        return minOf(widthPx / 6, (widthPx - minimum).coerceAtLeast(0) / 2)
    }

    fun applyTo(view: View) {
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.UI_LANDSCAPE, false)) return
        val left = view.paddingLeft
        val right = view.paddingRight
        fun update(width: Int) {
            val edge = insetPx(width, view.resources.displayMetrics.density)
            val start = maxOf(left, edge)
            val end = maxOf(right, edge)
            if (start != view.paddingLeft || end != view.paddingRight) {
                view.setPadding(start, view.paddingTop, end, view.paddingBottom)
            }
        }
        if (view.width > 0) update(view.width)
        view.addOnLayoutChangeListener { _, l, _, r, _, oldLeft, _, oldRight, _ ->
            if (r - l != oldRight - oldLeft) update(r - l)
        }
    }
}
