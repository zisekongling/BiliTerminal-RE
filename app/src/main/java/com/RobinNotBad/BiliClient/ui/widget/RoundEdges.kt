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
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.RoundListEffectMath

/** 连同视图自身背景层（含液态玻璃面板）一并按视口渐隐，固定栏、下拉刷新指示器和窗口壁纸位于外层不参与合成。 */
internal interface RoundEdgeHost {
    var roundEdges: RoundEdges?
}

open class RoundScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.scrollViewStyle
) : ScrollView(context, attrs, defStyleAttr), RoundEdgeHost {
    override var roundEdges: RoundEdges? = null
        set(value) {
            field = value
            // 无背景时 ViewGroup 默认 WILL_NOT_DRAW=true 会跳过 draw(Canvas) 直走 dispatchDraw；
            // 挂载圆屏渐隐后必须清掉该标记，才能连同 LiquidGlass 等背景层一起经过 EdgeMask。
            if (value != null && willNotDraw()) setWillNotDraw(false)
        }

    override fun draw(canvas: Canvas) {
        val edges = roundEdges ?: return super.draw(canvas)
        edges.draw(this, canvas) { super.draw(canvas) }
    }
}

open class RoundRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.recyclerview.R.attr.recyclerViewStyle
) : RecyclerView(context, attrs, defStyleAttr), RoundEdgeHost {
    /** 悬浮搜索栏实际覆盖的高度，独立于列表为展开态预留的固定内边距。 */
    internal var searchFadeHeight = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override var roundEdges: RoundEdges? = null
        set(value) {
            field = value
            if (value != null && willNotDraw()) setWillNotDraw(false)
        }

    override fun draw(canvas: Canvas) {
        val edges = roundEdges ?: return super.draw(canvas)
        edges.draw(this, canvas) { super.draw(canvas) }
    }
}

/** 按设置页的尺寸扩展滚动区域，不拆卸已挂载的翻页容器，也不移动固定底栏。 */
class RoundEdges internal constructor(view: View, private val listEffect: Boolean) {
    private val mask = if (listEffect) RoundChoiceListOverlay.EdgeMask() else null
    private val viewport = RoundChoiceListOverlay.Viewport(view.paddingTop, view.paddingBottom)
    internal var hasArcScrollbar = false
        private set
    private var fullPage = false
    private var clipCleared = false
    private var lockedNoExpand = false
    private var topFade = 0
    private var bottomFade = 0

    internal inline fun draw(view: ViewGroup, canvas: Canvas, content: () -> Unit) {
        val mask = mask ?: return content()
        // 固定页签和弹层只在还能滚动的一侧渐隐，首末项仍能完整露出。
        val top: Int
        val bottom: Int
        if (!fullPage) {
            val length = minOf(view.height / 8, (16f * view.resources.displayMetrics.density + .5f).toInt())
            val covered = (view as? RoundRecyclerView)?.searchFadeHeight ?: 0
            top = if (view.canScrollVertically(-1)) maxOf(length, covered) else 0
            bottom = if (view.canScrollVertically(1)) length else 0
        } else {
            top = topFade
            bottom = bottomFade
        }
        if (top == 0 && bottom == 0) return content()
        // 每次绘制按当前真实高度更新遮罩，避免 expand 后首次重绘沿用旧高度导致底部裁切或错位。
        mask.update(view.height, top, bottom)
        mask.draw(canvas, view.width, view.scrollY, content)
    }

    internal fun sync(activity: Activity, view: ViewGroup) {
        var host: View = view
        var swipe: SwipeRefreshLayout? = null
        var offset = 0
        while (true) {
            val parent = host.parent as? ViewGroup ?: return
            if (parent is RelativeLayout) {
                val below = (host.layoutParams as? RelativeLayout.LayoutParams)?.rules?.get(RelativeLayout.BELOW) ?: 0
                if (RoundChoiceListOverlay.isPromoted(host) || below == R.id.top ||
                    (below != 0 && parent.findViewById<View>(R.id.top)?.parent === parent)) break
            }
            if (parent is SwipeRefreshLayout) swipe = parent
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
        val anchored = lp.rules[RelativeLayout.BELOW] == R.id.top || RoundChoiceListOverlay.isPromoted(host)
        if ((listColumn && offset > 0) || RoundChoiceListOverlay.hasFloatingTopOverlay(view)) lockedNoExpand = true
        // 渐隐关闭或存在顶部筛选条时保留顶栏下方约束，避免滚动文字叠印或自动收放时震荡跳变。
        val expand = RoundListEffectMath.shouldExpandBehindTitle(
            listEffect = listEffect,
            anchored = anchored,
            topMargin = lp.topMargin,
            isPager = pager,
            offset = offset,
            lockedNoExpand = lockedNoExpand
        )
        RoundChoiceListOverlay.promoteToFullBleed(host, expand)
        if (expand) {
            if (root.indexOfChild(top) < root.indexOfChild(host)) top.bringToFront()
            RoundChoiceListOverlay.styleScrollingTopbar(activity, top)
        }
        val spec = viewport.sync(activity, root, top, view, swipe, behindTitle = expand)
        // API 19 没有 ViewGroup.getClipToPadding，RecyclerView 自带兼容实现。
        val clips = when {
            view is RecyclerView -> view.clipToPadding
            Build.VERSION.SDK_INT >= 21 -> view.clipToPadding
            else -> !clipCleared
        }
        if (clips) view.clipToPadding = false
        clipCleared = true
        if (view.willNotDraw()) view.setWillNotDraw(false)
        fullPage = expand
        topFade = spec.topFade
        bottomFade = spec.bottomFade
        RoundChoiceListOverlay.syncRoundEdgeScrollbar(activity, view, root)
        hasArcScrollbar = true
    }
}
