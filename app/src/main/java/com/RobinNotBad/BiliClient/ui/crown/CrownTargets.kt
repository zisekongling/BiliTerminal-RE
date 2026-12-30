package com.RobinNotBad.BiliClient.ui.crown

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.AbsListView
import android.widget.EditText
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import androidx.viewpager2.widget.ViewPager2
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.ui.widget.RotaryScrollView
import com.RobinNotBad.BiliClient.util.RotaryScrollHelper

/** 在指定子树内选取一次目标。滚到边界也不把余量转交给兄弟页面。 */
internal object CrownTargets {
    fun visible(view: View): Boolean {
        if (!view.isShown || !view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return false
        var child = view
        while (true) {
            if (child.alpha <= 0f) return false
            val parent = child.parent as? View ?: break
            if (parent is ViewPager && child.width > 0 &&
                kotlin.math.abs(child.left - parent.scrollX) * 2 >= parent.width) return false
            if (parent is RecyclerView && parent.parent is ViewPager2) {
                val pager = parent.parent as ViewPager2
                if (pager.scrollState != ViewPager2.SCROLL_STATE_IDLE ||
                    parent.getChildAdapterPosition(child) != pager.currentItem) return false
            }
            child = parent
        }
        return view.getGlobalVisibleRect(Rect())
    }

    /** 圆屏首尾留白也属于滚动范围，ScrollView 的滚动条范围可能提前报到底。 */
    fun canMove(view: View, direction: Int): Boolean {
        if (view is ScrollView || view is NestedScrollView) {
            val child = (view as ViewGroup).getChildAt(0) ?: return false
            val margins = child.layoutParams as? ViewGroup.MarginLayoutParams
            val total = child.height + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
            return if (direction < 0) view.scrollY > 0
            else view.scrollY < total - view.height + view.paddingTop + view.paddingBottom
        }
        // 混排长短评论时滚动条按平均行高估算，可能先报到底，甚至在滚动中反向。
        // 只看真正的首尾行是否完整进入视口，不能用估算值决定是否接续分页。
        val manager = (view as? RecyclerView)?.layoutManager as? LinearLayoutManager
        if (manager != null && manager.orientation == RecyclerView.VERTICAL) {
            if (manager.itemCount == 0 || manager.childCount == 0) return false
            val end = (direction > 0) xor manager.reverseLayout
            val row = manager.findViewByPosition(if (end) manager.itemCount - 1 else 0) ?: return true
            val bounds = Rect()
            manager.getDecoratedBoundsWithMargins(row, bounds)
            return if (direction > 0) bounds.bottom > view.height - view.paddingBottom
                else bounds.top < view.paddingTop
        }
        return view.canScrollVertically(direction)
    }

    private fun container(view: View) = when (view) {
        is RecyclerView -> view.parent !is ViewPager2 && view.layoutManager?.canScrollVertically() == true
        is ScrollView, is NestedScrollView, is AbsListView, is WebView -> true
        else -> false
    }

    fun pick(scope: View, direction: Int): View? {
        val focus = scope.findFocus()
        if (focus is EditText && visible(focus)) {
            return RotaryScrollHelper.findEditorScrollTarget(scope, focus, direction)?.takeIf(::visible)
        }
        var ancestor = focus
        while (ancestor != null) {
            // 焦点在另一个容器时，宁可停在边界也不替背景列表翻页。
            if (container(ancestor) && visible(ancestor)) return ancestor
            if (ancestor === scope) break
            ancestor = ancestor.parent as? View
        }
        var best: View? = null
        var size = -1L
        var edge: View? = null
        val rect = Rect()
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f || view.width <= 0 || view.height <= 0) return
            if (view is ViewPager2) {
                if (view.scrollState != ViewPager2.SCROLL_STATE_IDLE) return
                val pages = view.getChildAt(0) as? RecyclerView ?: return
                pages.findViewHolderForAdapterPosition(view.currentItem)?.itemView?.let { visit(it) }
                return
            }
            if (container(view)) {
                if (!visible(view)) return
                if (canMove(view, direction) || (view is RotaryScrollView && view.rotaryStepHandler != null)) {
                    view.getGlobalVisibleRect(rect)
                    val area = rect.width().toLong() * rect.height()
                    if (area > size) {
                        best = view
                        size = area
                    }
                } else if (edge == null && (canMove(view, -direction) ||
                        (direction > 0 && view is RotaryRecyclerView && view.canRequestRotaryPage()))) {
                    edge = view
                }
                // 列表项里的横滑栏或媒体控件不能接管其他行的阅读。
                if (view is RecyclerView || view is AbsListView || view is WebView) return
            }
            if (view is ViewGroup) for (index in view.childCount - 1 downTo 0) visit(view.getChildAt(index))
        }
        visit(scope)
        return best ?: edge
    }

    /** RecyclerView 的 scrollY 通常恒为零，按其同步回调量测，不能拿请求量当实际位移。 */
    fun measureScroll(view: RecyclerView, move: () -> Unit): Int {
        var actual = 0
        val meter = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) { actual += dy }
        }
        view.addOnScrollListener(meter)
        try {
            move()
            return actual
        } finally {
            view.removeOnScrollListener(meter)
        }
    }

    fun move(view: View, dy: Int): Int = when (view) {
        is RecyclerView -> {
            if (view.scrollState == RecyclerView.SCROLL_STATE_SETTLING) view.stopScroll()
            measureScroll(view) { view.scrollBy(0, dy) }
        }
        is AbsListView -> {
            val index = if (dy > 0) view.childCount - 1 else 0
            val before = view.getChildAt(index)?.top
            val position = view.firstVisiblePosition + index
            view.scrollListBy(dy)
            val after = view.getChildAt(position - view.firstVisiblePosition)?.top
            if (before != null && after != null) before - after else if (before == null) 0 else dy
        }
        else -> {
            val before = view.scrollY
            RotaryScrollHelper.scrollBy(view, dy)
            view.scrollY - before
        }
    }
}
