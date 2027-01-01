package com.RobinNotBad.BiliClient.util.view

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.ui.widget.RoundRecyclerView

/**
 * 顶部工具条的「滚动自动收回」（方案 A + 方案 B）。
 *
 * <h3>为什么不再改 `layoutParams.height`</h3>
 * 早期版本把工具条作为 `SwipeRefreshLayout` 上方的兄弟节点，逐帧把 `layoutParams.height` 压到 0。
 * 每一帧都会让列表容器高度突变（`extent` 从 `V` 变到 `V + H`）：
 * - 临界短列表一收起就被夹回顶部、`canScrollVertically(-1)` 翻成 `false`，立刻触发回弹展开死循环；
 * - 长列表也会因为视口高度与锚点跳变导致滚动进度条抽搐。
 *
 * <h3>现在的做法</h3>
 * 1. **方案 A（浮层平移）**：在调用 [setup] 时，把 `SwipeRefreshLayout` 和目标工具条运行时包进
 *    一个 `FrameLayout`，工具条悬浮在顶部（`Gravity.TOP`），`RecyclerView` 保持满高并设置固定
 *    `paddingTop`（`clipToPadding = false`）。收放只动 `translationY` + `alpha`，收起态置
 *    `View.INVISIBLE`（保留测量高度、零重排、不拦截触摸）。
 * 2. **方案 B（状态机护栏）**：结合 [ScrollRetractDecider] 的 dp 阈值、可滚动余量检查、
 *    动画期间与冷却窗内屏蔽合成 `onScrolled`，以及停稳回顶（`SCROLL_STATE_IDLE`）兜底展开。
 */
class BarAutoHideController(private val recyclerView: RecyclerView) {
    companion object {
        /** 工具条收回/展开的动画时长（毫秒）。手表屏小，收放要快，拖久了像卡顿 */
        private const val BAR_ANIM_MS = 180L
    }

    /** 参与自动收回的工具条，由 [setup] 指定；默认为空表即不启用。 */
    private val bars = ArrayList<View>()

    /** 被本控制器收起的工具条（与页面主动置 GONE 的条区分开）。 */
    private val collapsedBars = ArrayList<View>()

    /** 浮层容器栈（包裹 [bars]，位于 [overlayContainer] 顶部）。 */
    private var overlayBarStack: LinearLayout? = null

    /** 当宿主本身已是 FrameLayout 浮层时，直接对该 View 做平移与高度监听。 */
    private var overlayDirectBar: View? = null
    private var searchFadeList: RoundRecyclerView? = null

    /** 与 [overlayBarStack] 配对的下拉刷新容器（用于同步转圈偏移）。 */
    private var swipeRefresh: SwipeRefreshLayout? = null

    /** `recyclerView` 挂载浮层前的原始 `paddingTop`。 */
    private var basePaddingTop = 0

    /** 已写入的顶部浮层留白（px）。 */
    private var currentTopInset = 0

    /** 缓存的自然高度（浮层方案下用 `INVISIBLE` 保留高度，这里兼作兜底）。 */
    private var cachedHeight = 0

    /** 工具条当前是否处于收回状态。 */
    private var collapsed = false

    /** 正在跑的收回/展开动画；新手势到来时先取消并置空引用。 */
    private var animator: ValueAnimator? = null

    /** 同向累计的滚动量，交给 [ScrollRetractDecider] 判断。 */
    private var scrollAccum = 0

    /** 冷却截止时间戳（`SystemClock.uptimeMillis()`）。 */
    private var cooldownUntilMs = 0L

