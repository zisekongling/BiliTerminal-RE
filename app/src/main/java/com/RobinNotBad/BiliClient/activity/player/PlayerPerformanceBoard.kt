package com.RobinNotBad.BiliClient.activity.player

import android.graphics.Color
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/** 仅在调试包中创建。主线程读取同一份播放器快照供看板与报告使用。 */
internal class PlayerPerformanceBoard(private val activity: PlayerActivity) {
    private val density = activity.resources.displayMetrics.density
    private val panel = label()
    private val export = label()
    private var expanded = false
    private val samples = ArrayDeque<Sample>()
    private val clock = PlayerPerfClock()
    private var nextPssMs = 0L
    private var measuring = false
    private var pssKb = 0

    private fun label() = TextView(activity).apply {
        textSize = 11f
        setTextColor(Color.WHITE)
        setBackgroundColor(0xb0202530.toInt())
        val horizontal = (7 * density).toInt()
        val vertical = (4 * density).toInt()
        setPadding(horizontal, vertical, horizontal, vertical)
    }

    fun install() {
        panel.setText(R.string.player_perf_fps)
        panel.setOnClickListener { setExpanded(!expanded) }
        panel.setOnLongClickListener { activity.chooseInput(); true }
        export.setText(R.string.player_perf_export)
        export.setOnClickListener { exportReport() }
        export.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> alignPanel() }
        activity.addContentView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (12 * density).toInt()
        })
        activity.addContentView(export, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            topMargin = (12 * density).toInt()
            rightMargin = (8 * density).toInt()
        })
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!expanded || activity.board !== this@PlayerPerformanceBoard || activity.isFinishing) return
            if (panel.isShown) refresh() else interrupt()
            panel.postDelayed(this, 1000)
        }
    }

    fun setExpanded(value: Boolean) {
        expanded = value
        alignPanel()
        panel.removeCallbacks(tick)
        if (expanded) tick.run() else {
            interrupt()
            panel.setText(R.string.player_perf_fps)
        }
    }

    private fun alignPanel() {
        panel.translationY = if (expanded) export.height + 2 * density else 0f
    }

    fun interrupt() = clock.reset()

    private data class Sample(
        val timestamp: Long, val elapsedMs: Long, val positionMs: Long, val group: String,
        val decodeFps: Float, val outputFps: Float, val requested: Float, val rate: Float,
        val vCacheMs: Long, val aCacheMs: Long, val pssKb: Int, val avDelay: Float, val avDiff: Float,
        val interval: PlayerPerfClock.Interval
    )

    fun refresh(): Unit = with(activity) {
        if (!expanded) return@with
        val mp = ijkPlayer
        val path = if (mp != null) playPathName(mp) + " · " + rendererName(mp) else "IJK"
        val state = when {
            playerError -> R.string.player_perf_error
            mp == null || !isPrepared -> R.string.text_download_preparing
            finishWatching -> R.string.player_perf_ended
            isSeeking || intendedSeekTargetMs >= 0 -> R.string.player_perf_seeking
            !isPlaying || !isInForeground -> R.string.player_perf_paused
            isBuffering -> R.string.uitext_playeractivity_029
            !isAudioOnlyMode && !isLocalAudioFile && firstFrameStartMs > 0L && firstFrameCostMs < 0L ->
                R.string.text_download_preparing
            else -> 0
        }
        val stats = if (mp == null || state != 0) {
            interrupt()
            getString(state)
        } else runCatching {
            if (mp.isPlaying) readStats(mp) else {
                interrupt()
                getString(R.string.player_perf_paused)
            }
        }.getOrElse {
            interrupt()
            getString(R.string.player_perf_unavailable)
        }
        val hint = if (vodRouting.fetchingTracks) getString(R.string.player_perf_fetching)
            else if (debugVod()) getString(R.string.player_perf_switch) else ""
        panel.text = listOf(path, stats, streamInfo, hint).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun readStats(mp: IjkMediaPlayer): String = with(activity) {
        val decoder = getString(when (mp.videoDecoder) {
            1 -> R.string.player_perf_sw
            2 -> R.string.player_perf_hw
            else -> R.string.player_perf_unknown
        })
        val decode = mp.videoDecodeFramesPerSecond
        val output = mp.videoOutputFramesPerSecond
        val video = mp.videoCachedDuration
        val audio = mp.audioCachedDuration
        val delay = mp.avDelay
        val diff = mp.avDiff
        val now = SystemClock.elapsedRealtime()
        val position = mp.currentPosition + dashStartMs
        val requested = if (longPressBoostSpeed > 0f) longPressBoostSpeed else currentSpeed
        val group = "${playPathName(mp)} / ${rendererName(mp)} / $decoder / $requested×"
        val interval = clock.record(now, position, Process.getElapsedCpuTime(), group, isLiveMode)
        if (interval != null) {
            if (samples.size == 900) samples.removeFirst()
            samples.addLast(Sample(System.currentTimeMillis(), now, position, group, decode, output, requested,
                mp.getSpeed(requested), video, audio, pssKb, delay, diff, interval))
            measurePss(now)
        }
        val first = if (firstFrameCostMs >= 0L) "$firstFrameCostMs ms" else "—"
        String.format(Locale.US, getString(R.string.player_perf_stats), mp.videoWidth, mp.videoHeight, decoder,
            decode, output, video, audio, delay * 1000f, diff * 1000f, first)
    }

    private fun measurePss(now: Long) {
        if (measuring || now < nextPssMs) return
        nextPssMs = now + 5000L
        measuring = true
        CenterThreadPool.run {
            val result = runCatching {
                val memory = Debug.MemoryInfo()
                Debug.getMemoryInfo(memory)
                memory.totalPss
            }.getOrDefault(0)
            activity.runOnUiThread {
                pssKb = result
                measuring = false
            }
        }
    }

    fun exportReport() {
        if (!export.isEnabled) return
        val now = Date()
        val header = header(now)
        val snapshot = samples.toList()
        export.isEnabled = false
        CenterThreadPool.run {
            val result = runCatching {
                val name = "perf-report-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now) + ".txt"
                val file = File(activity.getExternalFilesDir(null) ?: activity.filesDir, name)
                file.writeText(report(header, snapshot))
                file
            }
            activity.runOnUiThread {
                if (activity.board !== this) return@runOnUiThread
                export.isEnabled = true
                result.onSuccess {
                    Logu.i("播放", "性能报告> $it")
                    activity.noticeStats(activity.getString(R.string.player_perf_exported, it))
                }.onFailure {
                    activity.noticeStats(activity.getString(R.string.player_perf_failed, it.message.orEmpty()))
                }
            }
        }
    }

    private fun header(now: Date): String = with(activity) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()
        buildString {
            appendLine(getString(R.string.player_perf_header, time, Build.MANUFACTURER, Build.MODEL,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT, version))
            val mp = ijkPlayer
            if (mp != null && isPrepared) {
                appendLine(getString(R.string.player_perf_current, playPathName(mp), rendererName(mp),
                    mp.videoWidth, mp.videoHeight))
                if (mp === vodRouting.owner && !isAudioOnlyMode) {
                    val decoder = runCatching { mp.mediaInfo }.getOrNull()
                    val name = listOfNotNull(decoder?.mVideoDecoder, decoder?.mVideoDecoderImpl)
                        .map { it.trim() }.filter { it.isNotBlank() }.joinToString(" / ")
                    if (name.isNotEmpty()) appendLine(getString(R.string.player_perf_decoder, name))
                }
                if (firstFrameCostMs >= 0L) appendLine(getString(R.string.player_perf_first, firstFrameCostMs))
            }
        }
    }

    private fun report(header: String, snapshot: List<Sample>) = buildString {
        append(header)
        appendLine(activity.getString(R.string.player_perf_notes))
        if (snapshot.isEmpty()) {
            appendLine(activity.getString(R.string.player_perf_empty))
            return@buildString
        }
        appendLine(activity.getString(R.string.player_perf_summary))
        snapshot.groupBy { it.group }.forEach { (group, list) ->
            val elapsed = list.sumOf { it.interval.durationMs }
            val change = list.sumOf { it.interval.advanceMs }
            val cpu = list.map { it.interval.cpuPct }.filter { it >= 0f }
            val pss = list.map { it.pssKb }.filter { it > 0 }
            appendLine("[$group]")
            appendLine(format(R.string.player_perf_count, list.size, elapsed / 1000f))
            if (elapsed > 0 && change > 0) appendLine(format(R.string.player_perf_rate, change.toDouble() / elapsed))
            if (cpu.isNotEmpty()) appendLine(format(R.string.player_perf_cpu, cpu.average(), cpu.maxOrNull()))
            appendLine(format(R.string.player_perf_decode, list.map { it.decodeFps }.average(), list.minOf { it.decodeFps }))
            appendLine(format(R.string.player_perf_output, list.map { it.outputFps }.average(), list.minOf { it.outputFps }))
            appendLine(format(R.string.player_perf_cache, list.map { it.vCacheMs }.average(), list.map { it.aCacheMs }.average()))
            if (pss.isNotEmpty()) appendLine(format(R.string.player_perf_memory, pss.average() / 1024, pss.maxOf { it } / 1024f))
            appendLine(format(R.string.player_perf_clock, list.map { it.avDelay }.average() * 1000, list.map { it.avDiff }.average() * 1000))
        }
        appendLine()
        appendLine(activity.getString(R.string.text_player_perf_samples))
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        snapshot.forEach { s ->
            appendLine(String.format(Locale.US,
                "%s | %s | %.1f | %.1f | %d | %d | %.0f | %.0f | %.0f | %.0f | %.2f | %.2f | %d | %d | %d",
                fmt.format(Date(s.timestamp)), s.group, s.decodeFps, s.outputFps, s.vCacheMs, s.aCacheMs,
                s.interval.cpuPct, s.pssKb / 1024f, s.avDelay * 1000f, s.avDiff * 1000f, s.rate, s.requested,
                s.positionMs, s.elapsedMs, s.interval.durationMs))
        }
    }

    private fun format(id: Int, vararg args: Any?) = String.format(Locale.US, activity.getString(id), *args)
}
