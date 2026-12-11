package com.RobinNotBad.BiliClient.util

/**
 * 周期性 Cookie 刷新「该不该刷」的判定（反馈 #60 老是掉登录）。
 *
 * <p><b>为什么需要</b>：手表常年不冷启动，`SplashActivity.checkCookieRefresh()` 只在启动时跑一次，
 * 进程一直活着就再也不会续期 SESSDATA。本策略负责决定「现在要不要发起一次刷新尝试」，
 * 真正发请求的是 [CookieRefreshScheduler]。
 *
 * <p><b>纯逻辑</b>：不读 SharedPreferences、不碰任何 Android API，时间由调用方注入
 * （进程内传 `SystemClock.elapsedRealtime()`，单测传任意值），因此 JVM 单测可直接调用。
 *
 * <p><b>两档节流</b>：
 * <ul>
 *   <li>正常间隔 [DEFAULT_INTERVAL_MS]：登录态健康时每 30 分钟问一次服务端「需不需要刷新」；</li>
 *   <li>失败退避：连续失败时按 [FIRST_RETRY_MS] 起指数翻倍，封顶 [MAX_BACKOFF_MS]。
 *       没网时刷屏既费电又白跑流量，退避到最多 4 小时一次足够覆盖「手表放着没动」的场景。</li>
 * </ul>
 *
 * <p>另外支持一条「轻提示」：请求层统一入口（[NetWorkUtil]）识别到 `code=-101`（账号未登录/登录态过期）时
 * 只做标记，本策略允许在最近一次尝试 [HINT_MIN_GAP_MS] 之后提前重试一次——**只在没有连续失败时生效**，
 * 免得网络本身不通时被 -101 带成不停重试。
 */
object CookieRefreshPolicy {

    /** 正常间隔：登录态健康时每 30 分钟检查一次是否需要刷新。 */
    const val DEFAULT_INTERVAL_MS: Long = 30L * 60 * 1000

    /** 首次失败后的等待时间（之后每失败一次翻倍）。 */
    const val FIRST_RETRY_MS: Long = 5L * 60 * 1000

    /** 退避上限：无网 / 服务端一直失败时，最多 4 小时再试一次。 */
    const val MAX_BACKOFF_MS: Long = 4L * 60 * 60 * 1000

    /** 收到 -101 标记后，最早可以提前重试的间隔。 */
    const val HINT_MIN_GAP_MS: Long = 2L * 60 * 1000

    /**
     * 补发 confirm 连续失败多少次之后放弃确认。
     *
     * <p>服务端对「确认旧会话失效」一直回同一个不可重试的错误码时，补发再多次也没用；
     * 而 [CookieRefreshApi.refreshCookie] 每轮都先补发、补不掉就中止，于是整个刷新链永久停摆
     * （审查报告 H3）。旧会话多活几天，比用户持久掉登录可接受得多。
     */
    const val CONFIRM_MAX_FAILURES: Int = 3

    /** 补发 confirm 连续失败 [failures] 次之后，是否该放弃这条旧会话的确认。 */
    @JvmStatic
    fun shouldGiveUpConfirm(failures: Int): Boolean = failures >= CONFIRM_MAX_FAILURES

    /**
     * 连续失败 [failures] 次之后，距离上一次尝试至少要隔多久。
     *
     * 0 次（健康）→ [DEFAULT_INTERVAL_MS]；1 次 → [FIRST_RETRY_MS]；之后每次翻倍，
     * 封顶 [MAX_BACKOFF_MS]。
     */
    @JvmStatic
    fun minGapMs(failures: Int): Long {
        if (failures <= 0) return DEFAULT_INTERVAL_MS
        var wait = FIRST_RETRY_MS
        var level = 1
        // 用循环而不是 shl：failures 可能被外部写成很大（如 1000），移位会溢出成负数
        while (level < failures) {
            if (wait >= MAX_BACKOFF_MS) return MAX_BACKOFF_MS
            wait *= 2
            level++
        }
        return if (wait > MAX_BACKOFF_MS) MAX_BACKOFF_MS else wait
    }

