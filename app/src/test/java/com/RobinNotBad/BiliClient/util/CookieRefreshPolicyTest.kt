package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 周期性 Cookie 刷新节流策略的 JVM 单测（反馈 #60）。
 *
 * 覆盖三件事：正常间隔、失败指数退避（含封顶）、-101 提示的提前重试边界。
 * 这些都写在纯逻辑里，正是为了让「会不会刷屏 / 会不会一直不刷」不靠真机看日志验证。
 */
class CookieRefreshPolicyTest {

    private val min = 60_000L

    // ---------------- confirm 补发的止损（审查报告 H3） ----------------

    @Test
    fun shouldGiveUpConfirm_攒到上限才放弃() {
        for (failures in 0 until CookieRefreshPolicy.CONFIRM_MAX_FAILURES) {
            assertFalse(
                "第 $failures 次失败还要继续补发：一次抖动不该让旧会话永久留着或直接丢掉",
                CookieRefreshPolicy.shouldGiveUpConfirm(failures)
            )
        }
        assertTrue(CookieRefreshPolicy.shouldGiveUpConfirm(CookieRefreshPolicy.CONFIRM_MAX_FAILURES))
        assertTrue("超过上限同样放弃", CookieRefreshPolicy.shouldGiveUpConfirm(CookieRefreshPolicy.CONFIRM_MAX_FAILURES + 5))
    }

    @Test
    fun shouldGiveUpConfirm_上限是正数() {
        // 上限为 0 会让第一次失败就放弃，等于回到「一次抖动就丢会话」的老问题
        assertTrue(CookieRefreshPolicy.CONFIRM_MAX_FAILURES > 0)
    }

    // ---------------- minGapMs：正常间隔 + 指数退避 ----------------

    @Test
    fun minGapMs_没有失败时是正常间隔() {
        assertEquals(CookieRefreshPolicy.DEFAULT_INTERVAL_MS, CookieRefreshPolicy.minGapMs(0))
        // 负数（异常输入）按健康处理，不能算出 0 导致立刻重试
        assertEquals(CookieRefreshPolicy.DEFAULT_INTERVAL_MS, CookieRefreshPolicy.minGapMs(-1))
    }

    @Test
    fun minGapMs_失败一次后按首次退避() {
        assertEquals(CookieRefreshPolicy.FIRST_RETRY_MS, CookieRefreshPolicy.minGapMs(1))
        // 换一个口径：失败一次后的重试间隔必须**短于**健康间隔——失败后应当更早重试而不是更晚。
        // （不再重复断言 minGapMs(1) 的具体数值，那条由下面的「每次失败翻倍」钉住。）
        assertTrue(
            "首次退避不能长于健康间隔，否则偶发失败一次就会让刷新比正常时更稀疏",
            CookieRefreshPolicy.minGapMs(1) < CookieRefreshPolicy.minGapMs(0)
        )
    }

    @Test
    fun minGapMs_每次失败翻倍() {
        assertEquals(5 * min, CookieRefreshPolicy.minGapMs(1))
        assertEquals(10 * min, CookieRefreshPolicy.minGapMs(2))
        assertEquals(20 * min, CookieRefreshPolicy.minGapMs(3))
        assertEquals(40 * min, CookieRefreshPolicy.minGapMs(4))
    }

    @Test
    fun minGapMs_退避封顶() {
        assertEquals(
            "退避不能无限涨：封顶 4 小时，避免整整一天都不再刷新",
            CookieRefreshPolicy.MAX_BACKOFF_MS,
            CookieRefreshPolicy.minGapMs(7)
        )
    }

    @Test
    fun minGapMs_失败次数极端大也不会溢出成负数() {
        val gap = CookieRefreshPolicy.minGapMs(Int.MAX_VALUE)
        assertEquals(CookieRefreshPolicy.MAX_BACKOFF_MS, gap)
        assertTrue("溢出成负数会让 shouldAttempt 永远返回 true", gap > 0)
    }

    // ---------------- shouldForceRefresh：续期硬期限（反馈 #419） ----------------

