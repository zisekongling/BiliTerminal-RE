package com.RobinNotBad.BiliClient.service.download

import android.content.*
import android.net.ConnectivityManager
import android.os.*
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.api.WatchLaterApi
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys as K
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil as P
import java.util.concurrent.atomic.AtomicBoolean

/** 前台串行选稿。只记录一条自动任务，手动暂停的任务不自动恢复。 */
internal object SmartCache {
    private val app get() = BiliTerminal.context!!
    private val prefs by lazy { app.getSharedPreferences("smart_queue", Context.MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean()
    @Volatile private var visible = false
    @Volatile private var next = 0L
    private var authorCursor = 0
    private var laterCursor = 0
    private val enabled get() = P.getBoolean(K.SMART_CACHE, false)
    private val limit get() = P.getInt(K.SMART_LIMIT, 512)
    private val user get() = P.getLong("mid", 0L)
    private val id get() = prefs.getLong("id", -1L)

    fun foreground(value: Boolean) {
        visible = value
        handler.removeCallbacks(scan)
        if (visible && enabled) handler.postDelayed(scan, 2000)
    }

    fun refresh() {
        next = 0L
        handler.post { foreground(visible) }
    }

    @Suppress("DEPRECATION")
    private fun ready(): Boolean = runCatching {
        if (!visible || !enabled) return false
        val net = (app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo
        if (net?.isConnected != true) return false
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        SmartCachePolicy.allowed(visible, (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            net.type == ConnectivityManager.TYPE_WIFI, net.type == ConnectivityManager.TYPE_MOBILE,
            P.getBoolean(K.SMART_UNPLUGGED, false), P.getBoolean(K.SMART_MOBILE, false))
    }.getOrDefault(false)

    private val scan = object : Runnable {
        override fun run() {
            if (!visible || !enabled) return
            handler.postDelayed(this, 30000)
            if (SystemClock.elapsedRealtime() < next || !busy.compareAndSet(false, true)) return
            CenterThreadPool.run {
                try {
                    if (ready() && !DownloadService.started) checkQueue()
                } catch (e: Exception) {
                    android.util.Log.w("SmartCache", e.javaClass.simpleName)
                } finally {
                    busy.set(false)
                }
            }
        }
    }

    private const val UNKNOWN_SIZE_RETRY_MS = 1800_000L
    private const val CAPACITY_RETRY_MS = 300_000L

    fun claim(task: Long, aid: Long) = prefs.edit().putLong("id", task).putLong("aid", aid)
        .putLong("owner", user).remove("wait").remove("wait_bytes").remove("wait_until").commit()

    private fun clearWait() {
        prefs.edit().remove("wait").remove("wait_bytes").remove("wait_until").apply()
    }

    private fun markWait(bytes: Long?) {
        val edit = prefs.edit().putBoolean("wait", true)
        val now = System.currentTimeMillis()
        if (bytes != null && bytes > 0L) {
            edit.putLong("wait_bytes", bytes).putLong("wait_until", now + CAPACITY_RETRY_MS)
        } else if (bytes != null) {
            edit.remove("wait_bytes").putLong("wait_until", now + UNKNOWN_SIZE_RETRY_MS)
        } else {
            edit.remove("wait_bytes").remove("wait_until")
        }
        edit.apply()
    }

    private fun matches(row: DownloadSection) = row.id == id && row.aid == prefs.getLong("aid", -1L)

    /** 是否是智能缓存的自动任务；成功时不弹提示、不把提示让给手动缓存。 */
    fun isAutomatic(row: DownloadSection): Boolean = SmartCachePolicy.isAutomaticTask(
        row.id, row.aid, id, prefs.getLong("aid", -1L), prefs.getLong("owner", -1L), user)

    private fun clearOwnership() {
        prefs.edit().remove("id").remove("aid").apply()
    }

    /** 这个任务已经被删除（用户手动删或失败被重下替换）时忘掉认领关系，避免 id 复用后误判。 */
    fun forget(task: Long) {
        if (prefs.getLong("id", -1L) == task) clearOwnership()
    }

    /** 自动任务已失败收尾：解除认领，之后手动重下同一稿件按手动缓存正常提示。 */
    fun failed(row: DownloadSection) {
        if (!matches(row)) return
        clearWait()
        clearOwnership()
    }

    private val recycle get() = P.getBoolean(K.SMART_RECYCLE, false)
    private val records by lazy { app.getSharedPreferences("smart_completed", Context.MODE_PRIVATE) }

    fun completed(row: DownloadSection) {
        if (!matches(row)) return
        clearWait()
        clearOwnership()
        runCatching {
            val dir = row.peekPath()
            val files = snapshot(dir) ?: return
            val known = setOf("video.mp4", "audio.m4a", "cover.png", ".quality", ".video_meta.json",
                "danmaku.xml", "segments.json", ".nomedia", "subtitle.json", "subtitle.srt")
            if (dir.list()?.any { it !in known } != false) return
            val record = org.json.JSONObject().put("owner", prefs.getLong("owner", -1))
                .put("aid", row.aid).put("time", System.currentTimeMillis()).put("files", files)
            records.edit().putString(dir.absolutePath, record.toString()).apply()
        }
    }

    private fun snapshot(dir: java.io.File): String? {
        if (dir.canonicalFile.parentFile != FileUtil.getVideoDownloadPath().canonicalFile ||
            dir.canonicalFile.name != dir.name) return null
        val files = dir.listFiles()?.sortedBy { it.name } ?: return null
        if (files.none { it.name == "video.mp4" || it.name == "audio.m4a" }) return null
        return files.joinToString("|") {
            "${it.name}:${it.length()}:${it.lastModified()}"
        }
    }

    private fun measureUsedBytes(root: java.io.File): Long? = runCatching {
        var used = 0L
        root.walkTopDown().onFail { _, error -> throw error }.forEach {
            if (it.isFile) used += it.length()
        }
        used
    }.getOrNull()

    private fun canResumeWaiting(): Boolean {
        val now = System.currentTimeMillis()
        val retryAt = prefs.getLong("wait_until", 0L)
        if (now < retryAt) return false
        val required = prefs.getLong("wait_bytes", 1L)
        val root = FileUtil.getVideoDownloadPath()
        val used = measureUsedBytes(root) ?: return false
        return SmartCachePolicy.canResume(now, retryAt, limit, used, required) ||
            (recycle && required > 0L && SmartCachePolicy.fits(limit, 0, required))
    }

    private fun fits(size: Long, replace: Boolean = false): Boolean {
        val root = FileUtil.getVideoDownloadPath()
        val used = measureUsedBytes(root) ?: return false
        if (SmartCachePolicy.fits(limit, used, size)) return true
        if (!recycle || !SmartCachePolicy.fits(limit, 0, size)) return false
        if (!replace) return true
        val owner = user
        val old = records.all.mapNotNull { (path, raw) ->
            val entry = org.json.JSONObject(raw as? String ?: return@mapNotNull null)
            val dir = java.io.File(path)
            if (entry.getLong("owner") != owner || dir.parentFile != root ||
                snapshot(dir) != entry.getString("files")) return@mapNotNull null
            val files = dir.listFiles() ?: return@mapNotNull null
            if (files.any { !it.isFile || it.canonicalFile.parentFile != dir.canonicalFile ||
                    it.name == DownloadPathSpec.FILE_DOWNLOADING }) return@mapNotNull null
            Triple(entry, dir, files)
        }.sortedBy { it.first.getLong("time") }
        val count = SmartCachePolicy.victims(used - limit * 1048576L + size,
            old.map { it.third.sumOf { file -> file.length() } })
        if (count == 0) return false
        for ((entry, dir, files) in old.take(count)) {
            if (!recycle || !ready() || user != owner || snapshot(dir) != entry.getString("files")) return false
            if (!files.all { it.delete() } || !dir.delete()) return false
            records.edit().remove(dir.absolutePath).putLong("skip:$owner:" + entry.getLong("aid"),
                System.currentTimeMillis()).apply()
        }
        return true
    }

    private fun checkQueue() {
        val owner = user
        val rows = DownloadRepository.getAll().orEmpty()
        val task = rows.firstOrNull(::matches)
        if (task != null && task.state != "error") {
            if (prefs.getLong("owner", -1L) != owner) return
            if (task.state == "paused" && prefs.getBoolean("wait", false) && canResumeWaiting()) {
                clearWait()
                DownloadService.resumeDownload(task.id)
            } else if (task.state == "none" || task.state == "downloading") DownloadService.start(task.id)
            return
        }
        next = SystemClock.elapsedRealtime() + 300000
        if (FileUtil.resolveVideoDownloadDir(app) == null || !fits(1)) return
        val upCards = mutableListOf<VideoCard>()
        val laterCards = mutableListOf<VideoCard>()
        fun active() = visible && user == owner && ready()
        val authors = SmartCachePolicy.authors(P.getString(K.SMART_UP, "").orEmpty())
        val offsetKey = "author_offset:$owner"
        var offset = prefs.getInt(offsetKey, 0)
        for (mid in SmartCachePolicy.batch(authors, offset)) {
            if (!active()) return
            val list = ArrayList<VideoCard>()
            runCatching { UserInfoApi.getUserVideos(mid, 1, "", list) }
                .onFailure { android.util.Log.w("SmartCache", "author $mid ${it.javaClass.simpleName}") }
            offset = (offset % authors.size + 1) % authors.size
            prefs.edit().putInt(offsetKey, offset).apply()
            upCards += list.filter { SmartCachePolicy.recent(it.created, System.currentTimeMillis() / 1000) }
        }
        if (owner > 0 && P.getBoolean(K.SMART_LATER, true) && active()) {
            runCatching { laterCards.addAll(WatchLaterApi.getWatchLaterList(WatchLaterApi.VIEWED_UNFINISHED)) }
                .onFailure { android.util.Log.w("SmartCache", "watchLater ${it.javaClass.simpleName}") }
        }
        val queued = rows.map { it.aid }.toSet()
        fun eligible(card: VideoCard) = card.aid > 0 && card.aid !in queued && !FileUtil.isVideoCached(card.title) &&
            System.currentTimeMillis() - records.getLong("skip:$owner:${card.aid}", 0) > 604800000L
        // 两个来源分开收集：此前共用一个游标 + 合并列表，开启缓存后再选 UP 主时游标停在稍后再看区段，
        // UP 主的投稿会被名单更长的稍后再看一直挤掉。现在各自轮转，UP 来源优先、稍后再看只补位。
        val upCandidates = upCards.distinctBy { it.aid }.filter(::eligible)
        val upAids = upCandidates.mapTo(HashSet<Long>()) { it.aid }
        val laterCandidates = laterCards.distinctBy { it.aid }.filter { it.aid !in upAids && eligible(it) }
        // 每轮至多查五条详情，两个来源按各自游标轮转，避免列表头部的多 P 或失效稿件长期挡住后续视频。
        for ((source, index) in SmartCachePolicy.plan(upCandidates.size, authorCursor,
                laterCandidates.size, laterCursor, 5)) {
            if (!active()) return
            val isAuthor = source == 0
            val cards = if (isAuthor) upCandidates else laterCandidates
            if (isAuthor) authorCursor = (index + 1) % cards.size else laterCursor = (index + 1) % cards.size
            val card = cards[index]
            val info = runCatching { VideoInfoApi.getVideoInfo(card.aid) }
                .onFailure { android.util.Log.w("SmartCache", "detail ${card.aid} ${it.javaClass.simpleName}") }
                .getOrNull() ?: continue
            if (info.cids.size != 1 || FileUtil.getVideoDownloadPath(info.title, null).exists()) continue
            val type = if (P.getBoolean(K.SMART_AUDIO, false)) "audio_only" else "video"
            if (!active()) return
            if (DownloadEnqueueWork.enqueueSingleNow(info.title, info.aid, info.cids[0], info.cover,
                    16, type, "", automatic = true) == DownloadEnqueueWork.SingleResult.ADDED) {
                DownloadService.start(-1)
                return
            }
        }
    }

    fun allow(row: DownloadSection, bytes: Long? = null): Boolean {
        if (!matches(row)) return true
        if (ready() && prefs.getLong("owner", -1L) == user && (bytes == null || fits(bytes, true))) {
            clearWait()
            if (bytes == null) monitor(row)
            return true
        }
        markWait(bytes)
        DownloadService.pauseDownload(row.id)
        next = SystemClock.elapsedRealtime() + if (bytes != null && bytes <= 0L) UNKNOWN_SIZE_RETRY_MS else 300000
        return false
    }

    @Volatile private var monitored = -1L

    /**
     * 取流返回 87008（充电专属）时跳过当前自动缓存任务：
     * 记 7 天内不再选取、删掉错误任务与临时残留，并尽快选下一个候选。
     * 只对当前智能缓存任务生效；手动下载等其它任务返回 false，保持原有失败提示。
     */
    fun skipExclusive(row: DownloadSection, code: Int): Boolean {
        if (code != 87008 || !matches(row) || user <= 0 || prefs.getLong("owner", -1L) != user) return false
        records.edit().putLong("skip:$user:${row.aid}", System.currentTimeMillis()).apply()
        clearWait()
        clearOwnership()
        DownloadRepository.deleteSection(row.id)
        row.peekPath()?.let { dir ->
            DownloadFileArtifacts.cleanFailedResidue(dir)
            if (dir.isDirectory && dir.list().isNullOrEmpty()) dir.delete()
        }
        next = 0L
        handler.post { foreground(visible) }
        return true
    }

    fun finished(task: Long) {
        if (monitored == task) monitored = -1L
    }

    private fun monitor(row: DownloadSection) {
        monitored = row.id
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (monitored != row.id || !DownloadService.started || DownloadService.isPaused(row.id)) return
                if (!ready() || user != prefs.getLong("owner", -1L)) {
                    CenterThreadPool.run {
                        if (monitored == row.id && !DownloadService.isPaused(row.id)) {
                            prefs.edit().putBoolean("wait", true).apply()
                            DownloadService.pauseDownload(row.id)
                            next = 0
                        }
                    }
                } else handler.postDelayed(this, 1000)
            }
        }, 1000)
    }
}
