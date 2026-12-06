package com.RobinNotBad.BiliClient.util.watch

/**
 * 一条观看记录 —— 「观看报告」的唯一数据单元。
 *
 * <h3>两个来源共用同一个结构</h3>
 * - **本地会话**（[WatchLogStore]）：播放页每上报一次进度就在内存里累计，[seconds] 是
 *   「这一场实际看了多少秒」（按相邻两次上报的位置差累加，单次最多算
 *   [WatchReportPolicy.MAX_DELTA_SECONDS] 秒，防止拖进度条把时长算飞）；
 * - **历史补档**（`HistoryApi`）：[seconds] 取接口给的 `progress`，即「看到第几秒」，
 *   不是精确观看时长 —— 用户拖动进度条时它会偏大。
 *
 * 不拆成两个类：报告页只关心「多少条、多久、谁、看完没有」，两套结构会让聚合函数与单测
 * 都翻倍；两种语义的差别用页面上的一句口径说明交代即可。
 *
 * 纯数据，无 Android 依赖，可 JVM 单测。
 *
 * @param atMs            观看时刻（毫秒时间戳）
 * @param seconds         观看秒数（本地=实际累计；历史=看到第几秒）
 * @param durationSeconds 视频总时长（秒），0 表示未知 —— 未知时无法判定完播 / 秒退
 * @param upMid           作者 mid，0 表示接口没给（本地侧取不到时为 0）
 * @param title           标题，只用于「最近在看」展示，可为空
 * @param aid             稿件 aid（番剧为剧集 avid），0 表示未知
 * @param bvid            BV 号，空串表示未知
 * @param pgc             是不是番剧 / 影视（历史接口的 `business=pgc`）
 * @param finished        接口或本地明确标记的「已看完」（历史接口的 `progress=-1`）
 */
data class WatchRecord(
    val atMs: Long,
    val seconds: Long,
    val durationSeconds: Long,
    val upMid: Long,
    val title: String,
    val aid: Long,
    val bvid: String,
    val pgc: Boolean,
    val finished: Boolean
) {

    /**
     * 去重身份：优先 bvid（跨来源稳定），其次 aid，都没有时退回标题。
     *
     * 为什么不用「aid + 标题」：历史接口里番剧的 aid 是**剧集 avid**，同一部番每一集都不同，
     * 而本地侧记的也是同一套 aid，所以 aid 本身够用；bvid 优先只是因为它在两个来源里
     * 都是原样透传的，不会像 aid 那样在番剧场景被换成别的东西。
     */
    val identity: String
        get() = when {
            bvid.isNotEmpty() -> bvid
            aid > 0L -> "a$aid"
            else -> "t$title"
        }
}

/**
 * 观看报告的判定口径与时间换算（纯函数，无副作用）。
 *
 * 与 `util/recommend/RecommendTasteProfile` 的「秒退」口径保持一致：
 * 不到 [QUIT_SECONDS] 秒就退、且视频本身长于 [QUIT_MIN_DURATION_SECONDS] 才算秒退 ——
 * 短视频本来就短，秒退没有信息量。
 */
object WatchReportPolicy {

    /** 不到这么多秒算秒退。 */
    const val QUIT_SECONDS: Long = 10L

    /** 只有长于这个时长的视频，秒退才算「不喜欢」。 */
    const val QUIT_MIN_DURATION_SECONDS: Long = 60L

    /** 观看比例达到这个值就算看完（与「已看完」标记二选一）。 */
    const val FINISH_RATIO: Double = 0.95

    /**
     * 单次进度上报最多计入多少秒。
     *
     * 播放页的周期上报间隔是 15 秒（番剧 5 秒），正常情况下位置差就是间隔本身；
     * 一旦用户拖动进度条，位置差会突然变成几分钟，不设上限就会把「拖过去的那段」
     * 当成看过的时长。60 秒既容得下弱网导致的漏报，也拦得住拖动。
     */
    const val MAX_DELTA_SECONDS: Long = 60L

    /** 一天的毫秒数。 */
    const val DAY_MS: Long = 86_400_000L

    /**
     * 相邻两次上报之间的「真实观看秒数」。
     *
     * 位置回退（用户往回拖）算 0，不算负；前进超过 [MAX_DELTA_SECONDS] 的部分丢掉。
     */
    fun deltaSeconds(lastPosition: Long, position: Long): Long {
        if (position <= lastPosition) return 0L
        return (position - lastPosition).coerceAtMost(MAX_DELTA_SECONDS)
    }

