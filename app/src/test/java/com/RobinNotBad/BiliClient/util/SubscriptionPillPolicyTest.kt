package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 订阅胶囊显隐 / 状态的判断口径。
 *
 * <p>背景：我的订阅 → 点进合集（SubSeasonDetailActivity）时顶栏完全没有订阅胶囊。修法是把
 * 收藏夹页那套口径搬到合集页，并抽成 [SubscriptionPillPolicy] 让两页共用、可被单测钉住。
 */
class SubscriptionPillPolicyTest {

    @Test
    fun 已登录且条目有效时给入口() {
        assertTrue(SubscriptionPillPolicy.shouldShowPill(9335463L, 591904067L))
        assertTrue(SubscriptionPillPolicy.shouldShowPill(736689879L, 1L))
    }

    @Test
    fun 未登录不给入口() {
        assertFalse(SubscriptionPillPolicy.shouldShowPill(9335463L, 0L))
    }

    @Test
    fun 条目id无效不给入口() {
        assertFalse(SubscriptionPillPolicy.shouldShowPill(0L, 591904067L))
        assertFalse(SubscriptionPillPolicy.shouldShowPill(-1L, 591904067L))
    }

    @Test
    fun 两者都无效不给入口() {
        assertFalse(SubscriptionPillPolicy.shouldShowPill(0L, 0L))
    }

    @Test
    fun 接口成功且已订阅才算已订阅() {
        assertTrue(SubscriptionPillPolicy.isSubscribed(0, 1))
    }

    @Test
    fun 接口成功但未订阅不算已订阅() {
        assertFalse(SubscriptionPillPolicy.isSubscribed(0, 0))
        assertFalse(SubscriptionPillPolicy.isSubscribed(0, -1))
    }

    @Test
    fun 接口失败时退回未订阅而不是报已订阅() {
        // 宁可显示「订阅」让用户点一下拿服务端提示，也不要反向误标成已订阅
        assertFalse(SubscriptionPillPolicy.isSubscribed(-404, 1))
        assertFalse(SubscriptionPillPolicy.isSubscribed(-101, 0))
    }
}
