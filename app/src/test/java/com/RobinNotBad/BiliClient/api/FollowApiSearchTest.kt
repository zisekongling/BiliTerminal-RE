package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.UserInfo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 关注列表搜索（26.12.05）的纯函数单测。
 *
 * <p>钉住四件最容易写错、又最难在真机上发现的事：
 * ① URL 的参数名与编码——关键词参数叫 `name`（不是 `keyword`），空格不能编成 `+`；
 * ② 页数上限的判据（服务端只接受 pn 1~5，`22007` 当"翻到头"处理）；
 * ③ 搜索结果与普通关注列表**共用**一套徽章口径（`attribute == 6` / `special == 1`，且只看自己的列表）；
 * ④ 缺 `mid` 的脏行要跳过，不能塞进行里当占位（点进主页会跳到一个不存在的人）。
 *
 * <p>接口出处：bilibili-API 公开快照 `docs/user/relation.md`「搜索关注明细」一节。
 */
class FollowApiSearchTest {

    @Test
    fun buildFollowSearchUrl_usesNameParamAndPageSize() {
        val url = FollowApi.buildFollowSearchUrl(293793435L, "warma", 2)
        assertEquals(
            "https://api.bilibili.com/x/relation/followings/search" +
                "?vmid=293793435&name=warma&pn=2&ps=${FollowApi.SEARCH_PAGE_SIZE}",
            url
        )
    }

    @Test
    fun buildFollowSearchUrl_encodesChineseAndTrimsKeyword() {
        val url = FollowApi.buildFollowSearchUrl(1L, "  阿神  ", 1)
        assertTrue("中文要按 UTF-8 百分号编码", url.contains("&name=%E9%98%BF%E7%A5%9E&"))
    }

    @Test
    fun buildFollowSearchUrl_turnsSpaceIntoPercent20NotPlus() {
        // 表单编码会把空格编成 `+`，但 query 里的 `+` 是字面加号，搜「阿 神」就搜不到人
        val url = FollowApi.buildFollowSearchUrl(1L, "阿 神", 1)
        assertTrue("空格必须是 %20", url.contains("&name=%E9%98%BF%20%E7%A5%9E&"))
        assertFalse("不能出现表单编码的 +", url.contains("+"))
    }

    @Test
    fun buildFollowSearchUrl_isEmptySafe() {
        val url = FollowApi.buildFollowSearchUrl(1L, null, 1)
        assertTrue("空关键词也要拼得出来（至少不会崩）", url.contains("&name=&"))
    }

    @Test
    fun isSearchPageAvailable_acceptsOnlyFirstFivePages() {
        assertFalse("第 0 页不存在", FollowApi.isSearchPageAvailable(0))
        assertTrue(FollowApi.isSearchPageAvailable(1))
        assertTrue(FollowApi.isSearchPageAvailable(FollowApi.SEARCH_MAX_PAGES))
        assertFalse("超过 5 页服务端回 22007", FollowApi.isSearchPageAvailable(FollowApi.SEARCH_MAX_PAGES + 1))
    }

    @Test
    fun searchMaxItems_isPagesTimesPageSize() {
        assertEquals(
            FollowApi.SEARCH_MAX_PAGES * FollowApi.SEARCH_PAGE_SIZE,
            FollowApi.searchMaxItems()
        )
    }

    @Test
    fun isSearchEndError_matchesOnly22007Prefix() {
        assertTrue(FollowApi.isSearchEndError("22007：访问超过 5 页"))
        assertFalse("其它错误码不能当到底处理", FollowApi.isSearchEndError("22115：用户已设置隐私，无法查看"))
        assertFalse(FollowApi.isSearchEndError("-101：账号未登录"))
        assertFalse(FollowApi.isSearchEndError(null))
        assertFalse(FollowApi.isSearchEndError(""))
    }

    private fun listOfUsers(vararg json: String): JSONArray {
        val array = JSONArray()
        for (item in json) array.put(JSONObject(item))
        return array
    }

    @Test
    fun appendRelationUsers_keepsBadgeRulesOfNormalList() {
        val users = ArrayList<UserInfo>()
        val list = listOfUsers(
            """{"mid":1,"uname":"互关","face":"f1","sign":"s1","attribute":6,"special":0,"mtime":100}""",
            """{"mid":2,"uname":"特别关注","face":"f2","sign":"s2","attribute":1,"special":1,"mtime":200}""",
            """{"mid":3,"uname":"普通","face":"f3","sign":"s3","attribute":1,"special":0}"""
        )

        val added = FollowApi.appendRelationUsers(list, true, users)

        assertEquals(3, added)
        assertEquals(3, users.size)
        assertEquals("昵称要解析进来", "互关", users[0].name)
        assertEquals("头像要解析进来", "f1", users[0].avatar)
        assertEquals("签名要解析进来", "s1", users[0].sign)
        assertTrue("attribute == 6 是互关", users[0].mutualFollow)
        assertFalse(users[0].specialFollow)
        assertTrue("special == 1 是特别关注", users[1].specialFollow)
        assertFalse("attribute == 1 不是互关", users[1].mutualFollow)
        assertFalse(users[2].mutualFollow)
        assertFalse(users[2].specialFollow)
    }

    @Test
    fun appendRelationUsers_dropsBadgesWhenListingSomeoneElse() {
        // 看别人的关注列表时 attribute / special 表达的是"那个人与这一条"的关系，
        // 对当前用户没有意义，误标会误导（与 FollowApi.getFollowingList 同一口径）
        val users = ArrayList<UserInfo>()
        val list = listOfUsers(
            """{"mid":1,"uname":"a","attribute":6,"special":1}"""
        )

        FollowApi.appendRelationUsers(list, false, users)

        assertEquals(1, users.size)
        assertFalse(users[0].mutualFollow)
        assertFalse(users[0].specialFollow)
    }

    @Test
    fun appendRelationUsers_skipsRowsWithoutMid() {
        val users = ArrayList<UserInfo>()
        val list = listOfUsers(
            """{"uname":"没有mid"}""",
            """{"mid":0,"uname":"mid 为 0"}""",
            """{"mid":9,"uname":"正常"}"""
        )

        val added = FollowApi.appendRelationUsers(list, true, users)

        assertEquals("只收最后那条", 1, added)
        assertEquals(9L, users[0].mid)
    }

    @Test
    fun appendRelationUsers_toleratesMissingOptionalFields() {
        val users = ArrayList<UserInfo>()
        val list = listOfUsers("""{"mid":5}""")

        assertEquals(1, FollowApi.appendRelationUsers(list, true, users))
        assertEquals("缺 uname 时留空串，不能抛", "", users[0].name)
        assertEquals("", users[0].sign)
        assertFalse(users[0].mutualFollow)
    }

    @Test
    fun appendRelationUsers_handlesEmptyAndNull() {
        assertEquals(0, FollowApi.appendRelationUsers(null, true, ArrayList<UserInfo>()))
        assertEquals(0, FollowApi.appendRelationUsers(JSONArray(), true, ArrayList<UserInfo>()))
    }
}