    @Test
    fun 硬期限_没有记录时不强制() {
        // 0 是「还没起算」（调度器第一次 tick 才写），不能当成「从 1970 年起就没刷过」
        assertFalse(
            CookieRefreshPolicy.shouldForceRefresh(
                nowWallMs = 10_000_000_000L,
                lastOkWallMs = CookieRefreshPolicy.NO_ATTEMPT
            )
        )
    }

    @Test
    fun 硬期限_未到24小时不强制() {
        val last = 1_700_000_000_000L
        val hour = 60L * 60 * 1000
        assertFalse(CookieRefreshPolicy.shouldForceRefresh(last + 23 * hour, last))
        assertFalse(CookieRefreshPolicy.shouldForceRefresh(last, last))
    }

    @Test
    fun 硬期限_到点与超过都强制() {
        val last = 1_700_000_000_000L
        assertTrue(
            CookieRefreshPolicy.shouldForceRefresh(
                nowWallMs = last + CookieRefreshPolicy.FORCE_REFRESH_DEADLINE_MS,
                lastOkWallMs = last
            )
        )
        assertTrue(
            "放了很久没刷（手表长期不重启）同样要强制",
            CookieRefreshPolicy.shouldForceRefresh(
                nowWallMs = last + 5L * 24 * 60 * 60 * 1000,
                lastOkWallMs = last
            )
        )
    }

    @Test
    fun 硬期限_系统时间回拨不强制() {
        // 墙上时钟可被用户改；回拨只会让期限晚一点到，不能因此判成「已经过期很久」
        val last = 1_700_000_000_000L
        assertFalse(
            CookieRefreshPolicy.shouldForceRefresh(
                nowWallMs = last - 24L * 60 * 60 * 1000,
                lastOkWallMs = last
            )
        )
    }

    @Test
    fun 硬期限_必须明显短于最短凭据寿命() {
        // 服务端可能把有效期压到 5 天（正常 100 天）：硬期限短于它，「到期前一定刷过」才成立
        val fiveDays = 5L * 24 * 60 * 60 * 1000
        assertTrue(CookieRefreshPolicy.FORCE_REFRESH_DEADLINE_MS < fiveDays)
        // 也不能短到频繁轮换一次性 refresh_token
        assertTrue(
            CookieRefreshPolicy.FORCE_REFRESH_DEADLINE_MS >= 12L * 60 * 60 * 1000
        )
    }

    // ---------------- shouldAttempt：没试过 / 间隔不足 / 到点 ----------------

    @Test
    fun shouldAttempt_从未尝试过时立即允许() {
        assertTrue(
            CookieRefreshPolicy.shouldAttempt(
                now = 1_000_000L,
                lastAttemptMs = CookieRefreshPolicy.NO_ATTEMPT,
                consecutiveFailures = 0,
                loginExpiredAtMs = CookieRefreshPolicy.NO_ATTEMPT
            )
        )
    }

    @Test
    fun shouldAttempt_健康时不到30分钟不重复请求() {
        val last = 10_000_000L
        assertFalse(
            CookieRefreshPolicy.shouldAttempt(
                now = last + 1 * min,
                lastAttemptMs = last,
                consecutiveFailures = 0,
                loginExpiredAtMs = CookieRefreshPolicy.NO_ATTEMPT
            )
        )
        // 边界：正好到 30 分钟就该刷
        assertTrue(
            CookieRefreshPolicy.shouldAttempt(
                now = last + CookieRefreshPolicy.DEFAULT_INTERVAL_MS,
                lastAttemptMs = last,
                consecutiveFailures = 0,
                loginExpiredAtMs = CookieRefreshPolicy.NO_ATTEMPT
            )
        )
    }

    @Test
    fun shouldAttempt_失败后按退避间隔判断() {
        val last = 10_000_000L
        // 失败 1 次时，3 分钟还不够，5 分钟才允许
        assertFalse(
            CookieRefreshPolicy.shouldAttempt(last + 3 * min, last, 1, CookieRefreshPolicy.NO_ATTEMPT)
        )
        assertTrue(
            CookieRefreshPolicy.shouldAttempt(last + 5 * min, last, 1, CookieRefreshPolicy.NO_ATTEMPT)
        )
        // 失败 2 次时 5 分钟又不够了（退避翻倍到 10 分钟）
        assertFalse(
            CookieRefreshPolicy.shouldAttempt(last + 5 * min, last, 2, CookieRefreshPolicy.NO_ATTEMPT)
        )
        assertTrue(
            CookieRefreshPolicy.shouldAttempt(last + 10 * min, last, 2, CookieRefreshPolicy.NO_ATTEMPT)
        )
    }

