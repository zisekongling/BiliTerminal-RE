package com.RobinNotBad.BiliClient.activity.player

import android.annotation.SuppressLint
import android.content.Intent
import android.view.View
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.LIVE_WATCH_TICK_GAP_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.LOCAL_PROGRESS_SAVE_INTERVAL_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SESSION_SAVE_INTERVAL_MS
import com.RobinNotBad.BiliClient.api.HistoryApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.BangumiProgressStore
import com.RobinNotBad.BiliClient.player.MultiPageProgressStore
import com.RobinNotBad.BiliClient.player.PlaySession
import com.RobinNotBad.BiliClient.player.PlaySessionStore
import com.RobinNotBad.BiliClient.player.ResumeEligibility
import com.RobinNotBad.BiliClient.util.CachePathResolver
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.ExternalCacheRoots
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.LocalVideoProgress
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import com.RobinNotBad.BiliClient.util.watch.WatchLogStore
import java.io.File
import java.util.Timer
import java.util.TimerTask
import kotlin.math.abs
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * 周期上报当前进度（番剧每 5 秒一次，投稿视频每 15 秒一次，见 [progressReportIntervalMs]）。
 *
 * 只由 [progressChange] 的 250ms 定时器在主线程调用；节流用"与上次上报位置的毫秒差值"而不是墙钟时间，
 * 所以暂停、缓冲、seek 中都不会补报，也就不会有积压的请求在恢复播放后一起炸出来。
 */
internal fun PlayerActivity.maybeReportProgress() {
    if (destroyed || !isPrepared || !isPlaying || isSeeking) return
    if (!isOnlineVideo || isLiveMode) return
    // 位置没走够就不报。初值 -1 意味着开播/切P后播满一个上报间隔才首报
    if (Math.abs(video_now.toLong() - lastReportedProgressMs) < progressReportIntervalMs) return
    val progressSec = video_now / 1000L
    // 0 秒上报没有信息量还会覆盖服务端记录（见 HistoryApi.reportHistoryPgc 的说明），直接跳过；
    // 这里不更新 lastReportedProgressMs，等真正播满一个间隔再报
    if (progressSec <= 0) return
    lastReportedProgressMs = video_now.toLong()
    lastReportedProgressSec = progressSec
    // 观看报告是纯本机统计，**不依赖登录态**，所以放在登录检查之前记
    recordLocalWatchNow(progressSec, flush = false)
    // 往服务端报进度才需要登录：没有 csrf 的请求发了也是白费（见 HistoryApi 的注释）
    if (!canReportProgress()) return
    sendProgressReport(progressSec, UiText.of("周期上报"))
}

/**
 * 周期落盘本地续播位置。
 *
 * 由 [progressChange] 的 250ms 定时器驱动，按墙钟 15 秒节流（不按位置差值：暂停时位置不动，
 * 但"最后停在哪"本身就是要保住的信息）。写完的结果会被 [lastSavedLocalProgressMs] 记住，
 * 退出钩子再走到同一个位置时不会重复写盘。
 */
internal fun PlayerActivity.maybeSaveLocalProgress() {
    if (isOnlineVideo || isLiveMode || destroyed || !isPrepared) return
    val now = System.currentTimeMillis()
    if (now - lastLocalProgressSaveAt < LOCAL_PROGRESS_SAVE_INTERVAL_MS) return
    lastLocalProgressSaveAt = now
    saveLocalProgressNow("周期落盘")
}

/**
 * 后台预热「别的分支的缓存根」列表（含外置 SD 卡），避免在主线程保存本地进度时触盘扫卷。
 */
internal fun PlayerActivity.prefetchExternalCacheRoots() {
    if (externalCacheRootPaths != null || externalCacheRootsLoading) return
    externalCacheRootsLoading = true
    val ownRoot = try {
        FileUtil.getVideoDownloadPath()
    } catch (_: Throwable) {
        externalCacheRootsLoading = false
        return
    }
    CenterThreadPool.run {
        try {
            externalCacheRootPaths = ExternalCacheRoots
                .candidateRoots(ownRoot)
                .map { it.absolutePath }
        } catch (_: Throwable) {
            // 扫描失败时留空列表以外的 null，下次触发再试；本次不阻断播放
        } finally {
            externalCacheRootsLoading = false
        }
    }
}

