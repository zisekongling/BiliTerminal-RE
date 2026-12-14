package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「每日自动领取大会员经验」的纯逻辑（26.12.12）。
 *
 * 只测两条：**这次该不该领**（[VipDailyExperience.shouldAttempt]）与**返回码怎么处置**
 * （[VipDailyExperience.classify]）。网络与写盘不在单测范围内——`VipApi.addExperience` 是同步
 * 网络调用，`runOnStartup` 还依赖 SharedPreferences 与 Context。
 */
class VipDailyExperienceTest {

    private val today = "2026-12-12"

    @Test
    fun `开关关着不领`() {
        assertFalse(
            VipDailyExperience.shouldAttempt(
                enabled = false, loggedIn = true, vip = true, today = today, doneDay = ""
            )
        )
    }

    @Test
    fun `未登录不领`() {
        assertFalse(
            VipDailyExperience.shouldAttempt(
                enabled = true, loggedIn = false, vip = false, today = today, doneDay = ""
            )
        )
    }

    @Test
    fun `非大会员不领`() {
        assertFalse(
            VipDailyExperience.shouldAttempt(
                enabled = true, loggedIn = true, vip = false, today = today, doneDay = ""
            )
        )
    }

    @Test
    fun `当天已经办完就不再领`() {
        assertFalse(
            VipDailyExperience.shouldAttempt(
                enabled = true, loggedIn = true, vip = true, today = today, doneDay = today
            )
        )
    }

    @Test
    fun `条件齐了且今天没办过就领`() {
        assertTrue(
            VipDailyExperience.shouldAttempt(
                enabled = true, loggedIn = true, vip = true, today = today, doneDay = "2026-12-11"
            )
        )
        // 从没记过日期（空串）同样算「今天还没办」
        assertTrue(
            VipDailyExperience.shouldAttempt(
                enabled = true, loggedIn = true, vip = true, today = today, doneDay = ""
            )
        )
    }

    @Test
    fun `空日期不领`() {
        // dayKey 正常不会返回空串；这里守的是「日期算不出来时宁可不发请求」。
        assertFalse(
            VipDailyExperience.shouldAttempt(
                enabled = true, loggedIn = true, vip = true, today = "", doneDay = ""
            )
        )
    }

    @Test
    fun `领取成功与今日已领都算今天办完`() {
        assertEquals(VipDailyExperience.Outcome.CLAIMED, VipDailyExperience.classify(0, true))
        assertEquals(VipDailyExperience.Outcome.ALREADY_CLAIMED, VipDailyExperience.classify(69198, false))
        // 服务端说成功却没发经验（is_grant=false）：也记成今天办完，别再每天白试一次
        assertEquals(VipDailyExperience.Outcome.ALREADY_CLAIMED, VipDailyExperience.classify(0, false))
    }

    @Test
    fun `未登录与请求频繁静默跳过且不提示`() {
        assertEquals(VipDailyExperience.Outcome.SILENT_SKIP, VipDailyExperience.classify(-101, false))
        assertEquals(VipDailyExperience.Outcome.SILENT_SKIP, VipDailyExperience.classify(-111, false))
        assertEquals(VipDailyExperience.Outcome.SILENT_SKIP, VipDailyExperience.classify(6034007, false))
    }

    @Test
    fun `未知返回码按失败处理要提示`() {
        assertEquals(VipDailyExperience.Outcome.FAILED, VipDailyExperience.classify(-1, false))
        assertEquals(VipDailyExperience.Outcome.FAILED, VipDailyExperience.classify(-400, false))
        assertEquals(VipDailyExperience.Outcome.FAILED, VipDailyExperience.classify(69800, false))
    }

    @Test
    fun `日期键是 yyyy-MM-dd 且隔天必然不同`() {
        // 不锁死时区：dayKey 用设备本地时区，这里只守「格式」与「相隔 24 小时必换一天」，
        // 后者在任何时区都成立（夏令时最多差 1 小时，日期照样前进一天）。
        val now = 1_765_555_800_000L
        val today = VipDailyExperience.dayKey(now)
        assertTrue("日期键格式应为 yyyy-MM-dd，实际 $today", Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(today))
        assertNotEquals(today, VipDailyExperience.dayKey(now + 86_400_000L))
    }
}
