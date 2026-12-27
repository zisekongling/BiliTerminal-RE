package com.RobinNotBad.BiliClient.ui.widget

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.BackgroundImage
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.RoundListEffectMath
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
 *    卡片按 [RoundChoiceListMath] 平滑缩放（100% → 72%）与淡出（100% → 45%）并闭合行距。
 *    对偏高卡片可传 `useNearestEdge = true`，改按离圆心最近一边计算避免整张缩糊。
 * 2. [installScrollView]：用于正文/表单/设置主页 `ScrollView`；
 *    可选传 `fisheyeContainer` 只对容器内卡片做鱼眼缩放（如设置主页），正文/输入框保持清晰。
 *
 * 自适应外观（26.12.27）：
 * - 纯色主题无壁纸/光晕时，顶部/底部用主题底色 `ColorScheme.BACKGROUND` 渐变遮罩（零 `saveLayer` 开销）；
 * - 启用背景图/弥散光晕/液态玻璃时，改用 `DST_OUT` 透明通道渐隐滚动内容本身，不再往壁纸上盖白雾；
 * - 顶栏标题、返回箭头、非胶囊时钟与弧形滚动条统一按顶部实际合成亮度切换白字或深字；
 * - 弧形滚动条直接挂在 `window.decorView`，紧贴表盘物理外圈（约 3dp），不受 `PADDING_H` 影响而二次内缩。
 */
object RoundChoiceListOverlay {

    // 临时分离不会注销挂载监听，保留弱键以免重新挂载时重复安装。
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

        // 2. 按背景模式选择纯色遮罩或 DST_OUT 透明渐隐，并挂接物理边缘弧形滚动条
        val (style, hasBackdrop) = resolveStyle(activity)
        val fadeController = installFadeController(activity, parent, host, top, style.scrimMode)
        applyTopbarStyle(top, style, hasBackdrop)
        val scrollbarHost = resolveScrollbarHost(activity, parent)
        val scrollbarOverlay = attachArcScrollbar(activity, scrollbarHost, style) {
            if (!recyclerView.isAttachedToWindow || !recyclerView.isShown || recyclerView.visibility != View.VISIBLE) {
                Triple(0, 0, 0)
            } else {
                Triple(
                    recyclerView.computeVerticalScrollOffset(),
                    recyclerView.computeVerticalScrollExtent(),
                    recyclerView.computeVerticalScrollRange()
                )
            }
        }

        val state = ListState(
            activity = activity,
            recyclerView = recyclerView,
            parent = parent,
            top = top,
            swipe = swipe,
            fadeController = fadeController,
            scrollbarHost = scrollbarHost,
            scrollbarOverlay = scrollbarOverlay,
            useNearestEdge = useNearestEdge
        )
        val refreshTask = Runnable {
            state.refreshPending = false
            if (!recyclerView.isAttachedToWindow) return@Runnable
            refreshTopbarAndScrollbarStyle(state.activity, state.top, state.scrollbarOverlay)
            syncAdapterObserver(state)
            syncListPaddingAndScrim(state)
            applyListTransforms(state)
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
                applyListTransforms(state)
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
            applyListTransforms(state)
            state.scrollbarOverlay.invalidate()
        }