    /**
     * 现在该不该发起一次刷新尝试。
     *
     * @param now                当前单调时钟毫秒（进程内传 `SystemClock.elapsedRealtime()`）
     * @param lastAttemptMs      上一次尝试的时刻；[NO_ATTEMPT] 表示从没试过（立即允许）
     * @param consecutiveFailures 当前连续失败次数；成功一次后由调用方清零
     * @param loginExpiredAtMs   最近一次收到 `code=-101` 的时刻；[NO_ATTEMPT] 表示没收到
     * @return true 表示现在可以发起尝试
     */
    @JvmStatic
    fun shouldAttempt(
        now: Long,
        lastAttemptMs: Long,
        consecutiveFailures: Int,
        loginExpiredAtMs: Long
    ): Boolean {
        if (lastAttemptMs <= NO_ATTEMPT) return true
        val elapsed = now - lastAttemptMs
        // 时钟回拨 / 计时器异常（elapsedRealtime 正常不会倒退，这里是防御）：不要因此被冻住
        if (elapsed < 0L) return true
        if (elapsed >= minGapMs(consecutiveFailures)) return true
        // 只有「最近一次尝试之后才收到 -101」且当前没有连续失败时，才允许提前重试一次
        return consecutiveFailures <= 0 &&
            loginExpiredAtMs > lastAttemptMs &&
            elapsed >= HINT_MIN_GAP_MS
    }

    /** 「没有记录」的哨兵值（`elapsedRealtime()` 从开机起算，恒 >= 0，0 不会与真实时刻冲突）。 */
    const val NO_ATTEMPT: Long = 0L

    /**
     * 续期硬期限（反馈 #419：登录 5 天被踢）。
     *
     * <p>正常 SESSDATA 能用约 100 天，但刷新参数不对时服务端会把这份凭据的有效期压到 5 天。
     * 客户端拿不到 SESSDATA 的到期时间（`Set-Cookie` 的 `Expires` 只被用来判断「有没有被删」，
     * 见 [CookieMerge]），只能靠「距上次成功刷新过了多久」自己设一条底线：超过这个时长就
     * 无视 `cookieInfo.refresh` 的结论强制刷一次，把「服务端说该刷了才刷」变成「到期前一定刷过」。
     *
     * <p>取 24 小时：5 天有效期留出 4 天余量；同时每天最多多一次刷新请求（3 个串行请求），
     * 对手表的电量和流量都可忽略。
     */
    const val FORCE_REFRESH_DEADLINE_MS: Long = 24L * 60 * 60 * 1000

    /**
     * 距上次成功刷新是否已经超过硬期限，该强制刷新一次。
     *
     * 纯函数：墙上时钟由调用方注入，单测直接给值。
     *
     * @param nowWallMs 当前墙上时钟毫秒（`System.currentTimeMillis()`）
     * @param lastOkWallMs 上一次成功刷新的时刻；[NO_ATTEMPT] 表示还没有记录（不强制，先让调度器起算）
     * @return true 表示该跳过「服务端说不用刷」的判断，直接刷一次
     */
    @JvmStatic
    fun shouldForceRefresh(nowWallMs: Long, lastOkWallMs: Long): Boolean {
        if (lastOkWallMs <= NO_ATTEMPT) return false
        val elapsed = nowWallMs - lastOkWallMs
        // 系统时间被改过（回拨）时不据此判定：墙上时钟可被用户改，倒退只会让期限晚一点到，不强制
        if (elapsed < 0L) return false
        return elapsed >= FORCE_REFRESH_DEADLINE_MS
    }

    /**
     * 一次 Cookie 刷新在「本地落盘」时的判定结果（26.11.06.1 掉登录返工）。
     *
     * 背景：`CookieRefreshApi.refreshCookie()` 的刷新接口会通过 `Set-Cookie` 下发**新的**
     * SESSDATA / bili_jct / DedeUserID，紧接着的确认接口会让**旧** Cookie 失效。所以确认之前
     * 必须先确认新凭据真的落到本地了——否则「旧会话被作废、本地却还是旧的」，用户就是彻底掉登录。
     */
    enum class RefreshCheck {
        /** 新凭据齐全，可以确认刷新 */
        READY,

