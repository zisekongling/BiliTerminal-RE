package com.RobinNotBad.BiliClient.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.AudioPlayerActivity
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.api.LikeCoinFavApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.player.AudioFocusPolicy
import com.RobinNotBad.BiliClient.player.AudioMediaSession
import com.RobinNotBad.BiliClient.player.IjkAudioOptions
import com.RobinNotBad.BiliClient.player.IjkNativeLibs
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.audio.AudioPlaybackSource
import com.RobinNotBad.BiliClient.player.PlayerVolumePolicy
import com.RobinNotBad.BiliClient.player.PlayerVolumeStore
import com.RobinNotBad.BiliClient.player.audio.AudioAbLoopPolicy
import com.RobinNotBad.BiliClient.player.audio.AudioAbLoopState
import com.RobinNotBad.BiliClient.player.audio.AudioEqCurve
import com.RobinNotBad.BiliClient.player.audio.AudioEqEditorState
import com.RobinNotBad.BiliClient.player.audio.AudioEqController
import com.RobinNotBad.BiliClient.player.audio.AudioEqPreset
import com.RobinNotBad.BiliClient.player.audio.AudioGainController
import com.RobinNotBad.BiliClient.player.audio.AudioLyricDelayStore
import com.RobinNotBad.BiliClient.player.audio.AudioLyricProvider
import com.RobinNotBad.BiliClient.player.audio.AudioLyricResult
import com.RobinNotBad.BiliClient.player.audio.AudioLyricSession
import com.RobinNotBad.BiliClient.player.audio.AudioMultiQueueStore
import com.RobinNotBad.BiliClient.player.audio.AudioPlaybackSnapshot
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistTree
import com.RobinNotBad.BiliClient.player.audio.AudioPrefetchCachePolicy
import com.RobinNotBad.BiliClient.player.audio.AudioPrefetchManager
import com.RobinNotBad.BiliClient.player.audio.AudioQueueSlot
import com.RobinNotBad.BiliClient.player.audio.AudioQueueWriteResult
import com.RobinNotBad.BiliClient.player.audio.AudioResumeCodec
import com.RobinNotBad.BiliClient.player.audio.AudioResumeRecord
import com.RobinNotBad.BiliClient.player.audio.AudioResumeStore
import com.RobinNotBad.BiliClient.player.audio.AudioSleepTimerPolicy
import com.RobinNotBad.BiliClient.player.audio.AudioSourceFailure
import com.RobinNotBad.BiliClient.player.audio.AudioSourceType
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.player.audio.toFavoriteAudioTrack
import com.RobinNotBad.BiliClient.player.audio.AudioVolumeBoostPolicy
import com.RobinNotBad.BiliClient.player.audio.LyricSource
import com.RobinNotBad.BiliClient.player.audio.SleepTimerMode
import com.RobinNotBad.BiliClient.player.audio.SleepTimerState
import com.RobinNotBad.BiliClient.util.AudioNotificationPolicy
import com.RobinNotBad.BiliClient.util.CacheSegmentStore
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PlaybackWakeLock
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 独立后台听歌前台服务。
 *
 * 与视频后台保活 [PlaybackService] 彻底分离：
 * - 自持纯音频 `IjkMediaPlayer(vn=1)`，退出 [AudioPlayerActivity] 后继续播放，可边刷 B 站边听歌；
 * - 独立隔离 `AudioMediaSession`（不向本类签名/字段暴露 API 21 类，守住 minSdk 19 兼容线）；
 * - 持有两层虚拟合集树 [AudioPlaylistTree]，支持根目录 ↔ 分P/合集子层自由进出，并支持在线收藏夹后台自动续拉分页；
 * - 支持智能音频预缓存（默认 80MB LRU）、多 CDN 自动换线、3.5 秒起播看门狗、音频焦点（来电短断自动恢复）、
 *   拔耳机立刻暂停（`ACTION_AUDIO_BECOMING_NOISY`）、睡眠定时、按列表独立断点续听。
 */
