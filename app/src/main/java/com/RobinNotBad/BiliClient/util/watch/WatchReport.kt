package com.RobinNotBad.BiliClient.util.watch

/**
 * 「观看报告」的聚合规则（纯函数，无 Android 依赖，可 JVM 单测）。
 *
 * <h3>区间是滚动的，不是自然日 / 自然周</h3>
 * 三档 [Range]（24 小时 / 7 天 / 30 天）都按「现在往前推」算：24 小时是**滚动 24 小时**，
 * 不是「今天 0 点以后」。这样用户晚上 11 点看的视频，第二天早上 1 点看报告时仍算在
 * 「最近 24 小时」里，不会因为跨了自然日就凭空消失。
 *
 * 页面上所有指标（时长、条数、时段、UP Top、完播、番剧占比）都吃同一个窗口，
 * 换档只换 [Range]，不换算法。
 *
 * <h3>合并</h3>
 * 本地会话记录优先，历史补档只补「本地没有的 (视频, 天)」，避免同一场观看被两个来源各算一遍。
 *
 * <h3>26.12.12 重做时加的指标</h3>
 * 页面从「一串数字 + 一张明细列表」改成「报告」体例，因此 [Summary] 里补了这些**同一趟算完**的量：
 * 环比用的上一档（[Summary.previousSeconds]）、活跃天数、按钟点的分布与高峰时段、
 * 单条最久的记录、最近看过的几条、连续观看天数、完播率百分比。
 * 这些都能从同一批记录推出来，不值得为它们再各写一遍循环。
 */
object WatchReport {

    /**
     * 统计区间。
     *
     * @param hours 往前推多少小时
     */
    enum class Range(val hours: Long, val bucketCount: Int) {
        /** 24 格，每格 1 小时。 */
        LAST_24_HOURS(24L, 24),

        /** 7 格，每格 1 天。 */
        LAST_7_DAYS(24L * 7L, 7),

        /** 30 格，每格 1 天。 */
        LAST_30_DAYS(24L * 30L, 30);

        /** 窗口长度（毫秒）。 */
        val windowMs: Long
            get() = hours * 3_600_000L

        /** 每格覆盖的小时数。 */
        val bucketHours: Long
            get() = hours / bucketCount

        /** 窗口折合的天数（24 小时档按 1 天算）；给「活跃天数」封顶用，见 [Summary.activeDays]。 */
        val windowDays: Int
            get() = (hours / 24L).toInt().coerceAtLeast(1)

        /**
         * 一条记录落在本区间的哪一格（0-based）。
         *
         * 用「距窗口起点的小时数」算，不是 `atMs % 24h`：
         * 7 天 / 30 天档的格子是「从最早那天数起」，换成钟点（0~23）就没法体现"哪一天"。
         * 越界（时钟被拨快到未来）夹到最后一格。
         */
        fun bucketIndex(atMs: Long, nowMs: Long): Int {
            val ageHours = (nowMs - atMs) / 3_600_000L
            val index = (bucketCount - 1L) - (ageHours / bucketHours)
            return index.coerceIn(0L, (bucketCount - 1L).toLong()).toInt()
        }

        companion object {

            /** 默认档：7 天（原来「本周」的粒度，大多数人的观看节奏落在这一档）。 */
            val DEFAULT: Range = LAST_7_DAYS

            /**
             * 从存档名解析；空 / 不认识一律回落 [DEFAULT]。
             *
             * 用枚举名而不是序号存：以后插入新档位时，序号会整体错位，把用户的选择变成另一档。
             */
            @JvmStatic
            fun of(name: String?): Range = values().firstOrNull { it.name == name } ?: DEFAULT
        }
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
     * 占比（0..100 的整数）。
     *
     * 页面上的「占 32%」「番剧 40%」都走这里，免得各写一次除法和取整：分母 <= 0 时返回 0
     * （没有记录就没有占比，不能除零、也不能算出个 100%）。
     */
    fun percentOf(part: Long, whole: Long): Int {
        if (whole <= 0L) return 0
        val value = Math.round(part.toDouble() * 100.0 / whole.toDouble()).toInt()
        return value.coerceIn(0, 100)
    }

    /** 一个分桶（某个小时 / 某一天）的统计。 */
    data class BucketStat(val count: Int, val seconds: Long) {
        val isEmpty: Boolean get() = count == 0 && seconds <= 0L
    }

