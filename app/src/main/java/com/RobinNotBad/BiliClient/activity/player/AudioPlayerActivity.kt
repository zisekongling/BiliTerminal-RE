package com.RobinNotBad.BiliClient.activity.player

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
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
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.video.info.AddFavoriteActivity
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.SystemStreamVolumeStepper
import com.RobinNotBad.BiliClient.player.audio.AbLoopStage
import com.RobinNotBad.BiliClient.player.audio.AudioAbLoopPolicy
import com.RobinNotBad.BiliClient.player.audio.AudioEqPreset
import com.RobinNotBad.BiliClient.player.audio.AudioLyricDelayCodec
import com.RobinNotBad.BiliClient.player.audio.AudioLyricParser
import com.RobinNotBad.BiliClient.player.audio.AudioLyricResult
import com.RobinNotBad.BiliClient.player.audio.AudioMultiQueueStore
import com.RobinNotBad.BiliClient.player.audio.AudioPlaybackSnapshot
import com.RobinNotBad.BiliClient.player.audio.AudioQueueSlot
import com.RobinNotBad.BiliClient.player.audio.AudioSleepTimerPolicy
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.player.audio.AudioUiSpec
import com.RobinNotBad.BiliClient.player.audio.LyricLine
import com.RobinNotBad.BiliClient.player.audio.LyricSource
import com.RobinNotBad.BiliClient.player.audio.SleepTimerMode
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.audio.AudioAmbientBackgroundView
import com.RobinNotBad.BiliClient.ui.audio.AudioEqBandEditor
import com.RobinNotBad.BiliClient.ui.audio.AudioArcProgressView
import com.RobinNotBad.BiliClient.ui.audio.AudioCapsuleProgressView
import com.RobinNotBad.BiliClient.ui.audio.AudioQueuePickerHelper
import com.RobinNotBad.BiliClient.ui.widget.CrownSourcePolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.service.download.DownloadPathResolver
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.FolderManager
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.view.DragSelectTarget
import com.RobinNotBad.BiliClient.util.view.DragSelectTouch
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CircleCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * 手表端独立听歌主界面（v3 改版：圆屏零重叠贴表圈弧 / 方屏毛玻璃胶囊进度条 / 多队列 / 可选歌词源入口 / 字幕延迟 / EQ / A-B 复读 / 防误触锁屏）。
 *
 * 三屏横向滑动架构：
 * - Page 0：多队列切换与管理 + 虚拟合集两层目录树
 * - Page 1（默认）：手表听歌主控台（圆屏 / 方屏两套原生精致布局）
 * - Page 2：同步歌词 + 可选歌词源入口（有私有注入时才出现）+ 字幕延迟微调缓存
 */
class AudioPlayerActivity : BaseActivity() {

    /** 听歌页自己按「表冠调音」开关消费事件（[onGenericMotionEvent]），基类控制器放行。 */
    override fun rotaryHandledByPage(): Boolean = true

    /** 禁用右滑退出手势，避免与 ViewPager2 三屏左右滑冲突。 */
    override val forceNoSwipeTheme: Boolean = true

    private var isRoundMode = false

    // #764：圆屏背景和横滑页宽须铺满窗口；边距只留给内容与进度弧的安全区。
    override val applyUserPaddingToContentContainer: Boolean
        get() = !isRoundMode
    private lateinit var pager: ViewPager2
    private lateinit var lockOverlay: View
    private var touchLocked = false

    private var mainHolder: MainPageHolder? = null
    private var queueHolder: QueuePageHolder? = null
    private var lyricHolder: LyricPageHolder? = null

    private var latestSnapshot: AudioPlaybackSnapshot = AudioPlayerService.snapshot.value
    private var latestLyrics: AudioLyricResult = AudioPlayerService.lyrics.value
    private var lastLoadedCoverUrl: String = ""
    private var lastQueueRevision: Int = -1
    private var lastActiveLyricIndex: Int = -1
    private var lastRenderedMode: PlayQueueMode? = null

    private var coverSpinAnimator: ObjectAnimator? = null

    private fun mediaVolumeService(): AudioManager =
        getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: throw IllegalStateException("Media volume service unavailable")

    /** 听歌页改调系统媒体音量的一步（控制台反馈 #688）；首次按键时才碰 AudioManager。 */
    private val streamVolumeStepper: SystemStreamVolumeStepper by lazy {
        SystemStreamVolumeStepper(
            // 在受保护的读写回调里获取服务；服务为空/失联时，页面恢复也不会崩溃。
            readMax = { mediaVolumeService().getStreamMaxVolume(AudioManager.STREAM_MUSIC) },
            readCurrent = { mediaVolumeService().getStreamVolume(AudioManager.STREAM_MUSIC) },
            write = { mediaVolumeService().setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        )
    }

    /**
     * 自己铺了不透明底色的根布局 → 它的原始底色。
     *
     * 软件背景（自定义背景图 / 弥散光晕）画在窗口层，开了背景时这些底色必须退回透明才透得出来；
     * 关掉背景后要恢复原底色，所以原值留一份。背景设置可能在听歌页存活期间被改，onResume 会重新套一次。
     */
    private val backdropRoots = LinkedHashMap<View, Drawable?>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须先确定屏形：BaseActivity.onCreate 会按此选择边距应用的位置。
        isRoundMode = RoundScreenCompat.isRoundModeEnabled(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_audio_player)
        registerBackdropRoot(findViewById(R.id.audio_root))

        pager = findViewById(R.id.audio_pager)
        lockOverlay = findViewById(R.id.audio_lock_overlay)
        insetRoundContent(lockOverlay)
        setupLockOverlay()

        pager.adapter = PagerAdapter()
        pager.offscreenPageLimit = 2
        // 有活跃播放默认停在主控台(1)；队列全空时停在多队列页(0)方便管理
        val hasTrack = latestSnapshot.track != null
        pager.setCurrentItem(if (hasTrack) PAGE_MAIN else PAGE_QUEUE, false)

        observeServiceFlows()
    }

