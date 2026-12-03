package com.RobinNotBad.BiliClient.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.HashMap
import java.util.Locale

/**
 * 时间格式化的统一入口。
 *
 * 合并自原先 11 处各自 `new SimpleDateFormat(...)` 的实现（分布在 `api/`、`model/`、`adapter/`、
 * `ui/widget/`、`activity/`）；其中 `NoticeHolder`、`TextClock`、`HistoryVideoCardAdapter` 三处
 * 是**静态实例**，多线程共用同一个 `SimpleDateFormat` 本身就是线程不安全的。
 *
 * 这里按「模式 + Locale」把实例缓存在 **ThreadLocal** 里：
 * 既省掉重复构造的开销（`SimpleDateFormat` 构造要查 Locale 数据，在手表端弱 CPU 上尤其明显，
 * 而 `NoticeHolder` / `TimelineAdapter` / `HistoryVideoCardAdapter` 都是在
 * `onBindViewHolder` 这种会被滚动高频触发的路径上调用的），又保证每个线程各自持有实例。
 *
 * 所有入参统一为 **epoch 毫秒**；调用方原本传秒的，请自行 `* 1000`（保持各处原有换算不变）。
 */
object TimeUtil {

    const val PATTERN_DATE = "yyyy-MM-dd"
    const val PATTERN_TIME = "HH:mm"
    const val PATTERN_DATE_TIME = "yyyy-MM-dd HH:mm"
    const val PATTERN_DATE_TIME_SEC = "yyyy-MM-dd HH:mm:ss"

    /**
     * 12 小时制（`hh`）。
     *
     * 这是**历史遗留**：`AppInfoApi` 的赞助名单时间一直在用它，同文件另一处却用的是 24 小时制。
     * 改成 `HH` 会直接改变用户看到的文案，因此这里原样保留，不顺手"修正"。
     */
    const val PATTERN_DATE_TIME_12H = "yyyy-MM-dd hh:mm"

    /** `MM-dd HH:mm`——同年不同天时省掉年份（私信气泡，见 [formatChatTime]）。 */
    const val PATTERN_MONTH_DAY_TIME = "MM-dd HH:mm"

    // 不用 ThreadLocal.withInitial(...) —— 它依赖 java.util.function（API 24 才有），minSdk 19 的 API 19~23 上会 NoClassDefFoundError
    private val cache = object : ThreadLocal<HashMap<String, SimpleDateFormat>>() {
        override fun initialValue(): HashMap<String, SimpleDateFormat> = HashMap()
    }

    /**
     * 按 [pattern] 格式化 [millis]（epoch 毫秒）。
     *
     * [locale] 默认跟随系统；需要固定语言环境的调用方显式传入（原实现的 Locale 差异已逐处保留）。
     */
    @JvmStatic
    @JvmOverloads
    fun format(millis: Long, pattern: String, locale: Locale = Locale.getDefault()): String {
        val key = pattern + '|' + locale.toString()
        val map = cache.get()!!
        var simpleDateFormat = map[key]
        if (simpleDateFormat == null) {
            simpleDateFormat = SimpleDateFormat(pattern, locale)
            map[key] = simpleDateFormat
        }
        return simpleDateFormat.format(Date(millis))
    }

    /** `yyyy-MM-dd` */
    @JvmStatic
    @JvmOverloads
    fun formatDate(millis: Long, locale: Locale = Locale.getDefault()): String =
        format(millis, PATTERN_DATE, locale)

    /** `HH:mm` */
    @JvmStatic
    @JvmOverloads
    fun formatTime(millis: Long, locale: Locale = Locale.getDefault()): String =
        format(millis, PATTERN_TIME, locale)

    /**
     * 播放位置（`mm:ss`，满一小时给 `h:mm:ss`）。
     *
     * 和 [formatTime] 的 `HH:mm` 不是一回事：那个是**钟点**，这个是**从 0 起算的时长**，
     * 直接拿 SimpleDateFormat 做不到（超过 24 分钟的秒数会被进位掉）。
     * 入参毫秒；负数或 0（脏数据）按 00:00 处理。AI 总结的章节时间戳用得上。
     */
    @JvmStatic
    fun formatPlayPosition(millis: Long): String {
        val totalSec = if (millis <= 0L) 0L else millis / 1000
        val hour = totalSec / 3600
        val minute = totalSec % 3600 / 60
        val second = totalSec % 60
        return if (hour > 0) String.format(Locale.US, "%d:%02d:%02d", hour, minute, second)
        else String.format(Locale.US, "%02d:%02d", minute, second)
    }

    /** `yyyy-MM-dd HH:mm` */
    @JvmStatic
    @JvmOverloads
    fun formatDateTime(millis: Long, locale: Locale = Locale.getDefault()): String =
        format(millis, PATTERN_DATE_TIME, locale)

    /** `yyyy-MM-dd HH:mm:ss` */
    @JvmStatic
    @JvmOverloads
    fun formatDateTimeSec(millis: Long, locale: Locale = Locale.getDefault()): String =
        format(millis, PATTERN_DATE_TIME_SEC, locale)

    /**
     * 聊天/私信气泡上的时间标签（反馈 #267）：当天只给 `HH:mm`，今年内给 `MM-dd HH:mm`，
     * 跨年才带年份。
     *
     * 手表屏只有两百多 dp 宽，气泡上方那一行已经有昵称，满格式 `yyyy-MM-dd HH:mm` 会把昵称挤掉。
     * 入参是 **epoch 毫秒**（`PrivateMessage.timestamp` 是秒，调用方自己 ×1000）；
     * 时间戳 (le 0) 返回空串，让调用方整块隐藏，别显示成 1970。
     *
     * [nowMillis] 只为单测留的口子，默认取当前时间。
     */
    @JvmStatic
    @JvmOverloads
    fun formatChatTime(millis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (millis <= 0L) return ""
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return when {
            then.get(Calendar.YEAR) != now.get(Calendar.YEAR) -> formatDateTime(millis)
            then.get(Calendar.DAY_OF_YEAR) != now.get(Calendar.DAY_OF_YEAR) ->
                format(millis, PATTERN_MONTH_DAY_TIME)
            else -> formatTime(millis)
        }
    }

    /**
     * 私信**会话列表**右上角的时间（反馈 #295）。
     *
     * 会话接口给的 `session_ts` 是**微秒**（同一次响应里 `PrivateMessage.timestamp` 却是秒，
     * 两个单位并存），这里先换算成毫秒再交给 [formatChatTime]，两处时间的口径才一致。
     * 微秒为 0 或负数时返回空串，调用方据此整块隐藏标签。
     */
    @JvmStatic
    @JvmOverloads
    fun formatSessionMicros(micros: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (micros <= 0L) return ""
        return formatChatTime(micros / 1000L, nowMillis)
    }
}
