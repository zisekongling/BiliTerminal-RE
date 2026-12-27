package com.RobinNotBad.BiliClient.ui.widget

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.RelativeLayout
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.RoundChoiceListMath
import java.util.WeakHashMap

/**
 * Wear OS 风格圆屏列表与滚动阅读叠加层（26.12.26）。
 *
 * 只在「圆屏适配」开启时生效，方屏直接 return、零开销：
 * 1. [install]：用于单列卡片 `RecyclerView`（兼容直挂在 `RelativeLayout` 或包在
 *    `activity_simple_refresh.xml` 的 `LinearLayout`/`SwipeRefreshLayout` 内）；
 *    去掉 `layout_below="@id/top"` 让列表铺满整圆（`clipToPadding = false`），
 *    顶栏固定高位时钟 + `< 标题` 背后垫柔和渐变遮罩，卡片按 [RoundChoiceListMath]
 *    平滑缩放（100% → 72%）与淡出（100% → 45%）并闭合行距，右侧绘制弧形滚动条。
 *    对偏高卡片可传 `useNearestEdge = true`，改按离圆心最近一边计算避免整张缩糊。
 * 2. [installScrollView]：用于正文/表单/详情 `ScrollView`（不做缩放，避免文字发糊），
 *    统一提供满圆无硬切边滚动、固定高位顶栏柔和渐变遮罩、可选横向安全留白与右侧弧形滚动条。
 */
object RoundChoiceListOverlay {

    private val owned = WeakHashMap<View, Boolean>()

    /** 该容器是否已由本叠加层接管（供 `RoundListEffect` 跳过，避免双重缩放）。 */
    fun owns(view: View): Boolean = owned.containsKey(view)

