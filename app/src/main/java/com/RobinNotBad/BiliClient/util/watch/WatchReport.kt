package com.RobinNotBad.BiliClient.util.watch

/**
 * 「观看报告」的聚合规则（纯函数，无 Android 依赖，可 JVM 单测）。
 *
 * <h3>三个口径</h3>
 * - **今日 / 本周 / 本月**：按本地时区的「天」划分，本周 = 含今天在内的最近 7 天，
 *   本月 = 最近 30 天（不做自然周 / 自然月，手表上「最近 7 天」比「本周从周几算」更好懂）；
 * - **时段分布、UP Top、完播率、番剧占比**：统一只看最近 30 天，
 *   否则一个两年前的记录会把当下的画像冲淡；
 * - **合并**：本地会话记录优先，历史补档只补「本地没有的 (视频, 天)」，
 *   避免同一场观看被两个来源各算一遍。
 */
object WatchReport {

    /** 一周算几天。 */
    const val WEEK_DAYS: Int = 7

    /** 一个月按多少天算。 */
    const val MONTH_DAYS: Int = 30

    /** 一段统计：总秒数 + 条数。 */
    data class Totals(val seconds: Long, val count: Int) {
        val isEmpty: Boolean get() = count == 0
    }

    /** 某个 UP 的观看次数与时长。 */
    data class UpStat(val upMid: Long, val count: Int, val seconds: Long)

    /**
     * 拆好的时长三段，供界面按「小时 / 分 / 秒」挑一种文案。
     *
     * 为什么不在纯函数里直接拼中文：用户可见文案必须进 `strings.xml`（仓库硬约定），
     * 所以这里只负责拆分，拼串交给页面。
     */
    data class DurationParts(val hours: Long, val minutes: Long, val seconds: Long) {
        val isZero: Boolean get() = hours == 0L && minutes == 0L && seconds == 0L
    }

    /** 把总秒数拆成小时 / 分 / 秒（负数按 0 处理）。 */
    fun splitDuration(totalSeconds: Long): DurationParts {
        val total = totalSeconds.coerceAtLeast(0L)
        return DurationParts(
            hours = total / 3600L,
            minutes = (total % 3600L) / 60L,
            seconds = total % 60L
        )
    }

    /**
     * 一次汇总的结果。
     *
     * @param total        合并后的记录总条数（含 30 天以前的，用来判「有没有数据」）
     * @param hourly       24 个格子的观看条数（最近 30 天）
     * @param topUps       最常看的 UP（最近 30 天，按条数降序、同条数按时长降序）
     * @param finishedCount 看完的条数（最近 30 天）
     * @param quitCount    秒退的条数（最近 30 天）
     * @param judgedCount  总时长已知、能参与完播判定的条数（最近 30 天）
     * @param pgcCount     番剧 / 影视条数（最近 30 天）
     * @param archiveCount 投稿视频条数（最近 30 天）
     */
    data class Summary(
        val total: Int,
        val today: Totals,
        val week: Totals,
        val month: Totals,
        val hourly: List<Int>,
        val topUps: List<UpStat>,
        val finishedCount: Int,
        val quitCount: Int,
        val judgedCount: Int,
        val pgcCount: Int,
        val archiveCount: Int
    )

    /**
     * 合并两个来源。
     *
     * 规则：**本地优先**。本地记录先全部收下，历史补档只补「同一个视频、同一天」还没被
     * 本地记过的那部分 —— 本地记的是实际观看时长，比历史接口的 `progress` 准，
     * 冲突时不能让它被覆盖。
     *
     * @param offsetMs 本地时区相对 UTC 的偏移（毫秒），只用于把时间戳归到「哪一天」
     */
    fun merge(
        local: List<WatchRecord>?,
        history: List<WatchRecord>?,
        offsetMs: Long
    ): List<WatchRecord> {
        val result = ArrayList<WatchRecord>()
        val seen = HashSet<String>()
        for (record in local.orEmpty()) {
            if (!seen.add(keyOf(record, offsetMs))) continue
            result.add(record)
        }
        for (record in history.orEmpty()) {
            if (!seen.add(keyOf(record, offsetMs))) continue
            result.add(record)
        }
        return result
    }

    private fun keyOf(record: WatchRecord, offsetMs: Long): String =
        record.identity + "#" + WatchReportPolicy.dayIndex(record.atMs, offsetMs)

    /**
     * 汇总。
     *
     * @param nowMs    当前时刻
     * @param offsetMs 本地时区偏移（毫秒）
     * @param topN     最多列几个 UP
     */
    fun summarize(
        records: List<WatchRecord>?,
        nowMs: Long,
        offsetMs: Long,
        topN: Int = 10
    ): Summary {
        val todayDay = WatchReportPolicy.dayIndex(nowMs, offsetMs)
        val weekFrom = todayDay - (WEEK_DAYS - 1)
        val monthFrom = todayDay - (MONTH_DAYS - 1)

        var todaySeconds = 0L
        var todayCount = 0
        var weekSeconds = 0L
        var weekCount = 0
        var monthSeconds = 0L
        var monthCount = 0

        val hourly = IntArray(24)
        val upCounts = HashMap<Long, Int>()
        val upSeconds = HashMap<Long, Long>()
        var finishedCount = 0
        var quitCount = 0
        var judgedCount = 0
        var pgcCount = 0
        var archiveCount = 0

        for (record in records.orEmpty()) {
            // 设备时钟被拨快时会出现「未来」的记录：归到今天，别让它从所有窗口里漏掉
            val day = WatchReportPolicy.dayIndex(record.atMs, offsetMs).coerceAtMost(todayDay)
            val seconds = record.seconds.coerceAtLeast(0L)

            if (day >= weekFrom) {
                weekSeconds += seconds
                weekCount++
            }
            if (day >= monthFrom) {
                monthSeconds += seconds
                monthCount++
                if (day == todayDay) {
                    todaySeconds += seconds
                    todayCount++
                }

                hourly[WatchReportPolicy.hourOf(record.atMs, offsetMs)]++

                if (record.upMid > 0L) {
                    upCounts[record.upMid] = (upCounts[record.upMid] ?: 0) + 1
                    upSeconds[record.upMid] = (upSeconds[record.upMid] ?: 0L) + seconds
                }

                if (record.durationSeconds > 0L) {
                    judgedCount++
                    if (WatchReportPolicy.isFinished(seconds, record.durationSeconds, record.finished)) finishedCount++
                    if (WatchReportPolicy.isQuitEarly(seconds, record.durationSeconds)) quitCount++
                } else if (record.finished) {
                    // 总时长未知但接口明确说看完了：算看完，但不算进「可判定」的分母
                    finishedCount++
                }

                if (record.pgc) pgcCount++ else archiveCount++
            }
        }

        val topUps = upCounts.entries
            .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }
                .thenByDescending { upSeconds[it.key] ?: 0L }
                .thenBy { it.key })
            .take(topN.coerceAtLeast(1))
            .map { UpStat(upMid = it.key, count = it.value, seconds = upSeconds[it.key] ?: 0L) }

        return Summary(
            total = records?.size ?: 0,
            today = Totals(todaySeconds, todayCount),
            week = Totals(weekSeconds, weekCount),
            month = Totals(monthSeconds, monthCount),
            hourly = hourly.toList(),
            topUps = topUps,
            finishedCount = finishedCount,
            quitCount = quitCount,
            judgedCount = judgedCount,
            pgcCount = pgcCount,
            archiveCount = archiveCount
        )
    }
}