        recyclerView.addOnChildAttachStateChangeListener(recycleListener)
        recyclerView.addOnScrollListener(scrollListener)
        recyclerView.addOnLayoutChangeListener(rvLayoutListener)
        recyclerView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                ensureScrollbarAttached(state.scrollbarHost, state.scrollbarOverlay)
                parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
                syncAdapterObserver(state)
                scheduleListRefresh(state)
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (parent.viewTreeObserver.isAlive) {
                    parent.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
                detachScrollbar(v, state.scrollbarHost, state.scrollbarOverlay)
                detachAdapterObserver(state)
                recyclerView.removeCallbacks(refreshTask)
                state.refreshPending = false
            }
        })
        if (recyclerView.isAttachedToWindow) {
            parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            syncAdapterObserver(state)
            scheduleListRefresh(state)
        }
    }

    /**
     * 在 `ScrollView` / `RotaryScrollView` 阅读、表单或设置主页上挂载满圆滚动渐隐与弧形滚动条。
     *
     * @param horizontalInsetRatio 左右安全内边距占屏宽比例（例如公告正文 `0.10f` 可同时保证
     *   首行与末行完全落在圆弧内，且全程行宽恒定不重排换行）。
     * @param fisheyeContainer 可选：仅对该容器内的直接子卡片应用 `transformForNearest` 鱼眼缩放与
     *   行距闭合（如 `SettingMainActivity` 的 `settings_container`），不影响上方搜索框或纯文本阅读。
     */
    fun installScrollView(
        activity: Activity,
        scrollView: ScrollView,
        horizontalInsetRatio: Float = 0f,
        fisheyeContainer: ViewGroup? = null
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
        fisheyeContainer?.clipChildren = false
        fisheyeContainer?.clipToPadding = false

        val (style, hasBackdrop) = resolveStyle(activity)
        val fadeController = installFadeController(activity, parent, host, top, style.scrimMode)
        applyTopbarStyle(top, style, hasBackdrop)
        val scrollbarHost = resolveScrollbarHost(activity, parent)
        val scrollbarOverlay = attachArcScrollbar(activity, scrollbarHost, style) {
            val child = scrollView.getChildAt(0)
            if (child == null || !scrollView.isAttachedToWindow || !scrollView.isShown || scrollView.visibility != View.VISIBLE) {
                Triple(0, 0, 0)
            } else {
                val range = child.height + scrollView.paddingTop + scrollView.paddingBottom
                Triple(scrollView.scrollY, scrollView.height, range)
            }
        }

        val state = ScrollState(
            activity = activity,
            scrollView = scrollView,
            parent = parent,
            top = top,
            fadeController = fadeController,
            scrollbarHost = scrollbarHost,
            scrollbarOverlay = scrollbarOverlay,
            horizontalInsetRatio = horizontalInsetRatio.coerceIn(0f, 0.2f),
            fisheyeContainer = fisheyeContainer
        )
        val refreshTask = Runnable {
            state.refreshPending = false
            if (!scrollView.isAttachedToWindow) return@Runnable
            refreshTopbarAndScrollbarStyle(state.activity, state.top, state.scrollbarOverlay)
            syncScrollChildObserver(state)
            syncScrollPaddingAndScrim(state)
            applyContainerTransforms(state)
            state.scrollbarOverlay.invalidate()
        }
        state.refreshTask = refreshTask
        state.childLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            scheduleScrollRefresh(state)
        }
        val scrollListener = ViewTreeObserver.OnScrollChangedListener {
            applyContainerTransforms(state)
            state.scrollbarOverlay.invalidate()
        }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            syncScrollChildObserver(state)
            syncScrollPaddingAndScrim(state)
            applyContainerTransforms(state)
            state.scrollbarOverlay.invalidate()
        }

        scrollView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                ensureScrollbarAttached(state.scrollbarHost, state.scrollbarOverlay)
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
                detachScrollbar(v, state.scrollbarHost, state.scrollbarOverlay)
                resetContainerRows(state.fisheyeContainer)
                detachScrollChildObserver(state)
                scrollView.removeCallbacks(refreshTask)
                state.refreshPending = false
            }
        })

        if (scrollView.isAttachedToWindow) {
            parent.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            scrollView.viewTreeObserver.addOnScrollChangedListener(scrollListener)
            syncScrollChildObserver(state)
            scheduleScrollRefresh(state)
        }
    }

    /** 按当前窗口背景（纯色 / 光晕 / 自定义壁纸 / 液态玻璃）解析遮罩模式与顶栏配色。 */
    private fun resolveStyle(activity: Activity): Pair<RoundChoiceListMath.TopbarStyle, Boolean> {
        val nightMode = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isLightNight = nightMode == Configuration.UI_MODE_NIGHT_NO
        val hasBackdrop = ColorScheme.hasWindowBackdrop()
        val allowWallpaper = UiStyle.current() != UiStyle.STRICT || UiStyle.isLiquid()
        val sampledTop = if (hasBackdrop && allowWallpaper && BackgroundImage.isEnabled()) {
            BackgroundImage.topAverageColor(isLightNight)
        } else {
            null
        }
        val style = RoundChoiceListMath.resolveTopbarStyle(
            themeBackground = ColorScheme.BACKGROUND,
            hasBackdrop = hasBackdrop,
            sampledTopColor = sampledTop
        )
        return style to hasBackdrop
    }

    internal fun styleScrollingTopbar(activity: Activity, top: View) {
        val (style, hasBackdrop) = resolveStyle(activity)
        applyTopbarStyle(top, style, hasBackdrop)
    }

    private fun refreshTopbarAndScrollbarStyle(
        activity: Activity,
        top: View,
        scrollbarOverlay: ArcScrollbarOverlayView
    ) {
        val (style, hasBackdrop) = resolveStyle(activity)
        applyTopbarStyle(top, style, hasBackdrop)
        scrollbarOverlay.applyStyle(style)
    }

    private fun applyTopbarStyle(
        top: View,
        style: RoundChoiceListMath.TopbarStyle,
        hasBackdrop: Boolean
    ) {
        val shadowRadius = if (hasBackdrop) ToolsUtil.dp2px(2f).toFloat() else 0f
        val shadowDy = if (hasBackdrop) ToolsUtil.dp2px(0.5f).toFloat() else 0f
        val shadowColor = if (hasBackdrop) style.shadowColor else 0

        top.findViewById<TextView>(R.id.pageName)?.let { title ->
            title.setTextColor(style.textColor)
            TextViewCompat.setCompoundDrawableTintList(title, ColorStateList.valueOf(style.textColor))
            title.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
        }
        // 灵动岛接管时会给时钟挂胶囊背景；此时不覆盖其文字色，避免胶囊内文字隐身
        top.findViewById<TextView>(R.id.timeText)?.let { clock ->
            if (clock.background == null) {
                clock.setTextColor(style.textColor)
                clock.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor)
            }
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

    private interface FadeController {
        fun updateHeights(topHeightPx: Int, bottomHeightPx: Int)
    }

    private fun installFadeController(
        context: Context,
        parent: RelativeLayout,
        host: View,
        top: View,
        scrimMode: RoundChoiceListMath.ScrimMode
    ): FadeController {
        return if (scrimMode == RoundChoiceListMath.ScrimMode.TRANSPARENT_FADE) {
            wrapHostWithFadeLayout(context, parent, host, top)
        } else {
            attachScrimBelowTop(context, parent, top)
        }
    }

    /**
     * 壁纸/光晕/液态玻璃模式：仅把滚动宿主包进 [FadeEdgeFrameLayout]，对内容层做 `DST_OUT` 透明渐隐。
     * `R.id.top` 与窗口背景均在层外，壁纸保持完整通透且无发白横带。
     */
    private fun wrapHostWithFadeLayout(
        context: Context,
        parent: RelativeLayout,
        host: View,
        top: View
    ): FadeController {
        if (host is FadeEdgeFrameLayout) return host
        val index = parent.indexOfChild(host)
        val hostLp = host.layoutParams ?: RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        parent.removeViewAt(index)
        val wrapper = FadeEdgeFrameLayout(context)
        wrapper.clipChildren = false
        wrapper.clipToPadding = false
        wrapper.addView(
            host,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        parent.addView(wrapper, index, hostLp)
        top.bringToFront()
        return wrapper
    }

    private fun attachScrimBelowTop(
        context: Context,
        parent: RelativeLayout,
        top: View
    ): FadeController {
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

    private fun resolveScrollbarHost(activity: Activity, fallback: RelativeLayout): ViewGroup =
        activity.window?.decorView as? ViewGroup ?: fallback

    private fun attachArcScrollbar(
        context: Context,
        host: ViewGroup,
        initialStyle: RoundChoiceListMath.TopbarStyle,
        metricsProvider: () -> Triple<Int, Int, Int>
    ): ArcScrollbarOverlayView {
        val scrollbar = ArcScrollbarOverlayView(context, metricsProvider)
        scrollbar.applyStyle(initialStyle)
        ensureScrollbarAttached(host, scrollbar)
        return scrollbar
    }

    private fun ensureScrollbarAttached(host: ViewGroup, scrollbar: ArcScrollbarOverlayView) {
        if (scrollbar.parent === host) return
        (scrollbar.parent as? ViewGroup)?.removeView(scrollbar)
        val lp = if (host is RelativeLayout) {
            RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        } else {
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        host.addView(scrollbar, lp)
    }

    private fun detachScrollbar(owner: View, host: ViewGroup, scrollbar: ArcScrollbarOverlayView) {
        // 窗口销毁时祖先仍按原有的子视图数量分发分离事件，同步删除兄弟节点会让遍历读到空槽。
        // 等本轮分发结束；若列表已重新挂载，继续复用原滚动条。
        host.post {
            if (!owner.isAttachedToWindow && scrollbar.parent === host) host.removeView(scrollbar)
        }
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
        val activity: Activity,
        val recyclerView: RecyclerView,
        val parent: View,
        val top: View,
        val swipe: SwipeRefreshLayout?,
        val fadeController: FadeController,
        val scrollbarHost: ViewGroup,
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
        val activity: Activity,
        val scrollView: ScrollView,
        val parent: View,
        val top: View,
        val fadeController: FadeController,
        val scrollbarHost: ViewGroup,
        val scrollbarOverlay: ArcScrollbarOverlayView,
        val horizontalInsetRatio: Float,
        val fisheyeContainer: ViewGroup?
    ) {
        val spacing = RoundChoiceListMath.RowSpacing()
        val loc = IntArray(2)
        val parentLoc = IntArray(2)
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
        val clipped = parentH - (rv.bottom + (state.swipe?.top ?: 0))
        val edges = RoundListEffectMath.edges(
            parentH, topBottom, rv.resources.displayMetrics.density, clipped > ToolsUtil.dp2px(12f), true
        )
        val topPad = edges.start
        val bottomPad = edges.end

        if (topPad != state.lastTopPad || bottomPad != state.lastBottomPad) {
            state.lastTopPad = topPad
            state.lastBottomPad = bottomPad
            rv.setPadding(rv.paddingLeft, topPad, rv.paddingRight, bottomPad)
            state.fadeController.updateHeights(edges.topFade, edges.bottomFade)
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
        val edges = RoundListEffectMath.edges(parentH, topBottom, sv.resources.displayMetrics.density, false, false)
        val padT = edges.start
        val padB = edges.end

        if (padL != state.lastPadL || padT != state.lastPadT ||
            padR != state.lastPadR || padB != state.lastPadB
        ) {
            state.lastPadL = padL
            state.lastPadT = padT
            state.lastPadR = padR
            state.lastPadB = padB
            sv.setPadding(padL, padT, padR, padB)
            state.fadeController.updateHeights(edges.topFade, edges.bottomFade)
        }
    }

    /** 按条目离屏幕圆心距离做等比缩放与淡出，并用 RowSpacing 闭合行距。 */
    private fun applyListTransforms(state: ListState) {
        applyChildTransforms(
            container = state.recyclerView,
            parent = state.parent,
            spacing = state.spacing,
            loc = state.loc,
            parentLoc = state.parentLoc,
            useNearestEdge = state.useNearestEdge
        )
    }

    /** 可选对 `ScrollView` 内卡片容器应用鱼眼缩放（如设置主页分组卡片）。 */
    private fun applyContainerTransforms(state: ScrollState) {
        val container = state.fisheyeContainer ?: return
        applyChildTransforms(
            container = container,
            parent = state.parent,
            spacing = state.spacing,
            loc = state.loc,
            parentLoc = state.parentLoc,
            useNearestEdge = true
        )
    }

    private fun applyChildTransforms(
        container: ViewGroup,
        parent: View,
        spacing: RoundChoiceListMath.RowSpacing,
        loc: IntArray,
        parentLoc: IntArray,
        useNearestEdge: Boolean
    ) {
        val winH = parent.height
        val winW = parent.width
        if (winH <= 0 || winW <= 0) return
        val count = container.childCount
        if (count == 0) return

        container.getLocationInWindow(loc)
        parent.getLocationInWindow(parentLoc)
        val offsetY = loc[1] - parentLoc[1]
        val centerY = winH * 0.5f - offsetY
        val radius = minOf(winW, winH) * 0.5f

        for (i in 0 until count) {
            val row = container.getChildAt(i)
            if (row.visibility != View.VISIBLE || row.height <= 0) {
                resetRow(row)
                continue
            }
            val transform = if (useNearestEdge) {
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
            val row = container.getChildAt(split)
            if (row.top + row.height * 0.5f >= centerY) break
            split++
        }
        spacing.reset()
        for (i in split - 1 downTo 0) {
            val row = container.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = spacing.offset(row.height, row.scaleY)
            }
        }
        spacing.reset()
        for (i in split until count) {
            val row = container.getChildAt(i)
            if (row.visibility == View.VISIBLE && row.height > 0) {
                row.translationY = -spacing.offset(row.height, row.scaleY)
            }
        }
    }

    private fun resetContainerRows(container: ViewGroup?) {
        container ?: return
        for (i in 0 until container.childCount) {
            resetRow(container.getChildAt(i))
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

    /**
     * 壁纸/光晕/液态玻璃模式下的透明渐隐容器：
     * 只对内部滚动内容执行 `saveLayer` + `DST_OUT` 顶部/底部渐变擦除，不触碰窗口背景与固定顶栏。
     */
    private class FadeEdgeFrameLayout(context: Context) : FrameLayout(context), FadeController {
        private val mask = EdgeMask()
        private var topFade = 0
        private var bottomFade = 0

        override fun updateHeights(topHeightPx: Int, bottomHeightPx: Int) {
            if (topFade == topHeightPx && bottomFade == bottomHeightPx) return
            topFade = topHeightPx
            bottomFade = bottomHeightPx
            invalidate()
        }

        override fun dispatchDraw(canvas: Canvas) {
            mask.update(height, topFade, bottomFade)
            mask.draw(canvas, width, 0) { super.dispatchDraw(canvas) }
        }
    }

    /** 设置页和普通列表共用同一条透明度曲线。坐标随视口固定，不跟随正文滚动。 */
    internal class EdgeMask {
        private var height = 0
        private val dstOut = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = dstOut }
        private val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = dstOut }
        private var topHeightPx = 0
        private var bottomHeightPx = 0

        fun update(height: Int, topHeightPx: Int, bottomHeightPx: Int) {
            if (this.height == height && this.topHeightPx == topHeightPx && this.bottomHeightPx == bottomHeightPx) return
            this.height = height
            this.topHeightPx = topHeightPx
            this.bottomHeightPx = bottomHeightPx
            rebuildShaders()
        }

        private fun rebuildShaders() {
            if (height <= 0) return
            if (topHeightPx > 0) {
                topPaint.shader = LinearGradient(
                    0f, 0f, 0f, topHeightPx.toFloat(),
                    intArrayOf(
                        0xFF000000.toInt(),
                        0xB3000000.toInt(),
                        0x00000000
                    ),
                    floatArrayOf(0f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            if (bottomHeightPx > 0) {
                bottomPaint.shader = LinearGradient(
                    0f, (height - bottomHeightPx).toFloat(), 0f, height.toFloat(),
                    intArrayOf(
                        0x00000000,
                        0x7A000000
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
        }

        inline fun draw(canvas: Canvas, width: Int, scrollY: Int, content: () -> Unit) {
            if (width <= 0 || height <= 0 || (topHeightPx <= 0 && bottomHeightPx <= 0)) {
                content()
                return
            }
            val y = scrollY.toFloat()
            val right = width.toFloat()
            @Suppress("DEPRECATION")
            val save = canvas.saveLayer(0f, y, right, y + height, null, Canvas.ALL_SAVE_FLAG)
            content()
            canvas.translate(0f, y)
            if (topHeightPx > 0) canvas.drawRect(0f, 0f, right, topHeightPx.toFloat(), topPaint)
            if (bottomHeightPx > 0) {
                canvas.drawRect(0f, (height - bottomHeightPx).toFloat(), right, height.toFloat(), bottomPaint)
            }
            canvas.restoreToCount(save)
        }
    }

    /** 纯色主题模式下的顶部与底部柔和渐变遮罩，位于列表/正文之上、固定顶栏之下。 */
    private class ScrimOverlayView(context: Context) : View(context), FadeController {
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

        override fun updateHeights(topHeightPx: Int, bottomHeightPx: Int) {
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

    /** 右侧紧贴物理表盘边缘的弧形滚动条（Wear OS 风格），无需滚动时自动隐藏。 */
    private class ArcScrollbarOverlayView(
        context: Context,
        private val metricsProvider: () -> Triple<Int, Int, Int>
    ) : View(context) {
        private val arcRect = RectF()
        private val strokeWidthPx = ToolsUtil.dp2px(3f).toFloat()
        private val insetPx = ToolsUtil.dp2px(3f).toFloat()
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = strokeWidthPx
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = strokeWidthPx
        }

        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun applyStyle(style: RoundChoiceListMath.TopbarStyle) {
            if (trackPaint.color == style.scrollbarTrackColor &&
                thumbPaint.color == style.scrollbarThumbColor
            ) return
            trackPaint.color = style.scrollbarTrackColor
            thumbPaint.color = style.scrollbarThumbColor
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val diameter = minOf(w, h).toFloat()
            val edgeInset = insetPx + strokeWidthPx * 0.5f
            val left = (w - diameter) * 0.5f + edgeInset
            val top = (h - diameter) * 0.5f + edgeInset
            arcRect.set(left, top, left + diameter - edgeInset * 2f, top + diameter - edgeInset * 2f)
        }

        override fun onDraw(canvas: Canvas) {
            if (arcRect.isEmpty) return
            val (offset, extent, range) = metricsProvider()
            val thumb = RoundChoiceListMath.arcThumb(offset, extent, range) ?: return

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
