package com.RobinNotBad.BiliClient.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户主页「更多」页的两个纯函数（26.12.12）。
 *
 * <p>钉住的是「什么事都被当成拉黑成功」这类不会崩、只会让按钮文案骗人的错：
 * 关系属性只有 128 是已拉黑，act 只有 5 / 6 是拉黑与解除。
 *
 * <p>码值出处：bilibili-API 公开快照 `docs/user/relation.md`
 * 「关系属性对象」「操作用户关系」两节。
 */
class UserRelationBlockTest {

    @Test
    fun isBlockedAttribute_onlyOneTwentyEightMeansBlocked() {
        assertTrue("128 = 已拉黑", UserInfoApi.isBlockedAttribute(128))
        // 0 未关注 / 2 已关注 / 6 已互粉 都不是拉黑
        assertFalse(UserInfoApi.isBlockedAttribute(0))
        assertFalse(UserInfoApi.isBlockedAttribute(2))
        assertFalse(UserInfoApi.isBlockedAttribute(6))
        // -1 是「没查到」（未登录 / 请求失败），不能当成已拉黑，否则按钮会写成「解除拉黑」
        assertFalse(UserInfoApi.isBlockedAttribute(-1))
        assertFalse("未知值一律按未拉黑处理", UserInfoApi.isBlockedAttribute(7))
    }

    @Test
    fun actForBlock_mapsToFiveAndSix() {
        assertEquals(5, UserInfoApi.actForBlock(true))
        assertEquals(6, UserInfoApi.actForBlock(false))
        assertEquals(5, UserInfoApi.RELATION_ACT_BLOCK)
        assertEquals(6, UserInfoApi.RELATION_ACT_UNBLOCK)
    }

    @Test
    fun relationSources_matchPublicSnapshot() {
        // 「操作用户关系」的 re_src 表：11 个人空间、107 H5 粉丝列表、118 私信
        assertEquals(11, UserInfoApi.RELATION_RE_SRC_SPACE)
        assertEquals(107, UserInfoApi.RELATION_RE_SRC_FANS_LIST)
        assertEquals(118, UserInfoApi.RELATION_RE_SRC_IM)
        assertEquals(128, UserInfoApi.RELATION_ATTR_BLOCKED)
    }
}