class AudioPlayerService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var notifyManager: NotificationManager
    private lateinit var audioManager: AudioManager

    private var ijkPlayer: IjkMediaPlayer? = null
    /** 隔离的 MediaSession 句柄：声明为 Any 防止 API 19 类加载校验崩溃。 */
    private var mediaSessionHandle: Any? = null

    private var hasAudioFocus = false
    private var resumeOnFocusGain = false
    private var noisyReceiverRegistered = false

    private val playToken = AtomicInteger(0)
    private val lyricSession = AudioLyricSession { _lyrics.value = it }
    /** 附加跳段（非音乐段等）：实现全在私有侧，公开构建恒为 null。 */
    private var audioSkipper: OptionalFeatures.AudioSegmentSkipper? = null
    private val favPagingToken = AtomicInteger(0)

    private val clearTransientStatus = Runnable {
        updateSnapshot { cur ->
            if (cur.statusText.isNullOrEmpty()) cur else cur.copy(statusText = "")
        }
    }

    private var consecutiveFailures = 0
    private val audioSource = AudioPlaybackSource()
    private var currentCandidates: List<String> = emptyList()
    private var currentCandidateIndex = 0
    private var currentTrackRef: AudioTrack? = null
    private var pendingSeekMs: Long = 0L
    private var prefetchedForTrackKey: String = ""
    private var lastResumeSaveElapsed = 0L
    private var lastNotifyKey = ""
    private var notificationVisibleApplied = true
    private val notificationPrefListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AudioNotificationPolicy.KEY) {
                mainHandler.post { applyAudioNotificationPreference() }
            }
        }
    private var albumArtBitmap: Bitmap? = null

    private var speed: Float = 1.0f
    private var volumePercent: Int = PlayerVolumePolicy.DEFAULT_PERCENT
    private var sleepTimer: SleepTimerState = SleepTimerState()
    private var abLoop: AudioAbLoopState = AudioAbLoopPolicy.reset()
    private var eqPreset: AudioEqPreset = AudioEqPreset.ORIGINAL
    private var customEq = AudioEqCurve.EMPTY
    private val eqController = AudioEqController()
    private val gainController = AudioGainController()
    private var currentQueueId: String = AudioMultiQueueStore.DEFAULT_QUEUE_ID
    private var currentQueueName: String = ""

    /** 缓存每个 aid 拿到的 VideoInfo，用于队列页一键「进入分P / 进入合集」零额外请求。 */
    private val enterableInfoCache = ConcurrentHashMap<Long, VideoInfo>()
    /** 本会话内已点赞状态缓存（aid -> liked），避免重复查接口。 */
    private val likedAidMap = ConcurrentHashMap<Long, Boolean>()

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        mainHandler.post {
            when (AudioFocusPolicy.actionFor(change)) {
                AudioFocusPolicy.Action.PAUSE -> {
                    resumeOnFocusGain = false
                    if (isPlayerPlaying()) {
                        pauseInternal(abandonFocus = true)
                    }
                }
                AudioFocusPolicy.Action.PAUSE_AND_RESUME_ON_GAIN -> {
                    if (isPlayerPlaying()) {
                        resumeOnFocusGain = true
                        pauseInternal(abandonFocus = false)
                    }
                }
                AudioFocusPolicy.Action.NONE -> {
                    if (change == AudioManager.AUDIOFOCUS_GAIN && resumeOnFocusGain) {
                        resumeOnFocusGain = false
                        resumeInternal()
                    }
                }
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (AudioFocusPolicy.shouldPauseOnNoisy(isPlayerPlaying())) {
                    Logu.i(TAG, "检测到音频输出切换/拔耳机，自动暂停")
                    pauseInternal(abandonFocus = true)
                }
            }
        }
    }

    private val startupWatchdog = Runnable {
        val snap = _snapshot.value
        if (snap.isPreparing && !snap.isPlaying) {
            Logu.w(TAG, "起播超过 ${STARTUP_WATCHDOG_MS}ms 未就绪，尝试切换备用线路")
            tryNextCandidateOrFail(getString(R.string.audio_err_timeout))
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            try {
                onTick()
            } catch (t: Throwable) {
                Logu.w(TAG, "tick 异常：${AudioSourceFailure.from(t)}")
            }
            if (runningInstance === this@AudioPlayerService) {
                mainHandler.postDelayed(this, TICK_INTERVAL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        runningInstance = this
        notifyManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager

        volumePercent = AudioVolumeBoostPolicy.clampPercent(PlayerVolumeStore.loadPercentAllowBoost())
        speed = SharedPreferencesUtil.getFloat(SettingsKeys.AUDIO_PLAY_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
        eqPreset = AudioEqPreset.fromStorage(
            SharedPreferencesUtil.getString(SettingsKeys.AUDIO_EQ_PRESET, AudioEqPreset.ORIGINAL.storageValue)
        )
        customEq = AudioEqCurve.decode(SharedPreferencesUtil.getString(SettingsKeys.AUDIO_EQ_CUSTOM, ""))
        val activeSlot = AudioMultiQueueStore.getActiveQueue()
        currentQueueId = activeSlot.id
        currentQueueName = activeSlot.name

        ensureChannel()
        enterForeground()
        SharedPreferencesUtil.getSharedPreferences()
            ?.registerOnSharedPreferenceChangeListener(notificationPrefListener)
        registerNoisyReceiver()
        initMediaSession()
        mainHandler.postDelayed(tickRunnable, TICK_INTERVAL_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregrounded) {
            enterForeground()
        }
        if (stopPending) {
            stopPending = false
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_START_QUEUE -> {
                val req = pendingStartRequest
                pendingStartRequest = null
                if (req != null) {
                    applyStartRequest(req)
                } else if (activeTree == null && !_snapshot.value.active) {
                    // 投递后、服务启动前目标队列已被删除。
                    stopSelf(startId)
                }
            }
            ACTION_TOGGLE -> togglePlayPause()
            ACTION_NEXT -> skipNext(auto = false)
            ACTION_PREV -> skipPrevious()
            ACTION_STOP -> {
                stopAndShutdown()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // 划掉最近任务时停止听歌，避免重启应用后出现无出口幽灵会话
        stopAndShutdown()
    }

    override fun onDestroy() {
        // 直接销毁不一定先经过 stopAndShutdown，旧的取流回调也不能再发起歌词请求。
        playToken.incrementAndGet()
        lyricSession.select(null)
        mainHandler.removeCallbacksAndMessages(null)
        try {
            SharedPreferencesUtil.getSharedPreferences()
                ?.unregisterOnSharedPreferenceChangeListener(notificationPrefListener)
        } catch (_: Throwable) {
        }
        saveResumeNow()
        syncCurrentQueueToStore()
        eqController.release()
        releasePlayer()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        AudioMediaSession.release(mediaSessionHandle)
        mediaSessionHandle = null
        PlaybackWakeLock.release()
        AudioPrefetchManager.markProtected(null)

        foregrounded = false
        if (runningInstance === this) runningInstance = null
        activeTree = null
        _snapshot.value = AudioPlaybackSnapshot(active = false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val ch = NotificationChannel(
                    AudioNotificationPolicy.CHANNEL_ID,
                    getString(R.string.audio_notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.audio_notif_channel_desc)
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                notifyManager.createNotificationChannel(ch)
                // 关掉「听歌通知条」后仍要 startForeground 保活：用 IMPORTANCE_NONE 的静默渠道占住
                // 前台服务通知位（系统不展示），否则 Android 8+ 会很快收回后台服务、音乐停掉。
                val silent = NotificationChannel(
                    AudioNotificationPolicy.SILENT_CHANNEL_ID,
                    getString(R.string.audio_notif_channel_silent_name),
                    NotificationManager.IMPORTANCE_NONE
                ).apply {
                    description = getString(R.string.audio_notif_channel_silent_desc)
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }
                notifyManager.createNotificationChannel(silent)
            } catch (t: Throwable) {
                Logu.w(TAG, "创建通知渠道失败：${t.message}")
            }
        }
    }

    private fun notificationEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(AudioNotificationPolicy.KEY, AudioNotificationPolicy.DEFAULT_ENABLED)

    private fun enterForeground() {
        val enabled = notificationEnabled()
        if (!AudioNotificationPolicy.shouldEnterForeground(enabled, Build.VERSION.SDK_INT)) {
            // Android 8 以下没有静默渠道：关通知就不上前台，服务退成普通后台服务继续播
            foregrounded = false
            notificationVisibleApplied = false
            return
        }
        val notification = buildNotification(_snapshot.value, enabled)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregrounded = true
            notificationVisibleApplied = enabled
        } catch (t: Throwable) {
            Logu.e(TAG, "进入前台服务失败：${t.message}")
            foregrounded = false
            stopSelf()
        }
    }

    /** 设置页切换「听歌通知条」开关时立即生效（服务不重建）。 */
    private fun applyAudioNotificationPreference() {
        if (stopPending) return
        val enabled = notificationEnabled()
        if (foregrounded && enabled == notificationVisibleApplied) return
        lastNotifyKey = ""
        if (!enabled && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            // Android 8 以下没法把前台服务通知静默掉：退出前台服务继续普通后台播放
            try {
                stopForeground(true)
            } catch (_: Throwable) {
            }
            foregrounded = false
            notificationVisibleApplied = false
            return
        }
        enterForeground()
    }

    private fun initMediaSession() {
        mediaSessionHandle = AudioMediaSession.createOrNull(this, object : AudioMediaSession.Listener {
            override fun onPlay() { mainHandler.post { resumeInternal() } }
            override fun onPause() { mainHandler.post { pauseInternal(abandonFocus = true) } }
            override fun onSkipToNext() { mainHandler.post { skipNext(auto = false) } }
            override fun onSkipToPrevious() { mainHandler.post { skipPrevious() } }
            override fun onSeekTo(posMs: Long) { mainHandler.post { seekTo(posMs) } }
            override fun onStop() { mainHandler.post { stopAndShutdown() } }
        })
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        try {
            registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            noisyReceiverRegistered = true
        } catch (t: Throwable) {
            Logu.w(TAG, "注册拔耳机监听失败：${t.message}")
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        noisyReceiverRegistered = false
        try {
            unregisterReceiver(noisyReceiver)
        } catch (_: Throwable) {
        }
    }

    // ==================== 队列与虚拟合集控制 ====================

    private fun applyStartRequest(req: StartQueueRequest) {
        val targetQueueId = req.queueId ?: currentQueueId.ifEmpty { AudioMultiQueueStore.activeQueueId() }
        val existingSlot = AudioMultiQueueStore.getQueue(targetQueueId)
        if (existingSlot == null || !AudioMultiQueueStore.setActiveQueueId(existingSlot.id)) {
            if (activeTree == null && !_snapshot.value.active) stopSelf()
            return
        }
        // 停掉视频后台播放，避免双路声音叠放
        try {
            if (PlaybackService.isBackgroundPlaying()) {
                PlaybackService.stop(this)
            }
        } catch (_: Throwable) {
        }

        currentQueueId = existingSlot.id
        currentQueueName = req.queueName?.takeIf { it.isNotBlank() }
            ?: existingSlot.name.takeIf { it.isNotBlank() }
            ?: req.source.title.ifEmpty { getString(R.string.audio_default_queue_name) }

        val savedMode = req.initialMode ?: existingSlot.mode
        val tree = AudioPlaylistTree(
            rootTracks = req.tracks,
            startIndex = req.startIndex,
            source = req.source,
            mode = savedMode
        )

        var resumePosMs = req.startPositionMs
        if (req.tryResume && AudioResumeStore.isEnabled() && req.startIndex == 0 && resumePosMs <= 0L) {
            val rec = AudioResumeStore.readForSource(req.source.sourceKey)
            if (rec != null) {
                val found = tree.findRootIndexByKey(rec.trackKey, rec.aid, rec.cid)
                if (found >= 0) {
                    tree.jumpTo(found)
                    resumePosMs = AudioResumeCodec.sanitizeResumePositionMs(rec.positionMs, rec.durationMs)
                }
            }
        }

        activeTree = tree
        consecutiveFailures = 0
        syncCurrentQueueToStore(startingQueue = true)
        publishTreeMeta(statusText = getString(R.string.audio_status_loading))

        val first = tree.current()
        if (first != null) {
            playTrack(first, resumePosMs)
        }

        // 若是在线收藏夹且还有后续分页，后台低速自动续拉，做到「整夹无缝连听」
        if (req.source.sourceType == AudioSourceType.FAVORITE && req.source.hasMore && req.source.mediaId > 0L) {
            startBackgroundFavoritePaging(req.source, tree)
        }
    }

    private fun startBackgroundFavoritePaging(source: AudioPlaylistSource, tree: AudioPlaylistTree) {
        val token = favPagingToken.incrementAndGet()
        CenterThreadPool.run {
            var page = source.nextPage.coerceAtLeast(2)
            val maxPages = page + 14 // 最多自动续拉约 300 首，防止巨型收藏夹触发风控
            while (page <= maxPages && favPagingToken.get() == token && activeTree === tree) {
                try {
                    Thread.sleep(650L)
                    if (favPagingToken.get() != token || activeTree !== tree) break
                    val pageRes = FavoriteApi.fetchFolderMedias(
                        source.mediaId,
                        page,
                        source.favOrder.ifEmpty { FavoriteApi.ORDER_FAV_TIME },
                        source.favKeyword.ifEmpty { null }
                    )
                    if (pageRes.code < 0 || pageRes.items.isEmpty()) break
                    val newTracks = pageRes.items.map { it.card.toFavoriteAudioTrack() }
                    mainHandler.post {
                        if (activeTree === tree && favPagingToken.get() == token) {
                            val added = tree.appendRootTracks(newTracks)
                            if (added > 0) {
                                publishTreeMeta()
                            }
                        }
                    }
                    if (pageRes.code == 1) break
                    page++
                } catch (t: Throwable) {
                    Logu.d(TAG, "收藏夹后台续拉停止（page=$page）：${AudioSourceFailure.from(t)}")
                    break
                }
            }
        }
    }

    private fun playTrack(track: AudioTrack, seekMs: Long = 0L) {
        val token = playToken.incrementAndGet()
        mainHandler.removeCallbacks(startupWatchdog)
        saveResumeNow()
        releasePlayer()

        currentTrackRef = track
        // 在发布新曲目快照前撤销旧歌词；取流慢或失败时也不能保留上一首。
        lyricSession.select(track)
        pendingSeekMs = seekMs.coerceAtLeast(0L)
        currentCandidates = emptyList()
        currentCandidateIndex = 0
        prefetchedForTrackKey = ""
        albumArtBitmap = null
        // 切歌立即清零 A-B 复读与附加跳段记录，并载入该曲目永久缓存的歌词延迟偏移
        abLoop = AudioAbLoopPolicy.reset()
        audioSkipper?.reset()
        mainHandler.removeCallbacks(clearTransientStatus)
        val trackOffsetMs = AudioLyricDelayStore.getOffsetMs(track.stableKey())
        val trackLiked = track.videoActionAid?.let { likedAidMap[it] } == true

        updateSnapshot {
            it.copy(
                active = true,
                isPlaying = false,
                isPreparing = true,
                isBuffering = true,
                positionMs = pendingSeekMs,
                durationMs = if (track.durationSec > 0) track.durationSec * 1000L else 0L,
                bufferedPercent = 0,
                track = track,
                abLoop = abLoop,
                eqPreset = eqController.applied,
                lyricOffsetMs = trackOffsetMs,
                isLiked = trackLiked,
                playingFromCache = track.isLocal || AudioPrefetchManager.isCached(this, track),
                statusText = getString(R.string.audio_status_loading),
                errorMessage = null
            )
        }
        syncCurrentQueueToStore()
        publishTreeMeta()
        updateNotification(force = true)

        // 先尝试本地文件或已落盘的智能预缓存（0ms 瞬时开播！）
        val cachedFile = if (track.isLocal) File(track.localAudioPath) else AudioPrefetchManager.getCachedFile(this, track)
        if (cachedFile != null && cachedFile.isFile && cachedFile.length() > 0L) {
            if (!track.isLocal) {
                AudioPrefetchManager.markProtected(cachedFile.name)
            } else {
                AudioPrefetchManager.markProtected(null)
            }
            startIjkWithSource(
                token = token,
                dataSource = cachedFile.absolutePath,
                isLocalFile = true,
                track = track
            )
            // 本地/缓存命中后异步加载歌词与非音乐段跳过标注，在线缓存顺便检查可进入子层元数据
            loadLyricsAsync(track)
            if (!track.isAu) loadAudioSegments(track)
            if (!track.isAu && !track.isLocal && track.aid > 0L && track.enterableKind == AudioTrack.ENTERABLE_NONE) {
                enrichOnlineMetadataAsync(token, track)
            }
            return
        }

        AudioPrefetchManager.markProtected(null)
        // 音频区 au：直接按 auid 取流，不需要也没有可用的视频稿件 aid/cid、DASH、分P或合集信息
        if (track.isAu) {
            resolveAndStartAuTrack(token, track)
            return
        }
        // 在线曲目：后台拿 VideoInfo（若缺 cid / 顺带零额外请求拿分P与合集信息）+ DASH 音频流
        CenterThreadPool.run {
            try {
                var resolvedTrack = track
                var fetchedInfo: VideoInfo? = enterableInfoCache[track.aid]
                if (resolvedTrack.aid > 0L && (resolvedTrack.cid <= 0L || fetchedInfo == null)) {
                    fetchedInfo = VideoInfoApi.getVideoInfo(resolvedTrack.aid)
                    if (fetchedInfo != null) {
                        enterableInfoCache[resolvedTrack.aid] = fetchedInfo
                    }
                }
                if (fetchedInfo != null) {
                    if (fetchedInfo.stats != null && fetchedInfo.aid > 0L) {
                        likedAidMap[fetchedInfo.aid] = fetchedInfo.stats.liked
                    }
                    resolvedTrack = applyVideoInfoMetadata(resolvedTrack, fetchedInfo)
                }

                if (playToken.get() != token) return@run

                if (resolvedTrack.cid <= 0L) {
                    mainHandler.post {
                        if (playToken.get() == token) {
                            onTrackFailed(getString(R.string.audio_err_video_info))
                        }
                    }
                    return@run
                }

                // 回填拿到的 cid / 封面 / UP主 / 可进入分P或合集提示，并触发非音乐段标注查询
                mainHandler.post {
                    if (playToken.get() == token) {
                        currentTrackRef = resolvedTrack
                        activeTree?.updateCurrent { resolvedTrack }
                        publishTreeMeta()
                        loadAudioSegments(resolvedTrack)
                    }
                }

                // 拿到 cid 后再查一次预缓存（收藏夹条目初始 cid=0，现在拿到真实 cid 可能正好命中缓存！）
                val lateCached = AudioPrefetchManager.getCachedFile(this@AudioPlayerService, resolvedTrack)
                if (lateCached != null && lateCached.isFile && lateCached.length() > 0L) {
                    AudioPrefetchManager.markProtected(lateCached.name)
                    mainHandler.post {
                        if (playToken.get() == token) {
                            updateSnapshot { it.copy(playingFromCache = true) }
                            startIjkWithSource(token, lateCached.absolutePath, true, resolvedTrack)
                            loadLyricsAsync(resolvedTrack)
                        }
                    }
                    return@run
                }

                val stream = AudioPrefetchManager.resolveAudioStream(resolvedTrack)
                if (playToken.get() != token) return@run
                if (stream == null || stream.urls.isEmpty()) {
                    mainHandler.post {
                        if (playToken.get() == token) {
                            onTrackFailed(getString(R.string.audio_err_no_stream))
                        }
                    }
                    return@run
                }

                mainHandler.post {
                    if (playToken.get() != token) return@post
                    currentCandidates = stream.urls
                    currentCandidateIndex = 0
                    startIjkWithSource(token, stream.urls[0], false, resolvedTrack)
                    loadLyricsAsync(resolvedTrack)
                }

                // 顺便在后台把当前正在听的音频也落盘缓存，回头再听或拖动进度条零流量
                if (!stream.muxed && AudioPrefetchManager.isEnabled()) {
                    AudioPrefetchManager.cacheToDisk(this@AudioPlayerService, resolvedTrack, stream.urls)
                }
            } catch (t: Throwable) {
                val reason = describeSourceFailure("解析音频流失败", t)
                mainHandler.post {
                    if (playToken.get() == token) {
                        onTrackFailed(reason)
                    }
                }
            }
        }
    }

    /** 音频区 au 在线起播：接口取流 → 设置候选 CDN → IJK 起播/加载歌词 → 可选落盘预缓存。 */
    private fun resolveAndStartAuTrack(token: Int, track: AudioTrack) {
        CenterThreadPool.run {
            try {
                val stream = AudioPrefetchManager.resolveAudioStream(track)
                if (playToken.get() != token) return@run
                if (stream == null || stream.urls.isEmpty()) {
                    mainHandler.post {
                        if (playToken.get() == token) {
                            onTrackFailed(getString(R.string.audio_err_no_stream))
                        }
                    }
                    return@run
                }

                mainHandler.post {
                    if (playToken.get() != token) return@post
                    currentCandidates = stream.urls
                    currentCandidateIndex = 0
                    startIjkWithSource(token, stream.urls[0], false, track)
                    loadLyricsAsync(track)
                }

                if (AudioPrefetchManager.isEnabled()) {
                    AudioPrefetchManager.cacheToDisk(this@AudioPlayerService, track, stream.urls)
                }
            } catch (t: Throwable) {
                val reason = describeSourceFailure("解析音频区音频流失败", t)
                mainHandler.post {
                    if (playToken.get() == token) {
                        onTrackFailed(reason)
                    }
                }
            }
        }
    }

    private fun enrichOnlineMetadataAsync(token: Int, track: AudioTrack) {
        CenterThreadPool.run {
            try {
                val info = enterableInfoCache[track.aid] ?: VideoInfoApi.getVideoInfo(track.aid) ?: return@run
                enterableInfoCache[track.aid] = info
                val enriched = applyVideoInfoMetadata(track, info)
                mainHandler.post {
                    if (playToken.get() == token) {
                        currentTrackRef = enriched
                        activeTree?.updateCurrent { enriched }
                        publishTreeMeta()
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun applyVideoInfoMetadata(track: AudioTrack, info: VideoInfo): AudioTrack {
        val cid = if (track.cid > 0L) track.cid else info.cids.firstOrNull() ?: 0L
        val artist = track.artist.ifEmpty { info.staff.firstOrNull()?.name ?: "" }
        val cover = track.cover.ifEmpty { info.cover ?: "" }
        val durationSec = if (track.durationSec > 0) track.durationSec else {
            info.pageDurations?.firstOrNull()?.toInt() ?: 0
        }

        var enterableLabel = track.enterableLabel
        var enterableKind = track.enterableKind
        // 仅在根目录层提示可进入子层：合集优先于分P（与本仓虚拟合集 §7.43 一致）
        if (activeTree?.isInNestedLayer != true) {
            val col = info.collection
            val colItems = if (col != null) Collection.toPlaylist(col) else emptyList()
            if (col != null && colItems.size > 1) {
                enterableKind = AudioTrack.ENTERABLE_ONLINE_COLLECTION
                enterableLabel = getString(R.string.audio_enter_collection, col.title, colItems.size)
            } else if (info.cids.size > 1) {
                enterableKind = AudioTrack.ENTERABLE_ONLINE_PAGES
                enterableLabel = getString(R.string.audio_enter_pages, info.cids.size)
            }
        }
        return track.copy(
            cid = cid,
            bvid = track.bvid.ifEmpty { info.bvid ?: "" },
            artist = artist,
            cover = cover,
            durationSec = durationSec,
            enterableLabel = enterableLabel,
            enterableKind = enterableKind
        )
    }

    private fun startIjkWithSource(token: Int, dataSource: String, isLocalFile: Boolean, track: AudioTrack) {
        if (playToken.get() != token) return
        if (!IjkNativeLibs.ensureLoaded(this)) {
            // 26.12.12：与播放页同一套分情形文案（装错 ABI / 被改包 / 安装损坏）
            onTrackFailed(IjkNativeLibs.failureText(this))
            return
        }
        releasePlayer()

        val mp = try {
            IjkMediaPlayer()
        } catch (t: Throwable) {
            IjkNativeLibs.reportCreateFailure(this, t)
            onTrackFailed(IjkNativeLibs.failureText(this))
            return
        }
        ijkPlayer = mp
        IjkAudioOptions.applyTo(mp, isLocalFile)
        mp.setAudioStreamType(AudioManager.STREAM_MUSIC)

        val gain = PlayerVolumePolicy.percentToGain(volumePercent)
        mp.setVolume(gain, gain)

        mp.setOnPreparedListener { player ->
            mainHandler.post {
                if (playToken.get() != token || ijkPlayer !== player) return@post
                mainHandler.removeCallbacks(startupWatchdog)
                consecutiveFailures = 0

                val dur = player.duration.coerceAtLeast(0L)
                if (pendingSeekMs in 1L until (dur - 1500L).coerceAtLeast(1L)) {
                    try {
                        player.seekTo(pendingSeekMs)
                    } catch (_: Throwable) {
                    }
                }
                pendingSeekMs = 0L

                try {
                    player.setSpeed(speed)
                } catch (_: Throwable) {
                }

                // 超过 100 的放大档要等音频会话就绪才套得上；设备不支持就按 100 处理并提示
                if (volumePercent > AudioVolumeBoostPolicy.BASE_PERCENT && !applyVolumeBoost(volumePercent)) {
                    commitVolume(AudioVolumeBoostPolicy.BASE_PERCENT)
                    notifyBoostUnsupported()
                }

                requestAudioFocus()
                player.start()
                // 听歌页的 IJK 使用 AudioTrack，不绑定全局会话 0，也不更改媒体音量。
                eqController.apply(eqSessionId(), eqPreset, customEq)
                PlaybackWakeLock.acquire(this@AudioPlayerService)

                updateSnapshot {
                    it.copy(
                        isPlaying = true,
                        isPreparing = false,
                        isBuffering = false,
                        durationMs = dur,
                        eqPreset = eqController.applied,
                        statusText = "",
                        errorMessage = null
                    )
                }
                syncMediaSession(forceMetadata = true)
                updateNotification(force = true)
            }
        }

        mp.setOnCompletionListener { player ->
            mainHandler.post {
                if (playToken.get() != token || ijkPlayer !== player) return@post
                onTrackCompleted()
            }
        }

        mp.setOnBufferingUpdateListener { player, percent ->
            mainHandler.post {
                if (playToken.get() != token || ijkPlayer !== player) return@post
                updateSnapshot { it.copy(bufferedPercent = percent.coerceIn(0, 100)) }
            }
        }

        mp.setOnInfoListener { player, what, _ ->
            mainHandler.post {
                if (playToken.get() != token || ijkPlayer !== player) return@post
                when (what) {
                    // 部分设备在第一帧音频输出后才能取得有效会话；不在定时器里反复请求硬件。
                    IMediaPlayer.MEDIA_INFO_AUDIO_RENDERING_START -> if (eqPreset != AudioEqPreset.ORIGINAL &&
                        eqController.applied == AudioEqPreset.ORIGINAL) {
                        eqController.apply(eqSessionId(), eqPreset, customEq)
                        updateSnapshot { it.copy(eqPreset = eqController.applied) }
                    }
                    IMediaPlayer.MEDIA_INFO_BUFFERING_START ->
                        updateSnapshot { it.copy(isBuffering = true, statusText = getString(R.string.audio_status_buffering)) }
                    IMediaPlayer.MEDIA_INFO_BUFFERING_END ->
                        updateSnapshot { it.copy(isBuffering = false, statusText = "") }
                }
            }
            false
        }

        mp.setOnErrorListener { player, what, extra ->
            mainHandler.post {
                if (playToken.get() != token || ijkPlayer !== player) return@post
                mainHandler.removeCallbacks(startupWatchdog)
                Logu.w(TAG, "ijk 播放报错 what=$what extra=$extra source=${if (isLocalFile) "local" else "net"}")
                if (!isLocalFile) {
                    tryNextCandidateOrFail(getString(R.string.audio_err_play_code, what))
                } else {
                    onTrackFailed(getString(R.string.audio_err_local_file))
                }
            }
            true
        }

        try {
            // 本地文件直读；在线只把回环地址交给 IJK，签名直链和凭据留在应用网络层。
            mp.dataSource = audioSource.open(dataSource, isLocalFile) {
                SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
            }
            if (!isLocalFile) mainHandler.postDelayed(startupWatchdog, STARTUP_WATCHDOG_MS)
            mp.prepareAsync()
        } catch (t: Throwable) {
            val reason = describeSourceFailure("设置数据源失败", t)
            if (!isLocalFile) {
                tryNextCandidateOrFail(reason)
            } else {
                onTrackFailed(getString(R.string.audio_err_local_file))
            }
        }
    }

    /** 异常消息可能包含签名直链、响应正文或本地路径；日志和播放状态只用结构化信息。 */
    private fun describeSourceFailure(stage: String, error: Throwable): String {
        val kind = AudioSourceFailure.from(error)
        Logu.e(TAG, "$stage：$kind")
        return getString(when (kind) {
            AudioSourceFailure.TIMEOUT -> R.string.audio_err_timeout
            AudioSourceFailure.DNS, AudioSourceFailure.TLS, AudioSourceFailure.IO -> R.string.audio_err_source_network
            else -> R.string.audio_err_no_stream
        })
    }

    private fun tryNextCandidateOrFail(reason: String) {
        val track = currentTrackRef
        val nextIdx = currentCandidateIndex + 1
        if (track != null && nextIdx in currentCandidates.indices) {
            currentCandidateIndex = nextIdx
            Logu.i(TAG, "切换备用 CDN 线路：${nextIdx + 1}/${currentCandidates.size}")
            updateSnapshot { it.copy(statusText = getString(R.string.audio_status_switch_cdn)) }
            startIjkWithSource(playToken.get(), currentCandidates[nextIdx], false, track)
            return
        }
        onTrackFailed(reason)
    }

    private fun onTrackFailed(reason: String) {
        releasePlayer()
        PlaybackWakeLock.release()
        consecutiveFailures++
        updateSnapshot {
            it.copy(
                isPlaying = false,
                isPreparing = false,
                isBuffering = false,
                statusText = "",
                errorMessage = reason
            )
        }
        syncMediaSession(forceMetadata = false)
        updateNotification(force = true)

        val tree = activeTree
        if (tree != null && consecutiveFailures < AudioPrefetchCachePolicy.MAX_CONSECUTIVE_FAILURES && tree.canNext(auto = true)) {
            Logu.w(TAG, "曲目失败($consecutiveFailures/${AudioPrefetchCachePolicy.MAX_CONSECUTIVE_FAILURES})，1.2 秒后自动跳下一首")
            val token = playToken.get()
            mainHandler.postDelayed({
                if (playToken.get() == token) {
                    skipNext(auto = true)
                }
            }, 1200L)
        }
    }

    private fun onTrackCompleted() {
        // 睡眠定时「播完本首停止」
        if (sleepTimer.mode == SleepTimerMode.END_OF_TRACK) {
            sleepTimer = AudioSleepTimerPolicy.off()
            pauseInternal(abandonFocus = true)
            updateSnapshot { it.copy(sleepTimer = sleepTimer, statusText = getString(R.string.audio_sleep_triggered)) }
            return
        }
        val tree = activeTree ?: return
        val step = tree.advance(auto = true)
        if (step == null) {
            pauseInternal(abandonFocus = true)
            updateSnapshot { it.copy(positionMs = it.durationMs, statusText = getString(R.string.audio_status_queue_end)) }
            return
        }
        if (step.replayCurrent) {
            seekTo(0L)
            resumeInternal()
            return
        }
        playTrack(step.track, 0L)
    }

    private fun onTick() {
        val snap = _snapshot.value
        if (!snap.active) return

        // 1. 睡眠定时检查
        val now = SystemClock.elapsedRealtime()
        if (sleepTimer.isExpired(now)) {
            sleepTimer = AudioSleepTimerPolicy.off()
            pauseInternal(abandonFocus = true)
            updateSnapshot { it.copy(sleepTimer = sleepTimer, statusText = getString(R.string.audio_sleep_triggered)) }
            return
        }

        val mp = ijkPlayer
        if (mp != null && !snap.isPreparing) {
            val pos = try { mp.currentPosition.coerceAtLeast(0L) } catch (_: Throwable) { snap.positionMs }
            val dur = try { mp.duration.coerceAtLeast(snap.durationMs) } catch (_: Throwable) { snap.durationMs }
            val playing = isPlayerPlaying()
            // A-B 复读到达 B 点自动回跳至 A 点
            if (playing && AudioAbLoopPolicy.shouldLoopBack(abLoop, pos)) {
                seekTo(abLoop.pointAMs)
                return
            }
            // 附加跳段（实现与文案都在私有侧）：命中就跳过去，片尾段直接切下一首
            if (playing) {
                val action = audioSkipper?.onTick(pos, dur)
                if (action != null) {
                    if (action.skipToNextTrack) {
                        onTrackCompleted()
                        return
                    }
                    seekTo(action.targetMs)
                    val text = action.statusText
                    if (!text.isNullOrEmpty()) showTransientStatus(text)
                    return
                }
            }
            updateSnapshot {
                it.copy(
                    isPlaying = playing,
                    positionMs = pos,
                    durationMs = dur,
                    sleepTimer = sleepTimer,
                    abLoop = abLoop
                )
            }
            if (playing) {
                PlaybackWakeLock.acquire(this)
                maybeTriggerNextPrefetch(pos, dur)
                if (now - lastResumeSaveElapsed >= RESUME_SAVE_INTERVAL_MS) {
                    lastResumeSaveElapsed = now
                    saveResumeNow()
                }
            } else {
                PlaybackWakeLock.release()
            }
            syncMediaSession(forceMetadata = false)
            updateNotification(force = false)
        }
    }

    private fun maybeTriggerNextPrefetch(posMs: Long, durMs: Long) {
        val curKey = currentTrackRef?.stableKey().orEmpty()
        if (curKey.isEmpty() || prefetchedForTrackKey == curKey) return
        if (!AudioPrefetchCachePolicy.shouldTriggerPrefetch(posMs, durMs)) return
        val nextTrack = activeTree?.peekNext(auto = true) ?: return
        if (nextTrack.isLocal) return
        prefetchedForTrackKey = curKey
        CenterThreadPool.run {
            AudioPrefetchManager.prefetchTrack(this@AudioPlayerService, nextTrack)
        }
    }

    // ==================== 外部控制 API ====================

    fun togglePlayPause() {
        if (isPlayerPlaying()) {
            pauseInternal(abandonFocus = true)
        } else {
            val mp = ijkPlayer
            if (mp != null && !_snapshot.value.isPreparing) {
                resumeInternal()
            } else {
                currentTrackRef?.let { playTrack(it, _snapshot.value.positionMs) }
            }
        }
    }

    private fun resumeInternal() {
        val mp = ijkPlayer ?: return
        requestAudioFocus()
        try {
            mp.start()
            PlaybackWakeLock.acquire(this)
            updateSnapshot { it.copy(isPlaying = true, errorMessage = null, statusText = "") }
            syncMediaSession(forceMetadata = false)
            updateNotification(force = true)
        } catch (t: Throwable) {
            Logu.w(TAG, "恢复播放失败：${AudioSourceFailure.from(t)}")
        }
    }

    private fun pauseInternal(abandonFocus: Boolean) {
        val mp = ijkPlayer
        try {
            if (mp != null && mp.isPlaying) mp.pause()
        } catch (_: Throwable) {
        }
        if (abandonFocus) abandonAudioFocus()
        PlaybackWakeLock.release()
        saveResumeNow()
        updateSnapshot { it.copy(isPlaying = false) }
        syncMediaSession(forceMetadata = false)
        updateNotification(force = true)
    }

    fun skipNext(auto: Boolean = false) {
        val tree = activeTree ?: return
        val step = tree.advance(auto = auto) ?: return
        consecutiveFailures = 0
        if (step.replayCurrent) {
            seekTo(0L)
            resumeInternal()
            return
        }
        playTrack(step.track, 0L)
    }

    fun skipPrevious() {
        val tree = activeTree ?: return
        // 播放超过 5 秒且用户按上一首：若无法回退则重播本首；能回退则直接上一首（手表切歌更干脆）
        val prev = tree.previous()
        if (prev != null) {
            consecutiveFailures = 0
            playTrack(prev, 0L)
        } else {
            seekTo(0L)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val tree = activeTree ?: return
        val target = tree.jumpTo(index) ?: return
        consecutiveFailures = 0
        playTrack(target, 0L)
    }

    fun seekTo(posMs: Long) {
        val dur = _snapshot.value.durationMs
        val clamped = if (dur > 0L) posMs.coerceIn(0L, dur) else posMs.coerceAtLeast(0L)
        val mp = ijkPlayer
        if (mp != null && !_snapshot.value.isPreparing) {
            try {
                mp.seekTo(clamped)
            } catch (_: Throwable) {
            }
        } else {
            pendingSeekMs = clamped
        }
        updateSnapshot { it.copy(positionMs = clamped) }
        syncMediaSession(forceMetadata = false)
    }

    fun seekByDelta(deltaMs: Long) {
        seekTo(_snapshot.value.positionMs + deltaMs)
    }

    fun cycleMode(): PlayQueueMode {
        val tree = activeTree ?: return PlayQueueMode.SEQUENTIAL
        val next = tree.cycleMode()
        SharedPreferencesUtil.putString(SettingsKeys.AUDIO_PLAY_MODE, next.storageValue)
        syncCurrentQueueToStore()
        publishTreeMeta()
        syncMediaSession(forceMetadata = false)
        return next
    }

    /** 三段切换 A-B 复读（关 → 设 A 点 → 设 B 点循环 → 关）。 */
    fun cycleAbLoop(): AudioAbLoopState {
        val snap = _snapshot.value
        abLoop = AudioAbLoopPolicy.cycle(abLoop, snap.positionMs, snap.durationMs)
        updateSnapshot { it.copy(abLoop = abLoop) }
        return abLoop
    }

    fun clearAbLoop() {
        abLoop = AudioAbLoopPolicy.reset()
        updateSnapshot { it.copy(abLoop = abLoop) }
    }

    /** 只取听歌播放器自己的音频会话。部分裁剪版固件在输出未就绪时会返回 0。 */
    private fun eqSessionId(): Int = try { ijkPlayer?.audioSessionId ?: 0 }
        catch (_: RuntimeException) { 0 } catch (_: LinkageError) { 0 }

    private fun changeEq(preset: AudioEqPreset, editor: AudioEqEditorState?, levels: List<Int>?): Boolean {
        val sid = eqSessionId()
        if (editor != null && (editor.sessionId != sid || editor.playbackGeneration != playToken.get())) return false
        val next = if (preset == AudioEqPreset.CUSTOM) {
            if (editor == null || levels == null) return false
            AudioEqCurve.from(editor.layout, levels) ?: return false
        } else customEq
        val ok = eqController.apply(sid, preset, next, editor?.layout)
        if (ok) {
            eqPreset = preset
            if (preset == AudioEqPreset.CUSTOM) customEq = next
            SharedPreferencesUtil.getSharedPreferences().edit().apply {
                putString(SettingsKeys.AUDIO_EQ_PRESET, preset.storageValue)
                if (preset == AudioEqPreset.CUSTOM) putString(SettingsKeys.AUDIO_EQ_CUSTOM, next.encode())
            }.apply()
        }
        updateSnapshot { it.copy(eqPreset = eqController.applied) }
        return ok
    }

    /** 微调当前曲目歌词延迟（毫秒），永久缓存到本地。 */
    fun shiftLyricOffset(deltaMs: Long): Long {
        val key = currentTrackRef?.stableKey().orEmpty()
        if (key.isEmpty()) return 0L
        val updated = AudioLyricDelayStore.shiftOffsetMs(key, deltaMs)
        updateSnapshot { it.copy(lyricOffsetMs = updated) }
        return updated
    }

    fun resetLyricOffset() {
        val key = currentTrackRef?.stableKey().orEmpty()
        if (key.isEmpty()) return
        AudioLyricDelayStore.setOffsetMs(key, 0L)
        updateSnapshot { it.copy(lyricOffsetMs = 0L) }
    }

    /** 应用用户手动绑定的歌词结果并立即刷新（兼容在线曲目解析 cid 前后的两种 stableKey）。 */
    fun applyManualBoundLyric(result: AudioLyricResult) {
        lyricSession.bind(currentTrackRef, result)
    }

    /** 附加跳段的实现入口：公开构建拿不到实现，就当作没有这项功能。 */
    private fun skipper(): OptionalFeatures.AudioSegmentSkipper? {
        audioSkipper?.let { return it }
        val created = OptionalFeatures.createAudioSegmentSkipper() ?: return null
        audioSkipper = created
        return created
    }

    /** 载入当前曲目的附加跳段（查询在私有侧，可能联网；本地曲目只读它自己的缓存目录）。 */
    private fun loadAudioSegments(track: AudioTrack) {
        val impl = skipper() ?: return
        val dir = if (track.isLocal) track.localMediaDir else ""
        CenterThreadPool.run { impl.onTrack(track.bvid, track.cid, track.durationSec.toLong(), dir) }
    }

    private fun showTransientStatus(text: String) {
        mainHandler.removeCallbacks(clearTransientStatus)
        updateSnapshot { it.copy(statusText = text) }
        mainHandler.postDelayed(clearTransientStatus, 2_500L)
    }

    /** 刷新附加跳段设置（例如用户在工具箱一键切换后立即生效）。 */
    fun refreshAudioSegmentSkip() {
        val impl = skipper() ?: return
        impl.reset()
        val cur = currentTrackRef
        if (cur != null && !cur.isAu && impl.isEnabled()) loadAudioSegments(cur)
    }

    /** 点赞 / 取消点赞当前在线曲目。 */
    fun toggleLikeCurrentTrack(callback: ((Boolean, String) -> Unit)? = null) {
        val track = currentTrackRef
        if (track == null) {
            callback?.invoke(false, getString(R.string.audio_like_unavailable_local))
            return
        }
        if (track.isAu) {
            callback?.invoke(false, getString(R.string.audio_like_unavailable_au))
            return
        }
        val aid = track.videoActionAid
        if (aid == null) {
            callback?.invoke(false, getString(R.string.audio_like_unavailable_local))
            return
        }
        if (SharedPreferencesUtil.getLong("mid", 0L) <= 0L) {
            callback?.invoke(false, getString(R.string.audio_like_need_login))
            return
        }
        val currentlyLiked = likedAidMap[aid] == true
        CenterThreadPool.run {
            try {
                val code = LikeCoinFavApi.like(aid, if (currentlyLiked) 2 else 1)
                mainHandler.post {
                    when (code) {
                        0 -> {
                            val newLiked = !currentlyLiked
                            likedAidMap[aid] = newLiked
                            if (currentTrackRef?.videoActionAid == aid) {
                                updateSnapshot { it.copy(isLiked = newLiked) }
                            }
                            callback?.invoke(
                                true,
                                getString(if (newLiked) R.string.audio_like_done else R.string.audio_like_cancelled)
                            )
                        }
                        65006 -> {
                            likedAidMap[aid] = true
                            if (currentTrackRef?.videoActionAid == aid) {
                                updateSnapshot { it.copy(isLiked = true) }
                            }
                            callback?.invoke(true, getString(R.string.audio_like_already))
                        }
                        else -> {
                            callback?.invoke(false, getString(R.string.audio_like_failed, code))
                        }
                    }
                }
            } catch (t: Throwable) {
                mainHandler.post {
                    callback?.invoke(false, t.message ?: getString(R.string.audio_like_failed, -1))
                }
            }
        }
    }

    /** 多队列切换：先保存当前队列状态，再加载目标队列并从上次位置续播。 */
    fun switchQueue(queueId: String, autoPlay: Boolean = true): Boolean {
        saveResumeNow()
        syncCurrentQueueToStore()
        val slot = AudioMultiQueueStore.getQueue(queueId) ?: return false
        if (!AudioMultiQueueStore.setActiveQueueId(slot.id)) return false
        adoptQueue(slot, autoPlay)
        return true
    }

    /** 接管已选定的槽位，不再保存旧树。删除/清空后不能走普通切换的离开保存。 */
    private fun adoptQueue(slot: AudioQueueSlot, autoPlay: Boolean) {
        // playTrack 会自动保存上一首断点，不能把旧曲目写入新来源。
        currentTrackRef = null
        currentQueueId = slot.id
        currentQueueName = slot.name
        favPagingToken.incrementAndGet()

        if (slot.tracks.isEmpty()) {
            playToken.incrementAndGet()
            releasePlayer()
            PlaybackWakeLock.release()
            abandonAudioFocus()
            resumeOnFocusGain = false
            activeTree = null
            abLoop = AudioAbLoopPolicy.reset()
            lyricSession.select(null)
            updateSnapshot {
                it.copy(
                    active = true,
                    isPlaying = false,
                    isPreparing = false,
                    isBuffering = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    track = null,
                    queueId = slot.id,
                    queueName = slot.name,
                    queueCount = AudioMultiQueueStore.listQueues().size,
                    sourceTitle = slot.name,
                    layerTitle = slot.name,
                    isInNestedLayer = false,
                    currentIndex = 0,
                    layerSize = 0,
                    canNext = false,
                    canPrevious = false,
                    mode = slot.mode,
                    abLoop = abLoop,
                    statusText = "",
                    errorMessage = null,
                    queueRevision = it.queueRevision + 1
                )
            }
            syncMediaSession(forceMetadata = false)
            updateNotification(force = true)
            return
        }

        val startIdx = slot.currentIndex.coerceIn(0, slot.tracks.lastIndex)
        val tree = AudioPlaylistTree(
            rootTracks = slot.tracks,
            startIndex = startIdx,
            source = slot.source,
            mode = slot.mode
        )
        activeTree = tree
        consecutiveFailures = 0
        publishTreeMeta()
        val first = tree.current()
        if (first != null && autoPlay) {
            playTrack(first, 0L)
        }
    }

    fun renameActiveOrTargetQueue(queueId: String, newName: String): Boolean {
        val ok = AudioMultiQueueStore.renameQueue(queueId, newName)
        if (ok && queueId == currentQueueId) {
            currentQueueName = newName.trim()
            publishTreeMeta()
        } else if (ok) {
            updateSnapshot { it.copy(queueCount = AudioMultiQueueStore.listQueues().size, queueRevision = it.queueRevision + 1) }
        }
        return ok
    }

    private fun onQueueDeleted(queueId: String) {
        if (queueId == currentQueueId) {
            adoptQueue(AudioMultiQueueStore.getActiveQueue(), autoPlay = true)
        } else {
            updateSnapshot { it.copy(queueCount = AudioMultiQueueStore.listQueues().size, queueRevision = it.queueRevision + 1) }
        }
    }

    private fun syncCurrentQueueToStore(startingQueue: Boolean = false) {
        val tree = activeTree ?: return
        val qId = currentQueueId.ifEmpty { AudioMultiQueueStore.DEFAULT_QUEUE_ID }
        val qName = currentQueueName.ifEmpty { tree.source.title }
        AudioMultiQueueStore.syncProgress(
            queueId = qId,
            currentIndex = tree.rootCurrentIndex.coerceAtLeast(0),
            mode = tree.mode,
            tracks = tree.rootTracksSnapshot(),
            source = tree.source,
            name = qName,
            startingQueue = startingQueue
        )
    }

    fun setSpeed(newSpeed: Float) {
        speed = newSpeed.coerceIn(0.5f, 2.0f)
        SharedPreferencesUtil.putFloat(SettingsKeys.AUDIO_PLAY_SPEED, speed)
        try {
            ijkPlayer?.setSpeed(speed)
        } catch (_: Throwable) {
        }
        updateSnapshot { it.copy(speed = speed) }
        syncMediaSession(forceMetadata = false)
    }

    /** 设置软件音量（0~150）。超过 100 的部分走系统响度增强；设备不支持时按 100 处理并提示。 */
    fun setVolumePercent(percent: Int) {
        val requested = AudioVolumeBoostPolicy.clampPercent(percent)
        if (applyVolumeBoost(requested)) {
            commitVolume(requested)
        } else {
            commitVolume(AudioVolumeBoostPolicy.BASE_PERCENT)
            notifyBoostUnsupported()
        }
    }

    /**
     * 把超过 100 的部分交给系统响度增强。
     *
     * 返回 false 只表示「确实需要放大、音频会话也在、但设备不支持」；不需要放大或还没音频会话
     * （没在播）时都返回 true，放大留到 onPrepared 再套。
     */
    private fun applyVolumeBoost(percent: Int): Boolean {
        val boost = AudioVolumeBoostPolicy.boostMillibels(percent)
        val sid = try { ijkPlayer?.audioSessionId ?: 0 } catch (_: Throwable) { 0 }
        if (sid <= 0) return true
        return try {
            gainController.attach(sid, boost)
        } catch (_: Throwable) {
            false
        }
    }

    /** 落定一个音量百分比：写存档、套内核增益、推快照。 */
    private fun commitVolume(percent: Int) {
        volumePercent = percent
        PlayerVolumeStore.storePercentAllowBoost(percent)
        // 内核只吃 0~100：大于 100 的值在这里被钳成满格，放大全靠上面的响度增强
        val gain = PlayerVolumePolicy.percentToGain(percent)
        try {
            ijkPlayer?.setVolume(gain, gain)
        } catch (_: Throwable) {
        }
        updateSnapshot { it.copy(volumePercent = volumePercent) }
    }

    private fun notifyBoostUnsupported() {
        mainHandler.post { MsgUtil.showMsg(getString(R.string.audio_volume_boost_unsupported)) }
    }

    fun adjustVolume(stepPercent: Int): Int {
        setVolumePercent(volumePercent + stepPercent)
        return volumePercent
    }

    fun setSleepTimer(newState: SleepTimerState) {
        sleepTimer = newState
        updateSnapshot { it.copy(sleepTimer = newState) }
    }

    fun enqueueNext(track: AudioTrack) {
        activeTree?.enqueueNext(track)
        syncCurrentQueueToStore()
        publishTreeMeta()
    }

    fun removeQueueItem(index: Int): Boolean {
        val ok = activeTree?.removeAt(index) == true
        if (ok) {
            syncCurrentQueueToStore()
            publishTreeMeta()
        }
        return ok
    }

    /** 队列多选一键批量删除：支持删除含正在播放曲目在内的任意多条，自动切到剩余下一首或清空停止。 */
    fun removeQueueItems(indices: Set<Int>): Int {
        if (indices.isEmpty()) return 0
        val tree = activeTree
        if (tree == null) {
            // 服务尚未起播但队列页展示了本地持久化歌单：直接从多队列存储剔除
            val slot = AudioMultiQueueStore.getQueue(currentQueueId) ?: return 0
            val remaining = slot.tracks.filterIndexed { idx, _ -> idx !in indices }
            val removed = slot.tracks.size - remaining.size
            if (removed > 0) {
                val updated = slot.copy(
                    tracks = remaining,
                    currentIndex = if (remaining.isEmpty()) 0 else slot.currentIndex.coerceIn(0, remaining.lastIndex)
                )
                if (!AudioMultiQueueStore.saveQueue(updated)) return 0
                publishTreeMeta()
            }
            return removed
        }
        val res = tree.removeIndices(indices)
        if (res.removedCount <= 0) return 0
        syncCurrentQueueToStore()
        if (res.currentWasRemoved) {
            val next = res.nextCurrent
            if (next != null) {
                playTrack(next, 0L)
            } else {
                playToken.incrementAndGet()
                releasePlayer()
                currentTrackRef = null
                abLoop = AudioAbLoopPolicy.reset()
                audioSkipper?.reset()
                lyricSession.select(null)
                updateSnapshot {
                    it.copy(
                        isPlaying = false,
                        isPreparing = false,
                        isBuffering = false,
                        positionMs = 0L,
                        durationMs = 0L,
                        track = null,
                        abLoop = abLoop,
                        statusText = "",
                        errorMessage = null
                    )
                }
                publishTreeMeta()
                updateNotification(force = true)
            }
        } else {
            publishTreeMeta()
        }
        return res.removedCount
    }

    /** 虚拟合集两层树：手动进入当前条目的分P / 在线合集 / 本地分P子层。 */
    fun enterCurrentNestedLayer(): Boolean {
        val tree = activeTree ?: return false
        if (tree.isInNestedLayer) return false
        val cur = tree.current() ?: return false

        // 1. 本地多 P 缓存
        if (cur.enterableKind == AudioTrack.ENTERABLE_LOCAL_PAGES && cur.subTracks.size > 1) {
            val first = tree.enterNestedLayer(cur.title, cur.subTracks, 0) ?: return false
            publishTreeMeta()
            playTrack(first, 0L)
            return true
        }

        // 2. 在线分P / 合集（利用已缓存的 VideoInfo）
        val info = enterableInfoCache[cur.videoActionAid ?: return false] ?: return false
        if (cur.enterableKind == AudioTrack.ENTERABLE_ONLINE_COLLECTION) {
            val col = info.collection ?: return false
            val colItems = Collection.toPlaylist(col)
            if (colItems.isEmpty()) return false
            val tracks = ArrayList<AudioTrack>(colItems.size)
            var startIdx = 0
            for (i in colItems.indices) {
                val item = colItems[i]
                if (item.aid == cur.aid) startIdx = i
                tracks.add(
                    AudioTrack(
                        aid = item.aid,
                        cid = item.cid,
                        title = item.title,
                        artist = cur.artist,
                        cover = cur.cover
                    )
                )
            }
            val first = tree.enterNestedLayer(col.title, tracks, startIdx) ?: return false
            publishTreeMeta()
            playTrack(first, 0L)
            return true
        } else if (cur.enterableKind == AudioTrack.ENTERABLE_ONLINE_PAGES && info.cids.size > 1) {
            val tracks = ArrayList<AudioTrack>(info.cids.size)
            for (i in info.cids.indices) {
                tracks.add(
                    AudioTrack(
                        aid = cur.aid,
                        cid = info.cids[i],
                        bvid = cur.bvid,
                        title = info.pagenames.getOrElse(i) { "P${i + 1}" },
                        artist = cur.artist,
                        cover = cur.cover,
                        durationSec = info.pageDurations?.getOrNull(i)?.toInt() ?: 0
                    )
                )
            }
            val first = tree.enterNestedLayer(cur.title, tracks, 0) ?: return false
            publishTreeMeta()
            playTrack(first, 0L)
            return true
        }
        return false
    }

    /** 虚拟合集两层树：手动退回根目录。 */
    fun exitNestedLayer(): Boolean {
        val tree = activeTree ?: return false
        if (!tree.isInNestedLayer) return false
        val restored = tree.exitNestedLayer() ?: return false
        publishTreeMeta()
        playTrack(restored, 0L)
        return true
    }

    fun reloadLyrics(forceOptional: Boolean = false) {
        val track = currentTrackRef ?: return
        loadLyricsAsync(track, forceOptional = forceOptional, bypassCache = true)
    }

    private fun loadLyricsAsync(track: AudioTrack, forceOptional: Boolean = false, bypassCache: Boolean = false) {
        val request = lyricSession.begin(track) ?: return
        CenterThreadPool.run {
            val res = AudioLyricProvider.load(
                context = this@AudioPlayerService,
                track = track,
                forceOptional = forceOptional,
                bypassCache = bypassCache
            )
            mainHandler.post { lyricSession.complete(request, currentTrackRef, res) }
        }
    }

    fun stopAndShutdown() {
        playToken.incrementAndGet()
        lyricSession.select(null)
        favPagingToken.incrementAndGet()
        saveResumeNow()
        releasePlayer()
        PlaybackWakeLock.release()
        abandonAudioFocus()
        try {
            stopForeground(true)
        } catch (_: Throwable) {
        }
        stopSelf()
    }

    // ==================== 内部工具 ====================

    private fun saveResumeNow() {
        if (!AudioResumeStore.isEnabled()) return
        val tree = activeTree ?: return
        val track = currentTrackRef ?: return
        val snap = _snapshot.value
        AudioResumeStore.save(
            AudioResumeRecord(
                sourceKey = tree.source.sourceKey,
                trackKey = track.stableKey(),
                aid = track.aid,
                cid = track.cid,
                positionMs = snap.positionMs,
                durationMs = snap.durationMs,
                title = track.title,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun requestAudioFocus() {
        if (hasAudioFocus) return
        try {
            @Suppress("DEPRECATION")
            val r = audioManager.requestAudioFocus(
                audioFocusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
            hasAudioFocus = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } catch (t: Throwable) {
            Logu.w(TAG, "申请音频焦点失败：${t.message}")
        }
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        hasAudioFocus = false
        try {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        } catch (_: Throwable) {
        }
    }

    private fun isPlayerPlaying(): Boolean = try {
        ijkPlayer?.isPlaying == true
    } catch (_: Throwable) {
        false
    }

    private fun releasePlayer() {
        mainHandler.removeCallbacks(startupWatchdog)
        audioSource.close()
        eqController.release()
        gainController.release()
        val mp = ijkPlayer
        ijkPlayer = null
        if (mp != null) {
            try {
                mp.setOnPreparedListener(null)
                mp.setOnCompletionListener(null)
                mp.setOnErrorListener(null)
                mp.setOnBufferingUpdateListener(null)
                mp.setOnInfoListener(null)
                mp.stop()
            } catch (_: Throwable) {
            }
            try {
                mp.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun publishTreeMeta(statusText: String? = null) {
        val tree = activeTree
        val queueCount = AudioMultiQueueStore.listQueues().size
        val curTrack = currentTrackRef
        val curLiked = curTrack?.videoActionAid?.let { likedAidMap[it] } == true
        val curOffsetMs = if (curTrack != null) AudioLyricDelayStore.getOffsetMs(curTrack.stableKey()) else 0L
        updateSnapshot { cur ->
            if (tree == null) cur.copy(
                track = curTrack ?: cur.track,
                queueId = currentQueueId,
                queueName = currentQueueName,
                queueCount = queueCount,
                eqPreset = eqController.applied,
                abLoop = abLoop,
                lyricOffsetMs = if (curTrack != null) curOffsetMs else cur.lyricOffsetMs,
                queueRevision = cur.queueRevision + 1
            ) else cur.copy(
                track = curTrack ?: cur.track,
                queueId = currentQueueId,
                queueName = currentQueueName.ifEmpty { tree.source.title },
                queueCount = queueCount,
                sourceTitle = tree.source.title,
                layerTitle = tree.currentLayerTitle,
                isInNestedLayer = tree.isInNestedLayer,
                currentIndex = tree.currentIndex.coerceAtLeast(0),
                layerSize = tree.currentLayerSize,
                canNext = tree.canNext(auto = false),
                canPrevious = tree.canPrevious(),
                mode = tree.mode,
                speed = speed,
                volumePercent = volumePercent,
                sleepTimer = sleepTimer,
                abLoop = abLoop,
                eqPreset = eqController.applied,
                lyricOffsetMs = if (curTrack != null) curOffsetMs else cur.lyricOffsetMs,
                isLiked = curLiked,
                statusText = statusText ?: cur.statusText,
                queueRevision = cur.queueRevision + 1
            )
        }
    }

    private fun updateSnapshot(block: (AudioPlaybackSnapshot) -> AudioPlaybackSnapshot) {
        _snapshot.value = block(_snapshot.value)
    }

    private fun syncMediaSession(forceMetadata: Boolean) {
        val snap = _snapshot.value
        val track = snap.track
        if (forceMetadata && track != null) {
            AudioMediaSession.updateMetadata(
                handle = mediaSessionHandle,
                title = track.title,
                artist = track.artist.ifEmpty { snap.sourceTitle },
                album = snap.layerTitle,
                durationMs = snap.durationMs,
                art = albumArtBitmap
            )
        }
        AudioMediaSession.updateState(
            handle = mediaSessionHandle,
            isPlaying = snap.isPlaying,
            isBuffering = snap.isPreparing || snap.isBuffering,
            positionMs = snap.positionMs,
            speed = snap.speed,
            canNext = snap.canNext,
            canPrev = snap.canPrevious
        )
    }

    private fun updateNotification(force: Boolean) {
        if (!foregrounded) return
        val snap = _snapshot.value
        val key = AudioNotificationPolicy.notificationKey(
            snap.track?.stableKey(), snap.isPlaying, snap.isPreparing,
            snap.currentIndex, snap.layerSize, snap.sourceTitle
        )
        if (!AudioNotificationPolicy.shouldNotify(force, key, lastNotifyKey)) return
        lastNotifyKey = key
        try {
            notifyManager.notify(NOTIFICATION_ID, buildNotification(snap, notificationEnabled()))
        } catch (_: Throwable) {
        }
    }

    private fun buildNotification(snap: AudioPlaybackSnapshot, notificationEnabled: Boolean): Notification {
        val openIntent = Intent(this, AudioPlayerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = snap.track?.title?.ifEmpty { getString(R.string.pagename_audio_player) }
            ?: getString(R.string.pagename_audio_player)
        // 通知正文不带播放进度（时长每 10 秒变一次会让通知被反复重发、在手表上一直弹）
        val sub = buildString {
            if (snap.layerSize > 0) append("${snap.currentIndex + 1}/${snap.layerSize}")
            if (snap.sourceTitle.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append(snap.sourceTitle)
            }
        }

        val toggleLabel = if (snap.isPlaying) {
            getString(R.string.audio_notif_pause)
        } else {
            getString(R.string.audio_notif_play)
        }

        return NotificationCompat.Builder(this, AudioNotificationPolicy.channelId(notificationEnabled))
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentTitle(title)
            .setContentText(sub.ifEmpty { getString(R.string.audio_notif_channel_desc) })
            .setContentIntent(contentPi)
            .setOngoing(snap.isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                R.mipmap.icon,
                getString(R.string.audio_notif_prev),
                serviceActionPi(ACTION_PREV, 1)
            )
            .addAction(
                R.mipmap.icon,
                toggleLabel,
                serviceActionPi(ACTION_TOGGLE, 2)
            )
            .addAction(
                R.mipmap.icon,
                getString(R.string.audio_notif_next),
                serviceActionPi(ACTION_NEXT, 3)
            )
            .addAction(
                R.mipmap.icon,
                getString(R.string.audio_notif_stop),
                serviceActionPi(ACTION_STOP, 4)
            )
            .build()
    }

    private fun serviceActionPi(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, AudioPlayerService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // ==================== 静态门面（供 Activity / 灵动岛 / 入口直接调用） ====================

    data class StartQueueRequest(
        val tracks: List<AudioTrack>,
        val startIndex: Int,
        val source: AudioPlaylistSource,
        val startPositionMs: Long = 0L,
        val tryResume: Boolean = false,
        val initialMode: PlayQueueMode? = null,
        val queueId: String? = null,
        val queueName: String? = null
    )

    companion object {
        private const val TAG = "AudioPlayerService"
        // 1027=下载, 1028=视频后台播放, 1029=新消息, 1030=追番更新, 1031=媒体控件, 1032=低电量；听歌用 1033 避开撞号
        private const val NOTIFICATION_ID = 1033
        private const val TICK_INTERVAL_MS = 400L
        private const val RESUME_SAVE_INTERVAL_MS = 10_000L
        private const val STARTUP_WATCHDOG_MS = 4_500L

        const val ACTION_START_QUEUE = "com.RobinNotBad.BiliClient.action.AUDIO_START_QUEUE"
        const val ACTION_TOGGLE = "com.RobinNotBad.BiliClient.action.AUDIO_TOGGLE"
        const val ACTION_NEXT = "com.RobinNotBad.BiliClient.action.AUDIO_NEXT"
        const val ACTION_PREV = "com.RobinNotBad.BiliClient.action.AUDIO_PREV"
        const val ACTION_STOP = "com.RobinNotBad.BiliClient.action.AUDIO_STOP"

        @Volatile
        private var runningInstance: AudioPlayerService? = null

        @Volatile
        private var foregrounded = false

        @Volatile
        private var stopPending = false

        @Volatile
        private var pendingStartRequest: StartQueueRequest? = null

        @Volatile
        var activeTree: AudioPlaylistTree? = null
            private set

        private val _snapshot = MutableStateFlow(AudioPlaybackSnapshot())
        val snapshot: StateFlow<AudioPlaybackSnapshot> = _snapshot.asStateFlow()

        private val _lyrics = MutableStateFlow(AudioLyricResult("", emptyList(), LyricSource.NONE))
        val lyrics: StateFlow<AudioLyricResult> = _lyrics.asStateFlow()

        /** 灵动岛「播放中」状态判据（只读内存字段，无 JNI 开销）。 */
        @JvmStatic
        fun isActivelyPlaying(): Boolean {
            val snap = _snapshot.value
            return runningInstance != null && snap.active && (snap.isPlaying || snap.isPreparing)
        }

        /** 听歌会话是否存活（用于顶栏灵动岛点击一键回听歌页）。 */
        @JvmStatic
        fun isSessionAlive(): Boolean =
            runningInstance != null && _snapshot.value.active && _snapshot.value.track != null

        /** 进入视频播放页前调用，避免与视频叠音及抢占 MediaSession。 */
        @JvmStatic
        fun pauseIfPlaying() {
            val inst = runningInstance ?: return
            inst.mainHandler.post {
                if (inst.isPlayerPlaying()) {
                    inst.pauseInternal(abandonFocus = true)
                }
            }
        }

        /** 统一启动入口：投递队列请求、拉起前台音频服务并可选打开听歌页。 */
        @JvmStatic
        fun startQueue(
            context: Context,
            tracks: List<AudioTrack>,
            startIndex: Int = 0,
            source: AudioPlaylistSource,
            startPositionMs: Long = 0L,
            tryResume: Boolean = false,
            initialMode: PlayQueueMode? = null,
            openPlayerUi: Boolean = true,
            queueId: String? = null,
            queueName: String? = null
        ) {
            if (tracks.isEmpty()) return
            val request = StartQueueRequest(
                tracks = tracks,
                startIndex = startIndex.coerceIn(0, tracks.lastIndex),
                source = source,
                startPositionMs = startPositionMs,
                tryResume = tryResume,
                initialMode = initialMode,
                queueId = queueId ?: AudioMultiQueueStore.activeQueueId(),
                queueName = queueName
            )
            pendingStartRequest = request
            stopPending = false
            val appCtx = context.applicationContext
            val svcIntent = Intent(appCtx, AudioPlayerService::class.java).setAction(ACTION_START_QUEUE)
            val started = try {
                try {
                    appCtx.startService(svcIntent)
                } catch (_: IllegalStateException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        appCtx.startForegroundService(svcIntent)
                    } else null
                }
            } catch (t: Throwable) {
                Logu.e(TAG, "启动听歌服务失败：${t.message}")
                null
            }
            if (started == null && pendingStartRequest === request) pendingStartRequest = null

            if (openPlayerUi) {
                launchPlayerActivity(context)
            }
        }

        /** 主菜单「听歌」入口：已有会话直接回听歌页；无会话则自动恢复上次有曲目的队列，全空时仍打开听歌页供管理多队列。 */
        @JvmStatic
        fun openPlayerOrRestore(context: Context) {
            if (isSessionAlive()) {
                launchPlayerActivity(context)
                return
            }
            val queues = AudioMultiQueueStore.listQueues()
            val active = AudioMultiQueueStore.getActiveQueue()
            val candidate = if (active.tracks.isNotEmpty()) active else queues.firstOrNull { it.tracks.isNotEmpty() }
            if (candidate != null && candidate.tracks.isNotEmpty()) {
                startQueue(
                    context = context,
                    tracks = candidate.tracks,
                    startIndex = candidate.currentIndex.coerceIn(0, candidate.tracks.lastIndex),
                    source = candidate.source,
                    tryResume = true,
                    initialMode = candidate.mode,
                    openPlayerUi = true,
                    queueId = candidate.id,
                    queueName = candidate.name
                )
            } else {
                launchPlayerActivity(context)
            }
        }

        /** 服务尚未拉起也要撤销已投递的旧起播请求，最后一个槽位被清空后 ID 并不会改变。 */
        @androidx.annotation.MainThread
        fun deleteTargetQueue(queueId: String): Boolean {
            if (!AudioMultiQueueStore.deleteQueue(queueId)) return false
            if (pendingStartRequest?.queueId == queueId) pendingStartRequest = null
            runningInstance?.onQueueDeleted(queueId)
            return true
        }

        /** 与切换、删除、进度回写共用主线程，不再把已过期的追加任务投递到未来的播放树。 */
        @androidx.annotation.MainThread
        @JvmStatic
        fun enqueueTracksToQueue(queueId: String, tracks: List<AudioTrack>): AudioQueueWriteResult {
            // 尚未消费的起播请求自带一份根列表，稍后会覆盖此刻的追加；请用户在起播后重试。
            if (pendingStartRequest?.queueId == queueId) return AudioQueueWriteResult.Failed
            val inst = runningInstance
            val tree = if (inst?.currentQueueId == queueId) activeTree else null
            val result = AudioMultiQueueStore.appendTracks(queueId, tracks, tree?.rootTracksSnapshot())
            if (result !is AudioQueueWriteResult.Success || result.admission.accepted.isEmpty() || inst == null) {
                return result
            }
            if (inst.currentQueueId == queueId && tree == null) {
                inst.adoptQueue(result.slot, autoPlay = false)
            } else {
                tree?.appendRootTracks(result.admission.accepted)
                inst.publishTreeMeta()
            }
            return result
        }

        private fun launchPlayerActivity(context: Context) {
            val uiIntent = Intent(context, AudioPlayerActivity::class.java)
            if (context !is android.app.Activity) {
                uiIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            uiIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(uiIntent)
        }

        fun instance(): AudioPlayerService? = runningInstance

        fun currentLayerTracks(): List<AudioTrack> = activeTree?.currentLayerTracks ?: emptyList()

        fun dispatchToggle() { runningInstance?.mainHandler?.post { runningInstance?.togglePlayPause() } }
        fun dispatchNext() { runningInstance?.mainHandler?.post { runningInstance?.skipNext(auto = false) } }
        fun dispatchPrevious() { runningInstance?.mainHandler?.post { runningInstance?.skipPrevious() } }
        fun dispatchJumpTo(index: Int) { runningInstance?.mainHandler?.post { runningInstance?.jumpToQueueIndex(index) } }
        fun dispatchSeekTo(posMs: Long) { runningInstance?.mainHandler?.post { runningInstance?.seekTo(posMs) } }
        fun dispatchSeekDelta(deltaMs: Long) { runningInstance?.mainHandler?.post { runningInstance?.seekByDelta(deltaMs) } }
        fun dispatchCycleMode() { runningInstance?.mainHandler?.post { runningInstance?.cycleMode() } }
        fun dispatchCycleAbLoop() { runningInstance?.mainHandler?.post { runningInstance?.cycleAbLoop() } }
        fun dispatchClearAbLoop() { runningInstance?.mainHandler?.post { runningInstance?.clearAbLoop() } }
        @androidx.annotation.MainThread
        fun eqEditorState(): AudioEqEditorState? = runningInstance?.run {
            eqController.editor(eqSessionId(), customEq)?.copy(playbackGeneration = playToken.get())
        }

        @androidx.annotation.MainThread
        fun applyEqualizer(preset: AudioEqPreset, editor: AudioEqEditorState? = null, levels: List<Int>? = null) =
            runningInstance?.changeEq(preset, editor, levels) ?: false
        fun dispatchShiftLyricOffset(deltaMs: Long) { runningInstance?.mainHandler?.post { runningInstance?.shiftLyricOffset(deltaMs) } }
        fun dispatchResetLyricOffset() { runningInstance?.mainHandler?.post { runningInstance?.resetLyricOffset() } }
        fun dispatchApplyManualLyric(result: AudioLyricResult) { runningInstance?.mainHandler?.post { runningInstance?.applyManualBoundLyric(result) } }
        fun dispatchSwitchQueue(queueId: String, autoPlay: Boolean = true) {
            runningInstance?.mainHandler?.post { runningInstance?.switchQueue(queueId, autoPlay) }
        }
        fun dispatchSetSpeed(speed: Float) { runningInstance?.mainHandler?.post { runningInstance?.setSpeed(speed) } }
        fun dispatchSetVolume(percent: Int) { runningInstance?.mainHandler?.post { runningInstance?.setVolumePercent(percent) } }
        fun dispatchAdjustVolume(delta: Int) { runningInstance?.mainHandler?.post { runningInstance?.adjustVolume(delta) } }
        fun dispatchSetSleepTimer(state: SleepTimerState) { runningInstance?.mainHandler?.post { runningInstance?.setSleepTimer(state) } }
        fun dispatchEnterNested() { runningInstance?.mainHandler?.post { runningInstance?.enterCurrentNestedLayer() } }
        fun dispatchExitNested() { runningInstance?.mainHandler?.post { runningInstance?.exitNestedLayer() } }
        fun dispatchEnqueueNext(track: AudioTrack) { runningInstance?.mainHandler?.post { runningInstance?.enqueueNext(track) } }
        /** 工具箱里那个开关项的文案（公开构建恒为 null，于是这一项根本不出现）。 */
        @JvmStatic
        fun audioSegmentSkipLabel(context: android.content.Context): String? =
            runningInstance?.skipper()?.toolItemLabel(context)

        /** 附加跳段是否已开启（公开构建恒为 false）。 */
        @JvmStatic
        fun isAudioSegmentSkipEnabled(): Boolean = runningInstance?.skipper()?.isEnabled() ?: false

        /** 一键切换附加跳段；返回切换后的状态（公开构建恒为 false）。 */
        @JvmStatic
        fun toggleAudioSegmentSkip(): Boolean {
            val impl = runningInstance?.skipper() ?: return false
            val enable = impl.toggleEnabled()
            runningInstance?.mainHandler?.post { runningInstance?.refreshAudioSegmentSkip() }
            return enable
        }

        fun dispatchRemoveAt(index: Int) { runningInstance?.mainHandler?.post { runningInstance?.removeQueueItem(index) } }
        fun dispatchRemoveIndices(indices: Set<Int>) {
            runningInstance?.mainHandler?.post { runningInstance?.removeQueueItems(indices) }
        }
        fun dispatchReloadLyrics(forceOptional: Boolean = false) {
            runningInstance?.mainHandler?.post { runningInstance?.reloadLyrics(forceOptional) }
        }
        fun dispatchStop() { runningInstance?.mainHandler?.post { runningInstance?.stopAndShutdown() } }
    }
}
