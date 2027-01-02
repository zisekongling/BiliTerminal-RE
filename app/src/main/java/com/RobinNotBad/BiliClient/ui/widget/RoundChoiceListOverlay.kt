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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.View
import java.lang.ref.WeakReference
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
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.BackgroundImage
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.appearance.RoundListEffectMath
import com.RobinNotBad.BiliClient.ui.appearance.RoundListPreferences
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.RoundChoiceListMath
import java.util.WeakHashMap

/**
 * Wear OS 风格圆屏列表与滚动阅读叠加层（26.12.26）。
 *
 * 通用适配控制弧形滚动条与安全留白；圆屏列表控制渐隐和曲率。两者都开时才延伸到顶栏后：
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
    // 页面可撤销的浮层留白（下载总进度、自动收起底栏）；独立于视口首次记录的基础 padding。
    private val floatingBottomInsets = WeakHashMap<View, Int>()
    private val floatingBottomOwners = WeakHashMap<View, Boolean>()
    // 顶部自动收起浮层的留白；独立于视口首次记录的基础 padding。
    private val floatingTopInsets = WeakHashMap<View, Int>()
    private val floatingTopOwners = WeakHashMap<View, Boolean>()

    internal fun markFloatingTopOverlay(view: RecyclerView) {
        floatingTopOwners[view] = true
    }

    internal fun hasFloatingTopOverlay(view: View): Boolean = floatingTopOwners.containsKey(view)

    internal fun setFloatingTopInset(view: RecyclerView, insetPx: Int) {
        val inset = insetPx.coerceAtLeast(0)
        if ((floatingTopInsets[view] ?: 0) == inset) return
        if (inset == 0) floatingTopInsets.remove(view) else floatingTopInsets[view] = inset
        view.requestLayout()
    }

    internal fun markFloatingBottomOverlay(view: RecyclerView) {
        floatingBottomOwners[view] = true
    }

    internal fun hasFloatingBottomOverlay(view: View): Boolean = floatingBottomOwners.containsKey(view)

    internal fun setFloatingBottomOverlay(view: RecyclerView, enabled: Boolean) {
        if (enabled) floatingBottomOwners[view] = true else floatingBottomOwners.remove(view)
    }

    internal fun setFloatingBottomInset(view: RecyclerView, insetPx: Int) {
        val inset = insetPx.coerceAtLeast(0)
        if ((floatingBottomInsets[view] ?: 0) == inset) return
        if (inset == 0) floatingBottomInsets.remove(view) else floatingBottomInsets[view] = inset
        view.requestLayout()
    }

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

        // 1. 不渐隐时，列表仍排在顶栏下方，避免内容与标题叠印。
        val listEffect = RoundListPreferences.isEnabled(activity)
        if (listEffect) promoteToFullBleed(host)
        recyclerView.clipToPadding = false
        recyclerView.clipChildren = false
        recyclerView.isVerticalScrollBarEnabled = false
        recyclerView.overScrollMode = View.OVER_SCROLL_ALWAYS

        // 仅开列表曲率时预布局相邻屏外行，防止缩小时边缘卡片突然闪出。
        (recyclerView.layoutManager as? CustomLinearManager)?.roundListSpacing = listEffect

        // 2. 按背景模式选择纯色遮罩或 DST_OUT 透明渐隐，并挂接物理边缘弧形滚动条
        val (style, hasBackdrop) = resolveStyle(activity)
        val fadeController = if (listEffect) installFadeController(activity, parent, host, top, style.scrimMode) else null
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
            useNearestEdge = useNearestEdge,
            listEffect = listEffect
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
                updateListFadeFactors(state)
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

        if (listEffect) recyclerView.addOnChildAttachStateChangeListener(recycleListener)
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
        if (owned.containsKey(scrollView)) return
        val listEffect = RoundListPreferences.isEnabled(activity)
        if (!RoundScreenCompat.isRoundModeEnabled(activity)) {
            // 设置主页的组卡片在 ScrollView 内还有一层容器，不能交给全局扫描按整组缩放。
            // 在原视口挂曲率与渐隐，不改变布局或安装弧形滚动条。
            if (listEffect && fisheyeContainer != null) {
                installListOnlyScroll(activity, scrollView, fisheyeContainer)
            }
            return
        }

        val (parent, host, _) = findRelativeHost(scrollView) ?: return
        val top = parent.findViewById<View>(R.id.top) ?: return
        owned[scrollView] = true

        if (listEffect) promoteToFullBleed(host)
        scrollView.clipToPadding = false
        scrollView.clipChildren = false
        scrollView.isVerticalScrollBarEnabled = false
        scrollView.overScrollMode = View.OVER_SCROLL_ALWAYS
        if (listEffect) {
            fisheyeContainer?.clipChildren = false
            fisheyeContainer?.clipToPadding = false
        }

        val (style, hasBackdrop) = resolveStyle(activity)
        val fadeController = if (listEffect) installFadeController(activity, parent, host, top, style.scrimMode) else null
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
            fisheyeContainer = fisheyeContainer,
            listEffect = listEffect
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
            updateScrollFadeFactors(state)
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
                if (state.listEffect) resetContainerRows(state.fisheyeContainer)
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

    /** 方屏仅开「圆屏列表」时，复用同一条曲率曲线和行距算法，不调整视口布局。 */
    private fun installListOnlyScroll(activity: Activity, scrollView: ScrollView, container: ViewGroup) {
        val parent = activity.window.decorView
        owned[scrollView] = true
        if (scrollView is RoundEdgeHost) scrollView.roundEdges = RoundEdges(scrollView, listEffect = true)
        container.clipChildren = false
        container.clipToPadding = false
        val spacing = RoundChoiceListMath.RowSpacing()
        val loc = IntArray(2)
        val parentLoc = IntArray(2)
        val refresh: () -> Unit = {
            if (scrollView.isAttachedToWindow) {
                applyChildTransforms(container, parent, spacing, loc, parentLoc, useNearestEdge = true)
            }
        }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { refresh() }
        val scrollListener = ViewTreeObserver.OnScrollChangedListener { refresh() }
        var observer: ViewTreeObserver? = null
        fun attach() {
            if (observer?.isAlive == true) return
            observer = scrollView.viewTreeObserver.also {
                it.addOnGlobalLayoutListener(layoutListener)
                it.addOnScrollChangedListener(scrollListener)
            }
            refresh()
        }
        scrollView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attach()
            override fun onViewDetachedFromWindow(v: View) {
                observer?.takeIf { it.isAlive }?.let {
                    it.removeOnGlobalLayoutListener(layoutListener)
                    it.removeOnScrollChangedListener(scrollListener)
                }
                observer = null
                resetContainerRows(container)
            }
        })
        if (scrollView.isAttachedToWindow) attach()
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

    // 翻页器的多个页面共享同一个宿主。记录原高度，筛选条出现时可还原顶栏下方的约束。
    private val promoted = WeakHashMap<View, Int>()

    internal fun isPromoted(host: View) = promoted.containsKey(host)

    internal fun promoteToFullBleed(host: View, expand: Boolean = true) {
        val lp = host.layoutParams as? RelativeLayout.LayoutParams ?: return
        if (expand) {
            if (isPromoted(host)) return
            promoted[host] = lp.height
            lp.removeRule(RelativeLayout.BELOW)
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            lp.height = promoted.remove(host) ?: return
            lp.addRule(RelativeLayout.BELOW, R.id.top)
        }
        host.layoutParams = lp
    }

    private interface FadeController {
        fun updateHeights(topHeightPx: Int, bottomHeightPx: Int)
        fun updateFactors(topFactor: Float, bottomFactor: Float)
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
        // XML 中顶栏可能先于列表声明；先将遮罩放到列表上层，再把顶栏置前。
        parent.addView(scrim, lp)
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

    // ---------------- RoundEdges 共享弧形滚动条（每窗口最多一个，避免 ViewPager 叠画） ----------------

    private val windowScrollbars = WeakHashMap<Activity, WindowScrollbar>()

    private class WindowScrollbar(
        val host: ViewGroup,
        val overlay: ArcScrollbarOverlayView
    ) {
        val visibleRect = Rect()
        val targets = ArrayList<WeakReference<ViewGroup>>(4)
        var lastActive: WeakReference<ViewGroup>? = null

        fun register(view: ViewGroup) {
            targets.removeAll { it.get() == null }
            if (targets.none { it.get() === view }) {
                targets.add(WeakReference(view))
            }
        }

        fun markActive(view: ViewGroup) {
            if (lastActive?.get() !== view) {
                lastActive = WeakReference(view)
            }
            overlay.invalidate()
        }

        fun activeMetrics(): Triple<Int, Int, Int> {
            val active = lastActive?.get()?.takeIf { isMostlyVisible(it) }
                ?: targets.asReversed().firstNotNullOfOrNull { ref -> ref.get()?.takeIf { isMostlyVisible(it) } }
                ?: return Triple(0, 0, 0)
            return scrollMetricsOf(active)
        }

        private fun isMostlyVisible(view: ViewGroup): Boolean {
            if (!view.isAttachedToWindow || !view.isShown || view.visibility != View.VISIBLE) return false
            if (view.width <= 0 || view.height <= 0) return false
            if (!view.getGlobalVisibleRect(visibleRect)) return false
            return visibleRect.width() >= view.width / 2 && visibleRect.height() >= view.height / 2
        }
    }

    private fun scrollMetricsOf(view: ViewGroup): Triple<Int, Int, Int> = when (view) {
        is RecyclerView -> Triple(
            view.computeVerticalScrollOffset(),
            view.computeVerticalScrollExtent(),
            view.computeVerticalScrollRange()
        )
        is ScrollView -> {
            val child = view.getChildAt(0)
            if (child == null) Triple(0, 0, 0)
            else Triple(view.scrollY, view.height, child.height + view.paddingTop + view.paddingBottom)
        }
        is androidx.core.widget.NestedScrollView -> {
            val child = view.getChildAt(0)
            if (child == null) Triple(0, 0, 0)
            else Triple(view.scrollY, view.height, child.height + view.paddingTop + view.paddingBottom)
        }
        else -> Triple(0, 0, 0)
    }

    /** 为未接入 [install]/[installScrollView] 的整页 [RoundEdges] 滚动区共享一个物理边缘弧形滚动条。 */
    internal fun syncRoundEdgeScrollbar(activity: Activity, view: ViewGroup, fallbackParent: ViewGroup) {
        if (!RoundScreenCompat.isRoundModeEnabled(activity) || owns(view)) return
        val (style, _) = resolveStyle(activity)
        val entry = windowScrollbars[activity] ?: run {
            val host = (activity.window?.decorView as? ViewGroup) ?: fallbackParent
            lateinit var holder: WindowScrollbar
            val overlay = attachArcScrollbar(activity, host, style) { holder.activeMetrics() }
            holder = WindowScrollbar(host, overlay)
            windowScrollbars[activity] = holder
            holder
        }
        ensureScrollbarAttached(entry.host, entry.overlay)
        entry.overlay.applyStyle(style)
        entry.register(view)
        entry.overlay.invalidate()
    }

    internal fun invalidateRoundEdgeScrollbar(activity: Activity, view: ViewGroup) {
        val entry = windowScrollbars[activity] ?: return
        entry.markActive(view)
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
        val fadeController: FadeController?,
        val scrollbarHost: ViewGroup,
        val scrollbarOverlay: ArcScrollbarOverlayView,
        val useNearestEdge: Boolean,
        val listEffect: Boolean
    ) {
        val spacing = RoundChoiceListMath.RowSpacing()
        val loc = IntArray(2)
        val parentLoc = IntArray(2)
        val viewport = Viewport()
        var observedAdapter: RecyclerView.Adapter<*>? = null
        var dataObserver: RecyclerView.AdapterDataObserver? = null
        var refreshTask: Runnable? = null
        var refreshPending = false
        var bottomFadePx = 0
    }

    private class ScrollState(
        val activity: Activity,
        val scrollView: ScrollView,
        val parent: View,
        val top: View,
        val fadeController: FadeController?,
        val scrollbarHost: ViewGroup,
        val scrollbarOverlay: ArcScrollbarOverlayView,
        val horizontalInsetRatio: Float,
        val fisheyeContainer: ViewGroup?,
        val listEffect: Boolean
    ) {
        val spacing = RoundChoiceListMath.RowSpacing()
        val loc = IntArray(2)
        val parentLoc = IntArray(2)
        val viewport = Viewport()
        var observedChild: View? = null
        var childLayoutListener: View.OnLayoutChangeListener? = null
        var refreshTask: Runnable? = null
        var refreshPending = false
        var bottomFadePx = 0
    }

    /** 设置、菜单、推荐、翻页详情共用同一套窗口避让、首末留白和刷新圈定位。 */
    internal class Viewport(private val originalTop: Int = 0, private val originalBottom: Int = 0) {
        private var progressTop = -1

        fun sync(
            activity: Activity, parent: View, top: View, view: ViewGroup,
            swipe: SwipeRefreshLayout? = null, horizontalInsetRatio: Float? = null,
            behindTitle: Boolean = true
        ): RoundListEffectMath.Edges {
            val title = if (behindTitle) {
                if (top.bottom > 0) top.bottom else ToolsUtil.dp2px(46f)
            } else {
                0
            }
            var bottom = view.bottom
            var ancestor = view.parent as? View
            while (ancestor != null && ancestor !== parent) {
                bottom += ancestor.top
                ancestor = ancestor.parent as? View
            }
            // 缓存及通用多选操作栏的小字号可能不足 12dp，却仍是固定的可点击栏。
            // 不能把它误当成列表自身的留白，把内容底内距撤掉后整条栏会贴到圆的最窄处。
            // 收放动画真正压到 0 高度后，才继续走无固定栏的满圆列表路径。
            val listColumn = swipe?.parent as? ViewGroup
            fun hasActionBar(id: Int): Boolean {
                val bar = listColumn?.findViewById<View>(id)
                return bar != null && bar.parent === listColumn && bar.visibility == View.VISIBLE && bar.height > 0
            }
            val loadMoreTipHeight = listColumn?.findViewById<View>(R.id.loadMoreTip)
                ?.takeIf { it.parent === listColumn && it.visibility == View.VISIBLE }
                ?.let { tip ->
                    val margin = tip.layoutParams as? ViewGroup.MarginLayoutParams
                    tip.height + (margin?.topMargin ?: 0) + (margin?.bottomMargin ?: 0)
                } ?: 0
            val floatingTop = floatingTopInsets[view] ?: 0
            val floatingBottom = floatingBottomInsets[view] ?: 0
            val fixedBottom = RoundListEffectMath.hasFixedBottomChrome(
                bottomSpacePx = parent.height - bottom,
                transientBottomTipPx = loadMoreTipHeight,
                hasExplicitActionBar = hasActionBar(R.id.multiSelectBar) ||
                    hasActionBar(R.id.manageBar) ||
                    hasActionBar(R.id.multiEntryBar) ||
                    floatingBottomOwners.containsKey(view),
                thresholdPx = ToolsUtil.dp2px(12f)
            )
            val inset = (activity as? BaseActivity)?.prepareRoundViewport(parent, top, fixedBottom) ?: 0
            val edges = RoundListEffectMath.edges(
                parent.height, title, view.resources.displayMetrics.density, fixedBottom, view is RecyclerView
            )
            // 焦点菜单自己留出半屏，让首末行能停在正中。
            if (view !is RotaryScrollView || !view.centeredRows) {
                val side = horizontalInsetRatio?.let { (parent.width * it).toInt() }
                val left = side ?: view.paddingLeft
                val right = side ?: view.paddingRight
                val start = maxOf(originalTop, edges.start, floatingTop)
                val end = maxOf(originalBottom, edges.end, inset, floatingBottom)
                if (left != view.paddingLeft || start != view.paddingTop ||
                    right != view.paddingRight || end != view.paddingBottom) {
                    view.setPadding(left, start, right, end)
                }
            }
            val spinnerTop = title + floatingTop
            if (swipe != null && progressTop != spinnerTop) {
                progressTop = spinnerTop
                swipe.setProgressViewOffset(false, spinnerTop + ToolsUtil.dp2px(2f), spinnerTop + ToolsUtil.dp2px(44f))
            }
            return edges
        }
    }

    private fun syncListPaddingAndScrim(state: ListState) {
        if (state.parent.height <= 0 || state.recyclerView.height <= 0) return
        val edges = state.viewport.sync(
            state.activity, state.parent, state.top, state.recyclerView, state.swipe, behindTitle = state.listEffect
        )
        state.bottomFadePx = edges.bottomFade
        state.fadeController?.updateHeights(edges.topFade, edges.bottomFade)
        updateListFadeFactors(state)
    }

    private fun syncScrollPaddingAndScrim(state: ScrollState) {
        if (state.parent.height <= 0 || state.scrollView.height <= 0) return
        val edges = state.viewport.sync(
            state.activity, state.parent, state.top, state.scrollView,
            horizontalInsetRatio = state.horizontalInsetRatio, behindTitle = state.listEffect
        )
        state.bottomFadePx = edges.bottomFade
        state.fadeController?.updateHeights(edges.topFade, edges.bottomFade)
        updateScrollFadeFactors(state)
    }

    internal fun verticalScrollOffset(view: ViewGroup): Int = when (view) {
        is RecyclerView -> view.computeVerticalScrollOffset().coerceAtLeast(0)
        is ScrollView, is androidx.core.widget.NestedScrollView -> view.scrollY.coerceAtLeast(0)
        else -> 0
    }

    /**
     * 精确计算容器底部剩余可滚距离（px）：
     * 对正向 `LinearLayoutManager` 优先用真实末项底边判断，避免变高卡片下 `computeVerticalScrollRange()`
     * 估算偏小导致底边压着内容时底部渐隐提前消失；其余容器回退标准公式。
     */
    internal fun verticalScrollRemaining(view: ViewGroup, offset: Int): Int = when (view) {
        is RecyclerView -> {
            val lm = view.layoutManager
            val count = lm?.itemCount ?: 0
            if (count == 0) {
                0
            } else if (lm is androidx.recyclerview.widget.LinearLayoutManager && !lm.reverseLayout) {
                val lastPos = lm.findLastVisibleItemPosition()
                if (lastPos == RecyclerView.NO_POSITION) {
                    0
                } else if (lastPos < count - 1) {
                    Int.MAX_VALUE
                } else {
                    val lastChild = lm.findViewByPosition(lastPos)
                    if (lastChild == null) {
                        0
                    } else {
                        val mb = (lastChild.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
                        val viewportBottom = view.height - view.paddingBottom
                        (lastChild.bottom + mb - viewportBottom).coerceAtLeast(0)
                    }
                }
            } else {
                val extent = view.computeVerticalScrollExtent()
                val range = view.computeVerticalScrollRange()
                (range - extent - offset).coerceAtLeast(0)
            }
        }
        is ScrollView, is androidx.core.widget.NestedScrollView -> {
            val child = view.getChildAt(0) ?: return 0
            val range = child.height + view.paddingTop + view.paddingBottom
            (range - view.height - offset).coerceAtLeast(0)
        }
        else -> 0
    }

    private fun updateListFadeFactors(state: ListState) {
        val controller = state.fadeController ?: return
        val rv = state.recyclerView
        val offset = verticalScrollOffset(rv)
        val remaining = verticalScrollRemaining(rv, offset)
        // 只有可滚动列表才绘制渐隐；不可滚动时上下全部清零。
        if (offset <= 0 && remaining <= 0) {
            controller.updateFactors(0f, 0f)
            return
        }
        val bottomFactor = if (state.bottomFadePx > 0) {
            val ramp = RoundListEffectMath.scrollFadeRampPx(state.bottomFadePx, rv.resources.displayMetrics.density)
            RoundChoiceListMath.scrollFadeFactor(remaining, ramp)
        } else {
            0f
        }
        controller.updateFactors(1f, bottomFactor)
    }

    private fun updateScrollFadeFactors(state: ScrollState) {
        val controller = state.fadeController ?: return
        val sv = state.scrollView
        val offset = verticalScrollOffset(sv)
        val remaining = verticalScrollRemaining(sv, offset)
        if (offset <= 0 && remaining <= 0) {
            controller.updateFactors(0f, 0f)
            return
        }
        val bottomFactor = if (state.bottomFadePx > 0) {
            val ramp = RoundListEffectMath.scrollFadeRampPx(state.bottomFadePx, sv.resources.displayMetrics.density)
            RoundChoiceListMath.scrollFadeFactor(remaining, ramp)
        } else {
            0f
        }
        controller.updateFactors(1f, bottomFactor)
    }

    /** 按条目离屏幕圆心距离做等比缩放与淡出，并用 RowSpacing 闭合行距。 */
    private fun applyListTransforms(state: ListState) {
        if (!state.listEffect) return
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
        if (!state.listEffect) return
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

    /**
     * 壁纸/光晕/液态玻璃模式下的透明渐隐容器：
     * 只对内部滚动内容执行 `saveLayer` + `DST_OUT` 顶部/底部渐变擦除，不触碰窗口背景与固定顶栏。
     */
    private class FadeEdgeFrameLayout(context: Context) : FrameLayout(context), FadeController {
        private val mask = EdgeMask()
        private var topFade = 0
        private var bottomFade = 0
        private var topFactor = 1f
        private var bottomFactor = 1f

        override fun updateHeights(topHeightPx: Int, bottomHeightPx: Int) {
            if (topFade == topHeightPx && bottomFade == bottomHeightPx) return
            topFade = topHeightPx
            bottomFade = bottomHeightPx
            invalidate()
        }

        override fun updateFactors(topFactor: Float, bottomFactor: Float) {
            val t = topFactor.coerceIn(0f, 1f)
            val b = bottomFactor.coerceIn(0f, 1f)
            if (kotlin.math.abs(this.topFactor - t) < 0.005f && kotlin.math.abs(this.bottomFactor - b) < 0.005f) return
            this.topFactor = t
            this.bottomFactor = b
            invalidate()
        }

        override fun dispatchDraw(canvas: Canvas) {
            mask.update(height, topFade, bottomFade, solidBgColor = null)
            mask.draw(canvas, width, 0, topFactor, bottomFactor) { super.dispatchDraw(canvas) }
        }
    }

    /**
     * 设置页和普通列表共用的平滑渐隐内核（7 停靠点 smoothstep，零折角、底边柔和收口）。
     * - `solidBgColor != null`：纯色无壁纸模式，直接在内容之上叠主题底色渐变（零 `saveLayer` 开销）；
     * - `solidBgColor == null`：壁纸/光晕/玻璃/自定义卡片背景模式，走 `saveLayer` + `DST_OUT` 透明擦除。
     * 坐标随视口固定，不跟随正文滚动。
     */
    internal class EdgeMask {
        internal var height = 0
        private val dstOut = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        internal val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        internal val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        internal var topHeightPx = 0
        internal var bottomHeightPx = 0
        internal var solidBgColor: Int? = null
        private var initialized = false

        fun update(height: Int, topHeightPx: Int, bottomHeightPx: Int, solidBgColor: Int? = null) {
            if (initialized &&
                this.height == height &&
                this.topHeightPx == topHeightPx &&
                this.bottomHeightPx == bottomHeightPx &&
                this.solidBgColor == solidBgColor
            ) return
            initialized = true
            this.height = height
            this.topHeightPx = topHeightPx
            this.bottomHeightPx = bottomHeightPx
            this.solidBgColor = solidBgColor
            rebuildShaders()
        }

        private fun rebuildShaders() {
            if (height <= 0) return
            val mode = if (solidBgColor == null) dstOut else null
            val rgb = solidBgColor ?: 0
            topPaint.xfermode = mode
            bottomPaint.xfermode = mode
            if (topHeightPx > 0) {
                topPaint.shader = LinearGradient(
                    0f, 0f, 0f, topHeightPx.toFloat(),
                    RoundChoiceListMath.buildFadeColors(rgb, RoundChoiceListMath.TOP_FADE_MAX_ALPHA, fromEdge = true),
                    RoundChoiceListMath.FADE_STOP_POSITIONS,
                    Shader.TileMode.CLAMP
                )
            }
            if (bottomHeightPx > 0) {
                bottomPaint.shader = LinearGradient(
                    0f, (height - bottomHeightPx).toFloat(), 0f, height.toFloat(),
                    RoundChoiceListMath.buildFadeColors(rgb, RoundChoiceListMath.BOTTOM_FADE_MAX_ALPHA, fromEdge = false),
                    RoundChoiceListMath.FADE_STOP_POSITIONS,
                    Shader.TileMode.CLAMP
                )
            }
        }

        inline fun draw(
            canvas: Canvas,
            width: Int,
            scrollY: Int,
            topFactor: Float = 1f,
            bottomFactor: Float = 1f,
            content: () -> Unit
        ) {
            val topAlpha = if (topHeightPx > 0) (topFactor.coerceIn(0f, 1f) * 255f + 0.5f).toInt() else 0
            val bottomAlpha = if (bottomHeightPx > 0) (bottomFactor.coerceIn(0f, 1f) * 255f + 0.5f).toInt() else 0
            if (width <= 0 || height <= 0 || (topAlpha <= 0 && bottomAlpha <= 0)) {
                content()
                return
            }
            val y = scrollY.toFloat()
            val right = width.toFloat()
            topPaint.alpha = topAlpha
            bottomPaint.alpha = bottomAlpha
            if (solidBgColor != null) {
                // 纯色模式：不建离屏层，直接在内容上方叠底色柔雾（与设置页完全同源）。
                content()
                val save = canvas.save()
                canvas.translate(0f, y)
                if (topAlpha > 0) canvas.drawRect(0f, 0f, right, topHeightPx.toFloat(), topPaint)
                if (bottomAlpha > 0) {
                    canvas.drawRect(0f, (height - bottomHeightPx).toFloat(), right, height.toFloat(), bottomPaint)
                }
                canvas.restoreToCount(save)
                return
            }
            val save = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                canvas.saveLayer(0f, y, right, y + height, null)
            } else {
                // Android 4.4 只有带 flags 的重载，图层边界和渐隐曲线保持一致。
                @Suppress("DEPRECATION")
                canvas.saveLayer(0f, y, right, y + height, null, Canvas.ALL_SAVE_FLAG)
            }
            content()
            canvas.translate(0f, y)
            if (topAlpha > 0) canvas.drawRect(0f, 0f, right, topHeightPx.toFloat(), topPaint)
            if (bottomAlpha > 0) {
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
        private var topFactor = 1f
        private var bottomFactor = 1f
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

        override fun updateFactors(topFactor: Float, bottomFactor: Float) {
            val t = topFactor.coerceIn(0f, 1f)
            val b = bottomFactor.coerceIn(0f, 1f)
            if (kotlin.math.abs(this.topFactor - t) < 0.005f && kotlin.math.abs(this.bottomFactor - b) < 0.005f) return
            this.topFactor = t
            this.bottomFactor = b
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
                    RoundChoiceListMath.buildFadeColors(bg, RoundChoiceListMath.TOP_FADE_MAX_ALPHA, fromEdge = true),
                    RoundChoiceListMath.FADE_STOP_POSITIONS,
                    Shader.TileMode.CLAMP
                )
            }
            if (bottomHeightPx > 0) {
                bottomPaint.shader = LinearGradient(
                    0f, (height - bottomHeightPx).toFloat(), 0f, height.toFloat(),
                    RoundChoiceListMath.buildFadeColors(bg, RoundChoiceListMath.BOTTOM_FADE_MAX_ALPHA, fromEdge = false),
                    RoundChoiceListMath.FADE_STOP_POSITIONS,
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
            val topAlpha = if (topHeightPx > 0) (topFactor * 255f + 0.5f).toInt() else 0
            val bottomAlpha = if (bottomHeightPx > 0) (bottomFactor * 255f + 0.5f).toInt() else 0
            if (topAlpha > 0) {
                topPaint.alpha = topAlpha
                canvas.drawRect(0f, 0f, width.toFloat(), topHeightPx.toFloat(), topPaint)
            }
            if (bottomAlpha > 0) {
                bottomPaint.alpha = bottomAlpha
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