    /**
     * 一次汇总的结果，全部限定在 [range] 这个窗口内（[streakDays] 除外，它跨区间）。
     *
     * @param total        窗口内的观看条数
     * @param seconds      窗口内的观看秒数
     * @param buckets      每个格子的统计：24 小时档每小时一格，7 天 / 30 天档每天一格
     * @param topUps       最常看的 UP（按条数降序、同条数按时长降序）
     * @param finishedCount 看完的条数
     * @param quitCount    秒退的条数
     * @param judgedCount  总时长已知、能参与完播判定的条数
     * @param pgcCount     番剧 / 影视条数
     * @param archiveCount 投稿视频条数
     * @param previousSeconds 紧邻的**上一个同长度窗口**的秒数（环比用）
     * @param previousCount   上一个同长度窗口的条数
     * @param activeDays      窗口内有记录的自然日个数（本地时区），最多到窗口折合的天数
     *                        （7 天档跨两个自然日会数出 8 天，显示上夹到 7）
     * @param hourly          24 个钟点（本地时区）的分布，与区间长短无关，只看「几点在看」
     * @param peakHour        秒数最多的钟点（0..23），窗口里没有任何记录时 -1
     * @param peakHourSeconds 那个钟点的秒数
     * @param finishPercent   完播率百分比（0..100）；没有可判定记录时 -1（页面显示「—」）
     * @param finishedJudgedCount 可判定记录里看完的条数（[finishPercent] 的分子）
     * @param longest         窗口内单条观看时间最长的记录（秒数为 0 的不算），没有则 null
     * @param recent          窗口内最近看过的几条（同一视频只留最新一条、时间倒序）
     * @param streakDays      连续观看天数（含今天；今天没看则从昨天往前数），最多算 30 天
     * @param watchedToday    今天（本地时区）有没有看过 —— 「连续观看」到今天是到昨天，靠它判
     */
    data class Summary(
        val range: Range,
        val total: Int,
        val seconds: Long,
        val buckets: List<BucketStat>,
        val topUps: List<UpStat>,
        val finishedCount: Int,
        val quitCount: Int,
        val judgedCount: Int,
        val pgcCount: Int,
        val archiveCount: Int,
        val previousSeconds: Long = 0L,
        val previousCount: Int = 0,
        val activeDays: Int = 0,
        val hourly: List<BucketStat> = emptyList(),
        val peakHour: Int = -1,
        val peakHourSeconds: Long = 0L,
        val finishPercent: Int = -1,
        val finishedJudgedCount: Int = 0,
        val longest: WatchRecord? = null,
        val recent: List<WatchRecord> = emptyList(),
        val streakDays: Int = 0,
        val watchedToday: Boolean = false
    ) {
        val isEmpty: Boolean get() = total == 0

        /** 条均时长（秒）；没有记录时为 0。 */
        val averageSeconds: Long get() = if (total <= 0) 0L else seconds / total

        /** 有观看的钟点个数（24 小时档拿它当「活跃小时数」）。 */
        val activeHours: Int get() = hourly.count { it.count > 0 }
    }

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
     * 按 [range] 汇总。
     *
     * @param nowMs    当前时刻
     * @param offsetMs 本地时区偏移（毫秒）；分桶按「距现在多久」算，只有「活跃天数 / 高频钟点 /
     *                 连续天数」用到它，用来把时间戳归到本地的哪一天 / 哪个钟点
     * @param topN     最多列几个 UP
     * @param recentLimit 「最近在看」最多列几条
     */
    fun summarize(
        records: List<WatchRecord>?,
        nowMs: Long,
        offsetMs: Long,
        range: Range,
        topN: Int = 10,
        recentLimit: Int = RECENT_LIMIT
    ): Summary {
        val cutoff = nowMs - range.windowMs
        // 环比用的上一档：同长度、紧挨着当前窗口之前的那个窗口
        val previousCutoff = cutoff - range.windowMs
        val today = WatchReportPolicy.dayIndex(nowMs, offsetMs)
        val streakFloor = nowMs - STREAK_WINDOW_DAYS * WatchReportPolicy.DAY_MS

        var seconds = 0L
        var count = 0
        var previousSeconds = 0L
        var previousCount = 0
        // 每格同时记条数与秒数：时段页要画「看了多久」的横条并写出具体时长，不能只给条数
        val bucketCounts = IntArray(range.bucketCount)
        val bucketSeconds = LongArray(range.bucketCount)
        val hourCounts = IntArray(24)
        val hourSeconds = LongArray(24)
        val upCounts = HashMap<Long, Int>()
        val upSeconds = HashMap<Long, Long>()
        val activeDays = HashSet<Long>()
        val streakDays = HashSet<Long>()
        val recentCandidates = ArrayList<WatchRecord>()
        var finishedCount = 0
        var finishedJudged = 0
        var quitCount = 0
        var judgedCount = 0
        var pgcCount = 0
        var archiveCount = 0
        var longest: WatchRecord? = null

        for (record in records.orEmpty()) {
            val itemSeconds = record.seconds.coerceAtLeast(0L)
            val day = WatchReportPolicy.dayIndex(record.atMs, offsetMs)
            if (record.atMs >= streakFloor) streakDays.add(day)

            if (record.atMs < cutoff) {
                // 上一档只取条数与秒数，不参与任何「这一档」的展示
                if (record.atMs >= previousCutoff) {
                    previousSeconds += itemSeconds
                    previousCount++
                }
                continue
            }

            seconds += itemSeconds
            count++
            activeDays.add(day)

            val index = range.bucketIndex(record.atMs, nowMs)
            bucketCounts[index]++
            bucketSeconds[index] += itemSeconds

            val hour = WatchReportPolicy.hourOf(record.atMs, offsetMs)
            hourCounts[hour]++
            hourSeconds[hour] += itemSeconds

            if (record.upMid > 0L) {
                upCounts[record.upMid] = (upCounts[record.upMid] ?: 0) + 1
                upSeconds[record.upMid] = (upSeconds[record.upMid] ?: 0L) + itemSeconds
            }

            if (record.durationSeconds > 0L) {
                judgedCount++
                if (WatchReportPolicy.isFinished(itemSeconds, record.durationSeconds, record.finished)) {
                    finishedCount++
                    finishedJudged++
                }
                if (WatchReportPolicy.isQuitEarly(itemSeconds, record.durationSeconds)) quitCount++
            } else if (record.finished) {
                // 总时长未知但接口明确说看完了：算看完，但不进「可判定」的分母
                finishedCount++
            }

            if (record.pgc) pgcCount++ else archiveCount++

            if (itemSeconds > 0L) {
                // 单条最久：秒数相同取更近的那条（「最近看得最久」比「上个月那条」更值得说）
                val current = longest
                if (current == null ||
                    itemSeconds > current.seconds ||
                    (itemSeconds == current.seconds && record.atMs > current.atMs)
                ) {
                    longest = record
                }
                if (record.title.isNotEmpty()) recentCandidates.add(record)
            }
        }

        val topUps = upCounts.entries
            .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }
                .thenByDescending { upSeconds[it.key] ?: 0L }
                .thenBy { it.key })
            .take(topN.coerceAtLeast(1))
            .map { UpStat(upMid = it.key, count = it.value, seconds = upSeconds[it.key] ?: 0L) }

