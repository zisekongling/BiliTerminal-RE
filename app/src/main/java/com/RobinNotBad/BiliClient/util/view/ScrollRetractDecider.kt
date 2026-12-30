package com.RobinNotBad.BiliClient.util.view

/**
 * 「一滚动就把顶部工具条收回」的判据。
 *
 * <h3>为什么单独抽成一个对象</h3>
 * 决定用户观感的其实只有两件事：**什么时候收、什么时候展**。View 那一层的动画在 JVM
 * 单测里跑不起来——`View.animate()`、`layoutParams.height` 在单测环境全是 Android 桩，
 * 断言写了也是假的（比不写还危险）。所以把判断挪到这里的纯函数，让「阈值、方向、
 * 到顶强制展开」这些真正容易写错的分支可以被断言钉住，剩下的动画部分只做机械翻译。
 *
 * <h3>为什么要阈值而不是直接看 dy 正负</h3>
 * 手指停在屏幕上时 RecyclerView 仍会报出正负交替的小 dy（尤其是带惯性的手表滚轮），
 * 直接按符号切换会让工具条来回抽搐。所以调用方先把 dy 累加，本对象只在**同向累计**
 * 超过 [THRESHOLD] 时才给出动作。
 */
object ScrollRetractDecider {

    /** 什么都不做。 */
    const val NONE = 0

    /** 把工具条收回。 */
    const val COLLAPSE = 1

    /** 把工具条展开。 */
    const val EXPAND = 2

    /** 连续同向滚动多少像素才触发一次，用来滤掉手抖和惯性抖动（兼容默认常量）。 */
    const val THRESHOLD = 12

    /** 触发自动收起的推荐物理位移（dp），避免高密表盘上 12px 仅约 4dp 导致微颤误触。 */
    const val COLLAPSE_THRESHOLD_DP = 24f

    /** 收起工具条后列表至少仍需保留的额外可滚余量（dp），防止临界短列表「一收就到顶 → 弹回」。 */
    const val MIN_SCROLL_SLACK_DP = 16f

    /** 收放动画结束后的防抖冷却时间（毫秒），屏蔽布局/尾帧带来的合成滚动回调。 */
    const val COOLDOWN_MS = 180L

    /** 按屏幕密度计算收起阈值像素值，保底不低于 [THRESHOLD]。 */
    @JvmStatic
    fun thresholdPx(density: Float): Int {
        val safeDensity = if (density > 0f) density else 1f
        return (COLLAPSE_THRESHOLD_DP * safeDensity + 0.5f).toInt().coerceAtLeast(THRESHOLD)
    }

    /** 按屏幕密度计算收起后所需的最小可滚余量像素值。 */
    @JvmStatic
    fun minSlackPx(density: Float): Int {
        val safeDensity = if (density > 0f) density else 1f
        return (MIN_SCROLL_SLACK_DP * safeDensity + 0.5f).toInt().coerceAtLeast(0)
    }

    /**
     * 判断列表当前是否有足够的可滚动余量，避免临界长度列表收起后立刻失去滚动空间引发回弹振荡。
     *
     * @param scrollRange  列表总滚动范围（`computeVerticalScrollRange()`）
     * @param scrollExtent 列表可见视口高度（`computeVerticalScrollExtent()`）
     * @param barHeight    参与收起的工具条高度
     * @param minSlackPx   收起后仍需保留的最小富余滚动距离
     */
    @JvmStatic
    fun hasEnoughScrollRoom(
        scrollRange: Int,
        scrollExtent: Int,
        barHeight: Int,
        minSlackPx: Int
    ): Boolean {
        val maxScroll = scrollRange - scrollExtent
        val required = barHeight.coerceAtLeast(0) + minSlackPx.coerceAtLeast(0)
        return maxScroll > required
    }

    /** 动画进行中或处于冷却窗口内时，忽略滚动回调以防合成位移引发自激。 */
    @JvmStatic
    fun shouldIgnoreScrollEvent(
        animating: Boolean,
        nowMs: Long,
        cooldownUntilMs: Long
    ): Boolean = animating || nowMs < cooldownUntilMs

    /**
     * 本次滚动该做什么（兼容既有 3 参签名）。
     *
     * @param accumulated 到目前为止**同向**累计的滚动量，向上滚为负、向下滚为正
     * @param collapsed   工具条当前是否已经收回
     * @param canScrollUp 列表还能不能往上滚；`false` 表示已经停在顶部
     */
    @JvmStatic
    fun action(accumulated: Int, collapsed: Boolean, canScrollUp: Boolean): Int =
        action(
            accumulated = accumulated,
            collapsed = collapsed,
            canScrollUp = canScrollUp,
            threshold = THRESHOLD,
            canCollapse = true,
            canExpand = true
        )

    /**
     * 本次滚动该做什么（完整守卫版）。
     *
     * <h3>为什么展开只有「回到顶部」这一条路</h3>
     * 展开条 = 把条从隐藏带回显示；即便采用浮层平移，回到顶部再展开也能避免列表阅读中途
     * 突然遮挡用户正看着的视频卡片。因此收回可在有足够余量时发生，**展开一律等到
     * `!canScrollUp`**。
     *
     * @param accumulated 到目前为止**同向**累计的滚动量，向上滚为负、向下滚为正
     * @param collapsed   工具条当前是否已经收回
     * @param canScrollUp 列表还能不能往上滚；`false` 表示已经停在顶部
     * @param threshold   触发收起的像素阈值（通常取 [thresholdPx]）
     * @param canCollapse 当前列表是否具备足够可滚余量以安全收起
     * @param canExpand   当前是否允许触发展开（例如冷却结束后）
     */
    @JvmStatic
    fun action(
        accumulated: Int,
        collapsed: Boolean,
        canScrollUp: Boolean,
        threshold: Int,
        canCollapse: Boolean,
        canExpand: Boolean = true
    ): Int {
        val effectiveThreshold = threshold.coerceAtLeast(1)
        if (collapsed) {
            // 已经在顶部还收着，就必须展开：此时用户往回滚是滚不动的（列表没有更上面的内容），
            // 列表自身不可能再产生一个负的 dy 把它带回来，只能在这里兜住。
            // `accumulated <= 0` 是给「刚到顶就立刻往下滚」留的出口——那是在要求继续收回。
            if (!canScrollUp && accumulated <= 0 && canExpand) return EXPAND
            // 收着的时候继续向下滚仍然返回 COLLAPSE（即使已经收着），唯一作用是让调用方清零累加值。
            // 若在这里返回 NONE，累加值会一直涨；等用户往上滚时先要抵消掉这些历史正值，
            // 阈值早就被吃掉了，表现为「条收起来以后怎么滚都不回来」。
            if (accumulated > effectiveThreshold) return COLLAPSE
            return NONE
        }
        // 没收起时只会被要求收回；若余量不足（临界短列表），拒绝收起防止来回抽搐。
        if (accumulated > effectiveThreshold && canCollapse) return COLLAPSE
        return NONE
    }
}
