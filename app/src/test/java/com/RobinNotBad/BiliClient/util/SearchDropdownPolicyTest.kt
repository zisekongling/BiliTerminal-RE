package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SearchDropdownPolicy] 单测：覆盖修法 A 的核心门禁与「不让搜索历史消失」不变量。
 */
class SearchDropdownPolicyTest {

    @Test
    fun clearButtonVisibleOnlyWhenTextNotEmpty() {
        assertFalse(SearchDropdownPolicy.shouldShowClearButton(null))
        assertFalse(SearchDropdownPolicy.shouldShowClearButton(""))
        assertTrue(SearchDropdownPolicy.shouldShowClearButton("a"))
        assertTrue(SearchDropdownPolicy.shouldShowClearButton("手表"))
    }

    @Test
    fun focusDropdownBlockedOnlyWhenSuppressedOrUnfocused() {
        assertTrue(SearchDropdownPolicy.shouldShowDropdownOnFocus(hasFocus = true, suppressFocusDropdown = false))
        assertFalse(SearchDropdownPolicy.shouldShowDropdownOnFocus(hasFocus = true, suppressFocusDropdown = true))
        assertFalse(SearchDropdownPolicy.shouldShowDropdownOnFocus(hasFocus = false, suppressFocusDropdown = false))
    }

    @Test
    fun initialPageSelectionAndUnsearchedCategoryChangesKeepHistoryVisible() {
        assertFalse(SearchDropdownPolicy.shouldCollapseOnCategorySelection(0, 0, false, true))
        assertFalse(SearchDropdownPolicy.shouldCollapseOnCategorySelection(0, 1, false, true))
        assertFalse(SearchDropdownPolicy.shouldCollapseOnCategorySelection(1, 1, true, true))
        assertTrue(SearchDropdownPolicy.shouldCollapseOnCategorySelection(1, 0, true, true))
        assertTrue(SearchDropdownPolicy.shouldCollapseOnCategorySelection(0, 1, false, false))
    }

    @Test
    fun focusTransferIntoHistoryDoesNotHideRows() {
        assertFalse(SearchDropdownPolicy.shouldHideOnInputFocusLoss(false, true, true, true))
        assertFalse(SearchDropdownPolicy.shouldHideOnInputFocusLoss(false, false, false, true))
        assertFalse(SearchDropdownPolicy.shouldHideOnInputFocusLoss(true, false, true, true))
        assertTrue(SearchDropdownPolicy.shouldHideOnInputFocusLoss(false, false, true, true))
        assertTrue(SearchDropdownPolicy.shouldHideOnInputFocusLoss(false, false, false, false))
    }

    @Test
    fun reopeningExecutedSearchShowsHistoryInsteadOfStaleSuggestions() {
        assertTrue(SearchDropdownPolicy.shouldUseSuggestions("new", true, true, "new", "old"))
        assertFalse(SearchDropdownPolicy.shouldUseSuggestions("old", true, true, "old", "old"))
        assertFalse(SearchDropdownPolicy.shouldUseSuggestions("new", true, true, "old", "other"))
        assertFalse(SearchDropdownPolicy.shouldUseSuggestions("", true, true, "", null))
        assertFalse(SearchDropdownPolicy.shouldUseSuggestions("new", false, true, "new", null))
    }

    @Test
    fun emptyTextShowsHistoryNormallyUnlessSuppressedOrDisabled() {
        // 普通删空 + 有焦点 + 开关开 → 必须能看见历史
        assertTrue(
            SearchDropdownPolicy.shouldShowHistoryOnEmptyText(
                hasFocus = true,
                suppressEmptyHistory = false,
                historyEnabled = true
            )
        )
        // 结果态点击清空搜索框（单次抑制）→ 不强弹历史盖住视频
        assertFalse(
            SearchDropdownPolicy.shouldShowHistoryOnEmptyText(
                hasFocus = true,
                suppressEmptyHistory = true,
                historyEnabled = true
            )
        )
        // 失焦或历史开关关闭 → 不弹
        assertFalse(
            SearchDropdownPolicy.shouldShowHistoryOnEmptyText(
                hasFocus = false,
                suppressEmptyHistory = false,
                historyEnabled = true
            )
        )
        assertFalse(
            SearchDropdownPolicy.shouldShowHistoryOnEmptyText(
                hasFocus = true,
                suppressEmptyHistory = false,
                historyEnabled = false
            )
        )
    }

