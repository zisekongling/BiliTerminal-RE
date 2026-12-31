package com.RobinNotBad.BiliClient.util

import kotlin.math.roundToInt

/**
 * 搜索页下拉浮层（搜索历史 / 搜索建议）与框内「清空搜索框」按钮的纯判断逻辑。
 *
 * 抽成无 Android 依赖的纯函数，方便 JVM 单测直接覆盖：
 * 1. 「清空搜索框」与「收起」不会触发空词强弹历史把搜索结果盖住；
 * 2. 「搜索建议」异步返回空结果时，输入框无焦点不得强行弹历史；
 * 3. 已搜索态把浮层限高（修法 A），但首次进入或高度尚未测量完时返回 [UNSET_MAX_HEIGHT]
 *    不限高，避免把历史记录压成 0px 消失。
 */
object SearchDropdownPolicy {

    /** 对应 `ConstraintLayout.LayoutParams.UNSET`，表示不限制浮层最大高度。 */
    const val UNSET_MAX_HEIGHT = -1

    /** 已搜索态浮层占搜索栏下方可用区域的最大比例（其余露出 dimmed 结果区供点遮罩收起）。 */
    const val RESULT_OVERLAY_MAX_HEIGHT_RATIO = 0.52f

    /** 输入框非空时才显示「清空搜索框」图标，避免空框占横向空间。 */
    fun shouldShowClearButton(text: CharSequence?): Boolean = !text.isNullOrEmpty()

    /** 输入框获焦时是否自动打开浮层；主动执行 clearFocus/收起期间跳过一次防反弹。 */
    fun shouldShowDropdownOnFocus(hasFocus: Boolean, suppressFocusDropdown: Boolean): Boolean =
        hasFocus && !suppressFocusDropdown

    /** 首次布局也会派发 onPageSelected；同一页的通知绝不能当作用户切页。
     * 未搜索时显示的是全局历史（与分类无关），切分类仍保留它；结果态才需要收起旧分类上的浮层。
     */
    fun shouldCollapseOnCategorySelection(
        previousPosition: Int,
        selectedPosition: Int,
        hasSearched: Boolean,
        historyVisible: Boolean
    ): Boolean = previousPosition != selectedPosition && (hasSearched || !historyVisible)

    /** 焦点移到浮层的列表/条目时继续显示，以支持方向键和表冠。
     * 首次进入尚无搜索结果时，系统自动补焦也不能把历史盖掉。
     */
    fun shouldHideOnInputFocusLoss(
        inputHasFocus: Boolean,
        dropdownHasFocus: Boolean,
        hasSearched: Boolean,
        historyVisible: Boolean
    ): Boolean = !inputHasFocus && !dropdownHasFocus && (hasSearched || !historyVisible)

    /** 结果页再次点已执行的关键词时应可查看历史，而不是被上次的旧建议占据。 */
    fun shouldUseSuggestions(
        keyword: String,
        suggestionsEnabled: Boolean,
        hasSuggestions: Boolean,
        suggestionsKeyword: String?,
        lastSearchedKeyword: String?
    ): Boolean = keyword.isNotEmpty() && suggestionsEnabled && hasSuggestions &&
        keyword == suggestionsKeyword && keyword != lastSearchedKeyword

    /**
     * 输入框被清空后是否自动弹回搜索历史。
     *
     * 只在「用户当前正在编辑、开关开启且本次不是由结果态点清空按钮触发」时才弹回：
     * 避免结果态点清空立刻盖住视频，同时确保普通删空或再次点输入框仍能看见历史。
     */
    fun shouldShowHistoryOnEmptyText(
        hasFocus: Boolean,
        suppressEmptyHistory: Boolean,
        historyEnabled: Boolean
    ): Boolean = hasFocus && !suppressEmptyHistory && historyEnabled

    /**
     * 搜索建议异步回调返回时是否允许更新 UI 并切换浮层。
     *
     * 除代际令牌、刷新态与页面存活外，还必须要求输入框仍有焦点：
     * 否则晚到的空建议响应会把历史浮层强行盖回搜索结果上。
     */
    fun shouldApplySuggestionsResult(
        genMatch: Boolean,
        refreshing: Boolean,
        pageAlive: Boolean,
        inputHasFocus: Boolean
    ): Boolean = genMatch && !refreshing && pageAlive && inputHasFocus

    /**
     * 计算历史/建议浮层在搜索栏下方的最大像素高度。
     *
     * - 未搜索过（`!hasSearched`）或容器高度尚未完成测量（`containerHeightPx <= 0`）：
     *   返回 [UNSET_MAX_HEIGHT]，绝不传 0 给 ConstraintLayout（否则会把历史压没）。
     * - 已搜索过：按 [ratio] 限高（不低于 `minPx`，不超过 `containerHeightPx`）。
     */
    fun computeDropdownMaxHeightPx(
        containerHeightPx: Int,
        hasSearched: Boolean,
        ratio: Float = RESULT_OVERLAY_MAX_HEIGHT_RATIO,
        minPx: Int = 0
    ): Int {
        if (!hasSearched || containerHeightPx <= 0) return UNSET_MAX_HEIGHT
        val safeMin = minPx.coerceIn(0, containerHeightPx)
        val raw = (containerHeightPx * ratio).roundToInt()
        return raw.coerceIn(safeMin, containerHeightPx)
    }

    /** 点击清空搜索框按钮后，是否保留当前结果页而不强弹历史。 */
    fun shouldSuppressHistoryAfterClear(hasSearched: Boolean): Boolean = hasSearched

    /**
     * 历史区头部（标题 + 收起 + 清空记录）是否应该显示。
     *
     * 只要历史面板正在展示且存在记录就显示；`searchHistoryEmpty == true` 时：
     * - 仅在已搜索态（结果区在下面）仍可保留头部里的「收起」以便退出，或隐藏「清空记录」；
     * - 「清空记录」按钮始终要求 `hasHistoryItems == true`。
     */
    fun shouldShowHistoryHeader(
        historyEnabled: Boolean,
        panelVisible: Boolean,
        hasHistoryItems: Boolean,
        hasSearched: Boolean
    ): Boolean = historyEnabled && panelVisible && (hasHistoryItems || hasSearched)

    fun shouldShowHistoryClearButton(
        historyEnabled: Boolean,
        panelVisible: Boolean,
        hasHistoryItems: Boolean
    ): Boolean = historyEnabled && panelVisible && hasHistoryItems
}
