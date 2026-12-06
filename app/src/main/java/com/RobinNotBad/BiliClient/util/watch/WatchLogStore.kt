package com.RobinNotBad.BiliClient.util.watch

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.util.TimeZone

/**
 * 本地观看会话日志（SharedPreferences + [WatchLogCodec]）。
 *
 * <h3>为什么要它</h3>
 * 「观看报告」要的「今天看了多久」在服务端是拿不到的：历史接口只给 `progress`（看到第几秒），
 * 用户拖一次进度条它就失真；而本地这份按「相邻两次上报的位置差」累加，记的是**实际看了多久**。
 * 它同时也是断网、未登录时的唯一数据来源。
 *
 * <h3>写入频率与落盘节流</h3>
 * 播放页每 15 秒（番剧 5 秒）上报一次进度，[record] 每次都在**内存里**更新一场的累计值，
 * 但真正写 SharedPreferences 至多 [PERSIST_INTERVAL_MS] 一次（退出 / 暂停那几拍会带
 * `flush = true` 立刻落盘）。手表是 eMMC，没必要每 15 秒重写一份 JSON。
 *
 * <h3>容量</h3>
 * 最多留 [MAX_RECORDS] 条、[MAX_AGE_MS] 天内的记录 —— 报告只统计最近 30 天，
 * 留 120 天是给「本月」跨月时留余量，同时防止 SP 无限膨胀。
 *
 * 所有方法同步（读 SP 很快），调用方负责别在主线程做大批量操作。
 */
object WatchLogStore {

    /** 存储键。 */
    const val KEY = "watch_session_log"

    /** 最多保留多少条记录（超出丢最旧的）。 */
    const val MAX_RECORDS = 400

    /** 记录最长保留多久。 */
    const val MAX_AGE_MS: Long = 120L * 24L * 60L * 60L * 1000L

    /** 两次落盘之间至少间隔多久（毫秒）。 */
    private const val PERSIST_INTERVAL_MS = 60_000L

    /** 内存缓存；null 表示还没读过盘。 */
    private var cached: MutableList<WatchRecord>? = null

    /** 当前这一场观看的累计状态。 */
    private var session: WatchSessionState? = null

    /** 上一次落盘时刻。 */
    private var lastPersistAt: Long = 0L

    /** 读出全部记录（按时间先后）。 */
    @JvmStatic
    @Synchronized
    fun records(): List<WatchRecord> = load().toList()

    /**
     * 记一次观看进度。
     *
     * 由播放页的进度上报链路调用（已在后台线程），因此这里可以直接读写 SP。
     *
     * @param atMs            当前时刻
     * @param aid             稿件 / 剧集 aid
     * @param bvid            BV 号，可为空
     * @param title           标题，可为空（同一天已有记录时保留旧标题）
     * @param upMid           作者 mid，0 表示不知道
     * @param pgc             是不是番剧 / 影视
     * @param durationSeconds 总时长（秒），0 表示未知
     * @param positionSeconds 当前播放位置（秒）；**负数**是历史接口的「已看完」语义（-1）
     * @param flush           true 表示立刻落盘（退出 / 暂停那几拍传 true）
     */
    @JvmStatic
    @Synchronized
    fun record(
        atMs: Long,
        aid: Long,
        bvid: String,
        title: String,
        upMid: Long,
        pgc: Boolean,
        durationSeconds: Long,
        positionSeconds: Long,
        flush: Boolean
    ) {
        if (atMs <= 0L) return
        val list = load()
        val key = identityOf(aid, bvid, title)
        val day = WatchReportPolicy.dayIndex(atMs, offsetOf(atMs))

        // 同一天、同一个视频只留一条：再看一遍是累加，不是多出一条
        val index = list.indexOfFirst { it.identity == key && WatchReportPolicy.dayIndex(it.atMs, offsetOf(it.atMs)) == day }
        val existing = if (index >= 0) list[index] else null

        val next = advanceSession(
            state = session,
            key = key,
            day = day,
            atMs = atMs,
            positionSeconds = positionSeconds,
            existingSeconds = existing?.seconds ?: 0L
        )
        session = next

        val flaggedFinished = positionSeconds < 0L
        val total = next.totalSeconds
        // 本次能用来判完播的总时长：本次的优先，其次当天已有的
        val resolvedDuration = durationSeconds.takeIf { it > 0L } ?: existing?.durationSeconds ?: 0L
        val record = WatchRecord(
            atMs = atMs,
            seconds = total,
            // 总时长 / 作者 / 标题这类「身份信息」优先用本次的，取不到就沿用当天已有的
            durationSeconds = resolvedDuration,
            upMid = upMid.takeIf { it > 0L } ?: existing?.upMid ?: 0L,
            title = title.ifEmpty { existing?.title ?: "" },
            aid = aid.takeIf { it > 0L } ?: existing?.aid ?: 0L,
            bvid = bvid.ifEmpty { existing?.bvid ?: "" },
            pgc = pgc,
            // 已看完是终态：当天记过一次就不再退回「没看完」
            finished = (existing?.finished == true) ||
                    WatchReportPolicy.isFinished(total, resolvedDuration, flaggedFinished)
        )
        if (index >= 0) list[index] = record else list.add(record)

        trim(list, atMs)
        if (flush || atMs - lastPersistAt >= PERSIST_INTERVAL_MS) persist(list, atMs)
    }

    /** 去重身份，口径与 [WatchRecord.identity] 一致。 */
    private fun identityOf(aid: Long, bvid: String, title: String): String = when {
        bvid.isNotEmpty() -> bvid
        aid > 0L -> "a$aid"
        else -> "t$title"
    }

    private fun offsetOf(atMs: Long): Long = TimeZone.getDefault().getOffset(atMs).toLong()

    private fun load(): MutableList<WatchRecord> {
        cached?.let { return it }
        val loaded = try {
            WatchLogCodec.decode(SharedPreferencesUtil.getString(KEY, "")).toMutableList()
        } catch (e: Exception) {
            // 读崩了当没有：报告页空着总比整个页面打不开强
            Logu.w("观看记录", "读取本地观看记录失败：" + e.message)
            ArrayList()
        }
        cached = loaded
        return loaded
    }

    private fun persist(list: MutableList<WatchRecord>, nowMs: Long) {
        lastPersistAt = nowMs
        try {
            SharedPreferencesUtil.putString(KEY, WatchLogCodec.encode(list))
        } catch (e: Exception) {
            Logu.w("观看记录", "写入本地观看记录失败：" + e.message)
        }
    }

    /** 先按天数过期，再按条数上限丢最旧的。 */
    private fun trim(list: MutableList<WatchRecord>, nowMs: Long) {
        if (list.isEmpty()) return
        val cutoff = nowMs - MAX_AGE_MS
        list.removeAll { it.atMs < cutoff }
        if (list.size <= MAX_RECORDS) return
        list.sortBy { it.atMs }
        while (list.size > MAX_RECORDS) list.removeAt(0)
    }
}