    private val stackLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        syncTopInset()
    }

    /**
     * 指定参与自动收回的顶部工具条。
     *
     * 在 onCreate 里把目标条设成 VISIBLE 之后调用，例如 `setup(findViewById(R.id.filterBar))`。
     * **不调用就完全没有这套行为。** 注意别把「用户正在用的操作条」放进来。
     */
    fun setup(vararg targets: View?) {
        detachOverlayListener()
        bars.clear()
        bars.addAll(targets.filterNotNull())
        collapsedBars.clear()
        collapsed = false
        scrollAccum = 0
        cooldownUntilMs = 0L
        if (bars.isEmpty()) return

        installOverlayIfSupported()
    }

    /**
     * 立即展开工具条（不带动画）。
     *
     * 用于「切换筛选/排序」这类会把列表重新拉回第一页的动作。幂等，没收回时调用也无害。
     */
    fun expand() {
        stopAnimator()
        collapsedBars.forEach { it.visibility = View.VISIBLE }
        collapsedBars.clear()
        overlayTarget()?.let { target ->
            target.translationY = 0f
            target.alpha = 1f
            if (target === overlayBarStack) {
                target.visibility = if (hasVisibleBar()) View.VISIBLE else View.INVISIBLE
            } else {
                target.visibility = View.VISIBLE
            }
        }
        collapsed = false
        scrollAccum = 0
        cooldownUntilMs = 0L
        syncTopInset()
    }

    /**
     * 由列表的 `onScrolled` 转发垂直滚动量（主线程）。
     */
    fun handleScroll(dy: Int) {
        if (bars.isEmpty() || !hasActiveBar()) return
        val nowMs = SystemClock.uptimeMillis()
        if (ScrollRetractDecider.shouldIgnoreScrollEvent(animator != null, nowMs, cooldownUntilMs)) {
            return
        }
        val density = recyclerView.resources.displayMetrics.density
        val threshold = ScrollRetractDecider.thresholdPx(density)
        val minSlack = ScrollRetractDecider.minSlackPx(density)
        val canCollapse = ScrollRetractDecider.hasEnoughScrollRoom(
            scrollRange = recyclerView.computeVerticalScrollRange(),
            scrollExtent = recyclerView.computeVerticalScrollExtent(),
            barHeight = overlayHeight(),
            minSlackPx = minSlack
        )
        scrollAccum += dy
        when (ScrollRetractDecider.action(
            accumulated = scrollAccum,
            collapsed = collapsed,
            canScrollUp = recyclerView.canScrollVertically(-1),
            threshold = threshold,
            canCollapse = canCollapse,
            canExpand = true
        )) {
            ScrollRetractDecider.COLLAPSE -> {
                scrollAccum = 0
                animate(collapse = true)
            }

            ScrollRetractDecider.EXPAND -> {
                scrollAccum = 0
                animate(collapse = false)
            }

            else -> {
                // 临界短列表余量不足时顺手清掉正累加，避免下次列表变长时一碰就收
                if (!collapsed && !canCollapse && scrollAccum > threshold) {
                    scrollAccum = 0
                }
            }
        }
    }

    /**
     * 由列表的 `onScrollStateChanged` 转发滚动状态（主线程）。
     *
     * 停稳（`IDLE`）且已回到顶部时兜底展开，避免高速惯性停在顶部却没有最后一次 `dy <= 0`。
     */
    fun handleScrollStateChanged(newState: Int) {
        if (newState != RecyclerView.SCROLL_STATE_IDLE) return
        if (!collapsed || bars.isEmpty() || !hasActiveBar()) return
        val nowMs = SystemClock.uptimeMillis()
        if (ScrollRetractDecider.shouldIgnoreScrollEvent(animator != null, nowMs, cooldownUntilMs)) {
            return
        }
        if (!recyclerView.canScrollVertically(-1)) {
            scrollAccum = 0
            animate(collapse = false)
        }
    }

    /** 将目标工具条和 `SwipeRefreshLayout` 运行时包裹进 `FrameLayout` 浮层容器。 */
    private fun installOverlayIfSupported() {
        val existing = overlayBarStack ?: overlayDirectBar
        if (existing != null) {
            existing.addOnLayoutChangeListener(stackLayoutListener)
            syncTopInset()
            return
        }

        val swipe = findAncestorSwipeRefresh() ?: return

        // 情况 1：目标条已直接悬浮在包含 SwipeRefreshLayout 的 FrameLayout 中（如用户主页搜索栏）
        val directFrame = bars.firstOrNull()?.parent as? FrameLayout
        if (directFrame != null && bars.size == 1 && isAncestorOf(directFrame, swipe)) {
            val single = bars[0]
            basePaddingTop = recyclerView.paddingTop
            swipeRefresh = swipe
            RoundChoiceListOverlay.markFloatingTopOverlay(recyclerView)
            recyclerView.clipToPadding = false
            if (single.background == null) {
                // 空间搜索栏下方有壁纸或玻璃时只渐隐列表，避免给空态也盖一条主题色。
                if (recyclerView is RoundRecyclerView && ColorScheme.hasWindowBackdrop()) {
                    searchFadeList = recyclerView
                } else {
                    single.background = buildTopScrim()
                }
            }
            overlayDirectBar = single
            single.addOnLayoutChangeListener(stackLayoutListener)
            single.post { syncTopInset() }
            return
        }

        // 情况 2：目标条是 LinearLayout 中位于 SwipeRefreshLayout 上方的兄弟节点
        val listColumn = swipe.parent as? LinearLayout ?: return
        if (listColumn.orientation != LinearLayout.VERTICAL) return
        if (bars.any { it.parent !== listColumn }) return

        basePaddingTop = recyclerView.paddingTop
        swipeRefresh = swipe
        RoundChoiceListOverlay.markFloatingTopOverlay(recyclerView)
        recyclerView.clipToPadding = false

        val swipeIndex = listColumn.indexOfChild(swipe)
        val swipeLp = swipe.layoutParams
        // 必须先算顺序和移除数量，removeView 之后 indexOfChild 会全部返回 -1
        val ordered = bars.sortedBy { listColumn.indexOfChild(it) }
        val removedBefore = ordered.count {
            val idx = listColumn.indexOfChild(it)
            idx in 0 until swipeIndex
        }
        listColumn.removeView(swipe)

        val overlayContainer = FrameLayout(listColumn.context).apply {
            clipChildren = true
            clipToPadding = true
        }
        overlayContainer.addView(
            swipe,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val barStack = LinearLayout(listColumn.context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = false
            isFocusable = false
            background = buildTopScrim()
        }
        // 按原布局顺序搬入浮层栈，保留各条自身 margin
        ordered.forEach { bar ->
            val origLp = bar.layoutParams as? ViewGroup.MarginLayoutParams
            listColumn.removeView(bar)
            val newLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                if (origLp != null) {
                    leftMargin = origLp.leftMargin
                    topMargin = origLp.topMargin
                    rightMargin = origLp.rightMargin
                    bottomMargin = origLp.bottomMargin
                }
            }
            barStack.addView(bar, newLp)
        }
        overlayContainer.addView(
            barStack,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )
        val insertIndex = (swipeIndex - removedBefore).coerceIn(0, listColumn.childCount)
        listColumn.addView(overlayContainer, insertIndex, swipeLp)

        overlayBarStack = barStack
        barStack.addOnLayoutChangeListener(stackLayoutListener)
        barStack.post { syncTopInset() }
    }

    private fun buildTopScrim(): GradientDrawable {
        val bg = ColorScheme.BACKGROUND
        val hasBackdrop = ColorScheme.hasWindowBackdrop()
        val topAlpha = if (hasBackdrop) 0xC8 else 0xEB
        val midAlpha = if (hasBackdrop) 0x70 else 0xCC
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(topAlpha, Color.red(bg), Color.green(bg), Color.blue(bg)),
                Color.argb(midAlpha, Color.red(bg), Color.green(bg), Color.blue(bg)),
                Color.argb(0, Color.red(bg), Color.green(bg), Color.blue(bg))
            )
        )
    }

    private fun findAncestorSwipeRefresh(): SwipeRefreshLayout? {
        var current = recyclerView.parent
        while (current is ViewGroup) {
            if (current is SwipeRefreshLayout) return current
            current = current.parent
        }
        return null
    }

    private fun isAncestorOf(ancestor: ViewGroup, target: View): Boolean {
        var current = target.parent
        while (current is ViewGroup) {
            if (current === ancestor) return true
            current = current.parent
        }
        return false
    }

    private fun detachOverlayListener() {
        overlayBarStack?.removeOnLayoutChangeListener(stackLayoutListener)
        overlayDirectBar?.removeOnLayoutChangeListener(stackLayoutListener)
    }

    private fun syncTopInset() {
        val host = overlayBarStack ?: overlayDirectBar ?: return
        val inset = if (hasActiveBar()) host.height.coerceAtLeast(0) else 0
        searchFadeList?.searchFadeHeight = (inset + host.translationY).toInt().coerceAtLeast(0)
        if (inset > 0) cachedHeight = inset
        if (inset == currentTopInset) return
        currentTopInset = inset

        RoundChoiceListOverlay.setFloatingTopInset(recyclerView, inset)
        val targetTop = maxOf(basePaddingTop, inset)
        if (recyclerView.paddingTop != targetTop) {
            recyclerView.setPadding(
                recyclerView.paddingLeft,
                targetTop,
                recyclerView.paddingRight,
                recyclerView.paddingBottom
            )
        }
        swipeRefresh?.let { swipe ->
            if (!RoundChoiceListOverlay.owns(recyclerView)) {
                val density = recyclerView.resources.displayMetrics.density
                val startOffset = inset + (2f * density + 0.5f).toInt()
                val endOffset = inset + (44f * density + 0.5f).toInt()
                swipe.setProgressViewOffset(false, startOffset, endOffset)
            }
        }
    }

    private fun animate(collapse: Boolean) {
        if (collapse == this.collapsed) return
        val stack = overlayBarStack ?: overlayDirectBar
        val targets = if (collapse) {
            bars.filter { it.visibility == View.VISIBLE }
        } else {
            ArrayList(collapsedBars)
        }
        if (targets.isEmpty()) return

        val distance = overlayHeight()
        if (distance <= 0) return

        stopAnimator()
        this.collapsed = collapse

        if (!collapse) {
            if (stack != null) {
                stack.visibility = View.VISIBLE
            }
            targets.forEach { it.visibility = View.VISIBLE }
            if (stack == null) {
                targets.forEach { it.alpha = 0f }
            }
        } else {
            collapsedBars.clear()
            collapsedBars.addAll(targets)
        }

        val valueAnimator = ValueAnimator.ofFloat(
            if (collapse) 0f else 1f,
            if (collapse) 1f else 0f
        )
        valueAnimator.duration = BAR_ANIM_MS
        valueAnimator.addUpdateListener { animation ->
            val fraction = animation.animatedValue as Float
            val shiftY = -distance * fraction
            val alpha = 1f - fraction
            if (stack != null) {
                stack.translationY = shiftY
                stack.alpha = alpha
                searchFadeList?.searchFadeHeight = (distance + shiftY).toInt().coerceAtLeast(0)
            } else {
                targets.forEach { bar ->
                    bar.translationY = shiftY
                    bar.alpha = alpha
                }
            }
        }
        valueAnimator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                // 被新手势取消掉的旧动画不要收尾，否则会把新状态改成旧的
                if (animator !== animation) return
                animator = null
                cooldownUntilMs = SystemClock.uptimeMillis() + ScrollRetractDecider.COOLDOWN_MS
                if (collapse) {
                    if (stack != null) {
                        stack.translationY = -distance.toFloat()
                        stack.alpha = 0f
                        // 使用 INVISIBLE 保留测量高度：零重排、不拦截触摸、不触发 OnLayoutChange
                        stack.visibility = View.INVISIBLE
                    } else {
                        targets.forEach {
                            it.translationY = -distance.toFloat()
                            it.alpha = 0f
                            it.visibility = View.INVISIBLE
                        }
                    }
                } else {
                    if (stack != null) {
                        stack.translationY = 0f
                        stack.alpha = 1f
                        stack.visibility = View.VISIBLE
                    } else {
                        targets.forEach {
                            it.translationY = 0f
                            it.alpha = 1f
                            it.visibility = View.VISIBLE
                        }
                    }
                    collapsedBars.clear()
                }
            }
        })
        animator = valueAnimator
        valueAnimator.start()
    }

    private fun stopAnimator() {
        val running = animator
        animator = null
        running?.cancel()
    }

    private fun overlayTarget(): View? = overlayBarStack ?: overlayDirectBar ?: bars.firstOrNull()

    private fun hasVisibleBar(): Boolean = bars.any { it.visibility == View.VISIBLE }

    private fun hasActiveBar(): Boolean =
        hasVisibleBar() || (collapsed && collapsedBars.isNotEmpty())

    private fun overlayHeight(): Int {
        val host = overlayBarStack ?: overlayDirectBar
        if (host != null && host.height > 0) {
            cachedHeight = host.height
            return host.height
        }
        val fallback = bars.filter { it.visibility == View.VISIBLE || collapsedBars.contains(it) }
            .sumOf { if (it.height > 0) it.height else it.measuredHeight }
        if (fallback > 0) {
            cachedHeight = fallback
            return fallback
        }
        return cachedHeight
    }
}