    @Test
    fun suggestionsCallbackRequiresFocusToPreventLateHistoryOverlay() {
        assertTrue(
            SearchDropdownPolicy.shouldApplySuggestionsResult(
                genMatch = true,
                refreshing = false,
                pageAlive = true,
                inputHasFocus = true
            )
        )
        // 晚到的空建议回调若输入框已失焦，必须丢弃
        assertFalse(
            SearchDropdownPolicy.shouldApplySuggestionsResult(
                genMatch = true,
                refreshing = false,
                pageAlive = true,
                inputHasFocus = false
            )
        )
        assertFalse(
            SearchDropdownPolicy.shouldApplySuggestionsResult(
                genMatch = false,
                refreshing = false,
                pageAlive = true,
                inputHasFocus = true
            )
        )
        assertFalse(
            SearchDropdownPolicy.shouldApplySuggestionsResult(
                genMatch = true,
                refreshing = true,
                pageAlive = true,
                inputHasFocus = true
            )
        )
        assertFalse(
            SearchDropdownPolicy.shouldApplySuggestionsResult(
                genMatch = true,
                refreshing = false,
                pageAlive = false,
                inputHasFocus = true
            )
        )
    }

    @Test
    fun dropdownMaxHeightNeverCollapsesHistoryBeforeSearchOrMeasurement() {
        // 首次进入（未搜索过）→ 不限高，避免压没历史
        assertEquals(
            SearchDropdownPolicy.UNSET_MAX_HEIGHT,
            SearchDropdownPolicy.computeDropdownMaxHeightPx(containerHeightPx = 400, hasSearched = false)
        )
        // 容器尚未测量完成 → 不限高，绝不返回 0 导致 ConstraintLayout 压成 0px
        assertEquals(
            SearchDropdownPolicy.UNSET_MAX_HEIGHT,
            SearchDropdownPolicy.computeDropdownMaxHeightPx(containerHeightPx = 0, hasSearched = true)
        )
        // 已搜索态 → 按 52% 限高并遵循下限/上限
        assertEquals(
            208,
            SearchDropdownPolicy.computeDropdownMaxHeightPx(containerHeightPx = 400, hasSearched = true, minPx = 72)
        )
        assertEquals(
            90,
            SearchDropdownPolicy.computeDropdownMaxHeightPx(containerHeightPx = 100, hasSearched = true, minPx = 90)
        )
        assertEquals(
            80,
            SearchDropdownPolicy.computeDropdownMaxHeightPx(containerHeightPx = 80, hasSearched = true, minPx = 120)
        )
    }

    @Test
    fun suppressHistoryAfterClearOnlyWhenAlreadySearched() {
        assertFalse(SearchDropdownPolicy.shouldSuppressHistoryAfterClear(hasSearched = false))
        assertTrue(SearchDropdownPolicy.shouldSuppressHistoryAfterClear(hasSearched = true))
    }

    @Test
    fun historyHeaderAndClearButtonVisibilityRules() {
        // 有记录且面板可见 → 头部和「清空记录」都显示
        assertTrue(SearchDropdownPolicy.shouldShowHistoryHeader(true, true, true, false))
        assertTrue(SearchDropdownPolicy.shouldShowHistoryClearButton(true, true, true))
        // 无记录但已搜索态 → 保留头部里的「收起」，隐藏「清空记录」
        assertTrue(SearchDropdownPolicy.shouldShowHistoryHeader(true, true, false, true))
        assertFalse(SearchDropdownPolicy.shouldShowHistoryClearButton(true, true, false))
        // 无记录且未搜索态 → 都隐藏
        assertFalse(SearchDropdownPolicy.shouldShowHistoryHeader(true, true, false, false))
        // 面板不可见或开关关闭 → 都隐藏
        assertFalse(SearchDropdownPolicy.shouldShowHistoryHeader(false, true, true, true))
        assertFalse(SearchDropdownPolicy.shouldShowHistoryHeader(true, false, true, true))
    }
}
