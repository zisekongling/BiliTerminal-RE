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

    /** 一个分桶（某个小时 / 某一天）的统计。 */
    data class BucketStat(val count: Int, val seconds: Long) {
        val isEmpty: Boolean get() = count == 0 && seconds <= 0L
    }

    /**
     * 一次汇总的结果，全部限定在 [range] 这个窗口内。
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
        val archiveCount: Int
    ) {
        val isEmpty: Boolean get() = total == 0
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
     * @param offsetMs 本地时区偏移（毫秒）；分桶改按「距现在多久」算后实际不再用到，
     *                 保留在签名里是为了不破坏调用方，日后若要按自然日分桶可以接回来
     * @param topN     最多列几个 UP
     */
    fun summarize(
        records: List<WatchRecord>?,
        nowMs: Long,
        offsetMs: Long,
        range: Range,
        topN: Int = 10
    ): Summary {
        val cutoff = nowMs - range.windowMs

        var seconds = 0L
        var count = 0
        // 每格同时记条数与秒数：时段页要画「看了多久」的横条并写出具体时长，不能只给条数
        val bucketCounts = IntArray(range.bucketCount)
        val bucketSeconds = LongArray(range.bucketCount)
        val upCounts = HashMap<Long, Int>()
        val upSeconds = HashMap<Long, Long>()
        var finishedCount = 0
        var quitCount = 0
        var judgedCount = 0
        var pgcCount = 0
        var archiveCount = 0

        for (record in records.orEmpty()) {
            // 窗口外直接跳过；「未来」的记录（设备时钟被拨快）天然满足 atMs >= cutoff，
            // 照样计入，不会从任何一档里漏掉
            if (record.atMs < cutoff) continue

            val itemSeconds = record.seconds.coerceAtLeast(0L)
            seconds += itemSeconds
            count++

            val index = range.bucketIndex(record.atMs, nowMs)
            bucketCounts[index]++
            bucketSeconds[index] += itemSeconds

            if (record.upMid > 0L) {
                upCounts[record.upMid] = (upCounts[record.upMid] ?: 0) + 1
                upSeconds[record.upMid] = (upSeconds[record.upMid] ?: 0L) + itemSeconds
            }

            if (record.durationSeconds > 0L) {
                judgedCount++
                if (WatchReportPolicy.isFinished(itemSeconds, record.durationSeconds, record.finished)) finishedCount++
                if (WatchReportPolicy.isQuitEarly(itemSeconds, record.durationSeconds)) quitCount++
            } else if (record.finished) {
                // 总时长未知但接口明确说看完了：算看完，但不进「可判定」的分母
                finishedCount++
            }

            if (record.pgc) pgcCount++ else archiveCount++
        }

        val topUps = upCounts.entries
            .sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }
                .thenByDescending { upSeconds[it.key] ?: 0L }
                .thenBy { it.key })
            .take(topN.coerceAtLeast(1))
            .map { UpStat(upMid = it.key, count = it.value, seconds = upSeconds[it.key] ?: 0L) }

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
            archiveCount = archiveCount
        )
    }
}
