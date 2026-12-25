package com.RobinNotBad.BiliClient.util.view

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import java.util.WeakHashMap

/**
 * Opt-in for vertical text/readers and choice lists only. A ScrollView's single tall child
 * is a document (or wrapper of rows), not a single physical screen band. Keep the top bar
 * on its existing band and claim only this viewport, so no ancestor shrinks the rows twice.
 */
internal object ReadingViewport {
    fun document(scroll: ScrollView) = install(scroll, null)
    fun rows(scroll: ScrollView, host: ViewGroup) = install(scroll, host)
    fun choices(list: RecyclerView) {
        // 有时此时列表尚未挂载；等待管理器安装鱼眼，而不是先写一层按带 margin。
        val lm = list.layoutManager as? com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
        if (lm != null && lm.orientation == RecyclerView.VERTICAL && !lm.reverseLayout && !lm.stackFromEnd &&
            CalibratedFisheye.bounded(list) && CalibratedFisheye.eligible(list.context)) return
        if (list.layoutManager?.canScrollVertically() == true) install(list, list)
    }

    private fun install(view: ViewGroup, rows: ViewGroup?) {
        val profile = ScreenCalibration.current(view.context) ?: return
        if (profile.shape == ScreenProfile.Shape.RECT || !ScreenBand.enabled(view.context, profile)) return
        val user = PaddingSettings.readPercents()
        val safe = profile.safe(user)
        val floor = profile.horizontalFloor(user)
        ScreenBand.exempt(view)
        val baseL = view.paddingLeft
        val baseR = view.paddingRight
        val margins = WeakHashMap<View, Pair<Int, Int>>()
        val bounds = Rect()
        val xy = IntArray(2)
        var pending = false

        fun apply() {
            if (!view.getLocalVisibleRect(bounds) || view.width <= 0) return
            view.getLocationOnScreen(xy)
            // getLocalVisibleRect includes this ScrollView's own scroll offset.
            val vt = xy[1] + bounds.top - view.scrollY
            val vb = xy[1] + bounds.bottom - view.scrollY
            if (rows == null) {
                val pad = ReadingBand.local(profile, safe, floor, vt, vb, vt, vb, xy[0], xy[0] + view.width) ?: return
                val l = maxOf(baseL, pad.left); val r = maxOf(baseR, pad.right)
                if (l + r < view.width && (l != view.paddingLeft || r != view.paddingRight)) {
                    view.setPadding(l, view.paddingTop, r, view.paddingBottom)
                }
                return
            }

            rows.getLocationOnScreen(xy)
            val left = xy[0] + rows.paddingLeft
            val right = xy[0] + rows.width - rows.paddingRight
            val origin = xy[1] - rows.scrollY
            val rtl = rows.layoutDirection == View.LAYOUT_DIRECTION_RTL
            for (i in 0 until rows.childCount) {
                val row = rows.getChildAt(i)
                if (row.visibility != View.VISIBLE || row.height <= 0) continue
                val lp = row.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
                val pad = ReadingBand.local(profile, safe, floor, vt, vb, origin + row.top, origin + row.bottom, left, right) ?: continue
                // Shrink the whole row including its touch target, not just the label. In
                // particular CardView.setPadding() is a no-op. Calculate against the host,
                // not the already narrowed row; scroll/recycle must not accumulate margins.
                val original = margins.getOrPut(row) { lp.marginStart to lp.marginEnd }
                val start = maxOf(original.first, if (rtl) pad.right else pad.left)
                val end = maxOf(original.second, if (rtl) pad.left else pad.right)
                if (start + end >= right - left || (lp.marginStart == start && lp.marginEnd == end)) continue
                lp.marginStart = start; lp.marginEnd = end
                row.layoutParams = lp
            }
        }

        val frame = Runnable { pending = false; if (view.isAttachedToWindow) apply() }
        fun schedule() {
            if (!pending && view.isAttachedToWindow) { pending = true; view.postOnAnimation(frame) }
        }
        val layout = ViewTreeObserver.OnGlobalLayoutListener { schedule() }
        val scroll = ViewTreeObserver.OnScrollChangedListener { schedule() }
        val recycler = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = schedule()
        }
        val lifecycle = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                view.viewTreeObserver.addOnGlobalLayoutListener(layout)
                if (rows != null) {
                    if (view is RecyclerView) view.addOnScrollListener(recycler)
                    else view.viewTreeObserver.addOnScrollChangedListener(scroll)
                }
                schedule()
            }
            override fun onViewDetachedFromWindow(v: View) {
                if (view.viewTreeObserver.isAlive) {
                    view.viewTreeObserver.removeOnGlobalLayoutListener(layout)
                    if (rows != null && view !is RecyclerView) view.viewTreeObserver.removeOnScrollChangedListener(scroll)
                }
                if (view is RecyclerView) view.removeOnScrollListener(recycler)
                view.removeCallbacks(frame); pending = false
            }
        }
        view.addOnAttachStateChangeListener(lifecycle)
        if (view.isAttachedToWindow) lifecycle.onViewAttachedToWindow(view)
    }
}