    @Test
    fun shouldAttempt_时钟回拨时不被冻住() {
        val last = 10_000_000L
        assertTrue(
            "elapsed 为负（时钟/计时器异常）时允许重试，否则会被永久跳过",
            CookieRefreshPolicy.shouldAttempt(last - 5 * min, last, 0, CookieRefreshPolicy.NO_ATTEMPT)
        )
    }

    // ---------------- shouldAttempt：-101 提示的提前重试 ----------------

    @Test
    fun shouldAttempt_收到101且无失败时可提前重试() {
        val last = 10_000_000L
        // 上次尝试之后才收到 -101，间隔已超过提示下限（2 分钟）→ 提前刷新
        assertTrue(
            CookieRefreshPolicy.shouldAttempt(
                now = last + 3 * min,
                lastAttemptMs = last,
                consecutiveFailures = 0,
                loginExpiredAtMs = last + 30_000L
            )
        )
    }

    @Test
    fun shouldAttempt_101提示也要等最小间隔() {
        val last = 10_000_000L
        // 距离上次尝试只有 1 分钟：连提示下限（2 分钟）都没到，不能立刻打请求
        assertFalse(
            CookieRefreshPolicy.shouldAttempt(
                now = last + 1 * min,
                lastAttemptMs = last,
                consecutiveFailures = 0,
                loginExpiredAtMs = last + 10_000L
            )
        )
    }

    @Test
    fun shouldAttempt_有连续失败时不因101提前重试() {
        val last = 10_000_000L
        // 网络一直失败时，-101 不该把退避打穿，否则无网环境下会变成每 2 分钟一次
        assertFalse(
            CookieRefreshPolicy.shouldAttempt(
                now = last + 3 * min,
                lastAttemptMs = last,
                consecutiveFailures = 1,
                loginExpiredAtMs = last + 30_000L
            )
        )
    }

    @Test
    fun shouldAttempt_101标记早于上次尝试时不生效() {
        val last = 10_000_000L
        // 标记是上一次尝试之前收到的（那次尝试之后成功过），说明已经处理过了
        assertFalse(
            CookieRefreshPolicy.shouldAttempt(
                now = last + 3 * min,
                lastAttemptMs = last,
                consecutiveFailures = 0,
                loginExpiredAtMs = last - 1
            )
        )
    }

    // ---------------- checkRefreshedCredentials：确认刷新前的新凭据校验（26.11.06.1） ----------------
    // 刷新接口下发新 Cookie、确认接口作废旧 Cookie。确认之前必须确认新凭据真的落到了本地，
    // 否则「旧会话被作废 + 本地还是旧的」= 用户彻底掉登录。

    @Test
    fun checkRefreshedCredentials_齐全时为READY() {
        assertEquals(
            CookieRefreshPolicy.RefreshCheck.READY,
            CookieRefreshPolicy.checkRefreshedCredentials(
                refreshTokenNew = "new_token",
                sessData = "sess_value",
                cookieMid = 123L,
                expectedMid = 123L
            )
        )
    }

    @Test
    fun checkRefreshedCredentials_缺新refresh_token时拒绝() {
        for (token in listOf(null, "", "   ")) {
            assertEquals(
                "没有新口令就不能继续（一次性轮换，丢了就再也续不上）",
                CookieRefreshPolicy.RefreshCheck.NO_REFRESH_TOKEN,
                CookieRefreshPolicy.checkRefreshedCredentials(token, "sess", 123L, 123L)
            )
        }
    }

    @Test
    fun checkRefreshedCredentials_新Cookie里没有SESSDATA时拒绝() {
        assertEquals(
            "新会话没落盘就绝不能 confirm，否则旧 Cookie 被作废本地又没有新的",
            CookieRefreshPolicy.RefreshCheck.NO_SESSION_COOKIE,
            CookieRefreshPolicy.checkRefreshedCredentials("new_token", "", 123L, 123L)
        )
        assertEquals(
            CookieRefreshPolicy.RefreshCheck.NO_SESSION_COOKIE,
            CookieRefreshPolicy.checkRefreshedCredentials("new_token", null, 123L, 123L)
        )
    }