    private fun isPowerSaveEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.POWER_SAVE_MODE, false)

    override fun onResume() {
        super.onResume()
        applyBackdropRoots()
        // 离开页面期间用户可能改了系统音量/勿扰策略：回到听歌页重新给系统音量一次机会
        if (isSystemVolumeMode()) streamVolumeStepper.reset()
        val powerSave = isPowerSaveEnabled()
        mainHolder?.ambientBg?.setPowerSaveMode(powerSave)
        mainHolder?.ambientBg?.setFlowActive(latestSnapshot.isPlaying && !powerSave)
        if (latestSnapshot.isPlaying && !powerSave) {
            startCoverSpin()
        } else {
            pauseCoverSpin()
        }
        queueHolder?.bind(latestSnapshot)
    }

    override fun onPause() {
        super.onPause()
        mainHolder?.ambientBg?.setFlowActive(false)
        pauseCoverSpin()
    }

    override fun onDestroy() {
        queueHolder?.detachDragSelect()
        lyricHolder?.releaseFollow()
        coverSpinAnimator?.cancel()
        coverSpinAnimator = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (touchLocked) {
            MsgUtil.showMsg(getString(R.string.audio_lock_unlock_hint))
            return
        }
        if (queueHolder?.selectionMode == true) {
            queueHolder?.exitSelectionMode()
            return
        }
        if (pager.currentItem != PAGE_MAIN) {
            pager.setCurrentItem(PAGE_MAIN, true)
            return
        }
        super.onBackPressed()
    }

    /**
     * 「表冠调音」关掉后，吃掉听歌页里没人消费的表冠滚动事件。
     *
     * 表冠事件先到 DecorView 的兜底监听（列表滚动），没人消费才会走到这里；这里再不吃就会落给系统，
     * 由系统调媒体音量——主控台没有可滚容器，于是转表冠等于改音量，握着表就容易误触。
     * 歌词页、队列页的表冠滚动由各自的列表先吃掉，不会走到这里，不受影响。
     */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!isCrownVolumeEnabled()
            && CrownSourcePolicy.kindOf(event.action, event.source) != CrownSourcePolicy.NONE
        ) {
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun isCrownVolumeEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.AUDIO_CROWN_VOLUME, true)

    /** 听歌页的音量键 / ± 按钮是否改调系统媒体音量（控制台反馈 #688）。每次现读，设置改完即生效。 */
    private fun isSystemVolumeMode(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.AUDIO_SYSTEM_VOLUME, true)

    /**
     * 系统音量模式下，把一次「音量 ±」交给手表系统媒体音量：一按一档，写入后读回校验。
     *
     * 返回 true 表示已处理并弹过提示；返回 false 表示这次按键要**退回原软件音量路径**：
     * 开关没开、ROM 把系统音量写入静默吞掉（本页已钉回软件音量）、系统档位非法，
     * 或 App 内软件音量被调到了 0%（静音）：此时按「音量 +」先走软件增益把它救回，
     * 否则系统音量在涨却一直没有声音。
     */
    private fun adjustSystemVolumeIfEnabled(up: Boolean): Boolean {
        if (!isSystemVolumeMode()) return false
        if (up && latestSnapshot.volumePercent <= 0) return false
        val percent = streamVolumeStepper.step(up)
        if (percent == null) {
            if (!streamVolumeStepper.unconfirmedWrite) return false
            // 写入可能已经生效。这里不猜系统音量、不再追加一次软件音量调节；
            // 后续按键仍遵守原本的 blocked 软件回退行为。
            MsgUtil.showMsg(getString(R.string.audio_system_volume_unconfirmed))
            return true
        }
        MsgUtil.showMsg(getString(R.string.audio_system_volume_toast, percent))
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (touchLocked && (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (adjustSystemVolumeIfEnabled(true)) return true
                    val v = AudioPlayerService.instance()?.adjustVolume(+10) ?: return super.dispatchKeyEvent(event)
                    MsgUtil.showMsg(getString(R.string.audio_volume_toast, v))
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (adjustSystemVolumeIfEnabled(false)) return true
                    val v = AudioPlayerService.instance()?.adjustVolume(-10) ?: return super.dispatchKeyEvent(event)
                    MsgUtil.showMsg(getString(R.string.audio_volume_toast, v))
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ==================== 防误触锁屏 ====================

    @SuppressLint("ClickableViewAccessibility")
    private fun setupLockOverlay() {
        // 长按 1 秒解锁，防止跑步/抬腕误触
        lockOverlay.setOnLongClickListener {
            setTouchLocked(false)
            MsgUtil.showMsg(getString(R.string.audio_lock_unlocked))
            true
        }
        lockOverlay.setOnClickListener {
            MsgUtil.showMsg(getString(R.string.audio_lock_unlock_hint))
        }
        lockOverlay.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_MOVE) true else false
        }
    }

    private fun setTouchLocked(locked: Boolean) {
        touchLocked = locked
        lockOverlay.visibility = if (locked) View.VISIBLE else View.GONE
        pager.isUserInputEnabled = !locked
    }

    // ==================== 状态订阅 ====================

    private fun observeServiceFlows() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AudioPlayerService.snapshot.collectLatest { snap ->
                        latestSnapshot = snap
                        renderSnapshot(snap)
                    }
                }
                launch {
                    AudioPlayerService.lyrics.collectLatest { lyricRes ->
                        latestLyrics = lyricRes
                        renderLyrics(lyricRes)
                    }
                }
            }
        }
    }

    private fun renderSnapshot(snap: AudioPlaybackSnapshot) {
        // 快照来自进程级单例服务；页面正在销毁时 StateFlow 仍可能把已排队的一帧送进来。
        // 此时 Glide.with(this) 会直接拒绝已销毁的 Activity，先挡在渲染入口。
        if (isFinishing || isDestroyed) return
        val main = mainHolder
        val track = snap.track

        if (main != null) {
            // 播放中每 0.4 秒来一次快照，文字没变就别重设——重设会把滚动复位，歌名就会来回乱跳。
            val titleText = track?.title?.ifEmpty { getString(R.string.audio_empty_queue) }
                ?: getString(R.string.audio_empty_queue)
            if (main.title.text?.toString() != titleText) {
                main.title.text = titleText
            }

            val subText = when {
                !snap.errorMessage.isNullOrEmpty() -> snap.errorMessage
                snap.statusText.isNotEmpty() -> snap.statusText
                track == null -> getString(R.string.audio_empty_hint_tap_queue)
                else -> buildString {
                    if (track.artist.isNotEmpty()) append(track.artist)
                    if (snap.playingFromCache) {
                        if (isNotEmpty()) append(" · ")
                        append(getString(R.string.audio_badge_cached))
                    } else if (snap.sleepTimer.mode != SleepTimerMode.OFF) {
                        if (isNotEmpty()) append(" · ")
                        append(formatSleepShort(snap))
                    } else if (snap.abLoop.stage != AbLoopStage.OFF) {
                        if (isNotEmpty()) append(" · ")
                        append(formatAbShort(snap))
                    }
                    if (isEmpty()) append(snap.queueName.ifEmpty { snap.sourceTitle })
                }
            }
            main.subtitle.text = subText
            main.emptyEntry?.let { entry ->
                val empty = track == null
                entry.visibility = if (empty) View.VISIBLE else View.GONE
                main.trackCard?.visibility = if (empty) View.GONE else View.VISIBLE
                if (empty) {
                    val hint = snap.errorMessage?.takeIf { it.isNotBlank() }
                        ?: snap.statusText.ifBlank { getString(R.string.audio_empty_entry) }
                    if (entry.text != hint) entry.text = hint
                }
            }
            main.sourceBadge?.text = snap.queueName.ifEmpty {
                snap.sourceTitle.ifEmpty { getString(R.string.pagename_audio_player) }
            }

            main.pageIndicator.text = if (snap.layerSize > 0) {
                "${snap.currentIndex + 1}/${snap.layerSize}"
            } else {
                getString(R.string.audio_empty_short)
            }

            // 虚拟合集两层快捷微标
            val nestText = when {
                snap.isInNestedLayer -> getString(R.string.audio_exit_nested_short, snap.layerTitle)
                track != null && track.enterableKind != AudioTrack.ENTERABLE_NONE && track.enterableLabel.isNotEmpty() ->
                    track.enterableLabel
                else -> ""
            }
            if (nestText.isNotEmpty()) {
                main.btnNest.visibility = View.VISIBLE
                main.btnNest.text = nestText
            } else {
                main.btnNest.visibility = View.GONE
            }

            // 播放/暂停图标与加载圈
            val showLoading = snap.isPreparing || snap.isBuffering
            main.loading.visibility = if (showLoading) View.VISIBLE else View.GONE
            main.btnPlayIcon.visibility = if (showLoading) View.INVISIBLE else View.VISIBLE
            main.btnPlayIcon.setImageResource(if (snap.isPlaying) R.drawable.ic_audio_pause else R.drawable.ic_audio_play)

            // 需求 #7：切换播放顺序必须真实切换对应图标！
            if (lastRenderedMode != snap.mode) {
                lastRenderedMode = snap.mode
                main.btnMode.setImageResource(modeIconRes(snap.mode))
            }

            // 点赞状态图标
            main.btnLike.setImageResource(
                if (snap.isLiked) R.drawable.ic_audio_heart_filled else R.drawable.ic_audio_heart_outline
            )
            main.btnLike.alpha = if (track?.videoActionAid != null) 1f else 0.45f

            // 睡眠定时图标激活态高亮
            main.btnSleep.alpha = if (snap.sleepTimer.mode != SleepTimerMode.OFF) 1f else 0.72f

            renderSeekProgress(snap, main)

            // 封面图与流光氛围背景
            val coverUrl = track?.cover.orEmpty()
            if (coverUrl != lastLoadedCoverUrl) {
                lastLoadedCoverUrl = coverUrl
                loadCoverAndBackdrop(main, coverUrl)
            }

            val powerSave = isPowerSaveEnabled()
            main.ambientBg.setFlowActive(snap.isPlaying && !powerSave)
            if (snap.isPlaying && !powerSave && isRoundMode) {
                startCoverSpin()
            } else {
                pauseCoverSpin()
            }
        }

        // 同步多队列页
        queueHolder?.let { qh ->
            if (snap.queueRevision != lastQueueRevision) {
                lastQueueRevision = snap.queueRevision
                qh.bind(snap)
            } else {
                qh.updateActiveRow(snap.currentIndex)
            }
        }

        // 同步歌词延迟显示与高亮行（按偏移换算有效时间）
        lyricHolder?.updateDelayDisplay(snap.lyricOffsetMs)
        updateActiveLyricLine(snap.positionMs, snap.lyricOffsetMs)
    }

    /**
     * 按快照刷新进度、缓冲、A-B 区间与时间。
     *
     * 拖动期间保留预览值，但状态取自进度条 View 自身：ACTION_CANCEL 或视图摘下时 View 已复位，
     * 这里下一次快照（或取消回调）就会恢复实时进度，不会再被 Activity 遗留的布尔值永久拦住。
     */
    private fun renderSeekProgress(snap: AudioPlaybackSnapshot, main: MainPageHolder) {
        val arc = main.arcProgress
        val capsule = main.capsuleProgress
        if (arc?.isDragging == true || capsule?.isDragging == true) return
        val abRange = AudioAbLoopPolicy.fractionRange(snap.abLoop, snap.durationMs)
        val frac = if (snap.durationMs > 0L) {
            (snap.positionMs.toFloat() / snap.durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
        val bufFrac = (snap.bufferedPercent / 100f).coerceIn(0f, 1f)
        arc?.let {
            it.progress = frac
            it.bufferedProgress = bufFrac
            it.abRange = abRange
        }
        capsule?.let {
            it.progress = frac
            it.bufferedProgress = bufFrac
            it.abRange = abRange
        }
        val posStr = AudioUiSpec.formatTime(snap.positionMs)
        val durStr = AudioUiSpec.formatTime(snap.durationMs)
        main.timeCombined?.text = "$posStr / $durStr"
        main.timeCur?.text = posStr
        main.timeDur?.text = durStr
    }

    private fun renderLyrics(result: AudioLyricResult) {
        val lh = lyricHolder ?: return
        lh.sourceLabel.text = when (result.source) {
            LyricSource.LOCAL_SUBTITLE -> getString(R.string.audio_lyric_src_local)
            LyricSource.BILI_SUBTITLE -> getString(R.string.audio_lyric_src_bili)
            LyricSource.AU_LYRIC -> getString(R.string.audio_lyric_src_au)
            // 可选歌词源的角标由私有侧给；公开构建不会产生这两种来源
            LyricSource.OPTIONAL_AUTO, LyricSource.OPTIONAL_BOUND ->
                OptionalFeatures.audioLyricSourceLabel(this, result.source, result.boundLabel)
                    ?: getString(R.string.audio_lyric_title)
            LyricSource.NONE -> getString(R.string.audio_lyric_title)
        }
        lh.adapter.submit(result.lines)
        lh.resetFollow()
        lastActiveLyricIndex = -1
        if (result.lines.isEmpty()) {
            lh.recycler.visibility = View.GONE
            lh.emptyBox.visibility = View.VISIBLE
            lh.emptyText.text = if (result.needsLoginHint) {
                getString(R.string.audio_lyric_empty_login)
            } else {
                getString(R.string.audio_lyric_empty)
            }
            mainHolder?.lyricPreview?.visibility = View.GONE
            mainHolder?.lyricTrans?.visibility = View.GONE
        } else {
            lh.recycler.visibility = View.VISIBLE
            lh.emptyBox.visibility = View.GONE
            updateActiveLyricLine(latestSnapshot.positionMs, latestSnapshot.lyricOffsetMs, force = true)
        }
    }

    private fun updateActiveLyricLine(positionMs: Long, offsetMs: Long, force: Boolean = false) {
        val lines = latestLyrics.lines
        if (lines.isEmpty()) return
        val effectivePos = AudioLyricDelayCodec.effectivePositionMs(positionMs, offsetMs)
        val idx = AudioLyricParser.findActiveIndex(lines, effectivePos)
        if (!force && idx == lastActiveLyricIndex) return
        lastActiveLyricIndex = idx
        val activeLine = lines.getOrNull(idx) ?: lines.firstOrNull()
        // 主控台预览：原文 + 译文两行；双语歌词才显示译文，单语时译文行收起不占位
        mainHolder?.lyricPreview?.let { tv ->
            if (activeLine != null && activeLine.text.isNotEmpty()) {
                tv.visibility = View.VISIBLE
                tv.text = activeLine.text
            } else {
                tv.visibility = View.GONE
            }
        }
        mainHolder?.lyricTrans?.let { tv ->
            val trans = activeLine?.translation.orEmpty()
            if (trans.isNotEmpty()) {
                tv.text = trans
                tv.visibility = View.VISIBLE
            } else {
                tv.visibility = View.GONE
            }
        }
        lyricHolder?.let { lh ->
            lh.adapter.setActiveIndex(idx)
            // 手动翻看歌词期间不抢滚动，松手 2 秒后由 followResume 追回当前句
            if (idx >= 0 && pager.currentItem == PAGE_LYRICS && lh.isFollowingActiveLine()) {
                lh.followLayout.follow(idx)
            }
        }
    }

    private fun loadCoverAndBackdrop(main: MainPageHolder, url: String) {
        val density = resources.displayMetrics.density
        if (url.isEmpty()) {
            main.cover.setImageDrawable(GlideUtil.placeholderDrawable(this, R.mipmap.placeholder))
            main.ambientBg.setFlowColors(Color.parseColor("#FF584096"), Color.parseColor("#FF2A4D86"))
            return
        }
        val req = Glide.with(this)
            .load(GlideUtil.url(url))
            .apply(GlideUtil.withPlaceholder(this, R.mipmap.placeholder))
        if (isRoundMode) {
            req.transform(CircleCrop()).into(main.cover)
        } else {
            req.transform(RoundedCorners((10f * density).toInt())).into(main.cover)
        }

        // 异步取封面小图提取主/副流光配色（不绘低分辨率模糊底图，只用双色流光）
        Glide.with(this)
            .asBitmap()
            .load(GlideUtil.url(url))
            .override(48, 48)
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    if (isFinishing || isDestroyed) return
                    val (primary, secondary) = extractFlowColors(resource)
                    main.ambientBg.setFlowColors(primary, secondary)
                    main.arcProgress?.accentColor = primary
                    main.capsuleProgress?.accentColor = primary
                }

                override fun onLoadCleared(placeholder: Drawable?) = Unit
            })
    }

    /** 从封面上下半区分别提取主色与副色，用于纯流光双光斑氛围渲染。 */
    private fun extractFlowColors(bitmap: Bitmap): Pair<Int, Int> {
        val defaultPrimary = Color.parseColor("#FFFB7299")
        val defaultSecondary = Color.parseColor("#FF5A78E6")
        return try {
            val midY = (bitmap.height / 2).coerceAtLeast(1)
            val topColor = sampleRegionColor(bitmap, 0, midY)
            val bottomColor = sampleRegionColor(bitmap, midY, bitmap.height)
            val primary = topColor ?: bottomColor ?: defaultPrimary
            val secondary = bottomColor ?: topColor ?: defaultSecondary
            // 若上下色差过小，自动对副色做轻度色相偏转保持双光斑流光层次
            val diff = kotlin.math.abs(Color.red(primary) - Color.red(secondary)) +
                kotlin.math.abs(Color.green(primary) - Color.green(secondary)) +
                kotlin.math.abs(Color.blue(primary) - Color.blue(secondary))
            if (diff < 45) {
                val hsv = FloatArray(3)
                Color.colorToHSV(primary, hsv)
                hsv[0] = (hsv[0] + 42f) % 360f
                hsv[1] = (hsv[1] * 0.88f).coerceIn(0.28f, 0.92f)
                primary to Color.HSVToColor(hsv)
            } else {
                primary to secondary
            }
        } catch (_: Throwable) {
            defaultPrimary to defaultSecondary
        }
    }

    private fun sampleRegionColor(bitmap: Bitmap, startY: Int, endY: Int): Int? {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        val stepX = (bitmap.width / 6).coerceAtLeast(1)
        val stepY = ((endY - startY) / 4).coerceAtLeast(1)
        var y = startY
        while (y < endY) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                if (r + g + b > 50) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
                x += stepX
            }
            y += stepY
        }
        if (count == 0L) return null
        val r = ((rSum / count).toInt() + 45).coerceIn(95, 255)
        val g = ((gSum / count).toInt() + 40).coerceIn(90, 245)
        val b = ((bSum / count).toInt() + 50).coerceIn(105, 255)
        return Color.rgb(r, g, b)
    }

    private fun startCoverSpin() {
        val cover = mainHolder?.cover ?: return
        if (!isRoundMode) return
        val anim = coverSpinAnimator ?: ObjectAnimator.ofFloat(cover, View.ROTATION, 0f, 360f).apply {
            duration = 20_000L
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            coverSpinAnimator = this
        }
        if (!anim.isStarted) {
            anim.start()
        } else if (anim.isPaused) {
            anim.resume()
        }
    }

    private fun pauseCoverSpin() {
        val anim = coverSpinAnimator ?: return
        if (anim.isRunning && !anim.isPaused) {
            anim.pause()
        }
    }

    // ==================== 可选歌词源：手动搜索入口与绑定结果回传 ====================
    //
    // 搜什么、怎么排、弹什么选项、绑定结果怎么落盘全在私有侧；这里只把「当前曲目 /
    // 当前来源 / 绑定成功 / 提示一句」四件事交出去。私有注入不在场时两个入口按钮都不显示，
    // 也不会有人调到下面这个方法。

    private fun openOptionalLyricSearch() {
        OptionalFeatures.openAudioLyricSearch(this, object : OptionalFeatures.AudioLyricSearchHost {
            override fun currentTrack(): AudioTrack? = latestSnapshot.track

            override fun currentSource(): LyricSource = latestLyrics.source

            override fun onBound(result: AudioLyricResult) {
                // 绑定返回时可能已切歌，只展示服务确认属于当前曲目的结果。
                AudioPlayerService.dispatchApplyManualLyric(result)
            }

            override fun toast(text: String) {
                MsgUtil.showMsg(text)
            }
        })
    }

    // ==================== 需求 #2：字幕/歌词延迟精细调节（永久缓存） ====================

    private fun openLyricDelayDialog() {
        val current = AudioLyricDelayCodec.formatOffsetSeconds(latestSnapshot.lyricOffsetMs)
        val options = listOf(
            getString(R.string.audio_lyric_delay_opt_m1000),
            getString(R.string.audio_lyric_delay_opt_m500),
            getString(R.string.audio_lyric_delay_opt_m100),
            getString(R.string.audio_lyric_delay_opt_reset),
            getString(R.string.audio_lyric_delay_opt_p100),
            getString(R.string.audio_lyric_delay_opt_p500),
            getString(R.string.audio_lyric_delay_opt_p1000)
        )
        val deltas = longArrayOf(-1000L, -500L, -100L, 0L, 100L, 500L, 1000L)
        TerminalDialog.menu(
            context = this,
            title = getString(R.string.audio_lyric_delay_dialog_title, current),
            items = options
        ) { which ->
            val delta = deltas.getOrNull(which) ?: return@menu
            if (delta == 0L) {
                AudioPlayerService.dispatchResetLyricOffset()
                MsgUtil.showMsg(getString(R.string.audio_lyric_delay_toast, "0.0s"))
            } else {
                AudioPlayerService.dispatchShiftLyricOffset(delta)
                val next = AudioLyricDelayCodec.clamp(latestSnapshot.lyricOffsetMs + delta)
                MsgUtil.showMsg(getString(R.string.audio_lyric_delay_toast, AudioLyricDelayCodec.formatOffsetSeconds(next)))
            }
        }.show()
    }

    // ==================== 需求 #6：多队列管理（新建 / 切换 / 重命名 / 删除） ====================

    private fun openMultiQueueManagerDialog() {
        val activeSlot = AudioMultiQueueStore.getActiveQueue()
        val items = listOf(
            getString(R.string.audio_queue_action_multi_select),
            getString(R.string.audio_queue_action_create),
            getString(R.string.audio_queue_action_rename),
            getString(R.string.audio_queue_action_delete)
        )
        TerminalDialog.menu(
            context = this,
            title = activeSlot.name,
            items = items,
            danger = setOf(3)
        ) { which ->
            when (which) {
                0 -> queueHolder?.enterSelectionMode()
                1 -> promptCreateQueue()
                2 -> promptRenameQueue(activeSlot)
                3 -> confirmDeleteQueue(activeSlot)
            }
        }.show()
    }

    private fun openQueueSlotMenu(slot: AudioQueueSlot) {
        val items = listOf(
            getString(R.string.audio_queue_action_switch),
            getString(R.string.audio_queue_action_rename),
            getString(R.string.audio_queue_action_delete)
        )
        TerminalDialog.menu(
            context = this,
            title = "${slot.name} (${slot.tracks.size})",
            items = items,
            danger = setOf(2)
        ) { which ->
            when (which) {
                0 -> switchToQueueSlot(slot)
                1 -> promptRenameQueue(slot)
                2 -> confirmDeleteQueue(slot)
            }
        }.show()
    }

    private fun switchToQueueSlot(target: AudioQueueSlot) {
        val slot = AudioMultiQueueStore.getQueue(target.id)
        val svc = AudioPlayerService.instance()
        if (slot == null || !(svc?.switchQueue(slot.id) ?: AudioMultiQueueStore.setActiveQueueId(slot.id))) {
            MsgUtil.showMsg(getString(R.string.audio_queue_update_failed))
            return
        }
        if (svc == null && slot.tracks.isNotEmpty()) {
            AudioPlayerService.startQueue(
                context = this,
                tracks = slot.tracks,
                startIndex = slot.currentIndex.coerceIn(0, slot.tracks.lastIndex),
                source = slot.source,
                tryResume = true,
                initialMode = slot.mode,
                openPlayerUi = false,
                queueId = slot.id,
                queueName = slot.name
            )
        }
        if (svc == null) queueHolder?.bind(latestSnapshot)
        MsgUtil.showMsg(getString(R.string.audio_queue_switched, slot.name))
    }

    private fun promptCreateQueue() {
        TerminalDialog.input(
            context = this,
            title = getString(R.string.audio_queue_action_create),
            hint = getString(R.string.audio_queue_name_hint),
            maxLength = 20,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            onConfirm = { name ->
                val result = AudioMultiQueueStore.createQueue(name)
                AudioQueuePickerHelper.showWriteResult(this, result, created = true)?.let { switchToQueueSlot(it) }
            }
        ).show()
    }

    private fun promptRenameQueue(slot: AudioQueueSlot) {
        TerminalDialog.input(
            context = this,
            title = getString(R.string.audio_queue_action_rename),
            hint = getString(R.string.audio_queue_name_hint),
            initialText = slot.name,
            maxLength = 20,
            confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
            onConfirm = { newName ->
                val svc = AudioPlayerService.instance()
                val ok = if (svc != null) {
                    svc.renameActiveOrTargetQueue(slot.id, newName)
                } else {
                    AudioMultiQueueStore.renameQueue(slot.id, newName)
                }
                if (ok) {
                    queueHolder?.refreshTabs()
                    MsgUtil.showMsg(getString(R.string.audio_queue_renamed))
                } else {
                    MsgUtil.showMsg(getString(R.string.audio_queue_update_failed))
                }
            }
        ).show()
    }

    private fun confirmDeleteQueue(slot: AudioQueueSlot) {
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.audio_queue_action_delete),
            message = getString(R.string.audio_queue_delete_confirm, slot.name),
            confirmText = getString(R.string.audio_queue_action_delete)
        ) {
            val ok = AudioPlayerService.deleteTargetQueue(slot.id)
            if (ok && AudioPlayerService.instance() == null) queueHolder?.bind(latestSnapshot)
            MsgUtil.showMsg(getString(if (ok) R.string.audio_queue_deleted else R.string.audio_queue_update_failed))
        }.show()
    }

    // ==================== 工具箱菜单（不含「切回视频」，需求 #8） ====================

    private fun showToolsMenu() {
        val snap = latestSnapshot
        val track = snap.track
        val items = ArrayList<Pair<String, () -> Unit>>()

        items.add(
            getString(R.string.audio_tool_sleep_item, formatSleepShort(snap)) to { showSleepTimerDialog() }
        )
        items.add(
            getString(R.string.audio_tool_speed_item, formatSpeed(snap.speed)) to { showSpeedDialog() }
        )
        items.add(
            getString(R.string.audio_tool_eq_item, eqPresetLabel(snap.eqPreset)) to { showEqDialog() }
        )
        items.add(
            getString(R.string.audio_tool_ab_item, formatAbShort(snap)) to {
                val svc = AudioPlayerService.instance()
                if (svc != null) {
                    val next = svc.cycleAbLoop()
                    MsgUtil.showMsg(formatAbToast(next))
                }
            }
        )
        items.add(
            getString(R.string.audio_tool_volume_item, snap.volumePercent) to { showVolumeDialog() }
        )
        // 附加跳段的开关项：文案由私有侧给，公开构建没有这一项
        val segmentSkipLabel = AudioPlayerService.audioSegmentSkipLabel(this)
        if (segmentSkipLabel != null) {
            items.add(segmentSkipLabel to {
                AudioPlayerService.toggleAudioSegmentSkip()
                MsgUtil.showMsg(AudioPlayerService.audioSegmentSkipLabel(this) ?: segmentSkipLabel)
            })
        }
        if (track?.videoActionAid != null) {
            items.add(getString(R.string.audio_tool_favorite) to { openFavoritePicker(track) })
        }
        if (track?.videoDownloadAid != null) {
            items.add(getString(R.string.audio_tool_download_audio) to { downloadCurrentAudioOnly(track) })
        }
        items.add(
            getString(R.string.audio_tool_lock) to {
                setTouchLocked(true)
                MsgUtil.showMsg(getString(R.string.audio_lock_unlock_hint))
            }
        )
        items.add(
            getString(R.string.audio_tool_stop_service) to {
                AudioPlayerService.dispatchStop()
                finish()
            }
        )

        val dangerIndex = items.lastIndex
        TerminalDialog.menu(
            context = this,
            title = getString(R.string.audio_tools_title),
            items = items.map { it.first },
            danger = setOf(dangerIndex)
        ) { which ->
            items.getOrNull(which)?.second?.invoke()
        }.show()
    }

    private fun showSleepTimerDialog() {
        val labels = listOf(
            getString(R.string.audio_sleep_off),
            getString(R.string.audio_sleep_end_of_track),
            getString(R.string.audio_sleep_minutes, 15),
            getString(R.string.audio_sleep_minutes, 30),
            getString(R.string.audio_sleep_minutes, 45),
            getString(R.string.audio_sleep_minutes, 60)
        )
        val cur = latestSnapshot.sleepTimer
        val remainMin = ((cur.remainingMs(SystemClock.elapsedRealtime()) + 59_999L) / 60_000L).toInt()
        val checked = when (cur.mode) {
            SleepTimerMode.OFF -> 0
            SleepTimerMode.END_OF_TRACK -> 1
            SleepTimerMode.COUNTDOWN -> when {
                remainMin <= 15 -> 2
                remainMin <= 30 -> 3
                remainMin <= 45 -> 4
                else -> 5
            }
        }
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.audio_tool_sleep),
            items = labels,
            checked = checked
        ) { sheet, idx ->
            sheet.dialog.dismiss()
            val now = SystemClock.elapsedRealtime()
            val state = when (idx) {
                0 -> AudioSleepTimerPolicy.off()
                1 -> AudioSleepTimerPolicy.endOfTrack()
                2 -> AudioSleepTimerPolicy.countdownMinutes(15, now)
                3 -> AudioSleepTimerPolicy.countdownMinutes(30, now)
                4 -> AudioSleepTimerPolicy.countdownMinutes(45, now)
                5 -> AudioSleepTimerPolicy.countdownMinutes(60, now)
                else -> AudioSleepTimerPolicy.off()
            }
            AudioPlayerService.dispatchSetSleepTimer(state)
            MsgUtil.showMsg(labels[idx])
        }.show()
    }

    private fun showSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val labels = speeds.map { "${formatSpeed(it)}x" }
        val checked = speeds.indexOfFirst { kotlin.math.abs(it - latestSnapshot.speed) < 0.05f }.coerceAtLeast(2)
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.audio_tool_speed),
            items = labels,
            checked = checked
        ) { sheet, idx ->
            sheet.dialog.dismiss()
            AudioPlayerService.dispatchSetSpeed(speeds[idx])
        }.show()
    }

    private fun showEqDialog() {
        val editor = AudioPlayerService.eqEditorState()
        if (editor == null) {
            // 不画虚构的频段；仍允许用户关闭保存的音效选择。
            TerminalDialog.actionList(this, getString(R.string.audio_tool_eq), getString(R.string.audio_eq_unavailable),
                listOf(getString(R.string.audio_eq_bypass))) {
                val ok = AudioPlayerService.applyEqualizer(AudioEqPreset.ORIGINAL)
                MsgUtil.showMsg(if (ok) getString(R.string.audio_tool_eq_item, eqPresetLabel(AudioEqPreset.ORIGINAL))
                    else getString(R.string.audio_eq_unavailable))
            }.show()
            return
        }
        AudioEqBandEditor.show(this, editor, ::eqPresetLabel) { preset, levels ->
            val ok = AudioPlayerService.applyEqualizer(preset, editor, levels)
            MsgUtil.showMsg(if (ok) getString(R.string.audio_tool_eq_item, eqPresetLabel(preset))
                else getString(R.string.audio_eq_apply_failed))
        }
    }

    private fun showVolumeDialog() {
        val levels = intArrayOf(30, 50, 75, 100, 125, 150)
        val labels = levels.map { "$it%" }
        val checked = levels.indices.minByOrNull { kotlin.math.abs(levels[it] - latestSnapshot.volumePercent) } ?: 3
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.audio_tool_volume),
            items = labels,
            checked = checked
        ) { sheet, idx ->
            sheet.dialog.dismiss()
            AudioPlayerService.dispatchSetVolume(levels[idx])
        }.show()
    }

    private fun openFavoritePicker(track: AudioTrack) {
        val aid = track.videoActionAid ?: return
        if (SharedPreferencesUtil.getLong("mid", 0L) <= 0L) {
            MsgUtil.showMsg(getString(R.string.audio_like_need_login))
            return
        }
        val intent = Intent(this, AddFavoriteActivity::class.java)
            .putExtra("aid", aid)
            .putExtra("bvid", track.bvid)
        startActivity(intent)
    }

    private fun downloadCurrentAudioOnly(track: AudioTrack) {
        val aid = track.videoDownloadAid ?: return
        if (FileUtil.resolveVideoDownloadDir(this) == null) {
            MsgUtil.showMsg(getString(R.string.fav_port_download_dir_failed))
            return
        }
        MsgUtil.showMsg(getString(R.string.audio_download_starting))
        CenterThreadPool.run {
            try {
                val info = VideoInfoApi.getVideoInfo(aid)
                if (info == null) {
                    runOnUiThread { MsgUtil.showMsg(getString(R.string.audio_err_video_info)) }
                    return@run
                }
                val pageIdx = info.cids.indexOfFirst { it == track.cid }.coerceAtLeast(0)
                val pd = info.toPlayerData(pageIdx)
                PlayerApi.getVideo(pd, true)
                PlayerApi.getVideoDash(pd)
                val audioUrl = pd.audioUrl
                val qn = pd.qnValueList?.firstOrNull() ?: 16
                if (audioUrl.isNullOrEmpty()) {
                    runOnUiThread { MsgUtil.showMsg(getString(R.string.audio_err_no_stream)) }
                    return@run
                }
                PlayerApi.startDownloadingSelectedAudio(info, pageIdx, qn, pd)
                runOnUiThread { MsgUtil.showMsg(getString(R.string.audio_download_queued)) }
            } catch (t: Throwable) {
                runOnUiThread { MsgUtil.showMsg(t.message ?: getString(R.string.audio_err_no_stream)) }
            }
        }
    }

    // ==================== 文本与图标辅助 ====================

    private fun modeIconRes(mode: PlayQueueMode): Int = when (mode) {
        PlayQueueMode.SEQUENTIAL -> R.drawable.ic_audio_mode_sequential
        PlayQueueMode.REVERSE -> R.drawable.ic_audio_mode_reverse
        PlayQueueMode.SHUFFLE -> R.drawable.ic_audio_mode_shuffle
        PlayQueueMode.REPEAT_ONE -> R.drawable.ic_audio_mode_repeat_one
    }

    private fun modeLabel(mode: PlayQueueMode): String = when (mode) {
        PlayQueueMode.SEQUENTIAL -> getString(R.string.audio_mode_sequential)
        PlayQueueMode.REVERSE -> getString(R.string.audio_mode_reverse)
        PlayQueueMode.SHUFFLE -> getString(R.string.audio_mode_shuffle)
        PlayQueueMode.REPEAT_ONE -> getString(R.string.audio_mode_repeat_one)
    }

    private fun eqPresetLabel(preset: AudioEqPreset): String = when (preset) {
        AudioEqPreset.ORIGINAL -> getString(R.string.audio_eq_original)
        AudioEqPreset.BASS_BOOST -> getString(R.string.audio_eq_bass)
        AudioEqPreset.VOCAL_CLEAR -> getString(R.string.audio_eq_vocal)
        AudioEqPreset.NIGHT_SOFT -> getString(R.string.audio_eq_night)
        AudioEqPreset.CUSTOM -> getString(R.string.audio_eq_custom)
    }

    private fun formatSleepShort(snap: AudioPlaybackSnapshot): String = when (snap.sleepTimer.mode) {
        SleepTimerMode.OFF -> getString(R.string.audio_sleep_off)
        SleepTimerMode.END_OF_TRACK -> getString(R.string.audio_sleep_end_of_track)
        SleepTimerMode.COUNTDOWN -> {
            val min = ((snap.sleepTimer.remainingMs(SystemClock.elapsedRealtime()) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            getString(R.string.audio_sleep_remain_min, min)
        }
    }

    private fun formatAbShort(snap: AudioPlaybackSnapshot): String = when (snap.abLoop.stage) {
        AbLoopStage.OFF -> getString(R.string.audio_ab_off)
        AbLoopStage.POINT_A -> getString(R.string.audio_ab_point_a, AudioUiSpec.formatTime(snap.abLoop.pointAMs))
        AbLoopStage.ACTIVE -> getString(
            R.string.audio_ab_active,
            AudioUiSpec.formatTime(snap.abLoop.pointAMs),
            AudioUiSpec.formatTime(snap.abLoop.pointBMs)
        )
    }

    private fun formatAbToast(state: com.RobinNotBad.BiliClient.player.audio.AudioAbLoopState): String = when (state.stage) {
        AbLoopStage.OFF -> getString(R.string.audio_ab_toast_off)
        AbLoopStage.POINT_A -> getString(R.string.audio_ab_toast_a, AudioUiSpec.formatTime(state.pointAMs))
        AbLoopStage.ACTIVE -> getString(
            R.string.audio_ab_toast_active,
            AudioUiSpec.formatTime(state.pointAMs),
            AudioUiSpec.formatTime(state.pointBMs)
        )
    }

    private fun formatSpeed(speed: Float): String =
        if (speed == speed.toInt().toFloat()) "${speed.toInt()}.0" else String.format("%.2f", speed).trimEnd('0')

    // ==================== 软件背景透出 ====================

    /** 登记一个自己铺了不透明底色的根布局，并立刻按当前软件背景设置套一次。 */
    private fun registerBackdropRoot(root: View) {
        backdropRoots[root] = root.background
        applyBackdropRoots()
    }

    /** 开了软件背景就把登记过的根布局底色退回透明（透出窗口层背景），否则恢复原底色。 */
    private fun applyBackdropRoots() {
        val showBackdrop = ColorScheme.hasWindowBackdrop()
        for ((root, original) in backdropRoots) {
            root.background = if (showBackdrop) null else original
        }
    }

    /**
     * 保留 BaseActivity 算出的用户边距及圆屏底部避让，但不再缩小整个页面及其背景。
     * 仅在新建内容时叠加一次；方屏仍沿用原来的容器边距。
     */
    private fun insetRoundContent(view: View) {
        if (!isRoundMode) return
        val insets = userContentInsets()
        view.setPadding(
            view.paddingLeft + insets.left,
            view.paddingTop + insets.top,
            view.paddingRight + insets.right,
            view.paddingBottom + insets.bottom
        )
    }

    /** 氛围背景铺满主控页；文字、操作区与可拖拽的进度弧保留原安全区域。 */
    private fun insetRoundConsole(page: View) {
        if (!isRoundMode) return
        insetRoundContent(page.findViewById(R.id.audio_round_content))
        val arc = page.findViewById<View>(R.id.audio_arc_progress)
        val insets = userContentInsets()
        // margin 同时约束实际绘制和触控坐标，不单独缩放或平移其中一者。
        val params = arc.layoutParams as ViewGroup.MarginLayoutParams
        params.setMargins(insets.left, insets.top, insets.right, insets.bottom)
        arc.layoutParams = params
    }

    /** 超矮紧屏（240×240 / 378×378 等 <210dp）下收紧方屏主控台的固定行高与间距，避免底栏 4 颗按钮出界。 */
    private fun compactSquareAudioConsole(page: View) {
        val hDp = resources.configuration.screenHeightDp
        if (hDp !in 1..209) return
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val rootLayout = (page as? ViewGroup)?.getChildAt(1) as? ViewGroup
        rootLayout?.setPadding(rootLayout.paddingLeft, px(4f), rootLayout.paddingRight, px(4f))
        page.findViewById<View>(R.id.audio_capsule_progress)?.let { v ->
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams ?: return@let
            lp.height = px(18f)
            lp.topMargin = px(2f)
            v.layoutParams = lp
        }
        page.findViewById<View>(R.id.audio_transport_row)?.let { v ->
            (v.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = px(2f)
        }
        page.findViewById<View>(R.id.audio_play_container)?.let { v ->
            v.layoutParams?.apply { width = px(40f); height = px(40f) }?.let { v.layoutParams = it }
        }
        val modeBtn = page.findViewById<View>(R.id.audio_btn_mode)
        (modeBtn?.parent as? View)?.let { row ->
            (row.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = px(3f)
        }
        listOf(R.id.audio_btn_mode, R.id.audio_btn_like, R.id.audio_btn_sleep, R.id.audio_btn_more).forEach { id ->
            page.findViewById<View>(id)?.let { v ->
                v.layoutParams?.apply { width = px(28f); height = px(28f) }?.let { v.layoutParams = it }
                val p = px(5f)
                v.setPadding(p, p, p, p)
            }
        }
    }

    // ==================== ViewPager2 三屏适配 ====================

    private inner class PagerAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = 3
        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                PAGE_QUEUE -> {
                    val v = inflater.inflate(R.layout.page_audio_queue, parent, false)
                    registerBackdropRoot(v)
                    QueuePageHolder(v).also {
                        queueHolder = it
                        insetRoundContent(v)
                    }
                }
                PAGE_MAIN -> {
                    val layoutRes = if (isRoundMode) R.layout.page_audio_main_round else R.layout.page_audio_main_square
                    val v = inflater.inflate(layoutRes, parent, false)
                    if (!isRoundMode && com.RobinNotBad.BiliClient.util.view.WatchChrome.isTight(v)) {
                        com.RobinNotBad.BiliClient.util.view.WatchChrome.capDescendants(v)
                        compactSquareAudioConsole(v)
                    }
                    insetRoundConsole(v)
                    MainPageHolder(v).also { mainHolder = it }
                }
                else -> {
                    val v = inflater.inflate(R.layout.page_audio_lyrics, parent, false)
                    registerBackdropRoot(v)
                    LyricPageHolder(v).also {
                        lyricHolder = it
                        insetRoundContent(v)
                    }
                }
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder) {
                is MainPageHolder -> {
                    lastLoadedCoverUrl = ""
                    lastRenderedMode = null
                    renderSnapshot(latestSnapshot)
                }
                is QueuePageHolder -> holder.bind(latestSnapshot)
                is LyricPageHolder -> {
                    holder.updateDelayDisplay(latestSnapshot.lyricOffsetMs)
                    renderLyrics(latestLyrics)
                }
            }
        }
    }

    // ==================== Page 1：手表主控台 ====================

    private inner class MainPageHolder(view: View) : RecyclerView.ViewHolder(view) {
        val emptyEntry: TextView? = view.findViewById(R.id.audio_empty_entry)
        val trackCard: View? = view.findViewById(R.id.audio_track_card)
        val topBar: View? = view.findViewById(if (isRoundMode) R.id.audio_round_top_bar else R.id.audio_square_top_bar)
        val ambientBg: AudioAmbientBackgroundView = view.findViewById(R.id.audio_bg)
        val arcProgress: AudioArcProgressView? = view.findViewById(R.id.audio_arc_progress)
        val capsuleProgress: AudioCapsuleProgressView? = view.findViewById(R.id.audio_capsule_progress)
        val cover: ImageView = view.findViewById(R.id.audio_cover)
        val title: TextView = view.findViewById(R.id.audio_title)
        val subtitle: TextView = view.findViewById(R.id.audio_subtitle)
        val sourceBadge: TextView? = view.findViewById(R.id.audio_source_badge)
        val pageIndicator: TextView = view.findViewById(R.id.audio_page_indicator)
        val lyricPreview: TextView = view.findViewById(R.id.audio_lyric_preview)
        val lyricTrans: TextView = view.findViewById(R.id.audio_lyric_trans)
        val btnNest: TextView = view.findViewById(R.id.audio_btn_nest)
        val btnPrev: ImageButton = view.findViewById(R.id.audio_btn_prev)
        val btnVolDown: ImageButton = view.findViewById(R.id.audio_btn_vol_down)
        val playContainer: View = view.findViewById(R.id.audio_play_container)
        val btnPlayIcon: ImageView = view.findViewById(R.id.audio_btn_play)
        val loading: ProgressBar = view.findViewById(R.id.audio_loading)
        val btnVolUp: ImageButton = view.findViewById(R.id.audio_btn_vol_up)
        val btnNext: ImageButton = view.findViewById(R.id.audio_btn_next)
        val btnMode: ImageButton = view.findViewById(R.id.audio_btn_mode)
        val btnLike: ImageButton = view.findViewById(R.id.audio_btn_like)
        val btnSleep: ImageButton = view.findViewById(R.id.audio_btn_sleep)
        val btnMore: ImageButton = view.findViewById(R.id.audio_btn_more)
        val timeCombined: TextView? = view.findViewById(R.id.audio_time)
        val timeCur: TextView? = view.findViewById(R.id.audio_time_cur)
        val timeDur: TextView? = view.findViewById(R.id.audio_time_dur)

        init {
            ambientBg.setPowerSaveMode(isPowerSaveEnabled())
            adaptDimensionsForWatchScreen(view)

            // 顶栏点击退出听歌页（与全应用其余页面保持一致）
            topBar?.setOnClickListener { finish() }

            playContainer.setOnClickListener {
                if (latestSnapshot.track == null) {
                    pager.setCurrentItem(PAGE_QUEUE, true)
                } else {
                    AudioPlayerService.dispatchToggle()
                }
            }
            btnPrev.setOnClickListener { AudioPlayerService.dispatchPrevious() }
            btnNext.setOnClickListener { AudioPlayerService.dispatchNext() }
            btnPrev.setOnLongClickListener {
                AudioPlayerService.dispatchSeekDelta(-15_000L)
                MsgUtil.showMsg(getString(R.string.audio_seek_back_15s))
                true
            }
            btnNext.setOnLongClickListener {
                AudioPlayerService.dispatchSeekDelta(+15_000L)
                MsgUtil.showMsg(getString(R.string.audio_seek_fwd_15s))
                true
            }

            // 播放按钮两侧音量键：短按 ±10% 并提示，长按直达音量档位选择；
            // 开了「听歌页调系统音量」时短按改调系统媒体音量一档（#688），长按不变
            btnVolDown.setOnClickListener {
                if (adjustSystemVolumeIfEnabled(false)) return@setOnClickListener
                val svc = AudioPlayerService.instance()
                if (svc != null) {
                    val v = svc.adjustVolume(-10)
                    MsgUtil.showMsg(getString(R.string.audio_volume_toast, v))
                } else {
                    showVolumeDialog()
                }
            }
            btnVolDown.setOnLongClickListener {
                showVolumeDialog()
                true
            }
            btnVolUp.setOnClickListener {
                if (adjustSystemVolumeIfEnabled(true)) return@setOnClickListener
                val svc = AudioPlayerService.instance()
                if (svc != null) {
                    val v = svc.adjustVolume(+10)
                    MsgUtil.showMsg(getString(R.string.audio_volume_toast, v))
                } else {
                    showVolumeDialog()
                }
            }
            btnVolUp.setOnLongClickListener {
                showVolumeDialog()
                true
            }

            // 需求 #7：切模式并立即切换图标 + 弹出提示
            btnMode.setOnClickListener {
                val svc = AudioPlayerService.instance()
                if (svc != null) {
                    val next = svc.cycleMode()
                    lastRenderedMode = next
                    btnMode.setImageResource(modeIconRes(next))
                    MsgUtil.showMsg(modeLabel(next))
                }
            }

            btnLike.setOnClickListener {
                val svc = AudioPlayerService.instance() ?: return@setOnClickListener
                svc.toggleLikeCurrentTrack { _, msg ->
                    if (!isFinishing && !isDestroyed) MsgUtil.showMsg(msg)
                }
            }

            btnSleep.setOnClickListener { showSleepTimerDialog() }
            btnMore.setOnClickListener { showToolsMenu() }

            lyricPreview.setOnClickListener { pager.setCurrentItem(PAGE_LYRICS, true) }
            emptyEntry?.setOnClickListener { pager.setCurrentItem(PAGE_QUEUE, true) }
            // 双语歌词两行都能点进歌词页
            lyricTrans.setOnClickListener { pager.setCurrentItem(PAGE_LYRICS, true) }
            subtitle.setOnClickListener {
                if (latestSnapshot.track == null) pager.setCurrentItem(PAGE_QUEUE, true)
            }

            btnNest.setOnClickListener {
                if (latestSnapshot.isInNestedLayer) {
                    AudioPlayerService.dispatchExitNested()
                } else {
                    AudioPlayerService.dispatchEnterNested()
                }
            }

            // 圆屏 112° 表圈进度弧拖拽
            arcProgress?.onSeekPreview = { frac ->
                val target = (latestSnapshot.durationMs * frac).toLong()
                timeCombined?.text = "${AudioUiSpec.formatTime(target)} / ${AudioUiSpec.formatTime(latestSnapshot.durationMs)}"
            }
            arcProgress?.onSeekCommit = { frac ->
                val target = (latestSnapshot.durationMs * frac).toLong()
                AudioPlayerService.dispatchSeekTo(target)
            }
            arcProgress?.onSeekCancel = { renderSeekProgress(latestSnapshot, this) }

            // 方屏胶囊进度条拖拽
            capsuleProgress?.onSeekPreview = { frac ->
                val target = (latestSnapshot.durationMs * frac).toLong()
                timeCur?.text = AudioUiSpec.formatTime(target)
            }
            capsuleProgress?.onSeekCommit = { frac ->
                val target = (latestSnapshot.durationMs * frac).toLong()
                AudioPlayerService.dispatchSeekTo(target)
            }
            capsuleProgress?.onSeekCancel = { renderSeekProgress(latestSnapshot, this) }
        }

        private fun adaptDimensionsForWatchScreen(root: View) {
            val dm = resources.displayMetrics
            val widthDp = dm.widthPixels / dm.density
            val heightDp = dm.heightPixels / dm.density
            val minDp = min(widthDp, heightDp)
            val availTransportWidth = if (isRoundMode) minDp - 12f else widthDp - 20f
            val ts = AudioUiSpec.transportRowSizesDp(availTransportWidth)
            val playPx = (ts.playDp * dm.density).toInt()
            val skipPx = (ts.skipDp * dm.density).toInt()
            val volPx = (ts.volDp * dm.density).toInt()
            val tGapPx = (ts.gapDp * dm.density).toInt()

            fun sizeCircle(v: View, side: Int, marginH: Int) {
                val lp = (v.layoutParams as? LinearLayout.LayoutParams) ?: return
                lp.width = side
                lp.height = side
                lp.marginStart = marginH
                lp.marginEnd = marginH
                v.layoutParams = lp
            }
            sizeCircle(btnPrev, skipPx, tGapPx)
            sizeCircle(btnVolDown, volPx, tGapPx)
            sizeCircle(playContainer, playPx, tGapPx + (1f * dm.density).toInt())
            sizeCircle(btnVolUp, volPx, tGapPx)
            sizeCircle(btnNext, skipPx, tGapPx)

            val bottomButtons = listOf(btnMode, btnLike, btnSleep, btnMore)
            if (isRoundMode) {
                val subBtnPx = ((if (minDp < 210f) 26f else 30f) * dm.density).toInt()
                val gapPx = ((if (minDp < 210f) 3.5f else 4.5f) * dm.density).toInt()
                for (b in bottomButtons) {
                    sizeCircle(b, subBtnPx, gapPx)
                }
            } else {
                val coverDp = AudioUiSpec.squareCoverSizeDp(widthDp, heightDp)
                val px = (coverDp * dm.density).toInt().coerceAtMost((56f * dm.density).toInt())
                cover.layoutParams = cover.layoutParams.apply {
                    width = px
                    height = px
                }
                // 底部 4 枚圆钮：oval 背景必须 1:1 正圆，窄屏按屏宽自动缩小不溢出
                val sidePx = (AudioUiSpec.squareBottomButtonSizeDp(widthDp - 20f, count = bottomButtons.size) * dm.density).toInt()
                val gapPx = (AudioUiSpec.SQUARE_BOTTOM_BTN_GAP_DP * dm.density).toInt()
                for (b in bottomButtons) {
                    val lp = (b.layoutParams as? LinearLayout.LayoutParams) ?: continue
                    lp.width = sidePx
                    lp.height = sidePx
                    lp.weight = 0f
                    lp.marginStart = gapPx
                    lp.marginEnd = gapPx
                    b.layoutParams = lp
                }
            }
        }
    }

    // ==================== Page 0：多队列 + 虚拟合集 ====================

    private inner class QueuePageHolder(view: View) : RecyclerView.ViewHolder(view) {
        val topBar: LinearLayout = view.findViewById(R.id.audio_queue_top_bar)
        val header: TextView = view.findViewById(R.id.audio_queue_header)
        val manageBtn: TextView = view.findViewById(R.id.audio_queue_manage_btn)
        val tabsScroll: View = view.findViewById(R.id.audio_queue_tabs_scroll)
        val tabsContainer: LinearLayout = view.findViewById(R.id.audio_queue_tabs_container)
        val nestBtn: TextView = view.findViewById(R.id.audio_queue_nest_btn)
        val recycler: RotaryRecyclerView = view.findViewById(R.id.audio_queue_recycler)
        val emptyView: TextView = view.findViewById(R.id.audio_queue_empty)
        val selectBar: View = view.findViewById(R.id.audio_queue_select_bar)
        val selectExitBtn: TextView = view.findViewById(R.id.audio_queue_select_exit)
        val selectAllBtn: TextView = view.findViewById(R.id.audio_queue_select_all)
        val selectOperateBtn: TextView = view.findViewById(R.id.audio_queue_select_operate)
        val adapter = QueueListAdapter()

        var selectionMode: Boolean = false
            private set
        val selectedIndices = LinkedHashSet<Int>()
        private val dragSelectTouch: DragSelectTouch

        init {
            recycler.layoutManager = LinearLayoutManager(this@AudioPlayerActivity)
            recycler.adapter = adapter
            dragSelectTouch = DragSelectTouch(recycler) { adapter }
            dragSelectTouch.attach()

            // 顶栏点击退出听歌页（manageBtn 独立消费自身点击）
            topBar.setOnClickListener { finish() }
            if (isRoundMode) {
                val dm = resources.displayMetrics
                val widthDp = dm.widthPixels / dm.density
                val heightDp = dm.heightPixels / dm.density
                val topPad = (AudioUiSpec.roundListVerticalPaddingDp(heightDp) * 0.65f * dm.density).toInt()
                val bottomPad = (AudioUiSpec.roundListVerticalPaddingDp(heightDp) * dm.density).toInt()
                val hPad = (AudioUiSpec.roundListHorizontalPaddingDp(widthDp) * dm.density).toInt()
                view.setPadding(hPad, topPad, hPad, bottomPad)

                // 圆屏顶栏适配：标题与「管理」按键改为上下居中堆叠，避开圆屏顶部左右切角
                val headerInset = (AudioUiSpec.roundTopHeaderHorizontalInsetDp(widthDp) * dm.density).toInt()
                topBar.orientation = LinearLayout.VERTICAL
                topBar.gravity = Gravity.CENTER_HORIZONTAL
                topBar.setPadding(headerInset, 0, headerInset, 0)
                header.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                header.gravity = Gravity.CENTER
                manageBtn.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (4f * dm.density).toInt()
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                tabsContainer.gravity = Gravity.CENTER
            }
            manageBtn.setOnClickListener { openMultiQueueManagerDialog() }
            nestBtn.setOnClickListener {
                if (latestSnapshot.isInNestedLayer) {
                    AudioPlayerService.dispatchExitNested()
                } else {
                    AudioPlayerService.dispatchEnterNested()
                }
            }
            selectExitBtn.setOnClickListener { exitSelectionMode() }
            selectAllBtn.setOnClickListener { toggleSelectAll() }
            selectOperateBtn.setOnClickListener { showBatchOperateMenu() }
        }

        fun detachDragSelect() {
            dragSelectTouch.detach()
        }

        fun beginDragSelect(position: Int): Boolean = dragSelectTouch.begin(position)

        fun enterSelectionMode(initialIndex: Int = -1) {
            if (adapter.itemCount <= 0) {
                MsgUtil.showMsg(getString(R.string.audio_empty_queue))
                return
            }
            selectionMode = true
            selectedIndices.clear()
            if (initialIndex in 0 until adapter.itemCount) {
                selectedIndices.add(initialIndex)
            }
            updateSelectUi()
            adapter.notifyDataSetChanged()
            MsgUtil.showMsg(getString(R.string.audio_queue_select_hint))
        }

        fun exitSelectionMode() {
            if (!selectionMode) return
            dragSelectTouch.cancel()
            selectionMode = false
            selectedIndices.clear()
            updateSelectUi()
            adapter.notifyDataSetChanged()
        }

        fun toggleSelected(position: Int) {
            if (position !in 0 until adapter.itemCount) return
            if (!selectedIndices.remove(position)) {
                selectedIndices.add(position)
            }
            adapter.notifyItemChanged(position)
            updateSelectUi()
        }

        private fun toggleSelectAll() {
            val total = adapter.itemCount
            if (total <= 0) return
            if (selectedIndices.size >= total) {
                selectedIndices.clear()
            } else {
                selectedIndices.clear()
                for (i in 0 until total) selectedIndices.add(i)
            }
            adapter.notifyDataSetChanged()
            updateSelectUi()
        }

        private fun updateSelectUi() {
            selectBar.visibility = if (selectionMode) View.VISIBLE else View.GONE
            tabsScroll.visibility = if (selectionMode) View.GONE else View.VISIBLE
            val total = adapter.itemCount
            val count = selectedIndices.size
            selectAllBtn.text = getString(
                if (total > 0 && count >= total) R.string.btn_unselect_all else R.string.btn_select_all
            )
            selectOperateBtn.text = if (count > 0) {
                getString(R.string.audio_queue_select_operate_count, count)
            } else {
                getString(R.string.uitext_locallistactivity_023)
            }
            selectOperateBtn.alpha = if (count > 0) 1f else 0.5f
        }

        private fun showBatchOperateMenu() {
            val indices = selectedIndices.filter { it in 0 until adapter.itemCount }.sorted()
            if (indices.isEmpty()) {
                MsgUtil.showMsg(getString(R.string.audio_add_queue_empty_selection))
                return
            }
            val pickedTracks = adapter.tracksAt(indices)
            val targetId = AudioMultiQueueStore.activeQueueId()
            val ops = listOf(
                getString(R.string.audio_queue_batch_new_playlist),
                getString(R.string.audio_queue_batch_cache),
                getString(R.string.audio_queue_batch_delete)
            )
            TerminalDialog.menu(
                context = this@AudioPlayerActivity,
                title = getString(R.string.audio_queue_select_operate_count, pickedTracks.size),
                items = ops,
                danger = setOf(2)
            ) { which ->
                when (which) {
                    0 -> promptCreatePlaylistFromSelection(pickedTracks)
                    1 -> promptBatchCacheSelection(pickedTracks)
                    2 -> confirmBatchDeleteSelection(targetId, indices, pickedTracks)
                }
            }.show()
        }

        private fun promptCreatePlaylistFromSelection(tracks: List<AudioTrack>) {
            TerminalDialog.input(
                context = this@AudioPlayerActivity,
                title = getString(R.string.audio_queue_batch_new_playlist),
                hint = getString(R.string.audio_queue_name_hint),
                maxLength = 20,
                confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
                onConfirm = { name ->
                    val result = AudioMultiQueueStore.createQueue(name, initialTracks = tracks)
                    if (AudioQueuePickerHelper.showWriteResult(this@AudioPlayerActivity, result, created = true) != null) {
                        exitSelectionMode()
                        refreshTabs()
                    }
                }
            ).show()
        }

        private fun promptBatchCacheSelection(tracks: List<AudioTrack>) {
            val onlineTracks = tracks.filter { it.videoDownloadAid != null }
            if (onlineTracks.isEmpty()) {
                MsgUtil.showMsg(getString(if (tracks.all { it.isLocal }) R.string.audio_queue_batch_cache_all_local
                    else R.string.audio_queue_batch_cache_no_video))
                return
            }
            if (FileUtil.resolveVideoDownloadDir(this@AudioPlayerActivity) == null) {
                MsgUtil.showMsg(getString(R.string.fav_port_download_dir_failed))
                return
            }
            TerminalDialog.actionList(
                context = this@AudioPlayerActivity,
                title = getString(R.string.audio_queue_batch_cache_folder_title),
                message = getString(R.string.audio_queue_batch_cache_folder_msg, onlineTracks.size),
                items = listOf(
                    getString(R.string.audio_queue_batch_cache_with_folder),
                    getString(R.string.audio_queue_batch_cache_no_folder),
                    getString(R.string.audio_queue_batch_cache_to_existing_folder)
                )
            ) { which ->
                when (which) {
                    0 -> TerminalDialog.input(
                        context = this@AudioPlayerActivity,
                        title = getString(R.string.audio_queue_batch_cache_with_folder),
                        hint = getString(R.string.audio_queue_batch_cache_folder_hint),
                        maxLength = 30,
                        confirmText = getString(R.string.uitext_favoritevideolistactivity_016),
                        onConfirm = { rawName ->
                            val name = rawName.trim()
                            if (!FolderManager.isValidFolderName(name)) {
                                MsgUtil.showMsg(getString(R.string.audio_queue_batch_cache_folder_invalid))
                            } else {
                                exitSelectionMode()
                                runBatchAudioCache(onlineTracks, name)
                            }
                        }
                    ).show()
                    1 -> {
                        exitSelectionMode()
                        runBatchAudioCache(onlineTracks, null)
                    }
                    else -> promptPickExistingFolder(onlineTracks)
                }
            }.show()
        }

        /** 选一个已有的本地缓存文件夹，把这批曲目直接归进去（不新建文件夹）。 */
        private fun promptPickExistingFolder(tracks: List<AudioTrack>) {
            CenterThreadPool.run {
                val folders = FolderManager.getAllFolders()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (folders.isEmpty()) {
                        MsgUtil.showMsg(getString(R.string.audio_queue_batch_cache_no_folders))
                        return@runOnUiThread
                    }
                    TerminalDialog.menu(
                        context = this@AudioPlayerActivity,
                        title = getString(R.string.audio_queue_batch_cache_pick_folder_title),
                        items = folders.map {
                            getString(R.string.audio_queue_batch_cache_folder_item, it.name, it.getVideoCount())
                        }
                    ) { which ->
                        val target = folders.getOrNull(which) ?: return@menu
                        exitSelectionMode()
                        runBatchAudioCache(tracks, target.name)
                    }.show()
                }
            }
        }

        private fun runBatchAudioCache(tracks: List<AudioTrack>, folderName: String?) {
            MsgUtil.showMsg(getString(R.string.audio_queue_batch_cache_starting, tracks.size))
            CenterThreadPool.run {
                var queued = 0
                var cached = 0
                var failed = 0
                var folderTouched = false
                if (!folderName.isNullOrEmpty() && FolderManager.getAllFolders().none { it.name == folderName }) {
                    FolderManager.createFolder(folderName)
                    folderTouched = true
                }
                for (t in tracks) {
                    try {
                        val aid = t.videoDownloadAid ?: continue
                        val info = VideoInfoApi.getVideoInfo(aid)
                        if (info == null) {
                            failed++
                            continue
                        }
                        val pageIdx = info.cids.indexOfFirst { it == t.cid }.coerceAtLeast(0)
                        val pageDir = DownloadPathResolver.resolve(info, pageIdx)
                        if (!folderName.isNullOrEmpty()) {
                            val entry = if (info.cids.size == 1) pageDir else pageDir.parentFile!!
                            FolderManager.ensureFolderAndAdd(entry.name, folderName)
                            folderTouched = true
                        }
                        if (FileUtil.isVideoCached(pageDir)) {
                            cached++
                            continue
                        }
                        val pd = info.toPlayerData(pageIdx)
                        PlayerApi.getVideo(pd, true)
                        PlayerApi.getVideoDash(pd)
                        val audioUrl = pd.audioUrl
                        val qn = pd.qnValueList?.firstOrNull() ?: 16
                        if (audioUrl.isNullOrEmpty()) {
                            failed++
                            continue
                        }
                        PlayerApi.startDownloadingSelectedAudio(info, pageIdx, qn, pd)
                        queued++
                    } catch (_: Throwable) {
                        failed++
                    }
                }
                if (folderTouched) CacheChangeSignal.markChanged()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val msg = if (!folderName.isNullOrEmpty()) {
                        getString(R.string.audio_queue_batch_cache_summary_folder, queued, folderName, cached, failed)
                    } else {
                        getString(R.string.audio_queue_batch_cache_summary, queued, cached, failed)
                    }
                    MsgUtil.showMsg(msg)
                }
            }
        }

        private fun confirmBatchDeleteSelection(targetId: String, indices: List<Int>, picked: List<AudioTrack>) {
            TerminalDialog.confirm(
                context = this@AudioPlayerActivity,
                title = getString(R.string.audio_queue_batch_delete),
                message = getString(R.string.audio_queue_batch_delete_confirm, indices.size),
                confirmText = getString(R.string.audio_queue_batch_delete)
            ) {
                val svc = AudioPlayerService.instance()
                val slot = AudioMultiQueueStore.getActiveQueue()
                val displayed = AudioPlayerService.activeTree?.currentLayerTracks ?: slot.tracks
                // 确认框显示期间可能自动切层或换队列，不能用旧下标删新曲目。
                val currentKeys = indices.map { displayed.getOrNull(it)?.stableKey() }
                val removed = if (slot.id != targetId || currentKeys != picked.map { it.stableKey() }) {
                    0
                } else if (svc != null) {
                    svc.removeQueueItems(indices.toSet())
                } else {
                    val selected = indices.toSet()
                    val remaining = slot.tracks.filterIndexed { i, _ -> i !in selected }
                    val saved = AudioMultiQueueStore.saveQueue(
                        slot.copy(
                            tracks = remaining,
                            currentIndex = if (remaining.isEmpty()) 0 else slot.currentIndex.coerceIn(0, remaining.lastIndex)
                        )
                    )
                    bind(latestSnapshot)
                    if (saved) slot.tracks.size - remaining.size else 0
                }
                exitSelectionMode()
                MsgUtil.showMsg(if (removed > 0) getString(R.string.audio_queue_batch_deleted, removed)
                    else getString(R.string.audio_queue_update_failed))
            }.show()
        }

        fun refreshTabs() {
            val queues = AudioMultiQueueStore.listQueues()
            val activeId = AudioMultiQueueStore.activeQueueId()
            val density = resources.displayMetrics.density
            // 文字与叠层底色随亮暗模式（暗色压深底 / 亮色压浅底，见 res/values{,-notnight}/colors_audio_overlay.xml）
            val tabActiveText = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_on_accent)
            val tabIdleText = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_secondary)
            val tabAddText = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_primary)
            tabsContainer.removeAllViews()
            for (slot in queues) {
                val selected = slot.id == activeId
                val chip = TextView(this@AudioPlayerActivity).apply {
                    text = "${slot.name}(${slot.tracks.size})"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setTextColor(if (selected) tabActiveText else tabIdleText)
                    setBackgroundResource(if (selected) R.drawable.bg_audio_queue_tab_active else R.drawable.bg_audio_queue_tab_idle)
                    val ph = (9f * density).toInt()
                    val pv = (4f * density).toInt()
                    setPadding(ph, pv, ph, pv)
                    maxLines = 1
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = (5f * density).toInt()
                    }
                    setOnClickListener {
                        if (slot.id != activeId) switchToQueueSlot(slot)
                    }
                    setOnLongClickListener {
                        openQueueSlotMenu(slot)
                        true
                    }
                }
                tabsContainer.addView(chip)
            }
            // 末尾加一枚快捷「+」胶囊，随时新建队列
            val addChip = TextView(this@AudioPlayerActivity).apply {
                text = "+"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(tabAddText)
                setBackgroundResource(R.drawable.bg_audio_queue_tab_idle)
                val ph = (9f * density).toInt()
                val pv = (3.5f * density).toInt()
                setPadding(ph, pv, ph, pv)
                setOnClickListener { promptCreateQueue() }
            }
            tabsContainer.addView(addChip)
        }

        fun bind(snap: AudioPlaybackSnapshot) {
            refreshTabs()
            val tree = AudioPlayerService.activeTree
            val stored = if (tree == null) AudioMultiQueueStore.getActiveQueue() else null
            val displayTracks = tree?.currentLayerTracks ?: stored?.tracks.orEmpty()
            val title = stored?.name ?: snap.layerTitle.ifEmpty {
                snap.queueName.ifEmpty { getString(R.string.audio_queue_title) }
            }
            header.text = "$title (${displayTracks.size})"

            val cur = snap.track
            when {
                snap.isInNestedLayer -> {
                    nestBtn.visibility = View.VISIBLE
                    nestBtn.text = getString(R.string.audio_exit_nested_bar, snap.sourceTitle)
                }
                cur != null && cur.enterableKind != AudioTrack.ENTERABLE_NONE && cur.enterableLabel.isNotEmpty() -> {
                    nestBtn.visibility = View.VISIBLE
                    nestBtn.text = cur.enterableLabel
                }
                else -> nestBtn.visibility = View.GONE
            }

            if (displayTracks.isEmpty()) {
                recycler.visibility = View.GONE
                emptyView.visibility = View.VISIBLE
                if (selectionMode) exitSelectionMode()
            } else {
                recycler.visibility = View.VISIBLE
                emptyView.visibility = View.GONE
            }
            adapter.submit(displayTracks, stored?.currentIndex ?: snap.currentIndex)
            if (selectionMode) {
                selectedIndices.retainAll((0 until displayTracks.size).toSet())
                updateSelectUi()
            }
        }

        fun updateActiveRow(index: Int) {
            adapter.setActiveIndex(index)
        }
    }

    private inner class QueueListAdapter : RecyclerView.Adapter<QueueListAdapter.RowHolder>(), DragSelectTarget {
        private var items: List<AudioTrack> = emptyList()
        private var activeIdx: Int = -1

        // 行内文字与序号色按亮暗模式取值（适配器随笔页面重建，切模式后自然重取）
        private val indexAccent = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_index_accent)
        private val rowTextPrimary = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_primary)
        private val rowTextSecondary = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_secondary)
        private val rowTextPlaying = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_playing)
        private val rowTextTertiary = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_tertiary)
        private val rowTextQuiet = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_quiet)

        fun submit(newItems: List<AudioTrack>, activeIndex: Int) {
            items = newItems
            activeIdx = activeIndex
            notifyDataSetChanged()
        }

        fun tracksAt(indices: List<Int>): List<AudioTrack> = indices.mapNotNull { items.getOrNull(it) }

        fun setActiveIndex(index: Int) {
            if (activeIdx == index) return
            val old = activeIdx
            activeIdx = index
            if (old in items.indices) notifyItemChanged(old)
            if (activeIdx in items.indices) notifyItemChanged(activeIdx)
        }

        override fun dragSelectAt(position: Int, anchor: Boolean): Boolean {
            val qh = queueHolder ?: return false
            if (!qh.selectionMode || position !in items.indices) return false
            if (anchor && position in qh.selectedIndices) return true
            qh.toggleSelected(position)
            return true
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_audio_queue, parent, false)
            return RowHolder(v)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val item = items[position]
            val qh = queueHolder
            val inSelect = qh?.selectionMode == true
            val checked = inSelect && position in qh!!.selectedIndices
            val playing = position == activeIdx

            if (inSelect) {
                holder.index.text = if (checked) "✓" else "○"
                holder.index.setTextColor(if (checked) indexAccent else rowTextQuiet)
                holder.title.text = item.title
                holder.title.setTextColor(if (checked) rowTextPrimary else rowTextSecondary)
                holder.itemView.setBackgroundResource(if (checked) R.drawable.bg_audio_row_highlight else R.drawable.bg_audio_pill)
            } else {
                holder.index.text = if (playing) "▶" else "${position + 1}"
                holder.index.setTextColor(if (playing) indexAccent else rowTextTertiary)
                holder.title.text = item.title
                holder.title.setTextColor(if (playing) rowTextPrimary else rowTextPlaying)
                holder.itemView.setBackgroundResource(if (playing) R.drawable.bg_audio_row_highlight else R.drawable.bg_audio_pill)
            }

            holder.sub.text = buildString {
                if (item.artist.isNotEmpty()) append(item.artist)
                if (item.durationSec > 0) {
                    if (isNotEmpty()) append(" · ")
                    append(AudioUiSpec.formatTime(item.durationSec * 1000L))
                }
                if (item.enterableKind != AudioTrack.ENTERABLE_NONE) {
                    if (isNotEmpty()) append(" · ")
                    append(getString(R.string.audio_tag_has_sub))
                }
            }

            holder.itemView.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                if (qh?.selectionMode == true) {
                    qh.toggleSelected(pos)
                    return@setOnClickListener
                }
                val svc = AudioPlayerService.instance()
                if (svc != null && AudioPlayerService.activeTree != null) {
                    AudioPlayerService.dispatchJumpTo(pos)
                } else {
                    val slot = AudioMultiQueueStore.getActiveQueue()
                    AudioPlayerService.startQueue(
                        context = this@AudioPlayerActivity,
                        tracks = items,
                        startIndex = pos,
                        source = slot.source,
                        tryResume = false,
                        initialMode = slot.mode,
                        openPlayerUi = false,
                        queueId = slot.id,
                        queueName = slot.name
                    )
                }
                pager.setCurrentItem(PAGE_MAIN, true)
            }
            holder.itemView.setOnLongClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnLongClickListener true
                if (qh?.selectionMode == true) {
                    // 多选态长按起手滑动连续选中（接入公共 DragSelectTouch）
                    if (!qh.beginDragSelect(pos)) qh.toggleSelected(pos)
                    true
                } else {
                    showQueueItemMenu(pos, items[pos])
                    true
                }
            }
        }

        private fun showQueueItemMenu(position: Int, track: AudioTrack) {
            val ops = listOf(
                getString(R.string.audio_queue_play_next),
                getString(R.string.audio_queue_action_multi_select),
                getString(R.string.audio_queue_remove)
            )
            TerminalDialog.menu(
                context = this@AudioPlayerActivity,
                title = track.title,
                items = ops,
                danger = setOf(2)
            ) { which ->
                when (which) {
                    0 -> {
                        AudioPlayerService.dispatchEnqueueNext(track)
                        MsgUtil.showMsg(getString(R.string.audio_queue_enqueued_next))
                    }
                    1 -> queueHolder?.enterSelectionMode(initialIndex = position)
                    2 -> AudioPlayerService.dispatchRemoveAt(position)
                }
            }.show()
        }

        inner class RowHolder(v: View) : RecyclerView.ViewHolder(v) {
            val index: TextView = v.findViewById(R.id.item_audio_index)
            val title: TextView = v.findViewById(R.id.item_audio_title)
            val sub: TextView = v.findViewById(R.id.item_audio_sub)
        }
    }

    // ==================== Page 2：同步歌词 + 可选歌词源入口 + 延迟调节 ====================

    private inner class LyricPageHolder(view: View) : RecyclerView.ViewHolder(view) {
        val topBar: LinearLayout = view.findViewById(R.id.audio_lyric_top_bar)
        val sourceLabel: TextView = view.findViewById(R.id.audio_lyric_source)
        val manualBtn: TextView = view.findViewById(R.id.audio_lyric_manual_btn)
        val delayMinus: TextView = view.findViewById(R.id.audio_lyric_delay_minus)
        val delayValue: TextView = view.findViewById(R.id.audio_lyric_delay_value)
        val delayPlus: TextView = view.findViewById(R.id.audio_lyric_delay_plus)
        val recycler: RotaryRecyclerView = view.findViewById(R.id.audio_lyric_recycler)
        val emptyBox: View = view.findViewById(R.id.audio_lyric_empty_box)
        val emptyText: TextView = view.findViewById(R.id.audio_lyric_empty_text)
        val emptySearchBtn: TextView = view.findViewById(R.id.audio_lyric_empty_search)
        val adapter = LyricListAdapter()

        // 手动翻看歌词期间暂停自动跟行；停止操作 2 秒后自动恢复跟随当前句
        private var manualScrolling = false
        val followLayout = LyricFollowLayoutManager(this@AudioPlayerActivity) { position ->
            !manualScrolling && lyricHolder === this && pager.currentItem == PAGE_LYRICS &&
                position == lastActiveLyricIndex
        }
        private val followResume = Runnable {
            if (!manualScrolling) return@Runnable
            manualScrolling = false
            // 这段时间可能已跑过好几句，强制把当前句追回中线
            updateActiveLyricLine(latestSnapshot.positionMs, latestSnapshot.lyricOffsetMs, force = true)
        }
        private val followScrollListener = object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                when (newState) {
                    RecyclerView.SCROLL_STATE_DRAGGING,
                    RecyclerView.SCROLL_STATE_SETTLING -> manualScrolling = true
                    RecyclerView.SCROLL_STATE_IDLE -> scheduleFollowResume()
                }
            }

            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                // 转表冠滚动不会走触摸事件，按滚动增量判定为手动翻看
                if (dy != 0) scheduleFollowResume()
            }
        }

        /** 当前是否处在自动跟随当前句的状态（玩家手动翻看时为 false） */
        fun isFollowingActiveLine(): Boolean = !manualScrolling

        /** 重置恢复计时器：滑动/松手过程中反复调用，松手满 2 秒才会真正恢复 */
        fun scheduleFollowResume() {
            if (!manualScrolling) return
            recycler.removeCallbacks(followResume)
            recycler.postDelayed(followResume, FOLLOW_RESUME_DELAY_MS)
        }

        /** 页面销毁前撤掉挂起的恢复任务，避免回调打死 activity */
        fun releaseFollow() {
            recycler.removeCallbacks(followResume)
        }

        /** 换歌/换词后回到自动跟随（新歌词不该继承上一首的手动翻看状态） */
        fun resetFollow() {
            manualScrolling = false
            recycler.removeCallbacks(followResume)
        }

        init {
            recycler.layoutManager = followLayout
            recycler.adapter = adapter
            recycler.addOnScrollListener(followScrollListener)
            // 手指一按下就停跟，别等它真的滚起来（否则第一帧仍会被拉回中线）
            recycler.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
                override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            manualScrolling = true
                            recycler.removeCallbacks(followResume)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> scheduleFollowResume()
                    }
                    return false
                }
            })
            // 顶栏点击退出听歌页（manualBtn 独立消费自身点击）
            topBar.setOnClickListener { finish() }
            if (isRoundMode) {
                val dm = resources.displayMetrics
                val widthDp = dm.widthPixels / dm.density
                val heightDp = dm.heightPixels / dm.density
                val topPad = (AudioUiSpec.roundListVerticalPaddingDp(heightDp) * 0.65f * dm.density).toInt()
                val bottomPad = (AudioUiSpec.roundListVerticalPaddingDp(heightDp) * dm.density).toInt()
                val hPad = (AudioUiSpec.roundListHorizontalPaddingDp(widthDp) * dm.density).toInt()
                view.setPadding(hPad, topPad, hPad, bottomPad)

                // 圆屏顶栏适配：来源文字与可选歌词源入口按钮改为上下居中堆叠，避开圆屏顶部左右切角
                val headerInset = (AudioUiSpec.roundTopHeaderHorizontalInsetDp(widthDp) * dm.density).toInt()
                topBar.orientation = LinearLayout.VERTICAL
                topBar.gravity = Gravity.CENTER_HORIZONTAL
                topBar.setPadding(headerInset, 0, headerInset, 0)
                sourceLabel.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                sourceLabel.gravity = Gravity.CENTER
                manualBtn.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (4f * dm.density).toInt()
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
            // 手动选词入口：文案和是否出现都由私有侧决定，公开构建里两个按钮都不显示
            val compactLabel = OptionalFeatures.audioLyricsManualEntryLabel(this@AudioPlayerActivity, true)
            manualBtn.text = compactLabel.orEmpty()
            manualBtn.visibility = if (compactLabel != null) View.VISIBLE else View.GONE
            if (compactLabel != null) manualBtn.setOnClickListener { openOptionalLyricSearch() }
            val emptyLabel = OptionalFeatures.audioLyricsManualEntryLabel(this@AudioPlayerActivity, false)
            emptySearchBtn.text = emptyLabel.orEmpty()
            emptySearchBtn.visibility = if (emptyLabel != null) View.VISIBLE else View.GONE
            if (emptyLabel != null) emptySearchBtn.setOnClickListener { openOptionalLyricSearch() }

            delayMinus.setOnClickListener {
                AudioPlayerService.dispatchShiftLyricOffset(-500L)
            }
            delayPlus.setOnClickListener {
                AudioPlayerService.dispatchShiftLyricOffset(+500L)
            }
            delayValue.setOnClickListener { openLyricDelayDialog() }
        }

        fun updateDelayDisplay(offsetMs: Long) {
            delayValue.text = getString(
                R.string.audio_lyric_delay_chip,
                AudioLyricDelayCodec.formatOffsetSeconds(offsetMs)
            )
        }
    }

    private inner class LyricListAdapter : RecyclerView.Adapter<LyricListAdapter.LineHolder>() {
        private var lines: List<LyricLine> = emptyList()
        private var activeIdx: Int = -1

        private val lineTextPrimary = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_primary)
        private val lineTextPlaying = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_playing)
        private val lineTextQuiet = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_quiet)
        private val lineTextFaint = ContextCompat.getColor(this@AudioPlayerActivity, R.color.audio_text_faint)

        fun submit(newLines: List<LyricLine>) {
            lines = newLines
            activeIdx = -1
            notifyDataSetChanged()
        }

        fun setActiveIndex(idx: Int) {
            if (activeIdx == idx) return
            val old = activeIdx
            activeIdx = idx
            if (old in lines.indices) notifyItemChanged(old)
            if (activeIdx in lines.indices) notifyItemChanged(activeIdx)
        }

        override fun getItemCount(): Int = lines.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LineHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_audio_lyric, parent, false)
            return LineHolder(v)
        }

        override fun onBindViewHolder(holder: LineHolder, position: Int) {
            val line = lines[position]
            val active = position == activeIdx
            holder.main.text = line.text
            holder.main.setTextColor(if (active) lineTextPrimary else lineTextQuiet)
            holder.main.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (active) 14f else 11.5f)
            if (line.translation.isNotEmpty()) {
                holder.trans.visibility = View.VISIBLE
                holder.trans.text = line.translation
                holder.trans.setTextColor(if (active) lineTextPlaying else lineTextFaint)
            } else {
                holder.trans.visibility = View.GONE
            }
            // 点词跳转同步计入当前延迟偏移，保证所点即所唱
            holder.itemView.setOnClickListener {
                val targetMs = (line.startMs + latestSnapshot.lyricOffsetMs).coerceAtLeast(0L)
                AudioPlayerService.dispatchSeekTo(targetMs)
            }
        }

        inner class LineHolder(v: View) : RecyclerView.ViewHolder(v) {
            val main: TextView = v.findViewById(R.id.item_lyric_main)
            val trans: TextView = v.findViewById(R.id.item_lyric_trans)
        }
    }

    companion object {
        private const val PAGE_QUEUE = 0
        private const val PAGE_MAIN = 1
        private const val PAGE_LYRICS = 2

        /** 手动翻看歌词后，停止操作多久恢复自动跟随（毫秒） */
        private const val FOLLOW_RESUME_DELAY_MS = 2_000L
    }
}
