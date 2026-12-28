package com.RobinNotBad.BiliClient.util.view

import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.coordinatorlayout.widget.CoordinatorLayout
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.google.android.material.snackbar.SnackbarContentLayout
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/** 圆屏短消息的安全框。用屏幕坐标与实际宿主内容区求交，避免非满屏窗口二次收边。 */
internal object RoundSnackbarGeometry {
    data class Frame(val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class Margins(val left: Int, val top: Int, val right: Int, val bottom: Int)

    fun margins(screenWidth: Int, screenHeight: Int, host: Frame): Margins? {
        if (screenWidth <= 0 || screenHeight <= 0 || host.right <= host.left || host.bottom <= host.top) return null
        // 内接正方形留 3% 余量（与圆屏弹窗一致），其四角都在物理表盘内。
        val half = minOf(screenWidth, screenHeight) * DialogSizing.ROUND_FIT_MARGIN / (2 * sqrt(2.0))
        val left = maxOf(host.left, ceil(screenWidth / 2.0 - half).toInt())
        val top = maxOf(host.top, ceil(screenHeight / 2.0 - half).toInt())
        val right = minOf(host.right, floor(screenWidth / 2.0 + half).toInt())
        val bottom = minOf(host.bottom, floor(screenHeight / 2.0 + half).toInt())
        if (right <= left || bottom <= top) return null
        return Margins(left - host.left, top - host.top, host.right - right, host.bottom - bottom)
    }
}

/**
 * 只收圆屏 Snackbar 自己的布局参数，不动页面、其他弹窗或系统 Toast。
 * 普通 Material Snackbar 从窗口矩形底边展开，圆屏会裁掉文字/操作键所在的两个底角。
 */
object RoundSnackbar {
    @JvmStatic
    fun install(anchor: View, bar: View, content: SnackbarContentLayout) {
        if (!RoundScreenCompat.isRoundScreen(anchor.context)) return
        val lp = bar.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val base = RoundSnackbarGeometry.Margins(lp.leftMargin, lp.topMargin, lp.rightMargin, lp.bottomMargin)
        val state = Placement(bar, content, base, lp.isMarginRelative)
        // 与 Material 的 findSuitableParent 一致，尽量在 show() 前写入原始 margin，
        // Material 之后仍可正常叠加系统栏/手势 insets、执行时长、滑出和回调。
        findHost(anchor)?.let(state::apply)
        bar.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            private var host: ViewGroup? = null
            private var observer: ViewTreeObserver? = null
            private val beforeDraw = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    // 队列中的消息可能晚于首次布局展示，系统栏或窗口也可能改变。
                    if (host?.let(state::apply) == true) return false
                    clear()
                    return true
                }
            }
            private val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> schedule() }

            private fun schedule() {
                if (observer == null && bar.isAttachedToWindow) {
                    observer = bar.viewTreeObserver.also { it.addOnPreDrawListener(beforeDraw) }
                }
            }

            private fun clear() {
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(beforeDraw)
                observer = null
            }

            override fun onViewAttachedToWindow(v: View) {
                host = v.parent as? ViewGroup
                host?.addOnLayoutChangeListener(onLayout)
                v.addOnLayoutChangeListener(onLayout)
                schedule()
            }

            override fun onViewDetachedFromWindow(v: View) {
                host?.removeOnLayoutChangeListener(onLayout)
                v.removeOnLayoutChangeListener(onLayout)
                host = null
                clear()
            }
        })
    }

    /** Snackbar.make() 优先选 CoordinatorLayout 或 android.R.id.content，其余 FrameLayout 作为兜底。 */
    private fun findHost(anchor: View): ViewGroup? {
        var current: View? = anchor
        var fallback: FrameLayout? = null
        while (current != null) {
            if (current is CoordinatorLayout) return current
            if (current is FrameLayout) {
                if (current.id == android.R.id.content) return current
                fallback = current
            }
            current = current.parent as? View
        }
        return fallback
    }

    private class Placement(
        private val bar: View,
        private val content: SnackbarContentLayout,
        private val base: RoundSnackbarGeometry.Margins,
        private val relativeMargins: Boolean
    ) {
        private val location = IntArray(2)
        private val metrics = DisplayMetrics()
        private var applied: RoundSnackbarGeometry.Margins? = null
        private var lastWidth = -1
        private var lastHeight = -1
        private val message = content.messageView
        private val action = content.actionView
        private val originalMaxLines = message.maxLines
        private val originalActionMaxWidth = action.maxWidth.takeIf { it > 0 } ?: Int.MAX_VALUE
        private val originalOrientation = content.orientation
        private val originalMessageTop = message.paddingTop
        private val originalMessageBottom = message.paddingBottom

        @Suppress("DEPRECATION")
        fun apply(host: ViewGroup): Boolean {
            if (host.width <= 0 || host.height <= 0) return false
            val wm = host.context.getSystemService(android.content.Context.WINDOW_SERVICE) as? WindowManager
            wm?.defaultDisplay?.getRealMetrics(metrics)
            val w = metrics.widthPixels
            val h = metrics.heightPixels
            if (w <= 0 || h <= 0) return false
            host.getLocationOnScreen(location)
            val frame = RoundSnackbarGeometry.Frame(
                location[0] + host.paddingLeft, location[1] + host.paddingTop,
                location[0] + host.width - host.paddingRight, location[1] + host.height - host.paddingBottom
            )
            val safe = RoundSnackbarGeometry.margins(w, h, frame) ?: return false
            val desired = RoundSnackbarGeometry.Margins(
                maxOf(base.left, safe.left), maxOf(base.top, safe.top),
                maxOf(base.right, safe.right), maxOf(base.bottom, safe.bottom)
            )
            val lp = bar.layoutParams as? ViewGroup.MarginLayoutParams ?: return false
            var changed = false
            if (desired != applied) {
                applied = desired
                lp.setMargins(desired.left, desired.top, desired.right, desired.bottom)
                if (relativeMargins) {
                    val rtl = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    lp.marginStart = if (rtl) desired.right else desired.left
                    lp.marginEnd = if (rtl) desired.left else desired.right
                }
                bar.layoutParams = lp
                changed = true
            }
            // 读取 Material 已叠加系统栏/手势 insets 后的实际 margin，而不是重复计入。
            val width = frame.right - frame.left - lp.leftMargin - lp.rightMargin
            val height = frame.bottom - frame.top - lp.topMargin - lp.bottomMargin
            if (width > 0 && height > 0 && (width != lastWidth || height != lastHeight)) {
                lastWidth = width
                lastHeight = height
                fitText(width, height)
                bar.requestLayout()
                changed = true
            }
            return changed
        }

        /** 长消息超过安全区时正常省略最后几行，不裁掉操作行或把字缩得不可读。 */
        private fun fitText(width: Int, height: Int) {
            val innerWidth = (width - bar.paddingLeft - bar.paddingRight - content.paddingLeft - content.paddingRight)
                .coerceAtLeast(1)
            if (action.visibility == View.VISIBLE) {
                val lp = action.layoutParams as? ViewGroup.MarginLayoutParams
                val actionWidth = (innerWidth - (lp?.leftMargin ?: 0) - (lp?.rightMargin ?: 0)).coerceAtLeast(1)
                action.maxWidth = minOf(originalActionMaxWidth, actionWidth)
                // 窄横向空间时让 Material 自己的多行布局把动作键放到下一行。
                content.setMaxInlineActionWidth((innerWidth / 2).coerceAtLeast(1))
            }
            // Material 多行时可能换成纵向布局；窗口重新变宽时从原始排版重新测量。
            content.orientation = originalOrientation
            message.setPadding(message.paddingLeft, originalMessageTop, message.paddingRight, originalMessageBottom)
            message.ellipsize = TextUtils.TruncateAt.END
            val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            fun heightFor(lines: Int): Int {
                message.maxLines = lines
                bar.measure(wSpec, hSpec)
                return bar.measuredHeight
            }
            if (heightFor(originalMaxLines) <= height) return
            var low = 1
            var high = originalMaxLines - 1
            var best = 1
            while (low <= high) {
                val mid = (low + high) / 2
                if (heightFor(mid) <= height) {
                    best = mid
                    low = mid + 1
                } else high = mid - 1
            }
            if (heightFor(best) > height && content.orientation == LinearLayout.VERTICAL) {
                // 极小屏 + 大字号时一行正文和动作键已是最小内容，优先让掉装饰性竖向空白，
                // 不缩字号、不减少动作触区。纵向 Material 布局不会重新覆盖这两边的 padding。
                val top = message.paddingTop
                val bottom = message.paddingBottom
                val keep = (top + bottom - (bar.measuredHeight - height)).coerceAtLeast(0)
                val topKeep = minOf(top, keep / 2)
                message.setPadding(message.paddingLeft, topKeep, message.paddingRight, minOf(bottom, keep - topKeep))
                heightFor(best)
            }
        }
    }
}
