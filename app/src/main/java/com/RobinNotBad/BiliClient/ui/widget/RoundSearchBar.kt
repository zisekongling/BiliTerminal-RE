package com.RobinNotBad.BiliClient.ui.widget

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewTreeObserver
import android.widget.EditText
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.view.RoundGeometry
import kotlin.math.roundToInt

/** Only the expanded search row, not the page or result list, needs to fit the round display. */
internal object RoundSearchBar {
    /** 空间视频和专栏共用。排序按钮覆盖在输入框起始侧，换肤后仍要留出按钮宽度。 */
    fun installSpaceSearch(activity: BaseActivity, row: View, bar: View, input: EditText) {
        val sortSlot = input.paddingStart
        WearShapes.search(input)
        if (UiStyle.isLiquid()) {
            // 非严格样式仍使用 XML 底图，让边框与玻璃面板的半圆端点重合。
            (input.background?.mutate() as? GradientDrawable)?.cornerRadius = Float.MAX_VALUE
        }
        if (input.paddingStart < sortSlot) {
            input.setPaddingRelative(sortSlot, input.paddingTop, input.paddingEnd, input.paddingBottom)
        }
        install(activity, row) { bar.translationY.roundToInt() }
    }

    fun install(
        activity: BaseActivity,
        row: View,
        collapsedOffsetY: () -> Int = { row.translationY.roundToInt() }
    ) {
        val original = intArrayOf(row.paddingLeft, row.paddingTop, row.paddingRight, row.paddingBottom)
        val position = IntArray(2)
        fun apply() {
            if (!row.isAttachedToWindow || !row.isShown || row.width <= 0 || row.height <= 0) return
            var left = original[0]
            var right = original[2]
            if (RoundScreenCompat.isRoundModeEnabled(activity)) {
                val width = activity.screen_width
                val height = activity.screen_height
                if (width <= 0 || height <= 0) return
                row.getLocationOnScreen(position)
                val x = position[0]
                // Calculate the expanded position even if an animation is already running;
                // hiding/showing the row must not recompute its width from the clipped position.
                val y = position[1] - collapsedOffsetY()
                // A ViewPager page may be attached while offscreen; wait until fully in view.
                if (x < 0 || x + row.width > width || y < 0 || y + row.height > height) return
                val distance = minOf(y, height - y - row.height)
                val chord = RoundGeometry.ellipseChordWidthPx(width, height, distance.toFloat())
                if (chord <= 0) return
                // Use the narrower edge of the entire row so the icon hit rectangles, not just
                // their centre points, remain inside the round display. Existing page padding
                // is already in x/width; only add the missing part.
                val inset = (width - chord + 1) / 2
                left = maxOf(left, inset - x)
                right = maxOf(right, x + row.width - (width - inset))
                if (left + right >= row.width) return
            }
            if (left != row.paddingLeft || right != row.paddingRight) {
                row.setPadding(left, original[1], right, original[3])
            }
        }

        val onLayout = ViewTreeObserver.OnGlobalLayoutListener { apply() }
        // UserVideoFragment may already exist in an offscreen ViewPager page; page changes
        // move its screen coordinates without necessarily laying the child out again.
        val onScroll = ViewTreeObserver.OnScrollChangedListener { apply() }
        var observer: ViewTreeObserver? = null
        fun attach() {
            val current = row.viewTreeObserver
            if (!current.isAlive || observer === current) return
            observer = current
            current.addOnGlobalLayoutListener(onLayout)
            current.addOnScrollChangedListener(onScroll)
            apply()
        }
        row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attach()
            override fun onViewDetachedFromWindow(v: View) {
                val current = observer?.takeIf { it.isAlive } ?: v.viewTreeObserver
                if (current.isAlive) {
                    current.removeOnGlobalLayoutListener(onLayout)
                    current.removeOnScrollChangedListener(onScroll)
                }
                observer = null
            }
        })
        if (row.isAttachedToWindow) attach()
    }
}
