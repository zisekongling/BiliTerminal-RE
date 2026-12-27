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

/** 只处理滚动子项，固定栏、下拉刷新指示器和窗口壁纸不参与合成。 */
internal interface RoundEdgeHost {
    var roundEdges: RoundEdges?
}

open class RoundScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.scrollViewStyle
) : ScrollView(context, attrs, defStyleAttr), RoundEdgeHost {
    override var roundEdges: RoundEdges? = null

    override fun dispatchDraw(canvas: Canvas) {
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

    override fun dispatchDraw(canvas: Canvas) {
        val edges = roundEdges ?: return super.dispatchDraw(canvas)
        edges.draw(this, canvas) { super.dispatchDraw(canvas) }
    }
}

/** 按设置页的尺寸扩展滚动区域，不拆卸已挂载的翻页容器，也不移动固定底栏。 */
class RoundEdges internal constructor(view: View) {
    private val mask = RoundChoiceListOverlay.EdgeMask()
    private val originalTop = view.paddingTop
    private val originalBottom = view.paddingBottom
    private var progressTop = -1
    private var fullPage = false

    internal inline fun draw(view: ViewGroup, canvas: Canvas, content: () -> Unit) {
        // 固定页签或弹层不能越过自己的边界，保留原有局部上沿渐隐。
        if (!fullPage) {
            if (!view.canScrollVertically(-1)) return content()
            val length = minOf(view.height / 8, (16f * view.resources.displayMetrics.density + .5f).toInt())
            mask.update(view.height, length, 0)
        }
        mask.draw(canvas, view.width, view.scrollY, content)
    }

    internal fun sync(activity: Activity, view: ViewGroup) {
        var host: View = view
        var swipe: SwipeRefreshLayout? = null
        var offset = 0
        while (true) {
            val parent = host.parent as? ViewGroup ?: return
            if (parent is RelativeLayout && (host.layoutParams as? RelativeLayout.LayoutParams)
                    ?.rules?.get(RelativeLayout.BELOW) == R.id.top) break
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
        if (host !== view && host !== swipe && !pager && !(host is LinearLayout && swipe?.parent === host)) return
        if (lp.topMargin > 0) return
        val lift = if (offset == 0 || pager) top.height else 0
        if (lp.topMargin != -lift) {
            lp.topMargin = -lift
            host.layoutParams = lp
        }
        if (lift > 0 && root.indexOfChild(top) < root.indexOfChild(host)) {
            top.bringToFront()
            RoundChoiceListOverlay.styleScrollingTopbar(activity, top)
        }
        val density = view.resources.displayMetrics.density
        fun dp(n: Int) = (n * density + .5f).toInt()
        val fixedBottom = root.height - host.bottom > dp(12) ||
            (host is LinearLayout && swipe != null && host.height - swipe.bottom > dp(12))
        val spec = RoundListEffectMath.edges(root.height, lift, density, fixedBottom, view is RecyclerView)
        // API 19 没有 ViewGroup.getClipToPadding，RecyclerView 自带兼容实现。
        val clips = when {
            view is RecyclerView -> view.clipToPadding
            Build.VERSION.SDK_INT >= 21 -> view.clipToPadding
            else -> !fullPage
        }
        if (clips) view.clipToPadding = false
        // 焦点菜单自己留出半屏，确保首末行能停在正中。
        if (view !is RotaryScrollView || !view.centeredRows) {
            val start = maxOf(originalTop, spec.start)
            val end = maxOf(originalBottom, spec.end)
            if (start != view.paddingTop || end != view.paddingBottom) {
                view.setPadding(view.paddingLeft, start, view.paddingRight, end)
            }
        }
        if (swipe != null && progressTop != lift) {
            progressTop = lift
            swipe.setProgressViewOffset(false, lift + dp(2), lift + dp(44))
        }
        fullPage = true
        mask.update(view.height, spec.topFade, spec.bottomFade)
    }
}
