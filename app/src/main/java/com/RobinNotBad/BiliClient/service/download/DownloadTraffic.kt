package com.RobinNotBad.BiliClient.service.download

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 每轮队列固定分配连接数，避免任务增减改变正在续传的分片边界。 */
internal class DownloadTraffic(
    private val wallNow: () -> Long = System::currentTimeMillis,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    companion object {
        const val DEFAULT_CONNECTIONS = 6
        private const val MIN_DELAY_MS = 1_000L
        private const val MAX_DELAY_MS = 300_000L
        private const val DEFAULT_DELAY_MS = 15_000L
        private val httpDateFormats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
            "EEEE, dd-MMM-yy HH:mm:ss 'GMT'",
            "EEE MMM d HH:mm:ss yyyy",
        )
        private val gmt = TimeZone.getTimeZone("GMT")
        private val repeatedSpaces = Regex(" +")
        fun limit(value: Int) = value.coerceIn(1, 64)
    }

    class Plan(connections: Int, parallel: Int, requested: Int) {
        val tasks = parallel.coerceIn(1, minOf(10, limit(connections)))
        val split = requested.coerceIn(1, limit(connections) / tasks)
    }

    @Volatile private var deadline: Long? = null

    @Synchronized
    fun observe(status: Int, retryAfter: String?) {
        if (status != 429 && (status != 503 || retryAfter == null)) return
        val next = now() + retryDelayMs(retryAfter)
        deadline = maxOf(deadline ?: next, next)
    }

    private fun retryDelayMs(value: String?): Long {
        val header = value?.trim()?.takeIf { it.isNotEmpty() } ?: return DEFAULT_DELAY_MS
        header.toLongOrNull()?.let {
            return it.coerceIn(MIN_DELAY_MS / 1_000L, MAX_DELAY_MS / 1_000L) * 1_000L
        }
        // 超长的纯数字仍是有效秒数，不应因 Long 溢出而缩短等待。
        if (header.all { it in '0'..'9' }) return MAX_DELAY_MS
        val wallTime = wallNow()
        val retryAt = parseHttpDate(header, wallTime) ?: return DEFAULT_DELAY_MS
        // 只在收到响应时用墙上时间解释 HTTP 日期，其后用单调时钟等剩余量。
        return (retryAt - wallTime).coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
    }

    private fun parseHttpDate(value: String, wallTime: Long): Long? {
        // RFC 9110 HTTP-date：首选 IMF-fixdate，也接收两种旧格式；不依赖设备语言/时区或 API 26。
        for ((index, pattern) in httpDateFormats.withIndex()) {
            val format = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = gmt
                isLenient = false
                if (index == 1) {
                    set2DigitYearStart(Calendar.getInstance(gmt, Locale.US).apply {
                        timeInMillis = wallTime
                        add(Calendar.YEAR, -50)
                    }.time)
                }
            }
            // asctime 的一位日期前有两个空格；统一为 java.text 支持的一个。
            val text = if (index == 2) value.replace(repeatedSpaces, " ") else value
            val pos = ParsePosition(0)
            val date: Date? = format.parse(text, pos)
            if (date != null && pos.index == text.length) return date.time
        }
        return null
    }

    fun remainingMs(): Long = deadline?.let { (it - now()).coerceAtLeast(0L) } ?: 0L
}
