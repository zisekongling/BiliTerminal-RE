package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.UserInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「关注了我」卡片上的新增粉丝数（26.12.12）的纯函数单测。
 *
 * <p>口径是**本地算**：粉丝明细的 `mtime`（对方关注我的时间，秒级、服务端时间）比
 * 「上次打开粉丝列表看到的最新一条」更晚的，就算新增。不调
 * `x/relation/followers/unread/count`——那个接口一调就会把 B 站自己的未读重置掉。
 *
 * <p>这里钉住三件事：① 边界（等于基准的不算、缺 mtime 的不算）；② 基准取最大 mtime；
 * ③ 角标的显示上限与「未知时不要画 0」。
 */
class FansNewCountTest {

    private fun fan(mtime: Long): UserInfo = UserInfo().apply { this.mtime = mtime }

    @Test
    fun countNew_onlyCountsStrictlyNewerThanBaseline() {
        val users = listOf(fan(100), fan(200), fan(300), fan(150))
        // 基准 200：只有 300 比它新；等于 200 的那条是「上次已经看到过」的
        assertEquals(1, FansNewCount.countNew(users, 200L))
        // 基准 100：200 / 300 / 150 都在它之后
        assertEquals(3, FansNewCount.countNew(users, 100L))
        assertEquals(0, FansNewCount.countNew(users, 300L))
    }

    @Test
    fun countNew_ignoresMissingMtime() {
        // mtime = 0 表示字段缺失 / 解析不到：宁可少数一个，也不能当成「刚刚关注」
        val users = listOf(fan(0), fan(0), fan(500))
        assertEquals(1, FansNewCount.countNew(users, 100L))
    }

    @Test
    fun countNew_isSafeWithoutBaselineOrList() {
        assertEquals("没有列表", 0, FansNewCount.countNew(null, 100L))
        assertEquals("没有基准", 0, FansNewCount.countNew(listOf(fan(500)), 0L))
        assertEquals("负基准同样当未知", 0, FansNewCount.countNew(listOf(fan(500)), -1L))
        assertEquals(0, FansNewCount.countNew(emptyList(), 100L))
    }

    @Test
    fun maxMtime_picksNewestAndIgnoresMissing() {
        assertEquals(300L, FansNewCount.maxMtime(listOf(fan(100), fan(300), fan(0))))
        assertEquals(0L, FansNewCount.maxMtime(emptyList()))
        assertEquals(0L, FansNewCount.maxMtime(null))
    }

    @Test
    fun badgeText_hidesUnknownAndZero() {
        assertNull("没有基准不显示", FansNewCount.badgeText(FansNewCount.UNKNOWN))
        assertNull("没有新增不显示", FansNewCount.badgeText(0))
    }

    @Test
    fun badgeText_capsAt99Plus() {
        assertEquals("1", FansNewCount.badgeText(1))
        assertEquals("99", FansNewCount.badgeText(99))
        assertEquals("99+", FansNewCount.badgeText(100))
        assertEquals("99+", FansNewCount.badgeText(5000))
    }
}
