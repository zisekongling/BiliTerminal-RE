package com.RobinNotBad.BiliClient.activity.player

import android.animation.ObjectAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.video.info.AddFavoriteActivity
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.CoverTintPolicy
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.audio.AudioLyricParser
import com.RobinNotBad.BiliClient.player.audio.AudioLyricResult
import com.RobinNotBad.BiliClient.player.audio.AudioPlaybackSnapshot
import com.RobinNotBad.BiliClient.player.audio.AudioPrefetchManager
import com.RobinNotBad.BiliClient.player.audio.AudioSleepTimerPolicy
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.player.audio.AudioUiSpec
import com.RobinNotBad.BiliClient.player.audio.LyricLine
import com.RobinNotBad.BiliClient.player.audio.LyricSource
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.ui.audio.AudioAmbientBackgroundView
import com.RobinNotBad.BiliClient.ui.audio.AudioArcProgressView
import com.RobinNotBad.BiliClient.ui.widget.MarqueeTextView
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.ui.widget.SafeViewPager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CircleCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

/**
 * 手表专属听歌页（圆屏 + 方屏双套自适应，三屏横滑）。
 *
 * - **第 0 页（左）**：播放队列 & 虚拟合集两层目录树（根目录 ↔ 分P/合集子层），表冠直接滚列表；
 * - **第 1 页（中，默认）**：主控台（圆屏贴表圈弧形进度条 + 圆形旋转唱片 + 封面动态取色光晕；
 *   方屏紧凑卡片 + SeekBar + 底部快捷栏），表冠直接调软件音量；
 * - **第 2 页（右）**：沉浸滚动同步歌词（支持双语译文、点击任意句跳转、表冠滚歌词、无词一键搜索）。
 *
 * 刻意**不加 `FLAG_KEEP_SCREEN_ON`**：手表听歌的核心价值就是熄屏省电持续播，退出本页后
 * 播放仍由 [AudioPlayerService] 在后台继续运行。
 */
class AudioPlayerActivity : BaseActivity() {

    private lateinit var ambientBg: AudioAmbientBackgroundView
    private lateinit var pager: SafeViewPager
    private lateinit var hudToast: TextView

    private var isRoundScreen = false
    private var currentAccentColor: Int = AudioAmbientBackgroundView.DEFAULT_ACCENT
    private var loadedCoverKey: String = ""
    private var lastQueueRevision: Int = -1
    private var lastLyricActiveIndex: Int = -2
    private var lyricUserScrollUntilElapsed: Long = 0L
    private var sqSeeking = false

    private var discAnimator: ObjectAnimator? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private val hideHudRunnable = Runnable { hudToast.visibility = View.GONE }

    // 第 0 页（队列）控件
    private lateinit var queueView: View
    private lateinit var queueTitle: TextView
    private lateinit var queueModePill: TextView
    private lateinit var queueNestBar: TextView
    private lateinit var queueList: RotaryRecyclerView
    private lateinit var queueAdapter: QueueAdapter

    // 第 1 页（主控台：圆屏 / 方屏互斥初始化）
    private lateinit var mainView: View
    private var roundArc: AudioArcProgressView? = null
    private var roundBadge: TextView? = null
    private var roundCover: ImageView? = null
    private var roundLoading: ProgressBar? = null
    private var roundTitle: MarqueeTextView? = null
    private var roundArtist: TextView? = null
    private var roundLyricPreview: TextView? = null
    private var roundBtnPlay: ImageButton? = null
    private var roundBtnPrev: ImageButton? = null
    private var roundBtnNext: ImageButton? = null
    private var roundBtnMode: ImageButton? = null
    private var roundBtnMore: ImageButton? = null
    private var roundTimeText: TextView? = null

    private var sqSource: TextView? = null
    private var sqBadge: TextView? = null
    private var sqCover: ImageView? = null
    private var sqLoading: ProgressBar? = null
    private var sqTitle: MarqueeTextView? = null
    private var sqArtist: TextView? = null
    private var sqTag: TextView? = null
    private var sqLyricPreview: TextView? = null
    private var sqSeekBar: SeekBar? = null
    private var sqTimeCur: TextView? = null
    private var sqTimeTotal: TextView? = null
    private var sqBtnPlay: ImageButton? = null
    private var sqBtnPrev: ImageButton? = null
    private var sqBtnNext: ImageButton? = null
    private var sqBtnMode: ImageButton? = null
    private var sqBtnSleep: ImageButton? = null
    private var sqBtnVideo: ImageButton? = null
    private var sqBtnMore: ImageButton? = null

    // 第 2 页（沉浸歌词）控件
    private lateinit var lyricsView: View
    private lateinit var lyricSourceTag: TextView
    private lateinit var lyricBtnSearch: ImageButton
    private lateinit var lyricBtnPlay: ImageButton
    private lateinit var lyricList: RotaryRecyclerView
    private lateinit var lyricEmptyBox: LinearLayout
    private lateinit var lyricEmptyText: TextView
    private lateinit var lyricTryNetease: TextView
    private lateinit var lyricAdapter: LyricAdapter

