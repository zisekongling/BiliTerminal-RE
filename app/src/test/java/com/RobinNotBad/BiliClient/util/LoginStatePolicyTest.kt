package com.RobinNotBad.BiliClient.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 登录态判定、时长文案与「按 mid 存检测结论」的纯函数单测。
 *
 * 这三块都不碰网络与 UI，出错方式却都很隐蔽：状态映射写错一个分支，用户看到的是
 * 「正常」的账号其实已经失效；时长换算写错单位，是「3 小时前」变「3 天前」。
 */
class LoginStatePolicyTest {

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
    }

    // ---------- 状态映射 ----------

    @Test
    fun stateOf_codeZeroAndLogin_isOk() {
        assertEquals(
            LoginStatePolicy.LoginState.OK,
            LoginStatePolicy.stateOf(0, true)
        )
    }

    @Test
    fun stateOf_codeZeroButNotLogin_isExpired() {
        // 接口通了、服务端说「未登录」：这就是失效，不能落到 UNKNOWN
        assertEquals(
            LoginStatePolicy.LoginState.EXPIRED,
            LoginStatePolicy.stateOf(0, false)
        )
    }

    @Test
    fun stateOf_minus101_isExpired() {
        assertEquals(
            LoginStatePolicy.LoginState.EXPIRED,
            LoginStatePolicy.stateOf(-101, false)
        )
    }

    @Test
    fun stateOf_riskCodes_areRisk() {
        assertEquals(LoginStatePolicy.LoginState.RISK, LoginStatePolicy.stateOf(-352, false))
        assertEquals(LoginStatePolicy.LoginState.RISK, LoginStatePolicy.stateOf(-412, false))
    }

    @Test
    fun stateOf_riskCodeWins_overIsLogin() {
        // 风控时服务端也可能把 isLogin 置 false，但结论应该是「测不出来」而不是「已失效」
        assertEquals(LoginStatePolicy.LoginState.RISK, LoginStatePolicy.stateOf(-352, true))
    }

    @Test
    fun stateOf_minus101Wins_overIsLogin() {
        // -101 时即使 isLogin 为 true 也以服务端的 -101 为准
        assertEquals(LoginStatePolicy.LoginState.EXPIRED, LoginStatePolicy.stateOf(-101, true))
    }

    @Test
    fun stateOf_otherCodes_areUnknown() {
        // -1 是「没连上」，-400 这类是参数类错误：都说明不了账号状态
        assertEquals(LoginStatePolicy.LoginState.UNKNOWN, LoginStatePolicy.stateOf(-1, false))
        assertEquals(LoginStatePolicy.LoginState.UNKNOWN, LoginStatePolicy.stateOf(-400, false))
        assertEquals(LoginStatePolicy.LoginState.UNKNOWN, LoginStatePolicy.stateOf(86095, false))
    }

    // ---------- 距上次检测多久 ----------

    @Test
    fun ago_neverChecked_isJustNow() {
        val ago = LoginStatePolicy.ago(0L, 1_700_000_000_000L)
        assertEquals(LoginStatePolicy.AgoUnit.JUST_NOW, ago.unit)
    }

    @Test
    fun ago_clockWentBackwards_isJustNow() {
        // 用户改过系统时间会让 checkedAt 比 now 还大，此时不能显示「-3 天前」
        val ago = LoginStatePolicy.ago(2_000L, 1_000L)
        assertEquals(LoginStatePolicy.AgoUnit.JUST_NOW, ago.unit)
    }

    @Test
    fun ago_underOneMinute_isJustNow() {
        val ago = LoginStatePolicy.ago(1_000_000L, 1_000_000L + 59_000L)
        assertEquals(LoginStatePolicy.AgoUnit.JUST_NOW, ago.unit)
    }

    @Test
    fun ago_minutesHoursDays_areRoundedDown() {
        val base = 1_000_000_000_000L
        assertEquals(
            LoginStatePolicy.Ago(LoginStatePolicy.AgoUnit.MINUTE, 5),
            LoginStatePolicy.ago(base, base + 5 * 60_000L + 30_000L)
        )
        assertEquals(
            LoginStatePolicy.Ago(LoginStatePolicy.AgoUnit.HOUR, 3),
            LoginStatePolicy.ago(base, base + 3 * 3_600_000L + 59_000L)
        )
        assertEquals(
            LoginStatePolicy.Ago(LoginStatePolicy.AgoUnit.DAY, 2),
            LoginStatePolicy.ago(base, base + 2 * 86_400_000L + 3_600_000L)
        )
    }

    @Test
    fun ago_exactlyOneDay_isDayNotHour() {
        // 边界：正好 24 小时应该进「天」，不能因为取整判定写成「24 小时前」
        val base = 1_000_000_000_000L
        assertEquals(
            LoginStatePolicy.Ago(LoginStatePolicy.AgoUnit.DAY, 1),
            LoginStatePolicy.ago(base, base + 24 * 3_600_000L)
        )
    }

    // ---------- 结论的存与取 ----------

    @Test
    fun encodeDecode_roundTrip() {
        val record = AccountLoginStateStore.Record(
            state = LoginStatePolicy.LoginState.EXPIRED,
            checkedAt = 1_700_000_000_123L,
            uname = "某个昵称"
        )
        val decoded = AccountLoginStateStore.decode(AccountLoginStateStore.encode(record))
        assertEquals(record, decoded)
    }

    @Test
    fun decode_brokenData_returnsNull() {
        assertNull(AccountLoginStateStore.decode(null))
        assertNull(AccountLoginStateStore.decode(""))
        assertNull(AccountLoginStateStore.decode("这不是 JSON"))
        // 状态名不认识（比如以后加了新状态、又回滚了版本）
        assertNull(AccountLoginStateStore.decode("{\"state\":\"SOMETHING_ELSE\",\"at\":123}"))
        // 没有时间戳的记录无法显示「多久前」，按没检测过处理
        assertNull(AccountLoginStateStore.decode("{\"state\":\"OK\"}"))
        assertNull(AccountLoginStateStore.decode("{\"state\":\"OK\",\"at\":0}"))
        assertNull(AccountLoginStateStore.decode("{\"state\":\"OK\",\"at\":-5}"))
    }

    @Test
    fun decode_missingUname_isEmptyString() {
        val decoded = AccountLoginStateStore.decode("{\"state\":\"OK\",\"at\":123}")
        assertEquals("", decoded?.uname)
    }

    @Test
    fun store_saveGetClear_byMid() {
        val record = AccountLoginStateStore.Record(
            state = LoginStatePolicy.LoginState.OK,
            checkedAt = 1_700_000_000_000L,
            uname = "甲"
        )
        AccountLoginStateStore.save(123L, record)
        assertEquals(record, AccountLoginStateStore.get(123L))

        // 不同账号互不干扰
        assertNull(AccountLoginStateStore.get(456L))

        AccountLoginStateStore.clear(123L)
        assertNull(AccountLoginStateStore.get(123L))
    }

    @Test
    fun store_ignoresInvalidMid() {
        // mid <= 0 不是合法账号，读写都应该静默无视，不能写出一条没有归属的记录
        AccountLoginStateStore.save(0L, AccountLoginStateStore.Record(LoginStatePolicy.LoginState.OK, 1L))
        assertNull(AccountLoginStateStore.get(0L))
        AccountLoginStateStore.save(-3L, AccountLoginStateStore.Record(LoginStatePolicy.LoginState.OK, 1L))
        assertNull(AccountLoginStateStore.get(-3L))
        // 两条非法 mid 的写入都应该被丢掉：SP 里一条记录都不该多出来
        assertEquals(0, SharedPreferencesUtil.sharedPreferences!!.getAll().size)
    }
}