    /** 在包含 `@id/top` 与目标 `recyclerView` 的页面上挂载圆屏列表效果。 */
    fun install(
        activity: Activity,
        recyclerView: RecyclerView,
        useNearestEdge: Boolean = false
    ) {
        if (!RoundScreenCompat.isRoundModeEnabled(activity)) return
        if (owned.containsKey(recyclerView)) return

        val (parent, host, swipe) = findRelativeHost(recyclerView) ?: return
        val top = parent.findViewById<View>(R.id.top) ?: return
        owned[recyclerView] = true

        // 1. 移除外层容器的 layout_below，让列表直通圆盘顶底边缘，消除水平硬切线
        promoteToFullBleed(host)
        recyclerView.clipToPadding = false
        recyclerView.clipChildren = false
        recyclerView.isVerticalScrollBarEnabled = false
        recyclerView.overScrollMode = View.OVER_SCROLL_ALWAYS

        // 预布局相邻屏外行，防止缩小时边缘卡片突然闪出
        (recyclerView.layoutManager as? CustomLinearManager)?.roundListSpacing = true

        // 2. 插入柔和渐变遮罩（位于内容容器之上、top 之下）与右侧弧形滚动条
        val scrimOverlay = attachScrimBelowTop(activity, parent, top)
        val scrollbarOverlay = attachArcScrollbar(activity, parent) {
            if (recyclerView.visibility != View.VISIBLE) {
                Triple(0, 0, 0)
            } else {
                Triple(
                    recyclerView.computeVerticalScrollOffset(),
                    recyclerView.computeVerticalScrollExtent(),
                    recyclerView.computeVerticalScrollRange()
                )
            }
        }

        val state = ListState(recyclerView, parent, top, swipe, scrimOverlay, scrollbarOverlay, useNearestEdge)
        val refreshTask = Runnable {
            state.refreshPending = false
            if (!recyclerView.isAttachedToWindow) return@Runnable
            syncAdapterObserver(state)
            syncListPaddingAndScrim(state)
            applyTransforms(state)
            state.scrollbarOverlay.invalidate()
        }
        state.refreshTask = refreshTask

        val dataObserver = object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() = scheduleListRefresh(state)
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = scheduleListRefresh(state)
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) = scheduleListRefresh(state)
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = scheduleListRefresh(state)
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = scheduleListRefresh(state)
            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) = scheduleListRefresh(state)
        }
        state.dataObserver = dataObserver

        val recycleListener = object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) = Unit
            override fun onChildViewDetachedFromWindow(view: View) = resetRow(view)
        }
        val scrollListener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                syncAdapterObserver(state)
                applyTransforms(state)
                state.scrollbarOverlay.invalidate()
            }
        }
        val rvLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncAdapterObserver(state)
            scheduleListRefresh(state)
        }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            syncAdapterObserver(state)
            syncListPaddingAndScrim(state)
            applyTransforms(state)
            state.scrollbarOverlay.invalidate()
        }

        recyclerView.addOnChildAttachStateChangeListener(recycleListener)
        recyclerView.addOnScrollListener(scrollListener)
        recyclerView.addOnLayoutChangeListener(rvLayoutListener)
        recyclerView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
                syncAdapterObserver(state)
                scheduleListRefresh(state)
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (parent.viewTreeObserver.isAlive) {
                    parent.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
                detachAdapterObserver(state)
                recyclerView.removeCallbacks(refreshTask)
                state.refreshPending = false
                owned.remove(recyclerView)
            }
        })
        if (recyclerView.isAttachedToWindow) {
            parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            syncAdapterObserver(state)
            scheduleListRefresh(state)
        }
    }

    /**
     * 在 `ScrollView` / `RotaryScrollView` 阅读或表单页上挂载满圆滚动遮罩与弧形滚动条。
     * 不对内容做缩放，保持正文与输入框清晰稳定。
     *
     * @param horizontalInsetRatio 左右安全内边距占屏宽比例（例如公告正文 `0.10f` 可同时保证
     *   首行与末行完全落在圆弧内，且全程行宽恒定不重排换行）。
     */
    fun installScrollView(
        activity: Activity,
        scrollView: ScrollView,
        horizontalInsetRatio: Float = 0f
    ) {
        if (!RoundScreenCompat.isRoundModeEnabled(activity)) return
        if (owned.containsKey(scrollView)) return

        val (parent, host, _) = findRelativeHost(scrollView) ?: return
        val top = parent.findViewById<View>(R.id.top) ?: return
        owned[scrollView] = true

        promoteToFullBleed(host)
        scrollView.clipToPadding = false
        scrollView.clipChildren = false
        scrollView.isVerticalScrollBarEnabled = false
        scrollView.overScrollMode = View.OVER_SCROLL_ALWAYS

        val scrimOverlay = attachScrimBelowTop(activity, parent, top)
        val scrollbarOverlay = attachArcScrollbar(activity, parent) {
            val child = scrollView.getChildAt(0)
            if (child == null || scrollView.visibility != View.VISIBLE) {
                Triple(0, 0, 0)
            } else {
                val range = child.height + scrollView.paddingTop + scrollView.paddingBottom
                Triple(scrollView.scrollY, scrollView.height, range)
            }
        }

        val state = ScrollState(
            scrollView = scrollView,
            parent = parent,
            top = top,
            scrimOverlay = scrimOverlay,
            scrollbarOverlay = scrollbarOverlay,
            horizontalInsetRatio = horizontalInsetRatio.coerceIn(0f, 0.2f)
        )
        val refreshTask = Runnable {
            state.refreshPending = false
            if (!scrollView.isAttachedToWindow) return@Runnable
            syncScrollChildObserver(state)
            syncScrollPaddingAndScrim(state)
            state.scrollbarOverlay.invalidate()
        }
        state.refreshTask = refreshTask
        state.childLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            scheduleScrollRefresh(state)
        }
        val scrollListener = ViewTreeObserver.OnScrollChangedListener {
            state.scrollbarOverlay.invalidate()
        }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            syncScrollChildObserver(state)
            syncScrollPaddingAndScrim(state)
            state.scrollbarOverlay.invalidate()
        }

        scrollView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
                scrollView.viewTreeObserver.addOnScrollChangedListener(scrollListener)
                syncScrollChildObserver(state)
                scheduleScrollRefresh(state)
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (parent.viewTreeObserver.isAlive) {
                    parent.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
                if (scrollView.viewTreeObserver.isAlive) {
                    scrollView.viewTreeObserver.removeOnScrollChangedListener(scrollListener)
                }
                detachScrollChildObserver(state)
                scrollView.removeCallbacks(refreshTask)
                state.refreshPending = false
                owned.remove(scrollView)
            }
        })

        if (scrollView.isAttachedToWindow) {
            parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            scrollView.viewTreeObserver.addOnScrollChangedListener(scrollListener)
            syncScrollChildObserver(state)
            scheduleScrollRefresh(state)
        }
    }

    /** 查找目标滚动视图在含 `@id/top` 的 `RelativeLayout` 下的直接子宿主及可选 `SwipeRefreshLayout`。 */
    private fun findRelativeHost(target: View): Triple<RelativeLayout, View, SwipeRefreshLayout?>? {
        var current: View = target
        var swipe: SwipeRefreshLayout? = null
        while (true) {
            val p = current.parent as? View ?: return null
            if (p is SwipeRefreshLayout && swipe == null) {
                swipe = p
            }
            if (p is RelativeLayout && p.findViewById<View>(R.id.top) != null) {
                return Triple(p, current, swipe)
            }
            current = p
        }
    }

    private fun promoteToFullBleed(host: View) {
        val lp = host.layoutParams as? RelativeLayout.LayoutParams ?: return
        lp.removeRule(RelativeLayout.BELOW)
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT
        host.layoutParams = lp
    }

    private fun attachScrimBelowTop(
        context: Context,
        parent: RelativeLayout,
        top: View
    ): ScrimOverlayView {
        val scrim = ScrimOverlayView(context)
        val lp = RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        val topIndex = parent.indexOfChild(top)
        parent.addView(scrim, topIndex.coerceAtLeast(0), lp)
        top.bringToFront()
        return scrim
    }

    private fun attachArcScrollbar(
        context: Context,
        parent: RelativeLayout,
        metricsProvider: () -> Triple<Int, Int, Int>
    ): ArcScrollbarOverlayView {
        val scrollbar = ArcScrollbarOverlayView(context, metricsProvider)
        val lp = RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        parent.addView(scrollbar, lp)
        return scrollbar
    }

    private fun syncAdapterObserver(state: ListState) {
        val current = state.recyclerView.adapter
        if (current === state.observedAdapter) return
        detachAdapterObserver(state)
        val observer = state.dataObserver ?: return
        if (current != null) {
            current.registerAdapterDataObserver(observer)
            state.observedAdapter = current
        }
    }

    private fun detachAdapterObserver(state: ListState) {
        val old = state.observedAdapter ?: return
        val observer = state.dataObserver ?: return
        runCatching { old.unregisterAdapterDataObserver(observer) }
        state.observedAdapter = null
    }

    private fun scheduleListRefresh(state: ListState) {
        val task = state.refreshTask ?: return
        if (state.refreshPending) return
        state.refreshPending = true
        state.recyclerView.post(task)
    }

    private fun syncScrollChildObserver(state: ScrollState) {
        val child = state.scrollView.getChildAt(0)
        if (child === state.observedChild) return
        detachScrollChildObserver(state)
        val listener = state.childLayoutListener ?: return
        if (child != null) {
            child.addOnLayoutChangeListener(listener)
            state.observedChild = child
        }
    }

    private fun detachScrollChildObserver(state: ScrollState) {
        val old = state.observedChild ?: return
        val listener = state.childLayoutListener ?: return
        old.removeOnLayoutChangeListener(listener)
        state.observedChild = null
    }

    private fun scheduleScrollRefresh(state: ScrollState) {
        val task = state.refreshTask ?: return
        if (state.refreshPending) return
        state.refreshPending = true
        state.scrollView.post(task)
    }

    private class ListState(
        val recyclerView: RecyclerView,
        val parent: View,
        val top: View,
        val swipe: SwipeRefreshLayout?,
        val scrimOverlay: ScrimOverlayView,
        val scrollbarOverlay: ArcScrollbarOverlayView,
        val useNearestEdge: Boolean
    ) {
        val spacing = RoundChoiceListMath.RowSpacing()
        val loc = IntArray(2)
        val parentLoc = IntArray(2)
        var lastTopPad = -1
        var lastBottomPad = -1
        var lastProgressTop = -1
        var observedAdapter: RecyclerView.Adapter<*>? = null
        var dataObserver: RecyclerView.AdapterDataObserver? = null
        var refreshTask: Runnable? = null
        var refreshPending = false
    }

    private class ScrollState(
        val scrollView: ScrollView,
        val parent: View,
        val top: View,
        val scrimOverlay: ScrimOverlayView,
        val scrollbarOverlay: ArcScrollbarOverlayView,
        val horizontalInsetRatio: Float
    ) {
        var lastPadL = -1
        var lastPadT = -1
        var lastPadR = -1
        var lastPadB = -1
        var observedChild: View? = null
        var childLayoutListener: View.OnLayoutChangeListener? = null
        var refreshTask: Runnable? = null
        var refreshPending = false
    }

    /** 仅在高度真正变化时更新 padding 与下拉刷新圈位置，避免触发无限 layout 循环。 */
    private fun syncListPaddingAndScrim(state: ListState) {
        val rv = state.recyclerView
        val parentH = state.parent.height
        if (parentH <= 0 || rv.height <= 0) return

        val topBottom = if (state.top.bottom > 0) state.top.bottom else ToolsUtil.dp2px(46f)
        val topPad = topBottom + ToolsUtil.dp2px(4f)
        // 若底部另有可见入口条（如反馈统计条），RecyclerView 已被顶起，不再额外预留 24%
        val rvClippedBottom = (parentH - (rv.bottom + (state.swipe?.top ?: 0)))
        val bottomPad = if (rvClippedBottom > ToolsUtil.dp2px(12f)) {
            ToolsUtil.dp2px(10f)
        } else {
            (parentH * 0.24f).toInt()
        }

        if (topPad != state.lastTopPad || bottomPad != state.lastBottomPad) {
            state.lastTopPad = topPad
            state.lastBottomPad = bottomPad
            rv.setPadding(rv.paddingLeft, topPad, rv.paddingRight, bottomPad)
            state.scrimOverlay.updateHeights(
                topHeightPx = topBottom + ToolsUtil.dp2px(12f),
                bottomHeightPx = if (rvClippedBottom > ToolsUtil.dp2px(12f)) 0 else ToolsUtil.dp2px(30f)
            )
        }

        val swipe = state.swipe
        if (swipe != null && topBottom != state.lastProgressTop) {
            state.lastProgressTop = topBottom
            swipe.setProgressViewOffset(
                false,
                topBottom + ToolsUtil.dp2px(2f),
                topBottom + ToolsUtil.dp2px(44f)
            )
        }
    }

    private fun syncScrollPaddingAndScrim(state: ScrollState) {
        val sv = state.scrollView
        val parentW = state.parent.width
        val parentH = state.parent.height
        if (parentW <= 0 || parentH <= 0) return

        val topBottom = if (state.top.bottom > 0) state.top.bottom else ToolsUtil.dp2px(46f)
        val padL = (parentW * state.horizontalInsetRatio).toInt()
        val padR = padL
        val padT = topBottom + ToolsUtil.dp2px(6f)
        val padB = (parentH * 0.24f).toInt()

        if (padL != state.lastPadL || padT != state.lastPadT ||
            padR != state.lastPadR || padB != state.lastPadB
        ) {
            state.lastPadL = padL
            state.lastPadT = padT
            state.lastPadR = padR
            state.lastPadB = padB
            sv.setPadding(padL, padT, padR, padB)
            state.scrimOverlay.updateHeights(
                topHeightPx = topBottom + ToolsUtil.dp2px(12f),
                bottomHeightPx = ToolsUtil.dp2px(30f)
            )
        }
    }

    /** 按条目离屏幕圆心距离做等比缩放与淡出，并用 RowSpacing 闭合行距。 */
    private fun applyTransforms(state: ListState) {
        val rv = state.recyclerView
        val winH = state.parent.height
        val winW = state.parent.width
        if (winH <= 0 || winW <= 0) return
        val count = rv.childCount
        if (count == 0) return

        rv.getLocationInWindow(state.loc)
        state.parent.getLocationInWindow(state.parentLoc)
        val rvOffsetY = state.loc[1] - state.parentLoc[1]
        val centerY = winH * 0.5f - rvOffsetY
        val radius = minOf(winW, winH) * 0.5f

        for (i in 0 until count) {
            val row = rv.getChildAt(i)
            if (row.visibility != View.VISIBLE || row.height <= 0) {
                resetRow(row)
                continue
            }
            val transform = if (state.useNearestEdge) {
                RoundChoiceListMath.transformForNearest(row.top.toFloat(), row.height, centerY, radius)
            } else {
                RoundChoiceListMath.transformFor(row.top + row.height * 0.5f, centerY, radius)
            }
            row.scaleX = transform.scale
            row.scaleY = transform.scale
            row.alpha = transform.alpha
        }

        // 从最接近圆心的分界点向两侧闭合因缩放产生的垂直空隙
        var split = 0
        while (split < count) {
            val row = rv.getChildAt(split)
            if (row.top + row.height * 0.5f >= centerY) break
            split++
        }
        state.spacing.reset()
        for (i in split - 1 downTo 0) {
            val row = rv.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = state.spacing.offset(row.height, row.scaleY)
            }
        }
        state.spacing.reset()
        for (i in split until count) {
            val row = rv.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = -state.spacing.offset(row.height, row.scaleY)
            }
        }
    }

    private fun resetRow(row: View) {
        if (row.translationY != 0f) row.translationY = 0f
        if (row.scaleX != 1f) row.scaleX = 1f
        if (row.scaleY != 1f) row.scaleY = 1f
        if (row.alpha != 1f) row.alpha = 1f
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    /** 顶部与底部柔和渐变遮罩，位于列表/正文之上、固定顶栏之下。 */
    private class ScrimOverlayView(context: Context) : View(context) {
        private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var topHeightPx = 0
        private var bottomHeightPx = 0
        private var lastBg = 0
        private var lastW = 0
        private var lastH = 0

        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun updateHeights(topHeightPx: Int, bottomHeightPx: Int) {
            if (this.topHeightPx == topHeightPx && this.bottomHeightPx == bottomHeightPx) return
            this.topHeightPx = topHeightPx
            this.bottomHeightPx = bottomHeightPx
            rebuildShaders()
            invalidate()
        }

        private fun rebuildShaders() {
            if (height <= 0 || width <= 0) return
            val bg = ColorScheme.BACKGROUND
            lastBg = bg
            lastW = width
            lastH = height
            if (topHeightPx > 0) {
                topPaint.shader = LinearGradient(
                    0f, 0f, 0f, topHeightPx.toFloat(),
                    intArrayOf(
                        withAlpha(bg, 0xEB),
                        withAlpha(bg, 0x8F),
                        withAlpha(bg, 0x00)
                    ),
                    floatArrayOf(0f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            if (bottomHeightPx > 0) {
                bottomPaint.shader = LinearGradient(
                    0f, (height - bottomHeightPx).toFloat(), 0f, height.toFloat(),
                    intArrayOf(
                        withAlpha(bg, 0x00),
                        withAlpha(bg, 0x5C)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            rebuildShaders()
        }

        override fun onDraw(canvas: Canvas) {
            if (width <= 0 || height <= 0) return
            if (lastBg != ColorScheme.BACKGROUND || lastW != width || lastH != height) {
                rebuildShaders()
            }
            if (topHeightPx > 0) {
                canvas.drawRect(0f, 0f, width.toFloat(), topHeightPx.toFloat(), topPaint)
            }
            if (bottomHeightPx > 0) {
                canvas.drawRect(
                    0f, (height - bottomHeightPx).toFloat(),
                    width.toFloat(), height.toFloat(), bottomPaint
                )
            }
        }
    }

    /** 右侧边缘弧形滚动条（Wear OS 风格），无需滚动时自动隐藏。 */
    private class ArcScrollbarOverlayView(
        context: Context,
        private val metricsProvider: () -> Triple<Int, Int, Int>
    ) : View(context) {
        private val arcRect = RectF()
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = ToolsUtil.dp2px(3.5f).toFloat()
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = ToolsUtil.dp2px(3.5f).toFloat()
        }
        private val insetPx = ToolsUtil.dp2px(7f).toFloat()

        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val diameter = minOf(w, h).toFloat()
            val left = (w - diameter) * 0.5f + insetPx
            val top = (h - diameter) * 0.5f + insetPx
            arcRect.set(left, top, left + diameter - insetPx * 2f, top + diameter - insetPx * 2f)
        }

        override fun onDraw(canvas: Canvas) {
            if (arcRect.isEmpty) return
            val (offset, extent, range) = metricsProvider()
            val thumb = RoundChoiceListMath.arcThumb(offset, extent, range) ?: return

            val isLight = ColorUtils.calculateLuminance(ColorScheme.BACKGROUND) >= 0.5
            trackPaint.color = withAlpha(ColorScheme.TEXT_PRIMARY, 0x36)
            thumbPaint.color = withAlpha(
                if (isLight) ColorScheme.CARD else ColorScheme.TEXT_PRIMARY,
                0xEE
            )

            canvas.drawArc(
                arcRect,
                RoundChoiceListMath.SCROLLBAR_START_DEG,
                RoundChoiceListMath.SCROLLBAR_END_DEG - RoundChoiceListMath.SCROLLBAR_START_DEG,
                false,
                trackPaint
            )
            canvas.drawArc(
                arcRect,
                thumb.startDeg,
                thumb.sweepDeg,
                false,
                thumbPaint
            )
        }
    }
}