/**
 * 这个目录是不是落在**别的分支的缓存根**里（缓存页的「外部」来源，见 LocalVideo.externalRoot）。
 *
 * 条目级只读标记（[externalReadOnly]）挡不住混合来源的合集：反馈 #217 里同一部番剧一半集在
 * 本机根、一半在改存储位置之前的旧根，条目本身不再整体算「外部」，于是每 15 秒就往别人数据里
 * 写一次续播位置。这里按**这一页实际落在哪**判断：在本机根下就允许写，否则看它是不是某个
 * 外部候选根。
 */
private fun PlayerActivity.isUnderExternalCacheRoot(dir: File): Boolean {
    val ownRoot = FileUtil.getVideoDownloadPath().absolutePath
    val path = dir.absolutePath
    // 本机根优先：候选根是「Android/media/任意包名下的子目录」，本机根嵌套在其中很常见，
    // 不先判本机根会把能写的页也判成只读
    if (CachePathResolver.isUnderRoot(ownRoot, path)) return false
    val roots = externalCacheRootPaths
    if (roots == null) {
        // 绝不在主线程枚举主卷与外置 SD 卡：异步预热，本次保守跳过写盘，避免卡顿或误写只读目录
        prefetchExternalCacheRoots()
        return true
    }
    return roots.any { CachePathResolver.isUnderRoot(it, path) }
}

/**
 * 把本地视频当前播放位置写进它所在目录的 `.video_meta.json`。
 *
 * 本地视频没有服务端历史可上报（[maybeReportProgress] 的第一行就把它们挡掉了），
 * 所以续播位置只能自己存。由退出路径（onPause / onStop / onDestroy / finish）、
 * [onCompletion][IjkMediaPlayer.setOnCompletionListener] 与 [maybeSaveLocalProgress] 调用。
 *
 * 刻意在主线程同步写：文件不到 1KB，而如果改成后台线程，"退出时的补写"可能被
 * 已在队列里的周期写反过来覆盖，最后存下的是更早的位置。跨线程的并发保护由
 * [VideoMetaManager.saveProgress] 的 `@Synchronized` 负责。
 *
 * @param reason 只用于日志，便于区分是哪条路径写的
 */
internal fun PlayerActivity.saveLocalProgressNow(reason: String) {
    if (isOnlineVideo || isLiveMode) return
    // 外部只读来源（别的分支的目录）：读可以，写就是动别人的数据
    if (externalReadOnly) return
    // 还没 prepare 完就退出时 video_now 还是 0，写下去会把已有的续播位置清掉
    if (destroyed || !isPrepared) return
    val dir = localMediaDir ?: return
    // 混合来源的合集（反馈 #217）：条目本身不再整体算「外部」，但外部分支那几页同样写不得
    if (isUnderExternalCacheRoot(dir)) return
    // 同理：刚进页面还没播就退出（位置 0）不该覆盖上次看到的位置
    if (!finishWatching && video_now <= 0) return
    val durationMs = video_all.toLong()
    // 播完 = 下次从头。durationMs 未知时 positionMs 取 0，progressToSave 同样返回 0
    val positionMs = if (finishWatching) durationMs else video_now.toLong()
    val target = LocalVideoProgress.progressToSave(positionMs, durationMs)
    if (lastSavedLocalProgressMs >= 0 && target == lastSavedLocalProgressMs) return
    lastSavedLocalProgressMs = target
    VideoMetaManager.saveProgress(dir, positionMs, durationMs)
    Logu.d("本地进度", "$reason → ${target}ms（总长 ${durationMs}ms）")
}

/**
 * 立即上报一次当前进度。
 *
 * @param force  true 表示"退出/切P前的最后一次"，即使进度比上次上报的小（用户往回 seek 过）也要报真实位置；
 *               false 用于切后台等场景，只报前进的进度，避免把服务端的较大记录覆盖成小值。
 * @param reason 只用于日志，便于区分是哪条退出路径上报的
 * @param rememberLocal 是否顺带把多P 投稿的进度写进本地 aid:cid 记录（反馈 #517 第三层）。
 *               播放器内切 P（切P前 / 返回主合集前）传 false：换 P 一律从头，不给旧 P 留本地位置。
 * @return 是否真的把请求发出去了（用于和 JumpToPlayerActivity 的退出上报去重）
 */
