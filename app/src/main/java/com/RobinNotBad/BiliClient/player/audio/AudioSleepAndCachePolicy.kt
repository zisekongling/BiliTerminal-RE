package com.RobinNotBad.BiliClient.player.audio

/**
 * 睡眠定时器模式与状态（纯逻辑，零 Android 依赖）。
 */
enum class SleepTimerMode {
    OFF,
    END_OF_TRACK,
    COUNTDOWN
}

data class SleepTimerState(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    /** 倒计时到期时间戳（`elapsedRealtime` 毫秒）；非 COUNTDOWN 时为 0。 */
    val deadlineElapsedMs: Long = 0L
) {
    val isActive: Boolean get() = mode != SleepTimerMode.OFF

    fun remainingMs(nowElapsedMs: Long): Long = when (mode) {
        SleepTimerMode.COUNTDOWN -> (deadlineElapsedMs - nowElapsedMs).coerceAtLeast(0L)
        else -> 0L
    }

    fun isExpired(nowElapsedMs: Long): Boolean =
        mode == SleepTimerMode.COUNTDOWN && deadlineElapsedMs > 0L && nowElapsedMs >= deadlineElapsedMs
}

object AudioSleepTimerPolicy {
    /** 预设分钟档位。 */
    val PRESET_MINUTES = intArrayOf(15, 30, 45, 60)

    fun off(): SleepTimerState = SleepTimerState(SleepTimerMode.OFF, 0L)

    fun endOfTrack(): SleepTimerState = SleepTimerState(SleepTimerMode.END_OF_TRACK, 0L)

    fun countdownMinutes(minutes: Int, nowElapsedMs: Long): SleepTimerState {
        if (minutes <= 0) return off()
        return SleepTimerState(SleepTimerMode.COUNTDOWN, nowElapsedMs + minutes * 60_000L)
    }

    fun formatShort(state: SleepTimerState, nowElapsedMs: Long): String = when (state.mode) {
        SleepTimerMode.OFF -> ""
        SleepTimerMode.END_OF_TRACK -> "1首"
        SleepTimerMode.COUNTDOWN -> {
            val sec = ((state.remainingMs(nowElapsedMs) + 999L) / 1000L).coerceAtLeast(0L)
            val m = sec / 60L
            val s = sec % 60L
            if (m >= 10L) "${m}m" else String.format("%d:%02d", m, s)
        }
    }
}

/**
 * 听歌预缓存（LRU 文件缓存）的纯策略。
 */
data class AudioCacheEntry(
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

object AudioPrefetchCachePolicy {
    const val DEFAULT_MAX_MB = 80
    val LIMIT_OPTIONS_MB = intArrayOf(40, 80, 160, 300)

    /** 触发下一首预取的播放进度门槛：播满 8 秒或超过 10%（避免连切刷请求）。 */
    const val PREFETCH_MIN_POSITION_MS = 8_000L
    const val PREFETCH_MIN_RATIO = 0.10f

    /** 在线 URL 解析缓存保鲜期（10 分钟，远小于 B 站 120 分钟签名寿命）。 */
    const val URL_CACHE_TTL_MS = 10 * 60_000L

    /** 连续失败熔断上限：防止离线时一路空转把整条队列跳空。 */
    const val MAX_CONSECUTIVE_FAILURES = 3

    /** 单曲预缓存文件上限（35MB，防止 4 小时 ASMR 音频把整块缓存目录直接撑满）。 */
    const val MAX_SINGLE_FILE_BYTES = 35L * 1024L * 1024L

    fun shouldTriggerPrefetch(positionMs: Long, durationMs: Long): Boolean {
        if (positionMs <= 0L) return false
        if (positionMs >= PREFETCH_MIN_POSITION_MS) return true
        return durationMs > 0L && positionMs.toFloat() / durationMs.toFloat() >= PREFETCH_MIN_RATIO
    }

    /**
     * 计算超出 [maxBytes] 后需要按 LRU 顺序淘汰的文件名列表。
     *
     * [protectedName]（当前正在播放的缓存文件）永远不会被淘汰。
     */
    fun planEviction(
        entries: List<AudioCacheEntry>,
        maxBytes: Long,
        protectedName: String? = null
    ): List<String> {
        if (maxBytes <= 0L) {
            return entries.filter { it.name != protectedName }.map { it.name }
        }
        var total = 0L
        for (e in entries) total += e.sizeBytes.coerceAtLeast(0L)
        if (total <= maxBytes) return emptyList()

        val sorted = entries
            .filter { it.name != protectedName }
            .sortedBy { it.lastModifiedMs }
        val toDelete = ArrayList<String>()
        for (e in sorted) {
            if (total <= maxBytes) break
            toDelete.add(e.name)
            total -= e.sizeBytes.coerceAtLeast(0L)
        }
        return toDelete
    }

    fun formatSizeMb(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        val mb = safe / (1024.0 * 1024.0)
        return String.format("%.1f MB", mb)
    }
}
