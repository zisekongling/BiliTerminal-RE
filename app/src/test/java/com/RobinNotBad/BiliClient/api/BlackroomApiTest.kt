package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.BlockedUser
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 社区小黑屋（封禁公示）解析的纯函数单测（26.12.12）。
 *
 * 接口出处：bilibili-API 公开快照 `docs/blackroom/banlist.md`。钉住四件事：
 * ① 字段名映射（`uname` → name、`originContentModify` → originContent）；
 * ② 秒级时间戳必须原样保留（用 `getInt` 会在 2038 年前后截断，见 api-notes §18）；
 * ③ `id <= 0` 的脏行要跳过——它是详情页唯一入口，没有 id 的条目点了也进不去；
 * ④ `blockedForever` 是 0/1 数字，不是布尔。
 */
class BlackroomApiTest {

    /** 直接抄快照里的响应示例（裁掉了头像 url 中间那段，避免出现真实用户信息）。 */
    private val sample = """
        {
          "id": 1118220,
          "uname": "漫城林语",
          "face": "http://i2.hdslb.com/bfs/face/970f.jpg",
          "uid": 135913,
          "originTitle": "【罗翔】聊聊网络喷子与键盘侠",
          "blockedRemark": "内容涉及人身攻击",
          "originUrl": "https://www.bilibili.com/video/av752825895",
          "originContentModify": "<p>案情：</p><p>大量刷屏</p>",
          "originType": 1,
          "originTypeName": "评论",
          "punishTitle": "在评论中发布人身攻击言论",
          "punishTime": 1587494264,
          "punishType": 3,
          "punishTypeName": "永久封禁",
          "moralNum": 0,
          "blockedDays": 0,
          "publishStatus": 1,
          "blockedType": 0,
          "blockedForever": 1,
          "reasonType": 7,
          "reasonTypeName": "发布人身攻击言论",
          "operatorName": "",
          "caseId": 0,
          "ctime": 1587494264,
          "commentSum": 606
        }
    """.trimIndent()

    @Test
    fun parseOne_mapsDisplayedFields() {
        val user = BlackroomApi.parseOne(JSONObject(sample))!!
        assertEquals(1118220L, user.id)
        assertEquals(135913L, user.uid)
        assertEquals("漫城林语", user.name)
        assertEquals("评论", user.originTypeName)
        assertEquals("在评论中发布人身攻击言论", user.punishTitle)
        assertEquals("永久封禁", user.punishTypeName)
        assertEquals("发布人身攻击言论", user.reasonTypeName)
        assertEquals(606, user.commentSum)
        assertTrue("blockedForever 是 0/1 数字", user.blockedForever)
        assertEquals("<p>案情：</p><p>大量刷屏</p>", user.originContent)
    }

    @Test
    fun parseOne_keepsSecondLevelTimestamp() {
        val user = BlackroomApi.parseOne(JSONObject(sample))!!
        // 秒级时间戳；2038 年之后会超过 Int 上限，必须走 optLong
        assertEquals(1587494264L, user.punishTime)
        assertEquals(1587494264L, user.ctime)
    }

    @Test
    fun parseOne_handlesNonForeverPunishment() {
        val obj = JSONObject(sample)
            .put("blockedForever", 0)
            .put("blockedDays", 15)
            .put("punishType", 2)
            .put("punishTypeName", "封禁")
        val user = BlackroomApi.parseOne(obj)!!
        assertFalse(user.blockedForever)
        assertEquals(15, user.blockedDays)
        assertEquals("封禁", user.punishTypeName)
    }

    @Test
    fun parseOne_returnsNullWhenIdMissingOrInvalid() {
        assertNull("null 输入", BlackroomApi.parseOne(null))
        assertNull("没有 id", BlackroomApi.parseOne(JSONObject("""{"uname":"某人"}""")))
        assertNull("id 为 0", BlackroomApi.parseOne(JSONObject("""{"id":0}""")))
    }

    @Test
    fun parseList_skipsRowsWithoutId() {
        val array = JSONArray(
            """[
                {"id": 1, "uname": "有id"},
                {"uname": "没id"},
                {"id": 0, "uname": "id为0"},
                {"id": 2, "uname": "也有id"}
            ]"""
        )
        val out = ArrayList<BlockedUser>()
        val added = BlackroomApi.parseList(array, out)
        assertEquals("只保留两行有效数据", 2, added)
        assertEquals(listOf(1L, 2L), out.map { it.id })
    }

    @Test
    fun parseList_isEmptySafe() {
        val out = ArrayList<BlockedUser>()
        assertEquals(0, BlackroomApi.parseList(null, out))
        assertTrue(out.isEmpty())
        assertEquals(0, BlackroomApi.parseList(JSONArray(), out))
    }

    @Test
    fun parseList_keepsOrder() {
        val array = JSONArray("""[{"id":3},{"id":1},{"id":2}]""")
        val out = ArrayList<BlockedUser>()
        BlackroomApi.parseList(array, out)
        assertEquals("列表顺序就是接口给的顺序", listOf(3L, 1L, 2L), out.map { it.id })
    }

    @Test
    fun parseOne_doesNotCrashOnMissingFields() {
        val user = BlackroomApi.parseOne(JSONObject("""{"id":7}"""))
        assertNotNull(user)
        assertEquals("", user!!.name)
        assertEquals(0, user.blockedDays)
        assertFalse(user.blockedForever)
    }
}