internal fun PlayerActivity.reportProgressNow(force: Boolean, reason: String, rememberLocal: Boolean = true): Boolean {
    if (destroyed || !isOnlineVideo || isLiveMode) return false
    // 取内存里的 video_now，而不是 ijkPlayer.currentPosition：后者是取原生锁的 JNI 调用，
    // seek/缓冲期间可能长时间不返回，放在退出路径上就是 ANR。
    // video_now 由 progressChange 每 250ms 刷新，差半秒对进度上报无影响。
    val currentSec = video_now / 1000L
    // 这一集看完之后一律报 -1（"已看完"）：onCompletion 已经报过一次，之后的退出补报如果改报当前位置，
    // 服务端会把"已看完"覆盖回"看到最后几秒"，续播就会停在本集末尾而不是接着往下走
    val finished = finishWatching && epid != 0L
    val progressSec = if (finished) HistoryApi.PROGRESS_FINISHED else currentSec
    // 0 秒没有可续播的位置；-1 是有信息的"已看完"终态，必须放行（所以这里只挡 0，不是 <= 0）
    if (progressSec == 0L) return false
    if (finished) {
        // -1 是终态，报过一次就够，免得 onPause/onStop/onDestroy 连着报三遍
        if (lastReportedProgressSec == HistoryApi.PROGRESS_FINISHED) return false
    } else {
        // 同一秒在任何路径上已经报过就跳过：onPause → onStop → onDestroy、finish → onPause 都是连着走的，
        // 不做这一步就会把同一个位置重复写三遍
        if (progressSec == lastReportedProgressSec) return false
        // 非强制的路径只报前进的进度（seek 回退后没继续播时，别把服务端的大进度改成小进度）
        if (!force && progressSec < lastReportedProgressSec) return false
    }

    lastReportedProgressMs = video_now.toLong()
    lastReportedProgressSec = progressSec
    // 观看报告是纯本机统计，不依赖登录态：退出 / 暂停 / 切P 这拍立刻落盘
    recordLocalWatchNow(progressSec, flush = true)
    // 多P 投稿：本地按 aid:cid 记一份（反馈 #517 第三层兜底）。同样不依赖登录态，
    // 所以放在 canReportProgress() 之前——未登录 / 离线时服务端两层都拿不到，本地这份就是唯一依据。
    // 播放器内切 P（切P前 / 返回主合集前）显式传 rememberLocal = false：换 P 一律从头，不留旧位置。
    if (rememberLocal && isMultiPageSubmission()) {
        MultiPageProgressStore.remember(
            aid,
            cid,
            video_now.toLong(),
            video_all.toLong(),
            completed = finishWatching
        )
    }
    // 往服务端报进度才需要登录
    if (!canReportProgress()) return false
    // 每集独立进度：本地同步记一份（不依赖网络结果），服务端写失败/离线时仍能续播
    if (epid != 0L && !isLiveMode) {
        BangumiProgressStore.remember(
            epid,
            if (finished) 0L else video_now.toLong(),
            video_all.toLong(),
            completed = finished
        )
    }
    sendProgressReport(progressSec, reason)
    return true
}

/**
 * 当前是不是「多P 投稿」（反馈 #517 第三层本地进度的写入判据）。
 *
 * 单P 视频（cids 只有一个）、番剧（epid != 0）、收藏夹虚拟合集（cids 里装的是 aid）、
 * 本地视频与直播一律不算：它们要么没有「跨 P」这回事，要么已有自己的进度链路。
 * cids 必须真的包含当前 cid，避免 aid/cid 不同步时把进度写到别的分P 上。
 */
internal fun PlayerActivity.isMultiPageSubmission(): Boolean {
    if (!isOnlineVideo || isLiveMode) return false
    if (isVirtualCollectionMode || epid != 0L) return false
    if (aid == 0L || cid == 0L) return false
    val pageCids = cids ?: return false
    return pageCids.size > 1 && pageCids.contains(cid)
}

/** 上报的前置检查：aid/cid 有没有、以及当前到底登没登录。 */
private fun PlayerActivity.canReportProgress(): Boolean {
    if (aid == 0L || cid == 0L) return false
    // mid 是随 Intent 进来的快照，换设备/清数据/刷新 Cookie 后可能滞后；
    // 实时 Cookie 里的 DedeUserID 才代表当前登录态（与 HistoryApi.currentMid 同一口径）
    if (mid != 0L) return true
    val cookie = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
    val midStr = NetWorkUtil.getInfoFromCookie("DedeUserID", cookie)
    if (midStr != null && midStr.isNotEmpty()) {
        try {
            if (midStr.toLong() != 0L) return true
        } catch (_: NumberFormatException) {
            // Cookie 形态异常就当作未登录处理，不因为解析失败把请求发出去
        }
    }
    if (!notLoggedInWarned) {
        notLoggedInWarned = true
        Logu.e("进度上报", "跳过：未登录（mid=0），观看记录与续播进度无法写入")
    }
    return false
}