        // 「最近在看」：同一视频可能跨天出现多次，只留最新那条，否则列表会被同一部番刷屏
        recentCandidates.sortByDescending { it.atMs }
        val recent = ArrayList<WatchRecord>()
        val recentSeen = HashSet<String>()
        for (record in recentCandidates) {
            if (recent.size >= recentLimit.coerceAtLeast(1)) break
            if (recentSeen.add(record.identity)) recent.add(record)
        }

        // 最常看的钟点：秒数最多的一格；并列取较早的钟点（0..23 顺序扫，天然稳定）
        var peakHour = -1
        var peakHourSeconds = 0L
        for (hour in 0 until 24) {
            if (hourSeconds[hour] > peakHourSeconds) {
                peakHour = hour
                peakHourSeconds = hourSeconds[hour]
            }
        }

        var streak = 0
        var cursor = if (streakDays.contains(today)) today else today - 1L
        while (streak < STREAK_WINDOW_DAYS && streakDays.contains(cursor)) {
            streak++
            cursor--
        }

        return Summary(
            range = range,
            total = count,
            seconds = seconds,
            buckets = bucketCounts.indices.map { BucketStat(bucketCounts[it], bucketSeconds[it]) },
            topUps = topUps,
            finishedCount = finishedCount,
            quitCount = quitCount,
            judgedCount = judgedCount,
            pgcCount = pgcCount,
            archiveCount = archiveCount,
            previousSeconds = previousSeconds,
            previousCount = previousCount,
            // 滚动窗口会横跨「窗口天数 + 1」个自然日（如 7 天档从周二 15:00 到周二 15:00），
            // 直接给 size 会让 7 天档显示「活跃 8 天」；夹到窗口天数才和标题口径一致。
            activeDays = activeDays.size.coerceAtMost(range.windowDays),
            hourly = hourCounts.indices.map { BucketStat(hourCounts[it], hourSeconds[it]) },
            peakHour = peakHour,
            peakHourSeconds = peakHourSeconds,
            finishPercent = if (judgedCount > 0) percentOf(finishedJudged.toLong(), judgedCount.toLong()) else -1,
            finishedJudgedCount = finishedJudged,
            longest = longest,
            recent = recent,
            streakDays = streak,
            watchedToday = streakDays.contains(today)
        )
    }

    /** 「最近在看」默认列几条。 */
    const val RECENT_LIMIT: Int = 5

    /** 连续观看天数最多往前数几天（本地日志留 120 天，但 30 天以外的「连续」没有说服力）。 */
    const val STREAK_WINDOW_DAYS: Int = 30
}
