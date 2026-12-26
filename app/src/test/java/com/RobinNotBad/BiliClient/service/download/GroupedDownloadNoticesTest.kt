package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.*
import org.junit.Test

class GroupedDownloadNoticesTest {
    @Test fun pureGroupHasOneTerminalNoticeNotPerPageOrDestroy() {
        val state = GroupedDownloadNotices()
        state.begin(true); state.complete("测试")
        assertTrue(state.onlyGroups())
        assertEquals(GroupedDownloadNotices.Result(1, "测试", 0), state.take(0))
        assertNull(state.take(0))
    }
    @Test fun cancelledOrPausedGroupIsSilentAndFailureRingsOnce() {
        val state = GroupedDownloadNotices(); state.begin(true)
        assertNull(state.take(0))
        state.reset(); state.begin(true)
        assertEquals(GroupedDownloadNotices.Result(0, "", 1), state.take(1))
        assertNull(state.take(1))
    }
    @Test fun ordinaryOrMixedBatchKeepsExistingNotificationRoute() {
        val state = GroupedDownloadNotices(); state.begin(false)
        assertFalse(state.onlyGroups()); assertNull(state.take(0))
        state.begin(true); state.complete("一"); state.complete("二")
        assertFalse(state.onlyGroups()); assertEquals(2, state.take(0)?.count)
    }
}