/** 真正把上报丢到线程池里。所有网络请求都必须在 [CenterThreadPool] 上跑（AGENTS.md 硬约定）。 */
private fun PlayerActivity.sendProgressReport(progressSec: Long, reason: String) {
    val fAid = aid
    val fCid = cid
    val fEpid = epid
    val fSeasonId = seasonId
    val fSeasonType = seasonType
    Logu.d("进度上报", "$reason aid=$fAid cid=$fCid epid=$fEpid sid=$fSeasonId progress=${progressSec}s")
    CenterThreadPool.run {
        try {
            // 番剧必须两个维度都齐才走心跳接口：缺 seasonId 会发出 sid=0，服务端直接判参数错误
            if (fEpid != 0L && fSeasonId != 0L) {
                HistoryApi.reportHistoryPgc(fAid, fCid, fEpid, fSeasonId, fSeasonType, progressSec)
            } else {
                HistoryApi.reportHistory(fAid, fCid, progressSec)
            }
            progressReportFailCount = 0
        } catch (e: Exception) {
            // 不弹窗：上报只是记录观看进度，失败不该打断观看。原实现每次失败都 MsgUtil.err，
            // 弱网下就成了「视频照放、弹窗一直弹」的那条反馈（26.11.21）。
            progressReportFailCount++
            if (progressReportFailCount <= 3) {
                Logu.w("进度上报", "失败：" + e.message)
            } else {
                Logu.d("进度上报", "仍失败（第 " + progressReportFailCount + " 次）：" + e.message)
            }
        }
    }
}

/**
 * 把这一次进度写进「观看报告」的本地会话日志（26.12.06 新增）。
 *
 * <h3>为什么单独一个入口，而不是塞进 sendProgressReport</h3>
 * [sendProgressReport] 只在**登录后**才会被调用（没有 csrf 的请求发了也是白费），
 * 而观看报告是纯本机统计，未登录也该记。所以这里由 [maybeReportProgress] /
 * [reportProgressNow] 在登录检查**之前**调用。
 *
 * <h3>线程</h3>
 * 调用方都在主线程，这里只做字段快照，真正的读写 SharedPreferences 丢给
 * [CenterThreadPool]（AGENTS.md：网络与耗时操作不许压主线程）。
 *
 * @param flush true 表示立刻落盘（退出 / 暂停 / 切 P 那几拍）；周期上报传 false，
 *              由 [WatchLogStore] 自己按 60 秒节流，免得每 15 秒重写一份 JSON
 */
private fun PlayerActivity.recordLocalWatchNow(progressSec: Long, flush: Boolean) {
    // 这些字段都是主线程状态，必须在切线程前抓好快照：切 P / 退出时它们可能已经被改掉
    val atMs = System.currentTimeMillis()
    val itemAid = aid
    val itemBvid = bvid
    val itemTitle = playerTitleRaw
    val itemUpMid = uploaderMid
    val pgc = isPgcPlayback()
    val durationSeconds = video_all / 1000L
    CenterThreadPool.run {
        // 统计失败绝不能影响播放与进度上报：吞掉所有异常，只记一条 warn
        try {
            WatchLogStore.record(
                atMs = atMs,
                aid = itemAid,
                bvid = itemBvid,
                title = itemTitle,
                upMid = itemUpMid,
                pgc = pgc,
                durationSeconds = durationSeconds,
                positionSeconds = progressSec,
                flush = flush
            )
        } catch (e: Exception) {
            Logu.w("观看记录", "写本地观看记录失败：" + e.message)
        }
    }
}

internal fun PlayerActivity.onlineChange() {
    if (!SharedPreferencesUtil.getBoolean("player_show_online", false) || isLiveMode || aid == 0L || cid == 0L)
        return
    if (destroyed || !isInForeground || !isPlaying) return

    onlineTimer?.cancel()
    onlineTimer = null
    onlineTimer = Timer()
    val task = object : TimerTask() {
        @SuppressLint("SetTextI18n")
        override fun run() {
            if (ijkPlayer != null) {
                try {
                    online_number = VideoInfoApi.getWatching(aid, cid)
                    runOnUiThread {
                        if (online_number.isNotEmpty()) text_online.text = online_number + UiText.of("人在看")
                        else text_online.text = ""
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        MsgUtil.err(e)
                        text_online.visibility = View.GONE
                    }
                    this.cancel()
                }
            }
        }
    }
    // 在线人数本身存在服务端缓存延迟，15 秒拉取一次足以保持观感并减少射频唤醒
    onlineTimer!!.schedule(task, 0, 15_000L)
}