        /** 响应里没有新的 refresh_token：一次性轮换的口令，没有就不能继续 */
        NO_REFRESH_TOKEN,

        /** 本地 Cookie 里没有新的 SESSDATA：新会话没落盘，此时绝不能去作废旧会话 */
        NO_SESSION_COOKIE,

        /** 新 Cookie 里的 DedeUserID 与当前 mid 对不上（换号/串号），拒绝落库 */
        MID_MISMATCH,

        /**
         * 响应没给出**新的** SESSDATA（缺失，或与本地现有的那份一模一样）。
         *
         * 这时去 confirm 等于「用旧会话的 bili_jct + 旧 refresh_token 把旧会话作废」，
         * 而本地手里根本没有新会话 —— 用户就是彻底掉登录（反馈 #163「点击我的一直加载」）。
         */
        STALE_SESSION
    }

    /**
     * 判断一次刷新的结果能不能拿去「确认」（作废旧 Cookie）。
     *
     * 纯函数：不读 SharedPreferences、不碰 Android API，单测直接给值。
     *
     * @param refreshTokenNew 刷新接口返回的新 refresh_token（空串 = 没拿到）
     * @param sessData        刷新后本地 Cookie 里的 SESSDATA（空串 = 新会话没落盘）
     * @param cookieMid       刷新后本地 Cookie 里的 DedeUserID 解析值（解析不出传 0）
     * @param expectedMid     刷新前本地记录的 mid
     */
    @JvmStatic
    fun checkRefreshedCredentials(
        refreshTokenNew: String?,
        sessData: String?,
        cookieMid: Long,
        expectedMid: Long
    ): RefreshCheck {
        if (refreshTokenNew.isNullOrBlank()) return RefreshCheck.NO_REFRESH_TOKEN
        if (sessData.isNullOrBlank()) return RefreshCheck.NO_SESSION_COOKIE
        // expectedMid <= 0 说明本地本来就没有有效的 mid（登录态已残缺）：这种情况不该走到刷新，
        // 但真走到了也不要拿一个对不上的 DedeUserID 去覆盖（宁可让调用方按失败退避重试）
        if (expectedMid <= 0L || cookieMid != expectedMid) return RefreshCheck.MID_MISMATCH
        return RefreshCheck.READY
    }

    /**
     * 判断「刷新响应到底有没有下发一份新会话」，能不能拿去 confirm。
     *
     * <p>与 [checkRefreshedCredentials] 的区别：那个看的是**落盘之后本地 SP 里**的凭据，
     * 这个看的是**响应自己带来的** Set-Cookie。后者才是硬证据——原来只校验前者时，
     * 响应里的新 Cookie 被代际过滤 / 域策略丢掉，本地 SP 里那份旧的照样能过校验，
     * 于是拿着旧 bili_jct 与旧 refresh_token 去 confirm：服务端作废旧会话，本地仍旧会话，
     * 必掉登录。
     *
     * @param issuedSessData  响应 Set-Cookie 下发的 SESSDATA（空 = 没下发）
     * @param issuedJct       响应 Set-Cookie 下发的 bili_jct（空 = 没下发）
     * @param issuedMid       响应 Set-Cookie 下发的 DedeUserID 解析值（解析不出传 0）
     * @param expectedMid     刷新前本地记录的 mid
     * @param currentSessData 刷新前本地现有的 SESSDATA
     */
    @JvmStatic
    fun checkIssuedSession(
        issuedSessData: String?,
        issuedJct: String?,
        issuedMid: Long,
        expectedMid: Long,
        currentSessData: String?
    ): RefreshCheck {
        if (issuedSessData.isNullOrBlank() || issuedJct.isNullOrBlank()) return RefreshCheck.NO_SESSION_COOKIE
        if (expectedMid <= 0L || issuedMid != expectedMid) return RefreshCheck.MID_MISMATCH
        // 服务端这次没换会话：本地那份旧的即将被 confirm 作废，绝不能确认
        if (!currentSessData.isNullOrBlank() && issuedSessData == currentSessData) return RefreshCheck.STALE_SESSION
        return RefreshCheck.READY
    }
}
