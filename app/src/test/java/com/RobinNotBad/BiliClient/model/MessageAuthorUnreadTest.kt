package com.RobinNotBad.BiliClient.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 消息页未读通知按作者聚合：条数、排序、本地已读与点赞时间窗。 */
class MessageAuthorUnreadTest {

    private fun user(mid: Long, name: String) = UserInfo().apply {
        this.mid = mid
        this.name = name
        avatar = ""
    }

    private fun card(id: Long, time: Long, vararg users: UserInfo) = MessageCard().apply {
        this.id = id
        timeStamp = time
        user = users.toList()
        content = "通知"
    }

    @Test
    fun groupsByAuthor_andCountsAcrossReplyAt() {
        val a = user(1, "甲")
        val b = user(2, "乙")
        val replies = listOf(
            card(11, 300, a),
            card(12, 200, b),
            card(13, 100, a), // replyUnread=2，只取最新两条
        )
        val ats = listOf(card(21, 400, a))

        val groups = MessageAuthorUnread.build(
            2, replies, 1, ats, 0, -1, emptyList(), emptySet()
        )

        assertEquals(2, groups.size)
        assertEquals("甲", groups[0].name)
        assertEquals(1L, groups[0].mid)
        assertEquals(2, groups[0].count)
        assertEquals(1, groups[1].count)
        assertEquals(listOf(21L, 11L), groups[0].notices.map { it.id })
        assertTrue(groups.all { group -> group.notices.all { it.user.size == 1 } })
    }

    @Test
    fun likedCard_splitsAuthorsAndFiltersByLastViewAt() {
        val a = user(1, "甲")
        val b = user(2, "乙")
        val likes = listOf(
            card(31, 150, a, b),
            card(32, 90, a), // 早于 lastViewAt=100，已读
        )

        val groups = MessageAuthorUnread.build(
            0, emptyList(), 0, emptyList(), 2, 100, likes, emptySet()
        )

        assertEquals(2, groups.size)
        assertEquals(1, groups.first { it.mid == 1L }.count)
        assertEquals(1, groups.first { it.mid == 2L }.count)
        val aNotice = groups.first { it.mid == 1L }.notices.single()
        assertEquals(listOf(1L), aNotice.user.map { it.mid })
    }

    @Test
    fun missingLikeLastViewAt_fallsBackToNewestUnreadEntries() {
        val a = user(1, "甲")
        val b = user(2, "乙")
        val likes = listOf(card(41, 200, a), card(42, 100, b))

        val groups = MessageAuthorUnread.build(
            0, emptyList(), 0, emptyList(), 1, -1, likes, emptySet()
        )

        assertEquals(listOf(1L), groups.map { it.mid })
    }

    @Test
    fun acknowledgedKey_hidesOnlyThatAuthorsNotice_butKeepsWindow() {
        val a = user(1, "甲")
        val b = user(2, "乙")
        val c = user(3, "丙")
        val replies = listOf(
            card(51, 300, a), // 本地已读
            card(52, 200, b),
            card(53, 100, c), // 在 replyUnread=2 的窗口之外
        )

        val groups = MessageAuthorUnread.build(
            2, replies, 0, emptyList(), 0, -1, emptyList(), setOf("r:51:1")
        )

        assertEquals(listOf(2L), groups.map { it.mid })
        assertEquals(1, groups.single().count)
    }

    @Test
    fun acknowledgedLike_atOldTimestampDoesNotHideNewLikeOnSameCard() {
        val a = user(1, "甲")
        val newCard = card(61, 180, a)
        val oldKey = "l:61:1:150"

        val groups = MessageAuthorUnread.build(
            0, emptyList(), 0, emptyList(), 1, 100,
            listOf(newCard), setOf(oldKey)
        )

        assertEquals(listOf(61L), groups.single().notices.map { it.id })
        assertEquals(listOf("l:61:1:180"), groups.single().keys)
        assertEquals(1, groups.single().count)
    }
}
