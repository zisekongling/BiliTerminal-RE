package com.RobinNotBad.BiliClient.ui.widget

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R

/** 只处理滚动区域，固定栏、下拉刷新指示器和窗口壁纸不参与合成。 */
internal interface RoundEdgeHost {
    var roundEdges: RoundEdges?
}

open class RoundScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.scrollViewStyle
) : ScrollView(context, attrs, defStyleAttr), RoundEdgeHost {
    override var roundEdges: RoundEdges? = null

    // 玻璃面板画在宿主背景里，连同条目一起渐隐。无背景时系统可能跳过 draw。
    override fun draw(canvas: Canvas) {
        val edges = roundEdges
        if (edges == null || background == null) return super.draw(canvas)
        edges.draw(this, canvas) { super.draw(canvas) }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (background != null) return super.dispatchDraw(canvas)
        val edges = roundEdges ?: return super.dispatchDraw(canvas)
        edges.draw(this, canvas) { super.dispatchDraw(canvas) }
    }
}

open class RoundRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.recyclerview.R.attr.recyclerViewStyle
) : RecyclerView(context, attrs, defStyleAttr), RoundEdgeHost {
    override var roundEdges: RoundEdges? = null

    // 玻璃面板画在宿主背景里，连同条目一起渐隐。无背景时系统可能跳过 draw。
    override fun draw(canvas: Canvas) {
        val edges = roundEdges
        if (edges == null || background == null) return super.draw(canvas)
        edges.draw(this, canvas) { super.draw(canvas) }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (background != null) return super.dispatchDraw(canvas)
        val edges = roundEdges ?: return super.dispatchDraw(canvas)
        edges.draw(this, canvas) { super.dispatchDraw(canvas) }
    }
}

/** 按设置页的尺寸扩展滚动区域，不拆卸已挂载的翻页容器，也不移动固定底栏。 */
class RoundEdges internal constructor(view: View) {
    private val mask = RoundChoiceListOverlay.EdgeMask(transparentBottom = true)
    private val viewport = RoundChoiceListOverlay.Viewport(view.paddingTop, view.paddingBottom)
    private var unclipped = false
    private var topFade = 0
    private var bottomFade = 0

    internal inline fun draw(view: ViewGroup, canvas: Canvas, content: () -> Unit) {
        // 固定页签和弹层只在还能滚动的一侧渐隐，首末项仍能完整露出。
        val length = minOf(view.height / 8, (16f * view.resources.displayMetrics.density + .5f).toInt())
        val start = if (topFade > 0) topFade else if (view.canScrollVertically(-1)) length else 0
        val end = if (bottomFade > 0) bottomFade else if (view.canScrollVertically(1)) length else 0
        if (start == 0 && end == 0) return content()
        mask.update(view.height, start, end)
        mask.draw(canvas, view.width, view.scrollY, content)
    }

    internal fun sync(activity: Activity, view: ViewGroup) {
        // 固定页签和弹层也要让条目滚入上下内边距，否则渐隐区只覆盖空白。
        topFade = 0
        bottomFade = 0
        // API 19 没有 ViewGroup.getClipToPadding，RecyclerView 自带兼容实现。
        val clips = when {
            view is RecyclerView -> view.clipToPadding
            Build.VERSION.SDK_INT >= 21 -> view.clipToPadding
            else -> !unclipped
        }
        if (clips) view.clipToPadding = false
        unclipped = true
        var host: View = view
        var swipe: SwipeRefreshLayout? = null
        var coordinator: CoordinatorLayout? = null
        var offset = 0
        while (true) {
            val parent = host.parent as? ViewGroup ?: return
            if (parent is RelativeLayout) {
                val below = (host.layoutParams as? RelativeLayout.LayoutParams)?.rules?.get(RelativeLayout.BELOW) ?: 0
                if (RoundChoiceListOverlay.isPromoted(host) || below == R.id.top ||
                    (below != 0 && parent.findViewById<View>(R.id.top)?.parent === parent)) break
            }
            if (parent is SwipeRefreshLayout) swipe = parent
            if (parent is CoordinatorLayout) coordinator = parent
            offset += host.top
            host = parent
        }
        val root = host.parent as RelativeLayout
        val top = root.findViewById<View>(R.id.top) ?: return
        if (top.parent !== root || top.height <= 0 || view.height <= 0) return
        // 只扩展整页滚动宿主。固定筛选栏、浮层和混合内容的翻页器不能跟着上移。
        val lp = host.layoutParams as RelativeLayout.LayoutParams
        val pager = host is SafeViewPager && host.roundScrollingPages
        val listColumn = host is LinearLayout && swipe != null
        if (host !== view && host !== swipe && !pager && !listColumn) return
        // 固定页签、相册工具条等仍占用上方空间，只把下端延伸到可用边缘。
        val anchor = RoundChoiceListOverlay.originalAnchor(host, lp)
        val anchored = anchor == R.id.top || (pager && anchor == R.id.headerPageSegments &&
            root.findViewById<View>(anchor)?.visibility == View.GONE)
        val expand = anchored && lp.topMargin == 0 && (offset == 0 || pager)
        RoundChoiceListOverlay.promoteToFullBleed(host, expand)
        if (expand) {
            if (root.indexOfChild(top) < root.indexOfChild(host)) top.bringToFront()
            RoundChoiceListOverlay.styleScrollingTopbar(activity, top)
        }
        // 用户主页的投稿和专栏页有可折叠搜索栏。避让整个搜索区域，列表本身不再叠加一份标题高度。
        val searchPage = coordinator?.takeIf { pager && it.parent === host }
        if (searchPage != null) {
            val inset = if (expand) top.bottom else 0
            if (searchPage.paddingTop != inset) {
                searchPage.setPadding(searchPage.paddingLeft, inset, searchPage.paddingRight, searchPage.paddingBottom)
            }
        }
        val behindTitle = expand && searchPage == null
        val spec = viewport.sync(activity, root, top, view, swipe, behindTitle = behindTitle,
            pager = if (pager) host else null, fadeAboveFooter = true)
        // 标题和底栏占位时，首末项停靠的一侧不应被遮掉。短视口保留中间可读区。
        topFade = if (behindTitle) minOf(spec.topFade, view.height * 2 / 5) else 0
        bottomFade = minOf(spec.bottomFade, view.height / 4, view.paddingBottom)
        RoundChoiceListOverlay.syncRoundEdgeScrollbar(activity, view, root)
    }
}
