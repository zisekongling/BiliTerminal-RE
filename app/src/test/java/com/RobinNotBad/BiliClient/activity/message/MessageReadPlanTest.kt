package com.RobinNotBad.BiliClient.activity.message

import com.RobinNotBad.BiliClient.model.PrivateMsgSession
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessageReadPlanTest {
    private val account = MessageReadAccount(123, 7)
    private val zero = NoticeReadCounts(0, 0, 0, 0)

    private fun snapshot(notices: NoticeReadCounts? = zero, privateUnread: Int? = 0) =
        MessageReadSnapshot(account, 2, notices, privateUnread)

    private fun session(id: Long, ts: Long, count: Int = 0, seq: Long = 42, type: Int = 1) =
        PrivateMsgSession().apply {
            talkerUid = id
            sessionTs = ts
            unread = count
            maxSeqno = seq
            sessionType = type
        }

    @Test fun singleNotificationIsActionableEvenWithoutAnyPrivateUnread() {
        for (counts in listOf(zero.copy(reply = 1), zero.copy(like = 1), zero.copy(at = 1))) {
            val plan = snapshot(counts).plan(emptyList())
            assertTrue(plan.hasAction)
            assertTrue(plan.localOnly)
            assertFalse(plan.system)
            assertTrue(plan.requests.isEmpty())
            // 不得通过调用系统通知/私信接口冒充点赞、回复、@ 的真正已读。
            val result = plan.execute({ true }, { error("不应 ack 私信") }, { error("不应 ack 系统") })
            assertEquals(MessageReadPlan.Result(0, 0, null, false), result)
        }
    }

    @Test fun systemOnlyIsActionableButDoesNotClearOtherNotices() {
        val plan = snapshot(zero.copy(system = 1)).plan(emptyList())
        assertTrue(plan.hasAction)
        assertTrue(plan.system)
        assertFalse(plan.localOnly)
        assertEquals(true, plan.execute({ true }, { error("不应 ack 私信") }, { true }).systemOk)
        assertEquals(false, plan.execute({ true }, { error("不应 ack 私信") }, { false }).systemOk)
    }

    @Test fun verifiedZeroDiffersFromFailedFetchAndUnloadedSessions() {
        val none = snapshot().plan(emptyList())
        assertFalse(none.hasAction)
        assertFalse(none.unknownCounts)
        assertFalse(none.incompleteSessions)
        val unknown = snapshot(null, null).plan(emptyList())
        assertFalse(unknown.hasAction)
        assertTrue(unknown.unknownCounts)
        val unloaded = snapshot(privateUnread = 1).plan(emptyList())
        assertFalse(unloaded.hasAction)
        assertTrue(unloaded.incompleteSessions)
    }

    @Test fun partialCategoryResponseCanUseKnownUnreadWithoutGuessingMissingCounts() {
        val counts = NoticeReadCounts.from(JSONObject("""{"reply":1,"like":0,"at":null}"""))
        assertEquals(1, counts?.reply)
        assertNull(counts?.at)
        assertNull(counts?.system)
        val plan = snapshot(counts).plan(emptyList())
        assertTrue(plan.localOnly)
        assertTrue(plan.unknownCounts)
        assertFalse(plan.system)
        val empty = snapshot(NoticeReadCounts.from(JSONObject())).plan(emptyList())
        assertTrue(empty.unknownCounts)
        assertFalse(empty.hasAction)
    }

    @Test fun invalidAckCursorAndUnloadedSessionAreNotReportedAsSuccessfullyRead() {
        val plan = snapshot(privateUnread = 3).plan(listOf(session(1, 100, 1), session(2, 80, 1, 0)))
        assertEquals(1, plan.requests.size)
        assertTrue(plan.incompleteSessions)
        assertTrue(plan.hasAction)
        assertEquals(1L, plan.requests.single().talkerId)
        assertEquals(42L, plan.requests.single().ackSeqno)
    }

    @Test fun groupUnreadDoesNotHideMissingOrdinaryPrivateUnread() {
        val group = session(1, 20, 1, type = 2)
        val plan = snapshot(privateUnread = 1).plan(listOf(group))
        assertEquals(2, plan.requests.single().sessionType)
        assertTrue(plan.incompleteSessions)
    }

    @Test fun knownPrivateAndSystemActionsSurvivePartialCountFailure() {
        val plan = snapshot(zero.copy(system = 1), null).plan(listOf(session(1, 100, 1)))
        assertTrue(plan.unknownCounts)
        assertEquals(MessageReadPlan.Result(0, 1, true, false),
            plan.execute({ true }, { false }, { true }))
    }

    @Test fun ackFailuresAreCountedAndAccountSwitchStopsRemainder() {
        val plan = snapshot(zero.copy(system = 1), 2).plan(
            listOf(session(1, 100, 1), session(2, 80, 1))
        )
        assertEquals(MessageReadPlan.Result(1, 1, true, false),
            plan.execute({ true }, { it.talkerId == 2L }, { true }))
        var current = account
        val interrupted = plan.execute({ current == account }, {
            current = account.copy(generation = 8)
            true
        }, { error("不能用新账号置读系统通知") })
        assertEquals(MessageReadPlan.Result(1, 0, null, true), interrupted)
    }

    @Test fun stalePageAndAccountCannotConfirmAfterReloadOrColdStart() {
        val old = snapshot()
        assertTrue(old.owns(account, 2))
        assertFalse(old.owns(account, 3))
        assertFalse(old.owns(account.copy(mid = 456), 2))
        assertFalse(old.owns(account.copy(generation = 8), 2))
        assertFalse(old.owns(MessageReadAccount(0, 8), 2))
        // 新页面未得到本轮响应前没有快照；不能沿用菜单持久化的数字。
        val cold: MessageReadSnapshot? = null
        assertFalse(cold?.owns(account, 2) == true)
    }

    @Test fun individualCursorIsCapturedBeforeOlderGroupIsMixedIn() {
        val raw = arrayListOf(session(1, 150), session(2, 100))
        val firstCursor = MessageSessionPageCursor.oldest(raw)
        raw.add(session(9, 20, 1, type = 2))
        assertEquals(20L, MessageSessionPageCursor.oldest(raw))
        assertEquals(100L, firstCursor)
        val next = session(3, 80, 1)
        assertEquals(80L, MessageSessionPageCursor.next(listOf(next), firstCursor))
        val plan = snapshot(privateUnread = 1).plan(raw + next)
        assertTrue(plan.requests.any { it.talkerId == 3L })
    }

    @Test fun rawCursorAdvancesEvenIfDisplayedRowsAreDuplicates() {
        assertEquals(80L, MessageSessionPageCursor.next(listOf(session(1, 100), session(2, 80)), 100))
        assertNull(MessageSessionPageCursor.next(listOf(session(1, 100)), 100))
        assertNull(MessageSessionPageCursor.next(listOf(session(3, 100)), 100))
        assertNull(MessageSessionPageCursor.next(listOf(session(1, 101)), 100))
        assertNull(MessageSessionPageCursor.next(listOf(session(1, 0)), 100))
        assertNull(MessageSessionPageCursor.next(emptyList(), 100))
    }
}
