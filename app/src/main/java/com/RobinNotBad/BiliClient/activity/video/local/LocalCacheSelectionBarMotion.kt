package com.RobinNotBad.BiliClient.activity.video.local

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import com.RobinNotBad.BiliClient.util.view.ScrollRetractDecider

/** 缓存页底部操作条的滚动收放；不决定各操作的可见性。 */
internal class LocalCacheSelectionBarMotion(private val multiSelectBar: View) {
    private companion object {
        const val BAR_ANIM_MS = 180L
    }

    // ---------- 底部条随列表收回（26.11.14 反馈） ----------

    /** 底部条的自然高度。条是 wrap_content，压成 0 之后就量不出来了，所以要记第一次量到的值。 */
    private var selectionBarHeight = 0

    /** 底部条当前是否处于收回状态。 */
    private var selectionBarCollapsed = false

    /** 正在跑的收放动画；新手势到来时先取消，免得两条动画抢同一个 height。 */
    private var selectionBarAnimator: ValueAnimator? = null

    /** 同向累计的滚动量，交给 [ScrollRetractDecider] 判断，避免手一抖条就来回闪。 */
    private var selectionBarAccum = 0

    /** 页面可收回时交给滚动判据；多选、排序和搜索状态由宿主屏蔽。 */
    fun handleScroll(dy: Int, canScrollUp: () -> Boolean) {
        if (multiSelectBar.visibility != View.VISIBLE) return
        selectionBarAccum += dy
        when (ScrollRetractDecider.action(
            accumulated = selectionBarAccum,
            collapsed = selectionBarCollapsed,
            canScrollUp = canScrollUp()
        )) {
            ScrollRetractDecider.COLLAPSE -> {
                selectionBarAccum = 0
                animateSelectionBar(collapse = true)
            }

            ScrollRetractDecider.EXPAND -> {
                selectionBarAccum = 0
                animateSelectionBar(collapse = false)
            }
        }
    }

    /** 收回（高度压到 0 并淡出）或展开。单条，不用像顶部工具条那样多条同步。 */
    private fun animateSelectionBar(collapse: Boolean) {
        if (collapse == selectionBarCollapsed) return
        val natural = naturalSelectionBarHeight()
        if (natural <= 0) return

        // 先摘掉引用再 cancel：cancel() 会**同步**回调旧动画的 onAnimationEnd，
        // 那时它若还指着旧动画，收尾就会把刚定下的新状态改回去
        stopSelectionBarAnimator()

        selectionBarCollapsed = collapse
        val animator = ValueAnimator.ofFloat(if (collapse) 0f else 1f, if (collapse) 1f else 0f)
        animator.duration = BAR_ANIM_MS
        animator.addUpdateListener { animation ->
            val fraction = animation.animatedValue as Float
            setSelectionBarHeight((natural * (1f - fraction)).toInt())
            multiSelectBar.alpha = 1f - fraction
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                // 被新手势取消掉的旧动画不要收尾，否则会把新状态改成旧的
                if (selectionBarAnimator !== animation) return
                selectionBarAnimator = null
                if (collapse) {
                    // 收完只留 0 高度，不设 GONE：可见性归 updateSelectionBar 管，
                    // 这里替它做主（GONE）会和「本该显示」的状态打架
                    setSelectionBarHeight(0)
                    multiSelectBar.alpha = 0f
                } else {
                    expandNow()
                }
            }
        })
        selectionBarAnimator = animator
        animator.start()
    }

    /**
     * 立刻还原成自然高度（不带动画，幂等）。
     *
     * 用在「用户要操作这条」和「条刚从隐藏变回可见」两种场合：收回的高度留在 LayoutParams 上，
     * 不还原就是一条 0 高度、点不到的隐形条。
     */
    fun expandNow() {
        stopSelectionBarAnimator()
        selectionBarCollapsed = false
        selectionBarAccum = 0
        multiSelectBar.alpha = 1f
        resetSelectionBarHeight()
    }

    private fun stopSelectionBarAnimator() {
        val running = selectionBarAnimator
        selectionBarAnimator = null
        running?.cancel()
    }

    /** 把条的高度改成指定值（保留其它 LayoutParams）。 */
    private fun setSelectionBarHeight(height: Int) {
        val lp = multiSelectBar.layoutParams ?: return
        lp.height = height
        multiSelectBar.layoutParams = lp
    }

    /** 还原成 `wrap_content`。 */
    private fun resetSelectionBarHeight() {
        val lp = multiSelectBar.layoutParams ?: return
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        multiSelectBar.layoutParams = lp
    }

    /** 条的自然高度：只在它正常显示时量得到，所以第一次量到就缓存。 */
    private fun naturalSelectionBarHeight(): Int {
        if (selectionBarHeight > 0) return selectionBarHeight
        val measured = if (multiSelectBar.height > 0) multiSelectBar.height else multiSelectBar.measuredHeight
        if (measured > 0) selectionBarHeight = measured
        return measured
    }
}
