package com.RobinNotBad.BiliClient.activity.video.local

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.view.ScrollRetractDecider

/**
 * 缓存页底部操作条的滚动收放（方案 A + 方案 B）。
 *
 * 与顶部 [com.RobinNotBad.BiliClient.util.view.BarAutoHideController] 保持一致：
 * - 浮层平移：`multiSelectBar` 运行时悬浮于 `SwipeRefreshLayout` 底部，`RecyclerView` 保持满高并留出
 *   固定 `paddingBottom`（`clipToPadding = false`），收放只动 `translationY` + `alpha`；
 * - 收起态置 `View.INVISIBLE`（保留测量高度、零重排、不拦截触摸）；
 * - 判据接入 [ScrollRetractDecider] 的 dp 阈值、收起余量守卫、冷却窗与 `IDLE` 回顶兜底展开。
 */
internal class LocalCacheSelectionBarMotion(
    private val multiSelectBar: View,
    private val recyclerView: RecyclerView? = null
) {
    private companion object {
        const val BAR_ANIM_MS = 180L
    }

    /** 缓存的底部条自然高度（浮层方案下用 INVISIBLE 保留高度，这里兼作兜底）。 */
    private var selectionBarHeight = 0

    /** 底部条当前是否处于自动收回状态。 */
    var isCollapsed: Boolean = false
        private set

    /** 正在跑的收放动画；新手势到来时先取消并置空引用。 */
    private var selectionBarAnimator: ValueAnimator? = null

    /** 同向累计的滚动量，交给 [ScrollRetractDecider] 判断。 */
    private var selectionBarAccum = 0

    /** 冷却截止时间戳（`SystemClock.uptimeMillis()`）。 */
    private var cooldownUntilMs = 0L

    /** 是否已挂载为底部浮层。 */
    private var overlayInstalled = false

    /** `recyclerView` 挂载浮层前的原始 `paddingBottom`。 */
    private var basePaddingBottom = 0

    /** 已写入的底部浮层留白（px）。 */
    private var currentBottomInset = 0

    private val barLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        syncBottomInset()
    }

    /** 运行时将底部条与 `SwipeRefreshLayout` 包进 `FrameLayout`，避免收放时改变列表视口高度。 */
    fun attachOverlay() {
        if (overlayInstalled) return
        val rv = recyclerView ?: return
        val swipe = findAncestorSwipeRefresh(rv) ?: return
        val listColumn = swipe.parent as? LinearLayout ?: return
        if (listColumn.orientation != LinearLayout.VERTICAL) return
        if (multiSelectBar.parent !== listColumn) return

        overlayInstalled = true
        basePaddingBottom = rv.paddingBottom
        RoundChoiceListOverlay.markFloatingBottomOverlay(rv)
        rv.clipToPadding = false

        val swipeIndex = listColumn.indexOfChild(swipe)
        val barIndex = listColumn.indexOfChild(multiSelectBar)
        val swipeLp = swipe.layoutParams
        val barMarginLp = multiSelectBar.layoutParams as? ViewGroup.MarginLayoutParams
        val removedBefore = if (barIndex in 0 until swipeIndex) 1 else 0

        listColumn.removeView(swipe)
        listColumn.removeView(multiSelectBar)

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
        val newBarLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            if (barMarginLp != null) {
                leftMargin = barMarginLp.leftMargin
                topMargin = barMarginLp.topMargin
                rightMargin = barMarginLp.rightMargin
                bottomMargin = barMarginLp.bottomMargin
            }
        }
        overlayContainer.addView(multiSelectBar, newBarLp)

        val insertIndex = (swipeIndex - removedBefore).coerceIn(0, listColumn.childCount)
        listColumn.addView(overlayContainer, insertIndex, swipeLp)

        multiSelectBar.addOnLayoutChangeListener(barLayoutListener)
        multiSelectBar.post { syncBottomInset() }
    }

    /** 页面可收回时交给滚动判据；多选、排序和搜索状态由宿主屏蔽。 */
    fun handleScroll(dy: Int, canScrollUp: () -> Boolean) {
        if (!isBarActive()) return
        val nowMs = SystemClock.uptimeMillis()
        if (ScrollRetractDecider.shouldIgnoreScrollEvent(selectionBarAnimator != null, nowMs, cooldownUntilMs)) {
            return
        }
        val rv = recyclerView
        val density = (rv ?: multiSelectBar).resources.displayMetrics.density
        val threshold = ScrollRetractDecider.thresholdPx(density)
        val minSlack = ScrollRetractDecider.minSlackPx(density)
        val canCollapse = if (rv != null) {
            ScrollRetractDecider.hasEnoughScrollRoom(
                scrollRange = rv.computeVerticalScrollRange(),
                scrollExtent = rv.computeVerticalScrollExtent(),
                barHeight = naturalSelectionBarHeight(),
                minSlackPx = minSlack
            )
        } else {
            true
        }
        selectionBarAccum += dy
        when (ScrollRetractDecider.action(
            accumulated = selectionBarAccum,
            collapsed = isCollapsed,
            canScrollUp = canScrollUp(),
            threshold = threshold,
            canCollapse = canCollapse,
            canExpand = true
        )) {
            ScrollRetractDecider.COLLAPSE -> {
                selectionBarAccum = 0
                animateSelectionBar(collapse = true)
            }

            ScrollRetractDecider.EXPAND -> {
                selectionBarAccum = 0
                animateSelectionBar(collapse = false)
            }

            else -> {
                if (!isCollapsed && !canCollapse && selectionBarAccum > threshold) {
                    selectionBarAccum = 0
                }
            }
        }
    }

    /** 列表停稳且已回顶时兜底展开底栏。 */
    fun handleScrollStateChanged(newState: Int, canScrollUp: () -> Boolean) {
        if (newState != RecyclerView.SCROLL_STATE_IDLE) return
        if (!isCollapsed || !isBarActive()) return
        // 防抖只用于 onScrolled 的合成位移。回顶后的 IDLE 可能是最后一次回调，不能丢。
        if (!canScrollUp()) {
            selectionBarAccum = 0
            animateSelectionBar(collapse = false)
        }
    }

    /** 收回（向下平移隐藏并淡出）或展开。 */
    private fun animateSelectionBar(collapse: Boolean) {
        if (collapse == isCollapsed) return
        val natural = naturalSelectionBarHeight()
        if (natural <= 0) return

        // 回顶可打断尚未结束的收起，从当前帧折返，避免先闪到底再弹回。
        val startFraction = when {
            selectionBarAnimator != null -> 1f - multiSelectBar.alpha
            collapse -> 0f
            else -> 1f
        }
        // 先摘掉引用再 cancel：cancel() 会同步回调旧动画的 onAnimationEnd
        stopSelectionBarAnimator()
        isCollapsed = collapse

        if (!collapse) {
            multiSelectBar.visibility = View.VISIBLE
        }

        val animator = ValueAnimator.ofFloat(startFraction, if (collapse) 1f else 0f)
        animator.duration = BAR_ANIM_MS
        animator.addUpdateListener { animation ->
            val fraction = animation.animatedValue as Float
            multiSelectBar.translationY = natural * fraction
            multiSelectBar.alpha = 1f - fraction
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (selectionBarAnimator !== animation) return
                selectionBarAnimator = null
                cooldownUntilMs = SystemClock.uptimeMillis() + ScrollRetractDecider.COOLDOWN_MS
                if (collapse) {
                    multiSelectBar.translationY = natural.toFloat()
                    multiSelectBar.alpha = 0f
                    // 使用 INVISIBLE 保留测量高度：零重排、不拦截触摸、不触发高度变化
                    multiSelectBar.visibility = View.INVISIBLE
                } else {
                    multiSelectBar.translationY = 0f
                    multiSelectBar.alpha = 1f
                    multiSelectBar.visibility = View.VISIBLE
                }
            }
        })
        selectionBarAnimator = animator
        animator.start()
    }

    /** 立刻还原到展开位置（不带动画，幂等）。 */
    fun expandNow() {
        stopSelectionBarAnimator()
        isCollapsed = false
        selectionBarAccum = 0
        cooldownUntilMs = 0L
        multiSelectBar.translationY = 0f
        multiSelectBar.alpha = 1f
        if (multiSelectBar.visibility == View.INVISIBLE) {
            multiSelectBar.visibility = View.VISIBLE
        }
        syncBottomInset()
    }

    private fun stopSelectionBarAnimator() {
        val running = selectionBarAnimator
        selectionBarAnimator = null
        running?.cancel()
    }

    private fun isBarActive(): Boolean =
        multiSelectBar.visibility == View.VISIBLE || (isCollapsed && multiSelectBar.visibility == View.INVISIBLE)

    private fun syncBottomInset() {
        val rv = recyclerView ?: return
        val inset = if (multiSelectBar.visibility == View.GONE) {
            0
        } else {
            naturalSelectionBarHeight()
        }
        if (inset == currentBottomInset) return
        currentBottomInset = inset

        RoundChoiceListOverlay.setFloatingBottomInset(rv, inset)
        val targetBottom = maxOf(basePaddingBottom, inset)
        if (rv.paddingBottom != targetBottom) {
            rv.setPadding(
                rv.paddingLeft,
                rv.paddingTop,
                rv.paddingRight,
                targetBottom
            )
        }
    }

    private fun findAncestorSwipeRefresh(rv: RecyclerView): SwipeRefreshLayout? {
        var current = rv.parent
        while (current is ViewGroup) {
            if (current is SwipeRefreshLayout) return current
            current = current.parent
        }
        return null
    }

    /** 条的自然高度：浮层方案下使用 INVISIBLE 仍保留真实高度。 */
    private fun naturalSelectionBarHeight(): Int {
        val measured = if (multiSelectBar.height > 0) multiSelectBar.height else multiSelectBar.measuredHeight
        if (measured > 0) {
            selectionBarHeight = measured
            return measured
        }
        return selectionBarHeight
    }
}
