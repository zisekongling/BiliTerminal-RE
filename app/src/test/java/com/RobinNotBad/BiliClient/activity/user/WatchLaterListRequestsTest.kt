package com.RobinNotBad.BiliClient.activity.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用可控回调顺序重放网络响应；不登录、不等待真实网络或线程。 */
class WatchLaterListRequestsTest {
    private val all = 0
    private val unfinished = 2

    // 模拟 Activity 的成功写表、失败提示及删除后的补拉；归属判断使用实际生产类。
    private class Page(initial: List<Long>) {
        val requests = WatchLaterListRequests()
        var rows = initial
        var refreshing = false
        var failures = 0

        fun begin(viewed: Int): WatchLaterListRequests.Request {
            refreshing = true
            return requests.begin(viewed)
        }

        fun loaded(request: WatchLaterListRequests.Request, result: List<Long>) {
            if (!requests.finish(request)) return
            rows = result
            refreshing = false
        }

        fun failed(request: WatchLaterListRequests.Request) {
            if (!requests.finish(request)) return
            failures++
            refreshing = false
        }

        fun removed(aid: Long, viewed: Int): WatchLaterListRequests.Request? {
            val reload = requests.invalidate()
            rows = rows.filterNot { it == aid }
            return if (reload) begin(viewed) else null
        }
    }

    @Test fun removedItemCannotBeResurrectedBySameFilterResponse() {
        val page = Page(listOf(1L, 2L))
        val beforeDelete = page.begin(all)
        val afterDelete = checkNotNull(page.removed(1L, all))
        assertEquals(listOf(2L), page.rows)
        page.loaded(beforeDelete, listOf(1L, 2L))
        assertEquals(listOf(2L), page.rows)
        assertTrue(page.refreshing)
        page.loaded(afterDelete, listOf(2L, 3L))
        assertEquals(listOf(2L, 3L), page.rows)
        assertFalse(page.refreshing)
    }

    @Test fun firstAllRequestCannotReplaceLaterAllRequestAfterAba() {
        val page = Page(emptyList())
        val firstAll = page.begin(all)
        val switched = page.begin(unfinished)
        val lastAll = page.begin(all)
        page.loaded(switched, listOf(2L))
        assertTrue(page.refreshing)
        page.loaded(lastAll, listOf(3L, 4L))
        page.loaded(firstAll, listOf(1L, 2L))
        assertEquals(listOf(3L, 4L), page.rows)
        assertFalse(page.refreshing)
    }

    @Test fun successfulClearStartsNewEpochWithoutAcceptingEarlierList() {
        val page = Page(listOf(1L, 2L))
        val beforeClear = page.begin(all)
        // 清除成功后，以服务端清除结果为准重新拉取列表。
        val afterClear = page.begin(all)
        page.loaded(afterClear, listOf(2L))
        page.loaded(beforeClear, listOf(1L, 2L))
        assertEquals(listOf(2L), page.rows)
        assertFalse(page.refreshing)
    }

    @Test fun lateFailureCannotDismissNewRequestSpinnerOrToast() {
        val page = Page(listOf(1L, 2L))
        val old = page.begin(unfinished)
        val replacement = checkNotNull(page.removed(1L, unfinished))
        page.failed(old)
        assertEquals(0, page.failures)
        assertTrue(page.refreshing)
        page.failed(replacement)
        assertEquals(1, page.failures)
        assertFalse(page.refreshing)
        page.failed(replacement)
        assertEquals(1, page.failures)
    }

    @Test fun removalDuringDifferentFilterCompletesThatFilterWithFreshList() {
        val page = Page(listOf(1L, 2L))
        val filtered = page.begin(unfinished)
        val replacement = checkNotNull(page.removed(1L, unfinished))
        assertEquals(unfinished, replacement.viewed)
        page.loaded(filtered, listOf(1L, 7L))
        assertEquals(listOf(2L), page.rows)
        page.loaded(replacement, listOf(7L))
        assertEquals(listOf(7L), page.rows)
    }

    @Test fun repeatedSuccessfulDeletesPreventAnyEarlierReloadFromWinning() {
        val page = Page(listOf(1L, 2L, 3L))
        val original = page.begin(all)
        val first = checkNotNull(page.removed(1L, all))
        val second = checkNotNull(page.removed(2L, all))
        page.loaded(first, listOf(2L, 3L))
        page.loaded(original, listOf(1L, 2L, 3L))
        assertEquals(listOf(3L), page.rows)
        page.loaded(second, listOf(3L))
        assertFalse(page.refreshing)
    }

    @Test fun failedOrCancelledDeleteDoesNotInvalidateReadAndIdleSuccessDoesNotReload() {
        val page = Page(listOf(1L, 2L))
        val pending = page.begin(all)
        // 删除失败/取消未改变服务端，Activity 不调用 invalidate。
        page.loaded(pending, listOf(1L, 2L, 3L))
        assertEquals(listOf(1L, 2L, 3L), page.rows)
        assertEquals(null, page.removed(1L, all))
        assertEquals(listOf(2L, 3L), page.rows)
        assertFalse(page.refreshing)
    }
}
