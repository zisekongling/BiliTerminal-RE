package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ReplyTombstoneStore] 的 encode/decode 单测（反馈 #987）。
 *
 * 只测纯 JSON 编解码，不碰 SharedPreferences（JVM 单测没有 Android 环境）。
 * 落盘封装（record/list/updateStatus/remove）只是「读-改-写 encode 结果」的薄壳，
 * 行为正确性由这两层函数钉死。
 *
 * 回归点：留档坏了不能让评论区崩——decode 对整体损坏按空表处理、对单条损坏跳过；
 * 上限截断必须在写入侧完成（encode 内），不能指望调用方记得。
 */
class ReplyTombstoneStoreCodecTest {

    private fun record(
        rpid: Long,
        postTime: Long,
        oid: Long = 42L,
        type: Int = 1,
        uid: Long = 7L,
        status: String = ReplyPresence.UNDER_REVIEW,
        message: String = "测试评论"
    ) = ReplyTombstoneStore.Record(
        uid = uid, oid = oid, type = type, rpid = rpid, root = 0L,
        message = message, postTime = postTime, status = status, lastCheckTime = postTime
    )

    @Test
    fun roundTrip_keepsAllFields() {
        val original = listOf(
            record(rpid = 1001, postTime = 1000L, status = ReplyPresence.DELETED, message = "被删的评论")
        )
        val decoded = ReplyTombstoneStore.decode(ReplyTombstoneStore.encode(original))
        assertEquals(1, decoded.size)
        val restored = decoded[0]
        assertEquals(1001L, restored.rpid)
        assertEquals(42L, restored.oid)
        assertEquals(1, restored.type)
        assertEquals(7L, restored.uid)
        assertEquals(0L, restored.root)
        assertEquals("被删的评论", restored.message)
        assertEquals(1000L, restored.postTime)
        assertEquals(ReplyPresence.DELETED, restored.status)
        assertEquals(1000L, restored.lastCheckTime)
    }

    @Test
    fun decode_emptyAndBrokenInputs_yieldEmptyList() {
        assertTrue(ReplyTombstoneStore.decode("").isEmpty())
        assertTrue(ReplyTombstoneStore.decode("这不是JSON").isEmpty())
        assertTrue(ReplyTombstoneStore.decode("null").isEmpty())
    }

    @Test
    fun decode_skipsEntriesWithoutIds() {
        // 没有 rpid/oid 的记录无法去重与核对，decode 必须丢弃而不是带病保留
        val raw = """[
            {"rpid": 0, "oid": 42, "type": 1, "message": "无rpid"},
            {"rpid": 1002, "oid": 0, "type": 1, "message": "无oid"},
            {"rpid": 1003, "oid": 42, "type": 1, "message": "正常"}
        ]"""
        val decoded = ReplyTombstoneStore.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals(1003L, decoded[0].rpid)
    }

    @Test
    fun decode_skipsSingleCorruptedEntry_keepsRest() {
        // 单条损坏（这里用一个非法 JSON 项）只跳过那一条，其余留档不能跟着陪葬
        val raw = """[
            {"rpid": 2001, "oid": 42, "type": 1, "message": "好的"},
            {"rpid": "字符串rpid", "oid": 42},
            {"rpid": 2002, "oid": 42, "type": 1, "message": "也好"}
        ]"""
        val decoded = ReplyTombstoneStore.decode(raw)
        // "字符串rpid" 会让 optLong 回 0，被 id 校验拦下；其余两条保留
        assertEquals(2, decoded.size)
        assertEquals(listOf(2001L, 2002L), decoded.map { it.rpid })
    }

    @Test
    fun encode_capsAtLimit_droppingOldest() {
        val records = (1..ReplyTombstoneStore.MAX_RECORDS + 50).map { i ->
            record(rpid = i.toLong(), postTime = i.toLong())
        }
        val decoded = ReplyTombstoneStore.decode(ReplyTombstoneStore.encode(records))
        assertEquals("超过上限的留档按 postTime 从最旧开始淘汰", ReplyTombstoneStore.MAX_RECORDS, decoded.size)
        val oldest = decoded.minOf { it.postTime }
        assertEquals("最旧的 50 条被截掉，剩下的从 51 开始", 51L, oldest)
    }

    @Test
    fun encode_sortsByPostTime_oldestFirst() {
        val decoded = ReplyTombstoneStore.decode(
            ReplyTombstoneStore.encode(
                listOf(record(rpid = 3, postTime = 3000L), record(rpid = 1, postTime = 1000L),
                    record(rpid = 2, postTime = 2000L))
            )
        )
        assertEquals(listOf(1L, 2L, 3L), decoded.map { it.rpid })
    }

    @Test
    fun unknownStatus_fallsBackToUnknown() {
        val decoded = ReplyTombstoneStore.decode(
            ReplyTombstoneStore.encode(listOf(record(rpid = 1, postTime = 1L, status = "")))
        )
        // 落盘时 status 为空（老数据/手改数据），读回来不能是空串——文案层按 UNKNOWN 兜底
        assertEquals(ReplyPresence.UNKNOWN, decoded[0].status)
    }
}