internal fun PlayerActivity.pauseOnlineTimer() {
    onlineTimer?.cancel()
    onlineTimer = null
}

internal fun PlayerActivity.resumeOnlineTimerIfNeeded() {
    if (destroyed || !isInForeground || !isPrepared || !isPlaying) return
    if (onlineTimer == null) {
        onlineChange()
    }
}

/**
 * 把"正在播什么、播到哪"落盘；位置取不到/未起播时不写，避免覆盖掉上一次有效会话。
 */
private fun PlayerActivity.buildPlaySession(): PlaySession? {
    if (!isPrepared && video_now <= 0) return null
    if (aid == 0L && cid == 0L && video_now <= 0 && epid == 0L) return null
    val type = when {
        isLiveMode -> PlayerData.TYPE_LIVE
        epid != 0L -> PlayerData.TYPE_BANGUMI
        !isOnlineVideo -> PlayerData.TYPE_LOCAL
        else -> PlayerData.TYPE_VIDEO
    }
    return PlaySession(
        aid = aid,
        cid = cid,
        mid = mid,
        uploaderMid = uploaderMid,
        epid = epid,
        seasonId = seasonId,
        seasonType = seasonType,
        type = type,
        title = videoTitle ?: "",
        // 直播没有进度：positionMs 记"实际看了多久"，让 ResumeEligibility 的 5 秒门槛同样生效
        positionMs = if (isLiveMode) liveWatchedMs else video_now.toLong().coerceAtLeast(0L),
        durationMs = video_all.toLong().coerceAtLeast(0L),
        source = playQueue?.source ?: detectQueueSource(),
        pageIndex = currentPageIndex,
        hasQueueToken = playQueue != null && playQueue!!.size > 1,
        updatedAt = System.currentTimeMillis(),
        // 本地/缓存会话记下「哪个目录」——首页「继续播放」靠它现场重建条目（反馈 #324）。
        // 在线会话留空，buildResumeIntent 走原来的 aid/cid 路径。
        localMediaDir = if (isOnlineVideo) "" else (this.localMediaDir?.absolutePath ?: ""),
        localReadOnly = !isOnlineVideo && externalReadOnly
    )
}

/** 15 秒墙钟节流（挂在 progressChange 的 250ms 定时器上）。直播没有进度可丢，改在退出/切后台时落盘。 */
internal fun PlayerActivity.maybeSavePlaySession() {
    if (destroyed || isLiveMode) return
    val now = System.currentTimeMillis()
    if (now - lastSessionSaveAt < SESSION_SAVE_INTERVAL_MS) return
    lastSessionSaveAt = now
    savePlaySessionNow("周期落盘")
}

/**
 * 累计直播的"实际看了多久"（[liveWatchedMs]）。
 *
 * 只在 [progressChange] 的播放分支里调用，所以暂停/缓冲/后台停循环时不累计；恢复后的第一拍
 * 间隔可能很大，超过 [LIVE_WATCH_TICK_GAP_MS] 就只当重新计时。
 */
internal fun PlayerActivity.accumulateLiveWatching() {
    if (!isLiveMode || destroyed) return
    val now = android.os.SystemClock.elapsedRealtime()
    val last = liveWatchTickAt
    if (last > 0L) {
        val delta = now - last
        if (delta in 1..LIVE_WATCH_TICK_GAP_MS) liveWatchedMs += delta
    }
    liveWatchTickAt = now
}

/**
 * 立即落盘会话（退出/切后台/销毁）。
 *
 * 非周期落盘时顺带写队列 token：token 可能几十 KB，只在"要走了"这种低频时机更新。
 */
internal fun PlayerActivity.savePlaySessionNow(reason: String) {
    // 直播没有进度：记的是"实际看了多久"，满 5 秒才值得给入口（用户点它回的是直播间页面）
    if (isLiveMode) {
        accumulateLiveWatching()
        if (liveWatchedMs < ResumeEligibility.MIN_RESUME_POSITION_MS) return
    }
    val session = buildPlaySession() ?: return
    PlaySessionStore.save(session)
    if (reason != "周期落盘") persistQueueToken()
    Logu.d("播放会话", "$reason → ${session.title} ${session.positionMs}ms")
}