    /**
     * 把时间戳换算成「本地时区的第几天」。
     *
     * [offsetMs] 由调用方按当时的时间戳取时区偏移（`TimeZone.getOffset(atMs)`）传进来，
     * 这样本函数不需要 Android / 系统时区，单测可固定偏移。
     * 用 [Math.floorDiv] 而不是 `/`：设备时钟被拨到 1970 之前时，截断除法会把同一天算错。
     */
    fun dayIndex(atMs: Long, offsetMs: Long): Long = Math.floorDiv(atMs + offsetMs, DAY_MS)

    /** 本地时区的小时（0..23），用于观看时段分布。 */
    fun hourOf(atMs: Long, offsetMs: Long): Int {
        val inDay = Math.floorMod(atMs + offsetMs, DAY_MS)
        return (inDay / 3_600_000L).toInt()
    }

    /**
     * 是否算「看完」：显式标记优先，否则按观看比例。
     *
     * 总时长未知（0）时一律不算看完 —— 没有分母就没有结论，不能靠猜。
     */
    fun isFinished(seconds: Long, durationSeconds: Long, flagged: Boolean): Boolean {
        if (flagged) return true
        if (durationSeconds <= 0L) return false
        return seconds.toDouble() / durationSeconds >= FINISH_RATIO
    }

    /** 是否算「秒退」：看得很短、而视频本身够长。总时长未知时不算。 */
    fun isQuitEarly(seconds: Long, durationSeconds: Long): Boolean =
        durationSeconds > QUIT_MIN_DURATION_SECONDS && seconds < QUIT_SECONDS

    /**
     * 两场观看之间隔多久算「新的一场」。
     *
     * 播放页每 15 秒（番剧 5 秒）上报一次，正常观看不会出现 30 分钟的空档；
     * 出现空档只可能是「退出后又回来接着看」。这时必须另起一场，否则会把
     * 「上次看到的位置」当成这次看过的时长。
     */
    const val SESSION_GAP_MS: Long = 30L * 60L * 1000L
}

/**
 * 当前这一场观看的累计状态（[WatchLogStore] 的会话记忆）。
 *
 * 抽成不可变数据是为了让「累计规则」能被 JVM 单测覆盖 —— 播放页那条链路
 * 在真机上极难复现「拖进度条 / 中途退出再回来 / 换 P」的每一种组合。
 *
 * @param key          这一场的身份（[WatchRecord.identity]）
 * @param day          这一场落在本地时区的第几天
 * @param baseSeconds  当天已经记下的秒数（同一天再看一遍时要在这上面累加）
 * @param pending      这一场到目前为止累计的秒数
 * @param lastPosition 上一次上报的位置（秒），用来算位置差
 * @param lastAtMs     上一次上报的时刻，用来判 [WatchReportPolicy.SESSION_GAP_MS]
 */
data class WatchSessionState(
    val key: String,
    val day: Long,
    val baseSeconds: Long,
    val pendingSeconds: Long,
    val lastPosition: Long,
    val lastAtMs: Long
) {

    /** 当天这条记录应有的秒数。 */
    val totalSeconds: Long
        get() = baseSeconds + pendingSeconds
}

/**
 * 推进一场观看的累计状态（纯函数）。
 *
 * @param state          上一拍的状态；null 表示这是本进程第一次记录
 * @param key            本次的身份
 * @param day            本次落在第几天
 * @param atMs           本次上报时刻
 * @param positionSeconds 本次上报的位置（秒）；负数（接口的「已看完」= -1）按 0 处理
 * @param existingSeconds 当天已有记录的秒数，作为新一场的基数
 */
fun advanceSession(
    state: WatchSessionState?,
    key: String,
    day: Long,
    atMs: Long,
    positionSeconds: Long,
    existingSeconds: Long
): WatchSessionState {
    val position = positionSeconds.coerceAtLeast(0L)
    val isNew = state == null ||
            state.key != key ||
            state.day != day ||
            atMs - state.lastAtMs > WatchReportPolicy.SESSION_GAP_MS ||
            atMs < state.lastAtMs
    if (isNew) {
        return WatchSessionState(
            key = key,
            day = day,
            baseSeconds = existingSeconds,
            pendingSeconds = 0L,
            lastPosition = position,
            lastAtMs = atMs
        )
    }
    val delta = WatchReportPolicy.deltaSeconds(state.lastPosition, position)
    return state.copy(
        pendingSeconds = state.pendingSeconds + delta,
        lastPosition = position,
        lastAtMs = atMs
    )
}
