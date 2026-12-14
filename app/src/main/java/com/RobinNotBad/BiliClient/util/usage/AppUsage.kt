package com.RobinNotBad.BiliClient.util.usage

import org.json.JSONObject

/**
 * 「使用 App 的时长」的聚合与编解码（纯函数，可 JVM 单测）。
 *
 * <h3>为什么按小时落格</h3>
 * 报告页有「24 小时」档，只按天存就算不出这一档；按小时存（每格 = 本地时区的一个整点）
 * 向上能按天求和、向下能切 24 小时窗口，40 天的数据也只有几百个格子。
 *
 * <h3>窗口与观看报告略有出入</h3>
 * [summarize] 的窗口是「最近 N 个整点（含当前这一小时）」，不是精确的 `now - N 小时`：
 * 格子就是小时，精确到分钟没有意义。文案里写着「按整点统计」，最多差一小时。
 *
 * <h3>与观看时长的关系</h3>
 * 观看时长是「真的在播」的秒数，使用时长是「App 在前台」的秒数，前者是后者的子集。
 * 两者相减就是「刷动态 / 翻评论 / 调设置」的时间——但只在同一段历史都记过的时候才成立，
 * 所以页面上要判「观看时长是否超过了使用时长」（历史补档能补到本机没记过的日子）。
 */
object AppUsage {

    /** 一小时的毫秒数。 */
    const val HOUR_MS: Long = 3_600_000L

    /** 一天的毫秒数。 */
    const val DAY_MS: Long = 86_400_000L

    /**
     * 保留多少小时。
     *
     * 报告最长 30 天（720 格），留 40 天是给「跨月后还能看环比」的余量；
     * 再长只会让 SharedPreferences 里那串 JSON 无谓变大（手表是 eMMC）。
     */
    const val KEEP_HOURS: Long = 40L * 24L

    /**
     * 时间戳落在「本地时区的第几个小时」。
     *
     * 用 [Math.floorDiv] 而不是 `/`：设备时钟被拨到 1970 之前时截断除法会把同一小时算错
     * （与 `WatchReportPolicy.dayIndex` 同一条教训）。
     */
    fun hourIndex(atMs: Long, offsetMs: Long): Long = Math.floorDiv(atMs + offsetMs, HOUR_MS)

    /** 时间戳落在「本地时区的第几天」（小时键除 24 即得，负数同样成立）。 */
    fun dayIndex(atMs: Long, offsetMs: Long): Long = Math.floorDiv(atMs + offsetMs, DAY_MS)

    /** 往某一格加秒数；秒数非正时原样返回（不改入参）。 */
    fun add(buckets: Map<Long, Long>, hour: Long, seconds: Long): Map<Long, Long> {
        if (seconds <= 0L) return buckets
        val result = HashMap<Long, Long>(buckets.size + 1)
        result.putAll(buckets)
        result[hour] = (result[hour] ?: 0L) + seconds
        return result
    }

    /** 丢掉早于「保留窗口」的格子。 */
    fun trim(
        buckets: Map<Long, Long>,
        nowMs: Long,
        offsetMs: Long,
        keepHours: Long = KEEP_HOURS
    ): Map<Long, Long> {
        val oldest = hourIndex(nowMs, offsetMs) - keepHours + 1L
        val result = HashMap<Long, Long>(buckets.size)
        for ((hour, seconds) in buckets) {
            if (hour >= oldest && seconds > 0L) result[hour] = seconds
        }
        return result
    }

    /**
     * 一个窗口内的使用时长汇总。
     *
     * @param seconds     窗口内的使用秒数
     * @param activeHours 有使用的整点个数（24 小时档拿它说「几个小时在用」）
     * @param activeDays  有使用的自然日个数（日均按它算，不按窗口总天数——刚开始统计时才公平）
     */
    data class Summary(
        val seconds: Long,
        val activeHours: Int,
        val activeDays: Int
    ) {
        val isEmpty: Boolean get() = seconds <= 0L

        /** 有使用的那些日子的平均使用时长（秒）；没有使用时为 0。 */
        val averagePerActiveDay: Long get() = if (activeDays <= 0) 0L else seconds / activeDays
    }

    /** 空结果（窗口里没有任何使用记录）。 */
    val EMPTY: Summary = Summary(0L, 0, 0)

    /**
     * 汇总最近 [windowHours] 个整点（含当前这一小时）。
     *
     * @param windowHours 24 / 168 / 720，与 `WatchReport.Range.hours` 同值
     */
    fun summarize(
        buckets: Map<Long, Long>?,
        nowMs: Long,
        offsetMs: Long,
        windowHours: Long
    ): Summary {
        val map = buckets ?: return EMPTY
        if (windowHours <= 0L) return EMPTY
        val endHour = hourIndex(nowMs, offsetMs)
        val startHour = endHour - windowHours + 1L

        var seconds = 0L
        var activeHours = 0
        val days = HashSet<Long>()
        for ((hour, value) in map) {
            if (hour < startHour || hour > endHour) continue
            if (value <= 0L) continue
            seconds += value
            activeHours++
            days.add(Math.floorDiv(hour, 24L))
        }
        return Summary(seconds, activeHours, days.size)
    }

    /**
     * 编码成 JSON 对象（键是小时序号，值是秒数）；空表编码成空串。
     *
     * 键名就是数字，不用再包一层 `{"h":…,"s":…}`：这份数据一小时一行，
     * 包一层会让每个格子的开销翻倍。
     */
    fun encode(buckets: Map<Long, Long>?): String {
        if (buckets.isNullOrEmpty()) return ""
        val json = JSONObject()
        for ((hour, seconds) in buckets) {
            if (seconds <= 0L) continue
            json.put(hour.toString(), seconds)
        }
        return json.toString()
    }

    /**
     * 解码。空串 / 坏 JSON / 非数字键一律当「没记录」处理，绝不抛；
     * 单条脏数据只丢它自己，不把整份历史清空（与 `WatchLogCodec.decode` 同一口径）。
     */
    fun decode(raw: String?): Map<Long, Long> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val json = try {
            JSONObject(raw)
        } catch (e: Exception) {
            return emptyMap()
        }
        val result = HashMap<Long, Long>(json.length())
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val hour = key.toLongOrNull() ?: continue
            val seconds = json.optLong(key, 0L)
            if (seconds > 0L) result[hour] = seconds
        }
        return result
    }
}
