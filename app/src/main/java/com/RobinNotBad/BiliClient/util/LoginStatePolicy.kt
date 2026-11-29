package com.RobinNotBad.BiliClient.util

/**
 * 「这条账号还能不能用」的判定与展示规则（纯函数，JVM 单测可覆盖）。
 *
 * 判据来自 `x/web-interface/nav`：`code` 是接口层结论，`data.isLogin` 是服务端对这份 Cookie 的
 * 看法，两者要合起来看——`code == 0 && isLogin == false` 是「接口通了但已经不是登录态」，
 * 归到 [LoginState.EXPIRED]，不能算正常。
 */
object LoginStatePolicy {

    /** 一条账号的登录态，四态与文案一一对应。 */
    enum class LoginState {
        /** 正常：服务端认这份 Cookie，且确实是登录态。 */
        OK,

        /** 已失效：服务端回 -101，或 code 正常但 isLogin 为 false。 */
        EXPIRED,

        /** 风控：-352 / -412。说明不了这条账号本身怎么样，只能说「现在测不出来」。 */
        RISK,

        /** 未知：其它错误码。网络没连上按 -1 也落在这里，但调用方不应把这种结论写盘。 */
        UNKNOWN,
    }

    /** 距上次检测的粗粒度时长，用来拼「3 天前」这类文案。 */
    enum class AgoUnit { JUST_NOW, MINUTE, HOUR, DAY }

    data class Ago(val unit: AgoUnit, val value: Int)

    /**
     * 判定登录态。
     *
     * 顺序有讲究：先认 -101（服务端明说「未登录」），再认风控码，最后才是 code == 0 的正常路径。
     * 反过来写的话 `code == 0 && !isLogin` 会落到 [LoginState.UNKNOWN]，界面上显示一条
     * 不知道好坏的账号；实际上它已经失效了。
     */
    @JvmStatic
    fun stateOf(code: Int, isLogin: Boolean): LoginState = when {
        code == -101 -> LoginState.EXPIRED
        code == -352 || code == -412 -> LoginState.RISK
        code == 0 && isLogin -> LoginState.OK
        code == 0 -> LoginState.EXPIRED
        else -> LoginState.UNKNOWN
    }

    /**
     * 距上次检测过了多久。
     *
     * `checkedAt <= 0`（没测过）与「时钟回拨导致 checkedAt > now」都归到 [AgoUnit.JUST_NOW]：
     * 这两种情况下显示「刚刚」不精确，但比显示「-3 天前」正常得多。
     */
    @JvmStatic
    fun ago(checkedAt: Long, now: Long): Ago {
        val diff = now - checkedAt
        if (checkedAt <= 0L || diff < MINUTE_MS) return Ago(AgoUnit.JUST_NOW, 0)
        if (diff < HOUR_MS) return Ago(AgoUnit.MINUTE, (diff / MINUTE_MS).toInt())
        if (diff < DAY_MS) return Ago(AgoUnit.HOUR, (diff / HOUR_MS).toInt())
        return Ago(AgoUnit.DAY, (diff / DAY_MS).toInt())
    }

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS
}
