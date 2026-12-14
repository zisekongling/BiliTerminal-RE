package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.UserInfo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「关注了我」页的回关（26.12.12）纯函数单测。
 *
 * <p>钉住三件最容易写错、在真机上又很难发现的事：
 * ① 粉丝列表里哪些人行该显示「回关」——`attribute` 为 0 才是「关注了我、我没回关」，
 * 2 / 6 已关注（6 = 互关），128 是拉黑（拉黑会解除关注）；
 * ② 回关失败时错误码翻成人话（22009 关注上限、22013 已注销、22014 已经关注过……）；
 * ③ 回关成功后的本地状态：`followed` 与 `mutualFollow` 一起置 true（他本来就是我的粉丝）。
 *
 * <p>接口出处：bilibili-API 公开快照 `docs/user/relation.md`
 * 「查询用户粉丝明细（新）」与「操作用户关系」两节。
 */
class FollowBackTest {

    private fun listOfUsers(vararg json: String): JSONArray {
        val array = JSONArray()
        for (item in json) array.put(JSONObject(item))
        return array
    }

    @Test
    fun isFollowingAttribute_onlyTwoAndSixMeanFollowed() {
        assertFalse("0 = 未关注（粉丝列表里的「待回关」）", FollowApi.isFollowingAttribute(0))
        assertTrue("2 = 已关注", FollowApi.isFollowingAttribute(2))
        assertTrue("6 = 已互粉", FollowApi.isFollowingAttribute(6))
        assertFalse("128 = 已拉黑（拉黑会解除关注）", FollowApi.isFollowingAttribute(128))
        assertFalse("未知值一律按未关注处理", FollowApi.isFollowingAttribute(7))
    }

    @Test
    fun appendRelationUsers_marksFollowedByAttribute() {
        // 粉丝列表的典型三种：没回关的粉丝 / 回关过 / 互关
        val users = ArrayList<UserInfo>()
        val list = listOfUsers(
            """{"mid":1,"uname":"没回关","attribute":0}""",
            """{"mid":2,"uname":"已回关","attribute":2}""",
            """{"mid":3,"uname":"互关","attribute":6}""",
            """{"mid":4,"uname":"拉黑","attribute":128}"""
        )

        FollowApi.appendRelationUsers(list, true, users)

        assertEquals(4, users.size)
        assertFalse("attribute 0 → 该显示「回关」", users[0].followed)
        assertTrue("attribute 2 → 已关注", users[1].followed)
        assertTrue("attribute 6 → 已关注", users[2].followed)
        assertFalse("attribute 128（拉黑）→ 不能显示「回关」", users[3].followed)
        // 互关徽章仍只看 attribute == 6 且是自己的列表
        assertTrue(users[2].mutualFollow)
        assertFalse(users[1].mutualFollow)
    }

    @Test
    fun appendRelationUsers_followedIsIndependentOfSelfList() {
        // attribute 是「相对请求者」的关系，看别人的粉丝列表时也一样能解析出来；
        // 但互关徽章仍只在查看自己的列表时才有意义（不能给别人的列表标「互关」）
        val users = ArrayList<UserInfo>()
        val list = listOfUsers("""{"mid":1,"uname":"a","attribute":2}""")

        FollowApi.appendRelationUsers(list, false, users)

        assertTrue("已关注与列表主体是谁无关", users[0].followed)
        assertFalse("别人的列表不标互关", users[0].mutualFollow)
    }

    @Test
    fun relationErrorMsg_mapsFollowBackFailures() {
        assertEquals("", UserInfoApi.relationErrorMsg(0))
        assertEquals("还没有登录喵~", UserInfoApi.relationErrorMsg(-101))
        assertEquals("登录凭证已失效，请重新登录", UserInfoApi.relationErrorMsg(-102))
        assertEquals("登录凭证已失效，请重新登录", UserInfoApi.relationErrorMsg(-111))
        assertEquals("请求出错了，请稍后再试", UserInfoApi.relationErrorMsg(-400))
        assertEquals("不能对自己进行这个操作", UserInfoApi.relationErrorMsg(22001))
        assertEquals("因对方隐私设置，你还不能关注", UserInfoApi.relationErrorMsg(22002))
        assertEquals("关注失败：请先把对方移出黑名单", UserInfoApi.relationErrorMsg(22003))
        assertEquals("关注数已达上限，关注不了更多人了", UserInfoApi.relationErrorMsg(22009))
        assertEquals("对方账号已注销，无法完成关注", UserInfoApi.relationErrorMsg(22013))
        assertEquals("已经关注过对方了", UserInfoApi.relationErrorMsg(22014))
        assertEquals("对方账号不存在", UserInfoApi.relationErrorMsg(40061))
    }

    @Test
    fun relationErrorMsg_keepsUnknownCode() {
        assertEquals("操作失败（错误码 99999）", UserInfoApi.relationErrorMsg(99999))
    }

    @Test
    fun followBackConstantsMatchPublicSnapshot() {
        // 码值口径见 bilibili-API 公开快照 docs/user/relation.md「操作用户关系」一节：
        // act 1 = 关注、2 = 取关；re_src 107 = H5 粉丝列表
        assertEquals(1, UserInfoApi.RELATION_ACT_FOLLOW)
        assertEquals(2, UserInfoApi.RELATION_ACT_UNFOLLOW)
        assertEquals(107, UserInfoApi.RELATION_RE_SRC_FANS_LIST)
    }
}
