package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.PrivateMsgSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 消息列表「一键已读」（26.12.05）的纯函数单测。
 *
 * <p>钉住三件最容易写错、写错后未读就是"清不掉"或"清错人"的事：
 * ① `ack_seqno` 必须取会话的 `max_seqno`（不是 `ack_seqno`、更不是 0，见 #281）；
 * ② 粉丝团会话（session_type=2）不能被排除；
 * ③ 已读完 / 缺游标的会话不能发请求（省风控额度）。
 */
class PrivateMsgMarkAllReadTest {

    private fun session(
        talkerUid: Long = 100L,
        maxSeqno: Long = 500L,
        sessionType: Int = PrivateMsgApi.SESSION_TYPE_USER,
        unread: Int = 1,
        bizUnread: Int = 0
    ): PrivateMsgSession = PrivateMsgSession().apply {
        this.talkerUid = talkerUid
        this.maxSeqno = maxSeqno
        this.sessionType = sessionType
        this.unread = unread
        this.bizUnread = bizUnread
    }

    @Test
    fun markAllReadRequest_usesMaxSeqnoForAck() {
        val req = PrivateMsgApi.markAllReadRequest(session(maxSeqno = 123456789L))
        assertEquals(100L, req!!.talkerId)
        assertEquals(PrivateMsgApi.SESSION_TYPE_USER, req.sessionType)
        assertEquals("ack 必须取 max_seqno", 123456789L, req.ackSeqno)
    }

    @Test
    fun markAllReadRequest_keepsFanGroupSessionType() {
        // 粉丝团的 talker_id 是团 id、会话类型是 2；update_ack 认这个组合（26.11.23 已验证）
        val req = PrivateMsgApi.markAllReadRequest(
            session(talkerUid = 123456789012L, sessionType = PrivateMsgApi.SESSION_TYPE_FAN_GROUP)
        )
        assertEquals(PrivateMsgApi.SESSION_TYPE_FAN_GROUP, req!!.sessionType)
        assertEquals(123456789012L, req.talkerId)
    }

    @Test
    fun markAllReadRequest_skipsMissingCursorOrBadUid() {
        assertNull("没有 max_seqno 不能 ack（传 0 服务端不认）", PrivateMsgApi.markAllReadRequest(session(maxSeqno = 0)))
        assertNull("负游标也不行", PrivateMsgApi.markAllReadRequest(session(maxSeqno = -1)))
        assertNull("talker_id 为 0 是脏数据", PrivateMsgApi.markAllReadRequest(session(talkerUid = 0)))
        assertNull("null 会话直接跳过", PrivateMsgApi.markAllReadRequest(null))
    }

    @Test
    fun markAllReadRequests_onlyUnreadSessions() {
        val sessions = listOf(
            session(talkerUid = 1, unread = 3),
            session(talkerUid = 2, unread = 0),          // 已读完：跳过
            session(talkerUid = 3, unread = 0, bizUnread = 2), // 系统会话的通知未读也算未读
            session(talkerUid = 4, unread = 1, maxSeqno = 0),  // 没游标：跳过
            session(talkerUid = 5, unread = 1, sessionType = PrivateMsgApi.SESSION_TYPE_FAN_GROUP)
        )

        val requests = PrivateMsgApi.markAllReadRequests(sessions)

        assertEquals("只挑 1 / 3 / 5 三条", 3, requests.size)
        assertEquals(1L, requests[0].talkerId)
        assertEquals(3L, requests[1].talkerId)
        assertEquals(5L, requests[2].talkerId)
        assertEquals(PrivateMsgApi.SESSION_TYPE_FAN_GROUP, requests[2].sessionType)
    }

    @Test
    fun markAllReadRequests_preservesOrderAndIsEmptySafe() {
        val sessions = listOf(session(talkerUid = 9), session(talkerUid = 7), session(talkerUid = 8))
        val requests = PrivateMsgApi.markAllReadRequests(sessions)
        assertEquals(listOf(9L, 7L, 8L), requests.map { it.talkerId })

        assertEquals(0, PrivateMsgApi.markAllReadRequests(emptyList()).size)
        assertEquals(0, PrivateMsgApi.markAllReadRequests(null).size)
    }
}