    @Test
    fun checkRefreshedCredentials_mid对不上时拒绝() {
        assertEquals(
            "新 Cookie 属于另一个 mid：不能拿它覆盖当前账号（串号）",
            CookieRefreshPolicy.RefreshCheck.MID_MISMATCH,
            CookieRefreshPolicy.checkRefreshedCredentials("new_token", "sess", 456L, 123L)
        )
        assertEquals(
            CookieRefreshPolicy.RefreshCheck.MID_MISMATCH,
            CookieRefreshPolicy.checkRefreshedCredentials("new_token", "sess", 0L, 123L)
        )
    }

    @Test
    fun checkRefreshedCredentials_本地没有有效mid时拒绝而不是覆盖() {
        assertEquals(
            "本地 mid 本来就是残缺的（<=0）时不能拿 Cookie 里的值去覆盖登录态",
            CookieRefreshPolicy.RefreshCheck.MID_MISMATCH,
            CookieRefreshPolicy.checkRefreshedCredentials("new_token", "sess", 123L, 0L)
        )
    }

    // ---- checkIssuedSession：看「响应自己带来的 Set-Cookie」，而不是落盘后的 SP ----

    @Test
    fun checkIssuedSession_响应没带新SESSDATA时拒绝() {
        assertEquals(
            "响应没下发 SESSDATA 就绝不能 confirm（旧会话会被作废，本地没有新的）",
            CookieRefreshPolicy.RefreshCheck.NO_SESSION_COOKIE,
            CookieRefreshPolicy.checkIssuedSession("", "jct", 123L, 123L, "old_sess")
        )
        assertEquals(
            CookieRefreshPolicy.RefreshCheck.NO_SESSION_COOKIE,
            CookieRefreshPolicy.checkIssuedSession(null, "jct", 123L, 123L, "old_sess")
        )
    }

    @Test
    fun checkIssuedSession_响应没带新bili_jct时拒绝() {
        assertEquals(
            "没有 bili_jct 就发不了 confirm（POST 需要 csrf）",
            CookieRefreshPolicy.RefreshCheck.NO_SESSION_COOKIE,
            CookieRefreshPolicy.checkIssuedSession("new_sess", "", 123L, 123L, "old_sess")
        )
    }

    @Test
    fun checkIssuedSession_下发的会话与本地一模一样时判定为没换() {
        assertEquals(
            "响应给的 SESSDATA 与本地存量相同 = 服务端这次没换会话，confirm 就是自杀",
            CookieRefreshPolicy.RefreshCheck.STALE_SESSION,
            CookieRefreshPolicy.checkIssuedSession("same_sess", "jct", 123L, 123L, "same_sess")
        )
    }

    @Test
    fun checkIssuedSession_mid对不上时拒绝() {
        assertEquals(
            CookieRefreshPolicy.RefreshCheck.MID_MISMATCH,
            CookieRefreshPolicy.checkIssuedSession("new_sess", "jct", 456L, 123L, "old_sess")
        )
        assertEquals(
            "本地 mid 残缺（<=0）同样不能放行",
            CookieRefreshPolicy.RefreshCheck.MID_MISMATCH,
            CookieRefreshPolicy.checkIssuedSession("new_sess", "jct", 123L, 0L, "old_sess")
        )
    }

    @Test
    fun checkIssuedSession_真换了会话时放行() {
        assertEquals(
            CookieRefreshPolicy.RefreshCheck.READY,
            CookieRefreshPolicy.checkIssuedSession("new_sess", "jct", 123L, 123L, "old_sess")
        )
        assertEquals(
            "本地本来就没有 SESSDATA（理论上走不到刷新）时，只要响应给了新的就放行",
            CookieRefreshPolicy.RefreshCheck.READY,
            CookieRefreshPolicy.checkIssuedSession("new_sess", "jct", 123L, 123L, "")
        )
    }
}