    override val forceNoSwipeTheme: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_audio_player)

        isRoundScreen = detectRoundScreen()

        ambientBg = findViewById(R.id.audio_ambient_bg)
        pager = findViewById(R.id.audio_pager)
        hudToast = findViewById(R.id.audio_hud_toast)

        initPages()
        setupPager()
        observeServiceState()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        discAnimator?.cancel()
        discAnimator = null
        super.onDestroy()
    }

    private fun detectRoundScreen(): Boolean {
        if (SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && resources.configuration.isScreenRound
    }

    private fun initPages() {
        val inflater = LayoutInflater.from(this)
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / dm.density
        val hDp = dm.heightPixels / dm.density

        // ---- 第 0 页：播放队列与虚拟合集层级 ----
        queueView = inflater.inflate(R.layout.page_audio_queue, pager, false)
        queueTitle = queueView.findViewById(R.id.audio_queue_title)
        queueModePill = queueView.findViewById(R.id.audio_queue_mode_pill)
        queueNestBar = queueView.findViewById(R.id.audio_queue_nest_bar)
        queueList = queueView.findViewById(R.id.audio_queue_list)

        if (isRoundScreen) {
            val padV = ToolsUtil.dp2px(AudioUiSpec.roundListVerticalPaddingDp(hDp))
            val padH = ToolsUtil.dp2px(AudioUiSpec.roundListHorizontalPaddingDp(wDp))
            queueView.setPadding(padH, padV, padH, ToolsUtil.dp2px(8f))
            queueList.setPadding(0, 0, 0, padV)
        }

        queueAdapter = QueueAdapter(
            onClick = { pos ->
                AudioPlayerService.dispatchJumpTo(pos)
                pager.setCurrentItem(PAGE_MAIN, true)
            },
            onLongClick = { pos, track -> showQueueItemMenu(pos, track) }
        )
        queueList.layoutManager = LinearLayoutManager(this)
        queueList.adapter = queueAdapter

        queueModePill.setOnClickListener {
            AudioPlayerService.dispatchCycleMode()
        }
        queueNestBar.setOnClickListener {
            val snap = AudioPlayerService.snapshot.value
            if (snap.isInNestedLayer) {
                AudioPlayerService.dispatchExitNested()
            } else {
                AudioPlayerService.dispatchEnterNested()
            }
        }

        // ---- 第 1 页：主控台（圆屏 / 方屏双套独立布局） ----
        if (isRoundScreen) {
            mainView = inflater.inflate(R.layout.page_audio_main_round, pager, false)
            bindRoundMain(wDp, hDp)
        } else {
            mainView = inflater.inflate(R.layout.page_audio_main_square, pager, false)
            bindSquareMain(wDp, hDp)
        }

        // ---- 第 2 页：沉浸滚动歌词 ----
        lyricsView = inflater.inflate(R.layout.page_audio_lyrics, pager, false)
        lyricSourceTag = lyricsView.findViewById(R.id.audio_lyric_source_tag)
        lyricBtnSearch = lyricsView.findViewById(R.id.audio_lyric_btn_search)
        lyricBtnPlay = lyricsView.findViewById(R.id.audio_lyric_btn_play)
        lyricList = lyricsView.findViewById(R.id.audio_lyric_list)
        lyricEmptyBox = lyricsView.findViewById(R.id.audio_lyric_empty_box)
        lyricEmptyText = lyricsView.findViewById(R.id.audio_lyric_empty_text)
        lyricTryNetease = lyricsView.findViewById(R.id.audio_lyric_try_netease)

        if (isRoundScreen) {
            val padV = ToolsUtil.dp2px(AudioUiSpec.roundListVerticalPaddingDp(hDp))
            val padH = ToolsUtil.dp2px(AudioUiSpec.roundListHorizontalPaddingDp(wDp))
            lyricsView.setPadding(padH, padV, padH, ToolsUtil.dp2px(8f))
            lyricList.setPadding(0, padV, 0, padV * 2)
        } else {
            val padV = ToolsUtil.dp2px(28f)
            lyricList.setPadding(0, padV, 0, padV * 2)
        }

        lyricAdapter = LyricAdapter { line ->
            AudioPlayerService.dispatchSeekTo(line.startMs)
            showHud(AudioUiSpec.formatTime(line.startMs))
        }
        lyricList.layoutManager = LinearLayoutManager(this)
        lyricList.adapter = lyricAdapter
        lyricList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    lyricUserScrollUntilElapsed = SystemClock.elapsedRealtime() + 3_500L
                }
            }
        })

        lyricBtnPlay.setOnClickListener { AudioPlayerService.dispatchToggle() }
        lyricBtnSearch.setOnClickListener { showLyricActionMenu() }
        lyricTryNetease.setOnClickListener {
            showHud(getString(R.string.audio_lyric_searching))
            AudioPlayerService.dispatchReloadLyrics(forceNetease = true)
        }
    }

    private fun bindRoundMain(wDp: Float, hDp: Float) {
        roundArc = mainView.findViewById(R.id.audio_round_arc)
        roundBadge = mainView.findViewById(R.id.audio_round_badge)
        roundCover = mainView.findViewById(R.id.audio_round_cover)
        roundLoading = mainView.findViewById(R.id.audio_round_loading)
        roundTitle = mainView.findViewById(R.id.audio_round_title)
        roundArtist = mainView.findViewById(R.id.audio_round_artist)
        roundLyricPreview = mainView.findViewById(R.id.audio_round_lyric_preview)
        roundBtnPlay = mainView.findViewById(R.id.audio_round_btn_play)
        roundBtnPrev = mainView.findViewById(R.id.audio_round_btn_prev)
        roundBtnNext = mainView.findViewById(R.id.audio_round_btn_next)
        roundBtnMode = mainView.findViewById(R.id.audio_round_btn_mode)
        roundBtnMore = mainView.findViewById(R.id.audio_round_btn_more)
        roundTimeText = mainView.findViewById(R.id.audio_round_time_text)

        // 动态按圆屏直径缩放唱片封面，防止任何尺寸挤出控键
        val coverPx = ToolsUtil.dp2px(AudioUiSpec.roundCoverSizeDp(wDp, hDp))
        roundCover?.layoutParams = roundCover?.layoutParams?.apply {
            width = coverPx
            height = coverPx
        }

        roundArc?.setOnSeekListener { fraction, finished ->
            val dur = AudioPlayerService.snapshot.value.durationMs
            val targetMs = (dur * fraction).toLong()
            showHud("${AudioUiSpec.formatTime(targetMs)} / ${AudioUiSpec.formatTime(dur)}")
            if (finished && dur > 0L) {
                AudioPlayerService.dispatchSeekTo(targetMs)
            }
        }

        roundCover?.setOnClickListener { pager.setCurrentItem(PAGE_QUEUE, true) }
        roundLyricPreview?.setOnClickListener { pager.setCurrentItem(PAGE_LYRICS, true) }
        roundBtnPlay?.setOnClickListener { AudioPlayerService.dispatchToggle() }
        roundBtnPrev?.setOnClickListener { AudioPlayerService.dispatchPrevious() }
        roundBtnNext?.setOnClickListener { AudioPlayerService.dispatchNext() }
        roundBtnMode?.setOnClickListener {
            AudioPlayerService.dispatchCycleMode()
            val mode = AudioPlayerService.snapshot.value.mode
            showHud(modeLabel(mode))
        }
        roundBtnMore?.setOnClickListener { showToolsMenu() }
    }

    private fun bindSquareMain(wDp: Float, hDp: Float) {
        mainView.findViewById<ImageButton>(R.id.audio_sq_btn_back).setOnClickListener { finish() }
        sqSource = mainView.findViewById(R.id.audio_sq_source)
        sqBadge = mainView.findViewById(R.id.audio_sq_badge)
        sqCover = mainView.findViewById(R.id.audio_sq_cover)
        sqLoading = mainView.findViewById(R.id.audio_sq_loading)
        sqTitle = mainView.findViewById(R.id.audio_sq_title)
        sqArtist = mainView.findViewById(R.id.audio_sq_artist)
        sqTag = mainView.findViewById(R.id.audio_sq_tag)
        sqLyricPreview = mainView.findViewById(R.id.audio_sq_lyric_preview)
        sqSeekBar = mainView.findViewById(R.id.audio_sq_seekbar)
        sqTimeCur = mainView.findViewById(R.id.audio_sq_time_cur)
        sqTimeTotal = mainView.findViewById(R.id.audio_sq_time_total)
        sqBtnPlay = mainView.findViewById(R.id.audio_sq_btn_play)
        sqBtnPrev = mainView.findViewById(R.id.audio_sq_btn_prev)
        sqBtnNext = mainView.findViewById(R.id.audio_sq_btn_next)
        sqBtnMode = mainView.findViewById(R.id.audio_sq_btn_mode)
        sqBtnSleep = mainView.findViewById(R.id.audio_sq_btn_sleep)
        sqBtnVideo = mainView.findViewById(R.id.audio_sq_btn_video)
        sqBtnMore = mainView.findViewById(R.id.audio_sq_btn_more)

        val coverPx = ToolsUtil.dp2px(AudioUiSpec.squareCoverSizeDp(wDp, hDp))
        sqCover?.layoutParams = sqCover?.layoutParams?.apply {
            width = coverPx
            height = coverPx
        }

        sqCover?.setOnClickListener { pager.setCurrentItem(PAGE_QUEUE, true) }
        sqSource?.setOnClickListener { pager.setCurrentItem(PAGE_QUEUE, true) }
        sqLyricPreview?.setOnClickListener { pager.setCurrentItem(PAGE_LYRICS, true) }
        sqBtnPlay?.setOnClickListener { AudioPlayerService.dispatchToggle() }
        sqBtnPrev?.setOnClickListener { AudioPlayerService.dispatchPrevious() }
        sqBtnNext?.setOnClickListener { AudioPlayerService.dispatchNext() }
        sqBtnMode?.setOnClickListener {
            AudioPlayerService.dispatchCycleMode()
            showHud(modeLabel(AudioPlayerService.snapshot.value.mode))
        }
        sqBtnSleep?.setOnClickListener { showSleepTimerDialog() }
        sqBtnVideo?.setOnClickListener { switchToVideoPlayer() }
        sqBtnMore?.setOnClickListener { showToolsMenu() }

        sqSeekBar?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = AudioPlayerService.snapshot.value.durationMs
                    val target = dur * progress / 1000L
                    sqTimeCur?.text = AudioUiSpec.formatTime(target)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                sqSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                sqSeeking = false
                val bar = seekBar ?: return
                val dur = AudioPlayerService.snapshot.value.durationMs
                if (dur > 0L) {
                    AudioPlayerService.dispatchSeekTo(dur * bar.progress / 1000L)
                }
            }
        })
    }

    private fun setupPager() {
        val pages = listOf(queueView, mainView, lyricsView)
        pager.offscreenPageLimit = 2
        pager.adapter = object : PagerAdapter() {
            override fun getCount(): Int = pages.size
            override fun isViewFromObject(view: View, obj: Any): Boolean = view === obj
            override fun instantiateItem(container: ViewGroup, position: Int): Any {
                val v = pages[position]
                if (v.parent != null) (v.parent as ViewGroup).removeView(v)
                container.addView(v)
                return v
            }

            override fun destroyItem(container: ViewGroup, position: Int, obj: Any) {
                container.removeView(obj as View)
            }
        }
        pager.setCurrentItem(PAGE_MAIN, false)
        pager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
            override fun onPageSelected(position: Int) {
                if (position == PAGE_QUEUE) {
                    val curIdx = AudioPlayerService.snapshot.value.currentIndex
                    if (curIdx >= 0) queueList.scrollToPosition(curIdx)
                } else if (position == PAGE_LYRICS && lastLyricActiveIndex >= 0) {
                    scrollLyricToCenter(lastLyricActiveIndex)
                }
            }
        })
    }

    private fun observeServiceState() {
        lifecycleScope.launch {
            AudioPlayerService.snapshot.collectLatest { snap ->
                renderSnapshot(snap)
            }
        }
        lifecycleScope.launch {
            AudioPlayerService.lyrics.collectLatest { lyricRes ->
                renderLyricsResult(lyricRes)
            }
        }
    }

    private fun renderSnapshot(snap: AudioPlaybackSnapshot) {
        val track = snap.track
        val title = track?.title?.ifEmpty { getString(R.string.pagename_audio_player) }
            ?: getString(R.string.pagename_audio_player)
        val artistLine = when {
            !snap.errorMessage.isNullOrEmpty() -> snap.errorMessage
            snap.statusText.isNotEmpty() -> snap.statusText
            !track?.artist.isNullOrEmpty() -> track!!.artist
            snap.sourceTitle.isNotEmpty() -> snap.sourceTitle
            else -> ""
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val sleepShort = AudioSleepTimerPolicy.formatShort(snap.sleepTimer, nowElapsed)
        val posBadge = buildString {
            if (snap.layerSize > 0) append("${snap.currentIndex + 1}/${snap.layerSize}")
            if (sleepShort.isNotEmpty()) {
                if (isNotEmpty()) append(" · ")
                append(sleepShort)
            }
        }
        val playIconRes = if (snap.isPlaying) R.drawable.ic_player_v2_pause else R.drawable.ic_player_v2_play

        // 1. 渲染主控台（圆屏 / 方屏）
        if (isRoundScreen) {
            roundTitle?.text = title
            roundArtist?.text = artistLine
            roundBadge?.text = posBadge
            roundBadge?.visibility = if (posBadge.isEmpty()) View.GONE else View.VISIBLE
            roundLoading?.visibility = if (snap.isPreparing || snap.isBuffering) View.VISIBLE else View.GONE
            roundBtnPlay?.setImageResource(playIconRes)
            roundArc?.setProgress(snap.positionMs, snap.durationMs, snap.bufferedPercent)
            roundTimeText?.text = if (snap.durationMs > 0L) {
                "${AudioUiSpec.formatTime(snap.positionMs)} / ${AudioUiSpec.formatTime(snap.durationMs)}"
            } else {
                AudioUiSpec.formatTime(snap.positionMs)
            }
            updateDiscRotation(snap.isPlaying)
        } else {
            sqSource?.text = snap.layerTitle.ifEmpty { getString(R.string.pagename_audio_player) }
            sqBadge?.text = posBadge
            sqBadge?.visibility = if (posBadge.isEmpty()) View.GONE else View.VISIBLE
            sqTitle?.text = title
            sqArtist?.text = artistLine
            sqLoading?.visibility = if (snap.isPreparing || snap.isBuffering) View.VISIBLE else View.GONE
            sqBtnPlay?.setImageResource(playIconRes)
            sqTag?.text = buildSquareStatusTag(snap, sleepShort)
            sqTag?.visibility = if (sqTag?.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            sqTimeTotal?.text = AudioUiSpec.formatTime(snap.durationMs)
            if (!sqSeeking) {
                sqTimeCur?.text = AudioUiSpec.formatTime(snap.positionMs)
                val progress = if (snap.durationMs > 0L) {
                    ((snap.positionMs * 1000L) / snap.durationMs).toInt().coerceIn(0, 1000)
                } else 0
                sqSeekBar?.progress = progress
                sqSeekBar?.secondaryProgress = (snap.bufferedPercent * 10).coerceIn(0, 1000)
            }
        }

        // 2. 封面与动态取色
        if (track != null) {
            val coverKey = "${track.stableKey()}|${track.cover}"
            if (coverKey != loadedCoverKey) {
                loadedCoverKey = coverKey
                loadCoverAndTint(track)
            }
        }

        // 3. 队列页与虚拟合集两层树
        queueModePill.text = modeLabel(snap.mode)
        queueTitle.text = if (snap.layerSize > 0) {
            "${snap.layerTitle} (${snap.currentIndex + 1}/${snap.layerSize})"
        } else {
            snap.layerTitle.ifEmpty { getString(R.string.audio_queue_title_default) }
        }
        when {
            snap.isInNestedLayer -> {
                queueNestBar.visibility = View.VISIBLE
                queueNestBar.text = getString(R.string.audio_exit_nested)
            }
            !track?.enterableLabel.isNullOrEmpty() -> {
                queueNestBar.visibility = View.VISIBLE
                queueNestBar.text = track!!.enterableLabel
            }
            else -> queueNestBar.visibility = View.GONE
        }

        if (snap.queueRevision != lastQueueRevision) {
            lastQueueRevision = snap.queueRevision
            queueAdapter.submit(
                tracks = AudioPlayerService.currentLayerTracks(),
                playingIdx = snap.currentIndex,
                accentColor = currentAccentColor
            )
        } else {
            queueAdapter.updateHighlight(snap.currentIndex, currentAccentColor)
        }

        // 4. 同步歌词高亮行
        lyricBtnPlay.setImageResource(playIconRes)
        syncLyricHighlight(snap.positionMs)
    }

    private fun buildSquareStatusTag(snap: AudioPlaybackSnapshot, sleepShort: String): String {
        val parts = ArrayList<String>(3)
        if (snap.track?.isLocal == true) {
            parts.add(getString(R.string.audio_tag_local))
        } else if (snap.playingFromCache) {
            parts.add(getString(R.string.audio_tag_cached))
        }
        if (abs(snap.speed - 1.0f) > 0.02f) {
            parts.add("${snap.speed}x")
        }
        if (sleepShort.isNotEmpty()) {
            parts.add(getString(R.string.audio_tag_sleep, sleepShort))
        }
        return parts.joinToString(" · ")
    }

    private fun loadCoverAndTint(track: AudioTrack) {
        val targetView = if (isRoundScreen) roundCover else sqCover
        if (targetView == null) return
        val cover = track.cover
        val model: Any? = when {
            cover.isEmpty() -> null
            cover.startsWith("http", ignoreCase = true) -> GlideUtil.model(GlideUtil.url(cover))
            File(cover).isFile -> File(cover)
            else -> cover
        }

        val options = if (isRoundScreen) {
            RequestOptions.bitmapTransform(CircleCrop())
        } else {
            RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(8f)))
        }

        if (model == null) {
            targetView.setImageDrawable(GlideUtil.placeholderDrawable(this, R.mipmap.placeholder))
            applyAccentColor(AudioAmbientBackgroundView.DEFAULT_ACCENT)
            return
        }

        Glide.with(this)
            .load(model)
            .apply(options)
            .apply(GlideUtil.withPlaceholder(this, R.mipmap.placeholder))
            .into(targetView)

        // 异步提取封面主色（小尺寸采样 48×48，零卡顿）
        Glide.with(this)
            .asBitmap()
            .load(model)
            .override(48, 48)
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    CenterThreadPool.run {
                        val pixels = IntArray(resource.width * resource.height)
                        resource.getPixels(pixels, 0, resource.width, 0, 0, resource.width, resource.height)
                        val color = CoverTintPolicy.fromPixels(pixels) ?: AudioAmbientBackgroundView.DEFAULT_ACCENT
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                applyAccentColor(color)
                            }
                        }
                    }
                }

                override fun onLoadCleared(placeholder: Drawable?) {}
            })
    }

    private fun applyAccentColor(color: Int) {
        currentAccentColor = color
        ambientBg.setAccentColor(color, animate = true)
        roundArc?.setAccentColor(color)
        val playBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        roundBtnPlay?.background = playBg
        sqBtnPlay?.background = playBg
        sqTag?.setTextColor(color)
        queueNestBar.setTextColor(color)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            sqSeekBar?.progressTintList = ColorStateList.valueOf(color)
            sqSeekBar?.thumbTintList = ColorStateList.valueOf(color)
        } else {
            sqSeekBar?.let { ViewCompat.setBackgroundTintList(it, null) }
        }
        queueAdapter.updateAccent(color)
        lyricAdapter.updateAccent(color)
    }

    private fun updateDiscRotation(isPlaying: Boolean) {
        val cover = roundCover ?: return
        if (PowerSaveManager.isEnabled()) {
            discAnimator?.cancel()
            discAnimator = null
            cover.rotation = 0f
            return
        }
        if (isPlaying) {
            val anim = discAnimator
            if (anim == null) {
                discAnimator = ObjectAnimator.ofFloat(cover, View.ROTATION, cover.rotation, cover.rotation + 360f).apply {
                    duration = 22_000L
                    repeatCount = ObjectAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    start()
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT && anim.isPaused) {
                anim.resume()
            } else if (!anim.isRunning) {
                anim.start()
            }
        } else {
            val anim = discAnimator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                anim.pause()
            } else {
                anim.cancel()
            }
        }
    }

    private fun renderLyricsResult(res: AudioLyricResult) {
        lastLyricActiveIndex = -2
        lyricSourceTag.text = when (res.source) {
            LyricSource.LOCAL_SUBTITLE -> getString(R.string.audio_lyric_source_local)
            LyricSource.BILI_SUBTITLE -> getString(R.string.audio_lyric_source_bili)
            LyricSource.NETEASE -> getString(R.string.audio_lyric_source_netease)
            LyricSource.NONE -> getString(R.string.audio_lyric_title)
        }
        lyricAdapter.submit(res.lines, currentAccentColor)

        if (res.lines.isEmpty()) {
            lyricEmptyBox.visibility = View.VISIBLE
            lyricEmptyText.text = if (res.needsLoginHint) {
                getString(R.string.audio_lyric_login_hint)
            } else {
                getString(R.string.audio_lyric_empty)
            }
            val previewHint = if (res.needsLoginHint) {
                getString(R.string.audio_lyric_login_short)
            } else {
                getString(R.string.audio_lyric_tap_hint)
            }
            roundLyricPreview?.text = previewHint
            sqLyricPreview?.text = previewHint
        } else {
            lyricEmptyBox.visibility = View.GONE
            syncLyricHighlight(AudioPlayerService.snapshot.value.positionMs)
        }
    }

    private fun syncLyricHighlight(positionMs: Long) {
        val lines = AudioPlayerService.lyrics.value.lines
        if (lines.isEmpty()) return
        val idx = AudioLyricParser.findActiveIndex(lines, positionMs)
        if (idx == lastLyricActiveIndex) return
        lastLyricActiveIndex = idx
        lyricAdapter.setActiveIndex(idx)

        val previewText = if (idx in lines.indices) lines[idx].text else lines[0].text
        roundLyricPreview?.text = previewText
        sqLyricPreview?.text = previewText

        if (idx >= 0 && pager.currentItem == PAGE_LYRICS && SystemClock.elapsedRealtime() > lyricUserScrollUntilElapsed) {
            scrollLyricToCenter(idx)
        }
    }

    private fun scrollLyricToCenter(index: Int) {
        val lm = lyricList.layoutManager as? LinearLayoutManager ?: return
        val offset = (lyricList.height / 3).coerceAtLeast(ToolsUtil.dp2px(32f))
        lm.scrollToPositionWithOffset(index, offset)
    }

    // ==================== 表冠与物理按键交互 ====================

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        // 停留在第 1 页（主控台）时，旋转表冠平滑调节软件音量；第 0 / 2 页交给 RotaryRecyclerView 滚列表
        if (pager.currentItem == PAGE_MAIN && ev.action == MotionEvent.ACTION_SCROLL) {
            val isRotary = RotaryEventPolicy.isRotaryEvent(ev.action, ev.source) ||
                (ev.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
            if (isRotary) {
                val ratio = RotaryEventPolicy.rawScrollRatio(
                    ev.getAxisValue(MotionEvent.AXIS_SCROLL),
                    ev.getAxisValue(MotionEvent.AXIS_VSCROLL)
                )
                if (ratio != 0f) {
                    val step = if (ratio > 0f) 5 else -5
                    val cur = AudioPlayerService.snapshot.value.volumePercent
                    val next = (cur + step).coerceIn(0, 100)
                    AudioPlayerService.dispatchSetVolume(next)
                    showHud(getString(R.string.audio_hud_volume, next))
                    return true
                }
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                AudioPlayerService.dispatchSeekDelta(-10_000L)
                showHud("-10s")
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                AudioPlayerService.dispatchSeekDelta(10_000L)
                showHud("+10s")
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                val next = (AudioPlayerService.snapshot.value.volumePercent + 10).coerceIn(0, 100)
                AudioPlayerService.dispatchSetVolume(next)
                showHud(getString(R.string.audio_hud_volume, next))
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                val next = (AudioPlayerService.snapshot.value.volumePercent - 10).coerceIn(0, 100)
                AudioPlayerService.dispatchSetVolume(next)
                showHud(getString(R.string.audio_hud_volume, next))
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                AudioPlayerService.dispatchToggle()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                AudioPlayerService.dispatchNext()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                AudioPlayerService.dispatchPrevious()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ==================== 丰富工具弹窗（全走 TerminalDialog） ====================

    private fun showToolsMenu() {
        val snap = AudioPlayerService.snapshot.value
        val track = snap.track
        val items = ArrayList<Pair<String, () -> Unit>>()

        items.add(getString(R.string.audio_menu_sleep) to { showSleepTimerDialog() })
        items.add(getString(R.string.audio_menu_speed, snap.speed) to { showSpeedDialog() })
        items.add(getString(R.string.audio_menu_volume, snap.volumePercent) to { showVolumeDialog() })

        if (track != null) {
            items.add(getString(R.string.audio_menu_switch_video) to { switchToVideoPlayer() })
            if (!track.isLocal && track.aid > 0L) {
                items.add(getString(R.string.audio_menu_download_audio) to { downloadCurrentAudio(track) })
                items.add(getString(R.string.audio_menu_favorite) to {
                    val i = Intent(this, AddFavoriteActivity::class.java)
                    i.putExtra("aid", track.aid)
                    startActivity(i)
                })
                items.add(getString(R.string.audio_menu_detail) to {
                    TerminalContext.getInstance().enterVideoDetailPage(this, track.aid, track.bvid, "video")
                })
            }
        }
        items.add(getString(R.string.audio_menu_lyrics) to { showLyricActionMenu() })
        items.add(getString(R.string.audio_menu_stop_service) to {
            AudioPlayerService.dispatchStop()
            finish()
        })

        TerminalDialog.menu(
            context = this,
            title = getString(R.string.audio_menu_title),
            items = items.map { it.first },
            danger = setOf(items.lastIndex)
        ) { which -> items.getOrNull(which)?.second?.invoke() }.show()
    }

    private fun showSleepTimerDialog() {
        val options = listOf(
            getString(R.string.audio_sleep_off),
            getString(R.string.audio_sleep_end_track),
            getString(R.string.audio_sleep_minutes, 15),
            getString(R.string.audio_sleep_minutes, 30),
            getString(R.string.audio_sleep_minutes, 45),
            getString(R.string.audio_sleep_minutes, 60)
        )
        val cur = AudioPlayerService.snapshot.value.sleepTimer
        val checked = when (cur.mode) {
            com.RobinNotBad.BiliClient.player.audio.SleepTimerMode.OFF -> 0
            com.RobinNotBad.BiliClient.player.audio.SleepTimerMode.END_OF_TRACK -> 1
            else -> 2
        }
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.audio_menu_sleep),
            items = options,
            checked = checked
        ) { _, which ->
            val now = SystemClock.elapsedRealtime()
            val state = when (which) {
                0 -> AudioSleepTimerPolicy.off()
                1 -> AudioSleepTimerPolicy.endOfTrack()
                2 -> AudioSleepTimerPolicy.countdownMinutes(15, now)
                3 -> AudioSleepTimerPolicy.countdownMinutes(30, now)
                4 -> AudioSleepTimerPolicy.countdownMinutes(45, now)
                else -> AudioSleepTimerPolicy.countdownMinutes(60, now)
            }
            AudioPlayerService.dispatchSetSleepTimer(state)
            showHud(options[which])
        }.show()
    }

    private fun showSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val labels = speeds.map { "${it}x" }
        val cur = AudioPlayerService.snapshot.value.speed
        val checked = speeds.indices.minByOrNull { abs(speeds[it] - cur) } ?: 2
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.audio_speed_title),
            items = labels,
            checked = checked
        ) { _, which ->
            AudioPlayerService.dispatchSetSpeed(speeds[which])
            showHud(labels[which])
        }.show()
    }

    private fun showVolumeDialog() {
        val levels = intArrayOf(0, 20, 40, 60, 80, 100)
        val labels = levels.map { "$it%" }
        val cur = AudioPlayerService.snapshot.value.volumePercent
        val checked = levels.indices.minByOrNull { abs(levels[it] - cur) } ?: 5
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.audio_volume_title),
            items = labels,
            checked = checked
        ) { _, which ->
            AudioPlayerService.dispatchSetVolume(levels[which])
            showHud(getString(R.string.audio_hud_volume, levels[which]))
        }.show()
    }

    private fun showLyricActionMenu() {
        val items = listOf(
            getString(R.string.audio_lyric_reload_bili),
            getString(R.string.audio_lyric_try_netease)
        )
        TerminalDialog.menu(this, getString(R.string.audio_lyric_title), items) { which ->
            showHud(getString(R.string.audio_lyric_searching))
            AudioPlayerService.dispatchReloadLyrics(forceNetease = which == 1)
        }.show()
    }

    private fun showQueueItemMenu(position: Int, track: AudioTrack) {
        val curIdx = AudioPlayerService.snapshot.value.currentIndex
        val ops = ArrayList<Pair<String, () -> Unit>>()
        if (position != curIdx) {
            ops.add(getString(R.string.audio_queue_play_next) to {
                AudioPlayerService.dispatchEnqueueNext(track)
                MsgUtil.showMsg(getString(R.string.audio_queue_added_next))
            })
        }
        if (!track.isLocal && track.aid > 0L) {
            ops.add(getString(R.string.audio_menu_detail) to {
                TerminalContext.getInstance().enterVideoDetailPage(this, track.aid, track.bvid, "video")
            })
        }
        var dangerSet = emptySet<Int>()
        if (position != curIdx) {
            dangerSet = setOf(ops.size)
            ops.add(getString(R.string.audio_queue_remove) to {
                AudioPlayerService.dispatchRemoveAt(position)
            })
        }
        if (ops.isEmpty()) return
        TerminalDialog.menu(this, track.title, ops.map { it.first }, danger = dangerSet) { which ->
            ops.getOrNull(which)?.second?.invoke()
        }.show()
    }

    /** 一键切回视频播放页观看画面（带当前精确进度 ms，并自动暂停后台听歌防叠音）。 */
    private fun switchToVideoPlayer() {
        val snap = AudioPlayerService.snapshot.value
        val track = snap.track ?: return
        val posMs = snap.positionMs
        AudioPlayerService.pauseIfPlaying()

        if (track.isLocal) {
            val data = PlayerData(PlayerData.TYPE_LOCAL)
            data.title = track.title
            data.videoUrl = track.localAudioPath
            data.progress = (posMs / 1000L).toInt()
            try {
                startActivity(PlayerApi.jumpToPlayer(data))
            } catch (e: Exception) {
                MsgUtil.err(e)
            }
            return
        }

        if (track.aid <= 0L) return
        CenterThreadPool.run {
            try {
                val info = VideoInfoApi.getVideoInfo(track.aid)
                if (info == null || info.cids.isEmpty()) {
                    runOnUiThread { MsgUtil.showMsg(getString(R.string.audio_err_video_info)) }
                    return@run
                }
                val pageIdx = info.cids.indexOf(track.cid).coerceAtLeast(0)
                val data = info.toPlayerData(pageIdx)
                data.progress = (posMs / 1000L).toInt()
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        PlayerApi.startGettingUrl(data)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { MsgUtil.err(e) }
            }
        }
    }

    /** 一键把当前正在听的在线音频永久下载到本地缓存。 */
    private fun downloadCurrentAudio(track: AudioTrack) {
        MsgUtil.showMsg(getString(R.string.audio_download_starting))
        CenterThreadPool.run {
            try {
                val info = VideoInfoApi.getVideoInfo(track.aid)
                if (info == null || info.cids.isEmpty()) {
                    runOnUiThread { MsgUtil.showMsg(getString(R.string.audio_err_video_info)) }
                    return@run
                }
                val pageIdx = info.cids.indexOf(track.cid).coerceAtLeast(0)
                val pd = info.toPlayerData(pageIdx)
                PlayerApi.getVideoDash(pd)
                val audioUrl = pd.audioUrl
                if (audioUrl.isNullOrBlank()) {
                    runOnUiThread { MsgUtil.showMsg(getString(R.string.audio_err_no_stream)) }
                    return@run
                }
                PlayerApi.startDownloadingAudioOnly(info, pageIdx, pd.qn, audioUrl)
                runOnUiThread { MsgUtil.showMsg(getString(R.string.audio_download_enqueued)) }
            } catch (e: Exception) {
                runOnUiThread { MsgUtil.err(e) }
            }
        }
    }

    private fun modeLabel(mode: PlayQueueMode): String = when (mode) {
        PlayQueueMode.SEQUENTIAL -> getString(R.string.audio_mode_sequential)
        PlayQueueMode.REVERSE -> getString(R.string.audio_mode_reverse)
        PlayQueueMode.SHUFFLE -> getString(R.string.audio_mode_shuffle)
        PlayQueueMode.REPEAT_ONE -> getString(R.string.audio_mode_repeat_one)
    }

    private fun showHud(text: String) {
        hudToast.text = text
        hudToast.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideHudRunnable)
        uiHandler.postDelayed(hideHudRunnable, 1400L)
    }

    // ==================== 适配器 ====================

    private inner class QueueAdapter(
        private val onClick: (Int) -> Unit,
        private val onLongClick: (Int, AudioTrack) -> Unit
    ) : RecyclerView.Adapter<QueueAdapter.VH>() {

        private var items: List<AudioTrack> = emptyList()
        private var playingIndex: Int = -1
        private var accentColor: Int = AudioAmbientBackgroundView.DEFAULT_ACCENT

        fun submit(tracks: List<AudioTrack>, playingIdx: Int, accentColor: Int) {
            this.items = tracks
            this.playingIndex = playingIdx
            this.accentColor = accentColor
            notifyDataSetChanged()
        }

        fun updateHighlight(playingIdx: Int, accentColor: Int) {
            if (this.playingIndex == playingIdx && this.accentColor == accentColor) return
            val old = this.playingIndex
            this.playingIndex = playingIdx
            this.accentColor = accentColor
            if (old in items.indices) notifyItemChanged(old)
            if (playingIdx in items.indices) notifyItemChanged(playingIdx)
        }

        fun updateAccent(accentColor: Int) {
            if (this.accentColor == accentColor) return
            this.accentColor = accentColor
            if (playingIndex in items.indices) notifyItemChanged(playingIndex)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_audio_queue, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val track = items[position]
            val active = position == playingIndex
            holder.index.text = (position + 1).toString()
            holder.index.visibility = if (active) View.GONE else View.VISIBLE
            holder.playingIcon.visibility = if (active) View.VISIBLE else View.GONE
            holder.title.text = track.title
            holder.title.setTextColor(if (active) accentColor else 0xFFFFFFFF.toInt())

            val cached = track.isLocal || AudioPrefetchManager.isCached(this@AudioPlayerActivity, track)
            val subParts = ArrayList<String>(2)
            if (track.artist.isNotEmpty()) subParts.add(track.artist)
            if (track.isLocal) {
                subParts.add(getString(R.string.audio_tag_local))
            } else if (cached) {
                subParts.add(getString(R.string.audio_tag_cached))
            }
            if (track.enterableLabel.isNotEmpty()) {
                subParts.add(track.enterableLabel)
            }
            holder.sub.text = subParts.joinToString(" · ")
            holder.sub.visibility = if (subParts.isEmpty()) View.GONE else View.VISIBLE

            holder.itemView.setOnClickListener { onClick(position) }
            holder.itemView.setOnLongClickListener {
                onLongClick(position, track)
                true
            }
        }

        inner class VH(view: View) : RecyclerView.ViewHolder(view) {
            val index: TextView = view.findViewById(R.id.item_audio_index)
            val playingIcon: ImageView = view.findViewById(R.id.item_audio_playing_icon)
            val title: TextView = view.findViewById(R.id.item_audio_title)
            val sub: TextView = view.findViewById(R.id.item_audio_sub)
        }
    }

    private inner class LyricAdapter(
        private val onLineClick: (LyricLine) -> Unit
    ) : RecyclerView.Adapter<LyricAdapter.VH>() {

        private var lines: List<LyricLine> = emptyList()
        private var activeIndex: Int = -1
        private var accentColor: Int = AudioAmbientBackgroundView.DEFAULT_ACCENT

        fun submit(newLines: List<LyricLine>, accentColor: Int) {
            this.lines = newLines
            this.activeIndex = -1
            this.accentColor = accentColor
            notifyDataSetChanged()
        }

        fun setActiveIndex(idx: Int) {
            if (this.activeIndex == idx) return
            val old = this.activeIndex
            this.activeIndex = idx
            if (old in lines.indices) notifyItemChanged(old)
            if (idx in lines.indices) notifyItemChanged(idx)
        }

        fun updateAccent(accentColor: Int) {
            if (this.accentColor == accentColor) return
            this.accentColor = accentColor
            if (activeIndex in lines.indices) notifyItemChanged(activeIndex)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_audio_lyric, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = lines.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val line = lines[position]
            val active = position == activeIndex
            holder.main.text = line.text
            holder.main.textSize = if (active) 14f else 11.5f
            holder.main.setTextColor(if (active) accentColor else 0x8CFFFFFF.toInt())
            holder.main.alpha = if (active) 1f else 0.72f
            if (line.translation.isNotEmpty()) {
                holder.trans.text = line.translation
                holder.trans.visibility = View.VISIBLE
                holder.trans.setTextColor(if (active) 0xE6FFFFFF.toInt() else 0x66FFFFFF)
            } else {
                holder.trans.visibility = View.GONE
            }
            holder.itemView.setOnClickListener { onLineClick(line) }
        }

        inner class VH(view: View) : RecyclerView.ViewHolder(view) {
            val main: TextView = view.findViewById(R.id.item_lyric_main)
            val trans: TextView = view.findViewById(R.id.item_lyric_trans)
        }
    }

    companion object {
        private const val PAGE_QUEUE = 0
        private const val PAGE_MAIN = 1
        private const val PAGE_LYRICS = 2
    }
}
