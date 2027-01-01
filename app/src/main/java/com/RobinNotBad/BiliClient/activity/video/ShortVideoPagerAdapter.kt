package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.StringRes
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.api.DanmakuApi
import com.RobinNotBad.BiliClient.ui.shortvideo.ShortVideoDoubleTapPolicy
import com.RobinNotBad.BiliClient.ui.shortvideo.ShortVideoNewUi
import com.RobinNotBad.BiliClient.model.ShortVideoItem
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DanmakuFileFetcher
import com.RobinNotBad.BiliClient.util.DisguiseGesture
import com.RobinNotBad.BiliClient.util.DisguisePrefs
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy
import com.RobinNotBad.BiliClient.player.FeedMediaRelay
import com.RobinNotBad.BiliClient.player.DanmakuLoadPolicy
import com.RobinNotBad.BiliClient.player.DanmakuManager
import com.RobinNotBad.BiliClient.player.IjkNativeLibs
import com.RobinNotBad.BiliClient.player.IjkOption
import com.RobinNotBad.BiliClient.player.IjkPlayerBridge
import com.RobinNotBad.BiliClient.player.ShortVideoCodecFallbackPolicy
import com.RobinNotBad.BiliClient.player.ShortVideoStartupRecovery
import com.RobinNotBad.BiliClient.player.acceptShortVideoNativeFailure
import com.RobinNotBad.BiliClient.player.shortVideoMediaCandidates
import com.RobinNotBad.BiliClient.player.submitNativePrepare
import com.RobinNotBad.BiliClient.player.PlayerState
import com.RobinNotBad.BiliClient.player.PlayerUiSwitch
import com.RobinNotBad.BiliClient.player.PlaybackVolumeMode
import com.RobinNotBad.BiliClient.player.PlayerVolumePolicy
import com.RobinNotBad.BiliClient.player.PlayerVolumeStore
import com.RobinNotBad.BiliClient.player.ShortVideoDanmakuPolicy
import com.RobinNotBad.BiliClient.player.ShortVideoSurfaceAction
import com.RobinNotBad.BiliClient.player.ShortVideoSurfaceRebindPolicy
import com.RobinNotBad.BiliClient.player.SilentPlayPolicy
import com.RobinNotBad.BiliClient.player.TextureFilterPolicy
import com.bumptech.glide.Glide
import master.flame.danmaku.ui.widget.DanmakuView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.danmaku.ijk.media.player.IjkMediaPlayer

class ShortVideoPagerAdapter(
    private val activity: ShortVideoPlayerActivity,
    private val feedSource: ShortVideoFeedSource,
    private val audioManager: AudioManager
) : androidx.recyclerview.widget.RecyclerView.Adapter<ShortVideoPagerAdapter.PageHolder>() {

    private val holders = mutableMapOf<Int, PageHolder>()
    private var activeHolder: PageHolder? = null

    var lastVisiblePosition = -1

    /** 首帧回调：信息流据此收加载层，不依赖列表回调是否准时到达。 */
    var onFirstFrame: (() -> Unit)? = null

    /** 真正出帧（渲染起点）后回调，带当前页下标：信息流据此把下一条取流推迟到起播之后。 */
    var onPlaybackFirstFrame: ((Int) -> Unit)? = null

    // 「只看 TA」续播：换 adapter 会重建播放器，进入时记下旧播放器的毫秒进度，
    // 对应页 onPrepared 后一次性 seek 回去（消费即清，不影响后续正常播放）
    private var initialSeekPosition = -1
    private var initialSeekMs = 0L

    fun requestInitialSeek(position: Int, ms: Long) {
        initialSeekPosition = position
        initialSeekMs = ms
    }

    private fun consumeInitialSeek(position: Int): Long {
        if (position != initialSeekPosition || initialSeekMs <= 0) return 0L
        val ms = initialSeekMs
        initialSeekPosition = -1
        initialSeekMs = 0L
        return ms
    }

    /** 当前活跃页的播放进度（毫秒）；进入「只看 TA」续播时读取。 */
    fun currentPositionMs(): Long = activeHolder?.positionMs() ?: 0L

    fun closeCurrentPanel(): Boolean = holders[lastVisiblePosition]?.newUi?.closePanel() == true

    /** 当前活跃页的新版 UI；老布局返回 null，表冠换条据此不生效。 */
    fun activeNewUi(): ShortVideoNewUi? = holders[lastVisiblePosition]?.newUi

    /** 设置页改完「纹理线性过滤」返回本页时重放当前页的画面变换（4.x 最近邻偏置即时生效）。 */
    fun refreshTextureFilter() {
        holders[lastVisiblePosition]?.refreshTransform()
    }

    override fun getItemCount(): Int = feedSource.getItemCount()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        // 与普通播放器同一个判据：总闸关着就恒用老布局（老布局里没有 shortNewControls，
        // createNewUi() 因此始终返回 null，下面整条老链路原样跑）。
        val view = LayoutInflater.from(parent.context)
            .inflate(
                if (PlayerUiSwitch.isNewUiEnabled()) R.layout.fragment_short_video_page_new else R.layout.fragment_short_video_page,
                parent, false
            )
        return PageHolder(view, audioManager, activity)
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        val item = feedSource.getItem(position) ?: return
        holder.boundPosition = position
        holder.bind(item, position)
        holders[position] = holder
        // 顶栏在分页 item 里（不在 Activity 的视图树上），BaseActivity 那边装不到。
        // 每次绑定时重算一次：用户可能在设置里把开关关掉了，已装上的触摸层不会自己消失。
        if (!holder.isNewUi()) holder.syncDisguiseGesture()
    }

    override fun onViewRecycled(holder: PageHolder) {
        super.onViewRecycled(holder)
        // 回收时必须摘掉 map 里的条目，否则 holder 被复用到新 position 后，
        // 旧 position 的 key 仍指向它，pausePlayer(旧pos) 会暂停错对象
        val pos = holder.boundPosition
        if (pos != androidx.recyclerview.widget.RecyclerView.NO_POSITION && holders[pos] === holder) {
            holders.remove(pos)
        }
        holder.boundPosition = androidx.recyclerview.widget.RecyclerView.NO_POSITION
        // 被回收的若正好是当前活跃页，同步清掉，避免 activeHolder 悬空指向已释放的播放器
        if (activeHolder === holder) activeHolder = null
        holder.releasePlayer()
    }

    fun setupPlayerAtPosition(position: Int) {
        val holder = holders[position] ?: return
        // 先停掉旧的活跃页，避免拖动过程中新旧两页同时 isActive 而各自自动播放
        activeHolder?.let { if (it !== holder) it.setActive(false) }
        activeHolder = holder
        holder.setActive(true)
        holder.setupPlayer()
    }

    fun playAtPosition(position: Int) {
        val holder = holders[position] ?: return
        // 先停掉之前的活跃页面
        activeHolder?.let { if (it != holder) it.setActive(false) }
        activeHolder = holder
        holder.setActive(true)
        holder.play()
    }

    fun pausePlayer(position: Int) {
        holders[position]?.let {
            it.setActive(false)
            it.pause()
        }
    }

    fun pauseCurrent() {
        activeHolder?.pause()
    }

    fun resumeCurrent() {
        activeHolder?.resume()
    }

    fun isCurrentPlaying(): Boolean {
        return activeHolder?.isPlaying() == true
    }

    // 原生缓冲中 isPlaying 可能为假，但切回前台仍应续播。
    fun wantsPlayback(): Boolean = activeHolder?.wantsPlayback() == true

    fun releaseAll() {
        holders.values.forEach { it.releasePlayer() }
        holders.clear()
        // 释放后不能继续指向已释放的 holder，否则 releaseAll 之后
        // pauseCurrent/resumeCurrent/isCurrentPlaying 会操作到已释放的播放器
        activeHolder = null
        lastVisiblePosition = -1
    }

    /**
     * 可用区域尺寸变了（旋转 / 界面边距 / 圆屏留白）：让各页按新尺寸重摆画面。
     *
     * 原先这个方法没有任何调用方，转屏后画面会停在旧尺寸；现在由
     * `ShortVideoPlayerActivity.onConfigurationChanged` → `ShortVideoFeedFragment`
     * 转过来。尺寸本身从 `playerBridge.state` 现取，不需要参数。
     */
    fun notifyScreenSizeChanged() {
        holders.values.forEach { it.updateVideoSize() }
    }

    // itemView.setOnTouchListener 改为在 init 里只设置一次，抑制注解随之上移到类上
    @Suppress("ClickableViewAccessibility")
    inner class PageHolder(
        itemView: View,
        // 反馈 #191：开关打开时音量键改调系统媒体音量，这个 AudioManager 又要用上了。
        private val audioManager: AudioManager,
        private val activity: ShortVideoPlayerActivity
    ) : androidx.recyclerview.widget.RecyclerView.ViewHolder(itemView) {

        private val videoContainer: FrameLayout = itemView.findViewById(R.id.videoContainer)
        private val bufferingIndicator: ProgressBar = itemView.findViewById(R.id.bufferingIndicator)

        // 上一次应用到 bufferingIndicator 的可见性；状态收集每 250ms 触发一次，
        // 记下来才能只在目标值变化时才动 View，省掉多余的 setVisibility 与布局失效
        private var lastBufferingVisible = false

        private val coverImage: ImageView = itemView.findViewById(R.id.coverImage)
        private val playIcon: ImageView = itemView.findViewById(R.id.playIcon)
        private val top: View = itemView.findViewById(R.id.top)
        private val textTitle: TextView = itemView.findViewById(R.id.text_title)
        // 下面这 8 个控件**只有老版布局**有；新版布局（fragment_short_video_page_new）
        // 用 shortNew* 那一套 id，取不到。写成非空类型会在 inflate 时直接抛
        // `findViewById(...) must not be null`（用户反馈「短视频播放器依旧报错」）。
        // 一律改成可空，调用点都在 newUi == null 分支里，安全调用即可。
        private val bottomControl: View? = itemView.findViewById(R.id.bottom_control)
        private val videoProgress: SeekBar? = itemView.findViewById(R.id.videoprogress)
        private val textProgress: TextView? = itemView.findViewById(R.id.text_progress)
        private val buttonVideo: ImageButton? = itemView.findViewById(R.id.button_video)
        private val buttonSoundCut: ImageButton? = itemView.findViewById(R.id.button_sound_cut)
        private val buttonSoundAdd: ImageButton? = itemView.findViewById(R.id.button_sound_add)
        private val buttonSpeed: TextView? = itemView.findViewById(R.id.button_speed)
        private val buttonDanmaku: ImageButton? = itemView.findViewById(R.id.button_danmaku)
        private val showSound: TextView? = itemView.findViewById(R.id.showsound)
        private val speedBoostHint: TextView? = itemView.findViewById(R.id.text_speed_boost)
        internal var newUi: ShortVideoNewUi? = null

        // 圆屏适配前的原始 padding：圆屏下要在布局原有留白基础上再收进来，
        // 关掉开关时按这份快照还原（[applyRoundInsets] 可重复调用）
        private val baseTopPadding =
            intArrayOf(top.paddingLeft, top.paddingTop, top.paddingRight, top.paddingBottom)
        private val baseProgressPadding = intArrayOf(
            videoProgress?.paddingLeft ?: 0, videoProgress?.paddingTop ?: 0,
            videoProgress?.paddingRight ?: 0, videoProgress?.paddingBottom ?: 0
        )
        private val baseProgressTextPadding = intArrayOf(
            textProgress?.paddingLeft ?: 0, textProgress?.paddingTop ?: 0,
            textProgress?.paddingRight ?: 0, textProgress?.paddingBottom ?: 0
        )

        private val feedRelay = FeedMediaRelay()
        private val startupRecovery = ShortVideoStartupRecovery()
        private var sourceLoading = false
        private var sourceRefreshPending = false
        private var startFailed = false
        private var renderedFrame = false
        private var attemptedUrls: List<String> = emptyList()
        private var boundItem: ShortVideoItem? = null
        private val playerBridge = IjkPlayerBridge(onError = { what, _ ->
            // The native callback belongs to the player identity checked by IjkPlayerBridge.
            val failedGeneration = feedRelay.generation
            mainHandler.post {
                if (!acceptShortVideoNativeFailure(
                        failedGeneration, feedRelay.generation, sourceLoading, currentItem != null
                    )) return@post
                val item = currentItem!!
                val beforeFrame = !renderedFrame
                val canFallbackSoftware = ShortVideoCodecFallbackPolicy.shouldFallback(
                    codecFallbackTried, userPrefersHardware(), what
                )
                val failed = attemptedUrls
                dropPlaybackForRetry()
                if (isActive && beforeFrame && canFallbackSoftware) {
                    // Keep the established one-time automatic software fallback. The same exact
                    // same-file candidates can be retried under a different decoder.
                    codecFallbackTried = true
                    initPlayer(item, failed)
                    MsgUtil.showMsg(UiText.of(activity.getString(R.string.msg_codec_fallback_software)))
                } else if (isActive && startupRecovery.shouldRefresh(beforeFrame, failed)) {
                    // Only one fresh request before first frame. A server echo of the failed URLs
                    // does not get opened again. After any real frame, never restart automatically
                    // just because the network errors out during playback.
                    refreshPlaybackSource(item)
                } else {
                    showRetryableFailure()
                }
            }
        })
        private val playerScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        private var stateJob: Job? = null
        private var playerReady = false
        /** 弱网停滞看门狗：IJK 在半死连接下既不 onError 也不 onCompletion，必须靠位置推进判定。 */
        private var prepareWatchdogJob: Job? = null
        private val watchdog = ShortVideoWatchdog()
        private var stallJob: Job? = null
        private var paused = false
        /**
         * 反馈 #454：当前这条视频是否已经因硬解起播失败回退过一次软解。
         *
         * 只在内存里记，不写 SettingsKeys.PLAYER_CODEC 存档（用户选的档位要留着他自己改回去）；
         * 换到另一条视频时在 bind() 里重置，新视频仍先按用户的解码设置起播。
         */
        private var codecFallbackTried = false
        private var textureView: TextureView? = null

        /**
         * 用户在设置里选的解码方式，口径与长视频一致（PlayerActivity.hardwareDecodeEnabled()）：
         * 默认恒硬解，不按设备性能自动软解。反馈 #454 之前短视频的选项表把 mediacodec 写死 1，
         * 这个开关在短视频里完全无效。
         */
        private fun userPrefersHardware(): Boolean =
            SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_CODEC, true)

        /**
         * 当前 [textureView] 的 SurfaceTexture 包出来的 Surface。
         *
         * 同一个 SurfaceTexture 只建一个：`Surface(st)` 是 native 句柄的包装，对象被 GC 不会
         * 归还 native 资源，每次 surface 回调都新建一个就会持续泄漏（`PlayerSurfaceBinder`
         * 的 `obtainTextureSurface` 记的是同一个坑）。换纹理或解绑时 release。
         */
        private var textureSurface: Surface? = null
        private var textureSurfaceToken: SurfaceTexture? = null

        /**
         * 这个 holder 的 surface 丢了还没补上过一帧。
         *
         * 页面滑走时 TextureView 会摘掉 surface（[TextureView.SurfaceTextureListener.onSurfaceTextureDestroyed]
         * → `setSurface(null)`），滑回来是一个新的 SurfaceTexture。此时播放器往往已经是
         * prepared 的**暂停**状态：mediacodec 拿到新 surface 不会主动重绘上一帧，暂停中也不再
         * 产新帧，于是整页停在纯黑（封面在 prepare 时已隐藏，页底是黑色）——反馈 #167
         * 「回滑之后视频就黑了」。这个标记就是「该页需要重新出帧」的判据。
         */
        private var needsRepaint = false
        private var danmakuView: DanmakuView? = null
        private var danmakuManager: DanmakuManager? = null
        private var currentItem: ShortVideoItem? = null
        // 视频真实尺寸（已按旋转角交换宽高）。0 表示还没拿到。
        private var videoWidth = 0
        private var videoHeight = 0
        // 已经摆到 TextureView 上的尺寸（去重用）：state 每 250ms 都会更新一次，
        // 不去重就会在每个采样周期都改一遍 layoutParams。
        private var appliedVideoWidth = 0
        private var appliedVideoHeight = 0
        // 拿不到尺寸时的退化宽高比（优先沿用上一条有效比例，其次 16:9）。
        // 绝不能让 TextureView 停在 MATCH_PARENT：那等于把画面硬拉满整屏。
        private var fallbackRatio = ShortVideoLayoutMath.DEFAULT_RATIO
        private var videoAll = 0
        // 主线程在 state.collect 里写、弹幕渲染线程在位置回调里读，必须 volatile，
        // 否则弹幕线程可能读到撕裂或过期的毫秒值。这里是"内存值"，
        // 存在的意义就是让弹幕回调不再直接调 JNI（见下方 danmakuManager 的说明）。
        @Volatile
        private var videoNow = 0
        private var videoNowLast = 0
        // 已渲染到文本的整秒值，用于避免每 250ms 重复拼字符串与 setText
        private var videoNowLastSec = -1
        private var progressStr = "00:00"
        // 主线程写、弹幕渲染线程读（见 danmakuManager 的位置回调），必须 volatile，
        // 否则弹幕线程可能读到过期的 true，继续把重建窗口期的脏位置灌进 DanmakuTimer
        @Volatile
        private var isPrepared = false

        /**
         * 播放状态。
         *
         * setter 里顺带通知宿主重算「保持亮屏」：本页原先**没有任何 keep-screen-on**
         * （长视频页靠 `activity_player.xml` 根布局的 `android:keepScreenOn="true"`，
         * 短视频这套布局没有），看短视频到点就熄屏。
         *
         * `@Volatile`：主线程写、弹幕渲染线程（媒体时钟的 isPlaying 回调）读。
         */
        @Volatile
        internal var isPlaying = false
            set(value) {
                field = value
                activity.syncKeepScreenOn()
            }
        private var isSeeking = false
        private var isActive = false         // 当前页面是否为活跃状态
        private var isLoadingDanmaku = false // 是否正在加载弹幕
        // 首帧之后的弹幕延迟加载任务与已调度条目：避免 DFM 建线程/解析/绘制缓存紧挨着起播抢 CPU。
        private var pendingDanmakuLoad: Runnable? = null
        private var danmakuLoadAid = -1L
        // 弹幕数量保护（见 player/DanmakuLoadPolicy）：与长视频共用同一个开关与同一个阈值。
        // 策略按条目换新：holder 会被复用到别的视频，上一条的手动强制加载不能带到这一条。
        private var danmakuLoadPolicy: DanmakuLoadPolicy? = null
        private var danmakuPolicyAid = 0L
        private var danmakuPolicyCid = 0L
        // 弹幕开关在 Activity 上（跨条保持），见 ShortVideoPlayerActivity.isDanmakuVisible
        private var isDanmakuVisible: Boolean
            get() = activity.isDanmakuVisible
            set(value) { activity.isDanmakuVisible = value }

        private val speedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        private var currentSpeedIndex = 2
        private var currentSpeed = 1.0f

        /** 长按临时加速用的倍速：松开后要还原成 [currentSpeed]，不能污染用户选的档位。 */
        private val boostSpeed = 3.0f
        private var speedBoosted = false

        private var currentScale = 1.0f
        private val minScale = 1.0f
        private val maxScale = 3.0f

        private var isScaling = false

        /** 双指拖动后的画面位移（px）。只有放大到 1 倍以上才有意义（反馈 #129）。 */
        private var translateX = 0f
        private var translateY = 0f

        /** 双指拖动时上一帧的手指重心；[panning] 为 false 表示当前没在拖。 */
        private var lastFocusX = 0f
        private var lastFocusY = 0f
        private var panning = false

        /** 用户手动旋转角度（顺时针，0/90/180/270）；与容器元数据的自动旋转无关（反馈 #635）。 */
        private var currentRotation = 0

        /** 放大后的单指拖动：按下点、上一帧位置与是否已越过 touchSlop（反馈 #635）。 */
        private var downX = 0f
        private var downY = 0f
        private var lastSingleX = 0f
        private var lastSingleY = 0f
        private var singlePanning = false
        private var touchSlop = 0f

        var isInitialized = false
            private set

        /** 当前绑定的 position，NO_POSITION 表示未绑定或被回收 */
        var boundPosition = androidx.recyclerview.widget.RecyclerView.NO_POSITION

        private val mainHandler = Handler(Looper.getMainLooper())
        private var hideBottomRunnable: Runnable? = null
        private var hideVolumeRunnable: Runnable? = null

        /**
         * 「无极调音」的软件增益百分比（0–100），与长视频共用同一个存档键。
         *
         * 短视频原先调的是**系统媒体音量**（`setStreamVolume` ±1 档），手表上只有很少几档，
         * 20% 一下跳到 33% 调不出细档；这里改走 ijk 的采样级增益，1% 一档，且与长视频手感一致。
         */
        private var volumeGainPercent: Int = PlayerVolumeStore.loadPercent()

        private var gestureDetector: GestureDetector? = null
        private var scaleGestureDetector: ScaleGestureDetector? = null

        /**
         * 确保这一页的 TextureView 已经建好并挂进 [videoContainer]。
         *
         * bind 时先建一次，SurfaceTexture 就能在取流与 prepare 之前随页面首次绘制创建，
         * [initPlayer] 直接消费已就绪的 Surface；滑走/回收后 [textureView] 置空，下次重新建。
         */
        private fun ensureTextureView(): TextureView {
            textureView?.let { existing ->
                if (existing.parent !== videoContainer) {
                    (existing.parent as? ViewGroup)?.removeView(existing)
                    videoContainer.addView(existing)
                }
                return existing
            }
            val view = TextureView(activity).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                isOpaque = true

                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        st: SurfaceTexture, w: Int, h: Int
                    ) {
                        bindTextureSurface(st)
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        // 先让播放器松手，再放掉我们自己包出来的 Surface
                        playerBridge.setSurface(null)
                        needsRepaint = true
                        releaseTextureSurface()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
            textureView = view
            videoContainer.removeAllViews()
            videoContainer.addView(view)
            adjustVideoSize()
            return view
        }

        fun bind(item: ShortVideoItem, position: Int) {
            // bind 只保留与条目数据相关的内容：监听器、手势检测器已在 init 里随 holder 只建一次
            // holder 被复用到另一条视频时，把上一条的缩放 / 位移一起还原（反馈 #129）
            if (currentItem != null && currentItem != item) releasePlayer()
            if (currentItem != item) {
                resetScale()
                // 上一条的软解回退不跟到新条目上（反馈 #454）
                codecFallbackTried = false
                startupRecovery.reset()
                startFailed = false
            }
            boundItem = item
            currentItem = item

            // 提前把 TextureView 挂好：SurfaceTexture 要等 View 首次绘制才创建，
            // 起播时才 addView 会让 surface 晚于 prepare 就绪，首帧阶段多一次无画面起播 + seek 补帧。
            ensureTextureView()

            if (item.cover.isNotEmpty()) {
                coverImage.visibility = View.VISIBLE
                // 页面已经销毁时 Glide.with(activity) 会直接抛
                // "You cannot start a load for a destroyed activity"（线上实测 2 例）：
                // 预加载线程回来、分页还没来得及回收时 onBindViewHolder 仍会被调用。
                if (GlideUtil.canLoad(coverImage)) {
                    Glide.with(activity)
                        .asDrawable()
                        .load(GlideUtil.url_hq(item.cover))
                        .apply(GlideUtil.thumbOptions(coverImage))
                        .into(coverImage)
                }
            }

            textTitle.text = item.title

            isInitialized = true

            // 复用 holder 的 newUi 可能已被 releasePlayer 置 null：按布局重建，别落回老链路
            if (newUi == null) newUi = createNewUi()
            if (newUi == null) applyRoundInsets()
            newUi?.bind(item)

            if (newUi == null) {
                renderBars(activity.isBottomControlVisible)
                if (com.RobinNotBad.BiliClient.util.view.WatchChrome.isTight(itemView)) {
                    com.RobinNotBad.BiliClient.util.view.WatchChrome.capText(textTitle)
                    textProgress?.let { com.RobinNotBad.BiliClient.util.view.WatchChrome.capText(it) }
                    buttonSpeed?.let { com.RobinNotBad.BiliClient.util.view.WatchChrome.capText(it) }
                    if (itemView.resources.configuration.screenHeightDp in 1..200) {
                        val d = itemView.resources.displayMetrics.density
                        itemView.findViewById<View>(R.id.bottom_buttons)?.setPadding(
                            0, (2f * d).toInt(), 0, (4f * d).toInt()
                        )
                    }
                }
            }
        }

        /**
         * 圆屏适配：把顶栏、进度条/进度文本与弹幕按圆形屏幕收进来。
         *
         * 本页的顶栏在 RecyclerView 的 item 里（不在 Activity 的视图树上），
         * `BaseActivity.setRound()` 只处理带 `R.id.pageName` 的整页布局，对它无效；
         * 此前表现为「开了圆屏适配，短视频页只有外层留白变了，顶栏返回键/左下进度文本
         * 和底部按钮仍贴在边缘，被圆盘切掉」。这里按 `PlayerActivity.initUI()` 的圆屏分支
         * 同口径重排（基准 margin = 屏宽 3%，顶栏横向 7 倍、进度条 4 倍、进度文本 3 倍）。
         *
         * 幂等：每次都按布局原始 padding 重算，开关关掉时还原。
         */
        fun applyRoundInsets() {
            val round = activity.roundAdapted
            if (round) {
                val padding = activity.roundPadding
                top.setPadding(padding * 7, padding, padding * 7, 0)
                videoProgress?.setPadding(
                    padding * 4, baseProgressPadding[1], padding * 4, baseProgressPadding[3]
                )
                textProgress?.setPadding(
                    padding * 3, baseProgressTextPadding[1],
                    baseProgressTextPadding[2], baseProgressTextPadding[3]
                )
            } else {
                top.setPadding(baseTopPadding[0], baseTopPadding[1], baseTopPadding[2], baseTopPadding[3])
                videoProgress?.setPadding(
                    baseProgressPadding[0], baseProgressPadding[1],
                    baseProgressPadding[2], baseProgressPadding[3]
                )
                textProgress?.setPadding(
                    baseProgressTextPadding[0], baseProgressTextPadding[1],
                    baseProgressTextPadding[2], baseProgressTextPadding[3]
                )
            }

            // 弹幕上下让开圆盘；横向滚动照旧（弹幕从圆边淡出是圆屏的正常表现）
            danmakuView?.let { view ->
                val params = view.layoutParams as? FrameLayout.LayoutParams ?: return@let
                val inset = if (round) activity.roundPadding * 3 else 0
                params.setMargins(params.leftMargin, inset, params.rightMargin, inset)
                view.layoutParams = params
            }
        }

        /**
         * 一次性初始化：手势检测器、触摸监听与底部按钮监听都只随 holder 创建一次。
         *
         * 该 init 块写在 [itemView]、[top]、各按钮等所有被引用字段的声明之后，
         * 按 Kotlin 的声明顺序初始化，执行到这里时它们都已赋值；构造时 itemView 已传入，
         * 故 findViewById 也可用。回调体内引用的 currentItem 等字段同样是延迟读取，不受影响。
         */
        init {
            // 编码尺寸没变不代表视口没变；要等 RecyclerView 把这一页真正排到新尺寸。
            itemView.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) {
                    if (newUi == null) applyRoundInsets()
                    adjustVideoSize()
                }
            }
            touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
            gestureDetector = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (!isActive) return true
                    // 收起后整条顶栏只保留菜单语义，旋转等子按钮不再截获触摸。
                    val hidden = newUi?.immersiveTopHit(e.y)
                        ?: (top.visibility == View.INVISIBLE && e.y >= top.top && e.y < top.bottom)
                    if (hidden) top.performClick()
                    else if (newUi != null) newUi?.onPageTap(e.x, e.y)
                    else toggleBottomControl()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    // 反馈 #909：放大后双击先复原缩放；未放大时才暂停/继续。
                    // 短视频默认优先复原（普通播放器默认不恢复，显式关掉该开关后短视频也暂停/继续）。
                    val restoreFirst = SharedPreferencesUtil.getBoolean(
                        SettingsKeys.PLAYER_DOUBLETAP_RESTORE_SCREEN, true
                    )
                    when (ShortVideoDoubleTapPolicy.resolve(restoreFirst, currentScale, minScale)) {
                        ShortVideoDoubleTapPolicy.Action.RESET_ZOOM -> resetZoom()
                        ShortVideoDoubleTapPolicy.Action.TOGGLE_PLAY_PAUSE -> togglePlayPause()
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    // 长按不再跳视频详情页，改为「按住 3 倍速、松手还原」（与手机版短视频一致）。
                    // 详情页现在是横向第 2 页，右滑即可到达，不需要再用长按另开一个 Activity。
                    startSpeedBoost()
                }
            })

            newUi = createNewUi()

            scaleGestureDetector = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    isScaling = true
                    // parent 在 init 阶段可能还没挂到 ViewPager2 上，这里保持回调内按需取，并容错 null
                    updateSwipeLock()
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val scaleFactor = detector.scaleFactor
                    currentScale *= scaleFactor
                    currentScale = currentScale.coerceIn(minScale, maxScale)
                    applyScale()
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    isScaling = false
                    // 缩回原始比例时位移一起归零，否则画面会偏在一角；否则再按边界收一次，
                    // 免得松手时停在「画面被拖出边缘」的位置上（反馈 #129）
                    if (currentScale <= minScale) {
                        translateX = 0f
                        translateY = 0f
                    }
                    applyScale()
                    updateSwipeLock()
                }
            })

            itemView.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    isScaling = false
                }

                scaleGestureDetector?.onTouchEvent(event)
                gestureDetector?.onTouchEvent(event)
                // 画面拖动：放大后单指拖画面（反馈 #635），双指平移照旧（反馈 #129）。
                // 1 倍时单指不参与，上下滑照旧交给竖向 pager 翻视频，两者不抢手势。
                handlePan(event)
                // 长按加速是「按住生效」：抬手、被父容器打断（CANCEL）、或第二根手指按下
                // （开始捏合缩放）都要立刻还原倍速，否则会一直停在 3 倍速上。
                when (event.actionMasked) {
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL,
                    MotionEvent.ACTION_POINTER_DOWN -> endSpeedBoost()
                }
                // 必须返回 true：返回 false 时本 View 不会成为触摸目标，父容器（竖向 pager）
                // 接管后续事件后**不会**再给这里发 MOVE/UP/CANCEL，GestureDetector 收不到抬手，
                // 于是每次点按/滑动都会在 500ms 后误触发 onLongPress
                // （真机实测：点一下、上下滑一下都会跳详情页）。返回 true 不影响父级滚动：
                // pager 在手指真正纵向移动后仍会 onInterceptTouchEvent 抢走手势并给这里发 CANCEL。
                true
            }

            top.setOnClickListener {
                // 短视频是 InstanceActivity 的「菜单入口页」：顶栏点击的语义是「展开主菜单」，
                // 而不是 finish 掉本页。原来直接 finish() 会把整个页面关掉——短视频作为启动页时
                // 更是直接退出应用。改用基类统一的 menuClick（与推荐/热门/排行榜等页面一致）。
                // 展开菜单前先暂停当前短视频与弹幕，避免菜单在前台时视频仍在后台播放。
                try {
                    pause()
                } catch (e: Exception) {
                    Logu.e("ShortVideo", "顶栏回菜单暂停异常: ${e.message}")
                }
                activity.menuClick.run()
            }
            // 双击顶栏伪装：短视频的顶栏在分页 item 里（不在 Activity 的视图树上），
            // BaseActivity 那边找不到，必须在这里按 item 装。
            // 先装一次，之后每次 onBindViewHolder 由 [syncDisguiseGesture] 重算（开关可能被关掉）。
            if (newUi == null) syncDisguiseGesture()

            // 可用区域尺寸变化后重摆画面：`adjustVideoSize()` 在区域还是 0 时会早退，
            // 而 prepare 往往早于本页完成布局（尤其是慢机型），只在 onPrepared 算一次会
            // 让 TextureView 留在 MATCH_PARENT（满屏拉伸）。
            itemView.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    adjustVideoSize()
                    // 画面尺寸变了，缩放/位移的可拖范围跟着变，按新尺寸重新夹一次（反馈 #129）
                    applyScale()
                }
            }

            if (newUi == null) initBottomButtons()
            // 中心播放键属于画面层，不属于底栏按钮组：新版布局下 initBottomButtons() 不调用，
            // 少了这一句暂停后就再也点不回来（点击会穿透到 itemView 被当成「切常驻层」）。
            bindCenterPlayButton()
        }

        /**
         * 新版 UI 门面：布局里有 shortNewControls 才建，老布局返回 null（老链路一字不动）。
         *
         * 回收/释放会把 newUi 置 null（[releasePlayer]），holder 复用到新一条时必须重建，
         * 否则复用页的手势会落回老底栏链路（新布局里那些按钮不存在）——表现为
         * 「单击没反应、静置不沉浸」。重建前 [ShortVideoNewUi.release] 已摘掉它插的画面层子 View。
         */
        private fun createNewUi(): ShortVideoNewUi? {
            if (itemView.findViewById<View>(R.id.shortNewControls) == null) return null
            return ShortVideoNewUi(itemView, activity, object : ShortVideoNewUi.Host {
                override fun isPlaying(): Boolean = this@PageHolder.isPlaying
                override fun pause() { this@PageHolder.pause() }
                override fun resume() { if (startFailed) retryPlaybackManually() else this@PageHolder.resume() }
                override fun togglePlayPause() { this@PageHolder.togglePlayPause() }
                override fun seekTo(positionMs: Long) {
                    resetStallBaseline()
                    playerBridge.seekTo(positionMs)
                    danmakuManager?.seekTo(positionMs)
                }
                override fun cycleSpeed() { this@PageHolder.cycleSpeed() }
                override fun setSpeed(speed: Float) {
                    currentSpeed = speed
                    applySpeedToPlayers(speed)
                    currentSpeedIndex = speedOptions.indexOf(speed).coerceAtLeast(0)
                }
                override fun toggleDanmaku(): Boolean {
                    this@PageHolder.toggleDanmaku()
                    return activity.isDanmakuVisible
                }
                override fun changeVolume(add: Boolean) { this@PageHolder.changeVolume(add) }
                override fun currentSpeed(): Float = this@PageHolder.currentSpeed
                override fun currentVolumePercent(): Int = this@PageHolder.volumePercent()
                override fun rotateVideo() { this@PageHolder.rotateVideo() }
                override fun changeQuality(quality: Int) {
                    val video = currentItem ?: return
                    val generation = feedRelay.advance()
                    sourceLoading = true
                    sourceRefreshPending = false
                    CenterThreadPool.run {
                        try {
                            val target = video.copy(videoUrl = "", videoUrlCandidates = emptyList(), currentQuality = quality)
                            // 走数据源：推荐流等价于原 fetchVideoUrl；作者流会补 cid 并返回富化副本
                            val playable = resolveDetached(target, quality)
                            mainHandler.post {
                                if (generation == feedRelay.generation && currentItem?.aid == video.aid) {
                                    dropPlaybackForRetry()
                                    startupRecovery.reset()
                                    startFailed = false
                                    if (playable != null && playable.aid == video.aid &&
                                        (video.cid <= 0 || playable.cid == video.cid) && playable.videoUrl.isNotEmpty()) {
                                        // 保留数据源中原条目的新档位，快速连点时只写回最后一次成功的结果。
                                        cacheResolved(video, playable)
                                        publishBoundSource(playable)
                                        currentItem = if (video.cid == playable.cid) video else playable
                                        initPlayer(playable)
                                    } else {
                                        // 与 setupPlayer 同一个出口文案：只改一处会漏掉切清晰度这条路径
                                        showRetryableFailure()
                                        showPlaybackFailed(R.string.uitext_shortvideoplayeractivity_002)
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            mainHandler.post {
                                if (generation == feedRelay.generation) {
                                    sourceLoading = false
                                    if (!playerReady) showRetryableFailure()
                                    MsgUtil.err(UiText.of("切换清晰度："), e)
                                }
                            }
                        }
                    }
                }
                override fun switchVideo(offset: Int): Boolean = activity.switchCurrentVideo(offset)
                override fun enterAuthorMode(startItem: ShortVideoItem?) {
                    activity.enterAuthorMode(startItem)
                }
                override fun exitAuthorMode() { activity.exitAuthorMode() }
                override fun isAuthorMode(): Boolean = activity.isAuthorModeActive()
            })
        }

        /**
         * 中心播放键的点击。
         *
         * 只给这个 56dp 图标装监听：页面级 GestureDetector 那条链（单击切底栏、
         * 双击播放暂停、长按三倍速、双指缩放）一律不动。
         */
        private fun bindCenterPlayButton() {
            // 三角只在暂停/播完时可见，此时点它就是「继续播」；[resume] 里已经处理了
            // 「播到结尾」的情形（先 seekTo(0) 再 start），所以直接复用 togglePlayPause。
            playIcon.setOnClickListener {
                togglePlayPause()
            }
        }

        private fun initBottomButtons() {
            itemView.findViewById<View>(R.id.short_screen_orientation)?.setOnClickListener {
                activity.togglePlaybackOrientation()
            }

            buttonVideo?.setOnClickListener {
                controlVideo()
            }

            buttonDanmaku?.setImageResource(if (isDanmakuVisible) R.drawable.icon_player_danmaku_on else R.drawable.icon_player_danmaku_off)
            buttonDanmaku?.setOnClickListener {
                toggleDanmaku()
            }

            buttonSoundAdd?.setOnClickListener {
                changeVolume(true)
            }

            buttonSoundCut?.setOnClickListener {
                changeVolume(false)
            }

            buttonSpeed?.setOnClickListener {
                cycleSpeed()
            }

            videoProgress?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, position: Int, fromUser: Boolean) {
                    if (fromUser) {
                        textProgress?.text = StringUtil.toTime(position / 1000) + "/" + progressStr
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    isSeeking = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    isSeeking = false
                    if (isPrepared) {
                        val seekPos = seekBar.progress.toLong()
                        resetStallBaseline()
                        playerBridge.seekTo(seekPos)
                        danmakuManager?.seekTo(seekPos)
                    }
                }
            })
        }

        internal fun cycleSpeed() {
            currentSpeedIndex = (currentSpeedIndex + 1) % speedOptions.size
            currentSpeed = speedOptions[currentSpeedIndex]
            buttonSpeed?.text = "${currentSpeed}x"

            applySpeedToPlayers(currentSpeed)
        }

        /**
         * 同时把倍速交给播放器与弹幕。
         *
         * **弹幕必须一起设**：`MediaClockSync` 用 `DrawHandler.mSpeed` 做时间外推与步进放大
         * （见 `docs/architecture-map.md` §7.51）。只设播放器的话，2x 下媒体时间每秒推进 2000ms
         * 而弹幕时钟按 1x 追，越播越落后；3x 更是完全追不上。
         */
        internal fun applySpeedToPlayers(speed: Float) {
            playerBridge.setSpeed(speed)
            danmakuManager?.setSpeed(speed)
        }

        /**
         * 长按临时切到 [boostSpeed]（3 倍速），松手由 [endSpeedBoost] 还原。
         *
         * 只改播放器倍速与按钮文案，不动 [currentSpeed]/[currentSpeedIndex]——用户选的档位要保持，
         * 否则长按一次就把底部按钮的倍速档位改掉了。
         */
        private fun startSpeedBoost() {
            // 放大后单指是拖画面，长按不再触发 3 倍速（否则停住半秒就开始加速）
            if (speedBoosted || isScaling || currentScale > minScale) return
            speedBoosted = true
            // 按住期间锁住翻页：3 倍速要求手指停在原地，但手一抖就会被 pager 当成上下滑
            // （或横滑去详情页），视频当场被切走。锁到松手 / 被打断为止。
            updateSwipeLock()
            applySpeedToPlayers(boostSpeed)
            buttonSpeed?.text = "${boostSpeed}x"

            hideVolumeRunnable?.let { mainHandler.removeCallbacks(it) }
            speedBoostHint?.text = activity.getString(R.string.text_shortvideoplayer_speed_boost)
            speedBoostHint?.visibility = View.VISIBLE
        }

        private fun endSpeedBoost() {
            if (!speedBoosted) return
            speedBoosted = false
            updateSwipeLock()
            applySpeedToPlayers(currentSpeed)
            buttonSpeed?.text = "${currentSpeed}x"
            speedBoostHint?.visibility = View.GONE
        }

        /**
         * 翻页锁的统一出口：长按倍速、捏合、放大后拖动任一还在就继续锁，全结束才放开。
         *
         * 不能各处直接 `requestDisallowInterceptTouchEvent(true/false)`：第二根手指按下时
         * [onScaleBegin] 与 [endSpeedBoost] 会在同一次事件里前后脚执行，后写的 false 会把
         * 捏合刚拿到的锁解开，于是捏合到一半视频先被 pager 翻走。1 倍速下的双指拖动不锁，
         * 保持「没放大时双指也能上下滑切视频」的老手感。
         *
         * 放大到 1 倍以上就锁：单指从按下那一刻起就不能让 pager 抢走纵向滑动，
         * 等越过 touchSlop 再锁就晚了（pager 先一步把这次手势当成翻条，之后只会收到 CANCEL）。
         */
        private fun updateSwipeLock() {
            itemView.parent?.requestDisallowInterceptTouchEvent(
                speedBoosted || isScaling || currentScale > minScale
            )
        }

        /**
         * 切换弹幕显示/隐藏
         */
        internal fun toggleDanmaku() {
            // 被数量保护跳过时，这次点击的语义是「强制加载」，而不是「显示一份从未加载的弹幕」
            if (danmakuLoadPolicy?.isSuppressed() == true) {
                forceLoadDanmaku()
                return
            }
            isDanmakuVisible = !isDanmakuVisible
            if (isDanmakuVisible) {
                danmakuManager?.show()
                buttonDanmaku?.setImageResource(R.drawable.icon_player_danmaku_on)
            } else {
                danmakuManager?.hide()
                buttonDanmaku?.setImageResource(R.drawable.icon_player_danmaku_off)
            }
            // 「播放默认值 → 弹幕 = 沿用上次」的记录位，与长视频共用
            SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, isDanmakuVisible)
        }

        internal fun togglePlayPause() {
            if (startFailed) {
                retryPlaybackManually()
            } else if (playerBridge.state.value.isPlaying) {
                pause()
            } else {
                resume()
            }
        }

        internal fun controlVideo() {
            if (startFailed) {
                retryPlaybackManually()
                return
            }
            if (playerBridge.state.value.isPlaying) {
                pause()
            } else {
                if (videoNow >= videoAll - 250) {
                    resetStallBaseline()
                    playerBridge.seekTo(0)
                }
                resume()
            }
        }

        /**
         * 音量键/按钮。
         *
         * 默认（反馈 #191 的开关关着）调「无极调音」的软件增益（0–100%），不动系统媒体音量：
         * 0% 是真静音（采样乘 0），再按 + 从 0 恢复；静音/恢复语义与长视频播放器完全一致。
         * 手表系统媒体音量只有很少几档，软件增益是 1% 一档，才调得出 30% 这种档位。
         *
         * 开关打开后改成调手表的系统媒体音量——这才是 #191 要的：在本 App 里调完，退出后
         * 别的应用也一起变。每次按下都现读开关，改完即生效，不用重进页面。
         */
        internal fun changeVolume(addOrCut: Boolean) {
            activity.clearSessionMuteByWarn(dropOnFailure = true)
            if (systemVolumeEnabled() && !activity.systemVolumeBlocked) {
                changeSystemVolume(addOrCut)
                return
            }
            val next = PlayerVolumePolicy.step(
                volumeGainPercent,
                if (addOrCut) 1 else -1,
                PlayerVolumePolicy.COARSE_STEP_PERCENT
            )
            volumeGainPercent = next
            applyVolumeGain(next)
            // 与长视频共用存档键：在短视频里调完，回到长视频播放器也是同一档
            PlayerVolumeStore.storePercent(next)
            showVolumePercent(next)
        }

        /**
         * 开关打开时走这条路：直接改系统媒体音量，一档就是系统的一档。
         *
         * 改完必须读回校验：个别手表 ROM 会静默丢弃 `setStreamVolume`（常见于勿扰/免打扰策略生效时），
         * 不抛异常、也不改音量。这时如果照旧显示新百分比，用户看到的就是「提示在变、声音不变」。
         * 读回不符就把本页钉在 App 内增益模式（[ShortVideoPlayerActivity.systemVolumeBlocked]），并按一档粗调把增益调一级，
         * 让这次按键当下就有变化——首按生效，不用再点一次。
         */
        private fun changeSystemVolume(addOrCut: Boolean) {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return
            val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val next = PlayerVolumePolicy.stepStream(current, max, if (addOrCut) 1 else -1)
            if (next != current) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
            }
            val applied = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (next != current && applied != next) {
                Log.w(
                    "ShortVideoVolume",
                    "系统媒体音量写入无效：目标 $next / $max，读回 $applied；本页改用 App 内增益"
                )
                activity.systemVolumeBlocked = true
                // 起算点取「用户此刻看到的百分比」（系统档位换算值），不是字段值：
                // 字段是 App 增益的存档，与系统档位不是一个标度，直接从它起算会出现
                // 「显示 87%、一按跳到 100%」这种与画面不符的跳变（#373）
                val base = PlayerVolumePolicy.blockedFallbackBase(applied, max, volumeGainPercent)
                val gainPercent = PlayerVolumePolicy.step(
                    base,
                    if (addOrCut) 1 else -1,
                    PlayerVolumePolicy.COARSE_STEP_PERCENT
                )
                volumeGainPercent = gainPercent
                applyVolumeGain(gainPercent)
                PlayerVolumeStore.storePercent(gainPercent)
                showVolumePercent(gainPercent)
                return
            }
            showVolumePercent(PlayerVolumePolicy.streamPercent(applied, max))
        }

        /** 音量提示条：显示 3 秒后自动收起（两种模式共用）。 */
        private fun showVolumePercent(percent: Int) {
            showSound?.visibility = View.VISIBLE
            showSound?.text = activity.getString(R.string.player_port_volume_percent, percent)
            hideVolumeRunnable?.let { mainHandler.removeCallbacks(it) }
            hideVolumeRunnable = Runnable { showSound?.visibility = View.GONE }
            mainHandler.postDelayed(hideVolumeRunnable!!, 3000)
        }

        /** 反馈 #191 的开关（每次现读，改完即生效）。 */
        private fun systemVolumeEnabled(): Boolean =
            SharedPreferencesUtil.getBoolean(SettingsKeys.SHORTVIDEO_SYSTEM_VOLUME, true)

        /**
         * 当前音量百分比，给「更多」网格的底注显示。
         *
         * 两种音量模式下的「当前音量」不是同一个东西：系统音量模式读的是系统档位，
         * App 增益模式读的是存档的增益值。显示时按当前模式取，与按下音量键的实际效果一致。
         */
        internal fun volumePercent(): Int {
            if (systemVolumeEnabled() && !activity.systemVolumeBlocked) {
                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (max <= 0) return 0
                return PlayerVolumePolicy.streamPercent(
                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC), max
                )
            }
            return volumeGainPercent
        }

        /**
         * 把 [percent] 打到当前播放器的软件增益上。**只动播放器，不改 [volumeGainPercent]。**
         *
         * 分开是因为两者语义不同：字段是「用户意图、与存档一致」，下发值是「当前模式下该多大声」。
         * 系统音量模式下这里下发 [PlayerVolumePolicy.MAX_PERCENT]，若连字段一起写就成了满格，
         * 随后的按键补偿再从满格起算并落盘——一次往返下来存档从 30% 变成 90/100，播放器重建后
         * 明显变响，而界面显示的还是系统档位百分比，正是反馈 #373「与调节音量的数值不符」。
         */
        private fun applyVolumeGain(percent: Int) {
            // 声音输出档（反馈 #460）：完全静音、或「仅蓝牙」而蓝牙没连时下发 0。
            // 只改下发值，[percent] 与存档都不动 —— 与系统音量模式那条（见 [gainToSend]）同一个道理。
            val effective = PlaybackVolumeMode.effectivePercent(activity, percent)
            val gain = PlayerVolumePolicy.percentToGain(effective)
            playerBridge.setVolume(gain, gain)
        }

        /**
         * 此刻该下发给播放器的增益百分比。
         *
         * 系统音量模式固定满格：否则「系统 100% × 上次在 App 里调到 40%」是双重衰减，
         * 用户把系统音量拉满还是小声。其余情况就是用户意图的 [volumeGainPercent]。
         */
        private fun gainToSend(): Int = when {
            activity.sessionMutedByWarn && !activity.isSystemMutedByWarn() -> SilentPlayPolicy.SILENT_PERCENT
            systemVolumeEnabled() && !activity.systemVolumeBlocked -> PlayerVolumePolicy.MAX_PERCENT
            else -> PlayerVolumePolicy.clampPercent(volumeGainPercent)
        }

        /**
         * 幂等补发当前增益：每次「真正开始出声」之后调一次。
         *
         * [IjkPlayerBridge.setVolume] 对「播放器还没建好」是静默空操作，也没有补发机制：只要
         * onPrepared 那一次没打上（四个分页 holder 常驻、prepared 回调与切页交错时就会发生），
         * 增益就停在 ijk 默认的 1.0（满格）。代价只是一次采样增益写入，重复调用无害。
         */
        private fun reapplyVolumeGain() {
            applyVolumeGain(gainToSend())
        }

        /** 起播时把存档增益打到新播放器上（每个分页 holder 各自一份播放器）。 */
        private fun applyStoredVolumeGain() {
            // 存档就是用户意图，任何模式下都读回来；具体下发多少由 [gainToSend] 按当前模式决定，
            // 系统音量模式绝不把 100% 写进这个字段（#373）
            volumeGainPercent = PlayerVolumeStore.loadPercent()
            applyVolumeGain(gainToSend())
        }

        /**
         * 画面拖动：双指平移（反馈 #129）与放大后的单指拖动（反馈 #635）。
         *
         * 双指：直接把「两根手指重心」的位移累加到画面上，捏合改比例、这里改位移，互不干扰。
         * 单指：只在放大到 1 倍以上时接管，超过 touchSlop 才认成拖动（之前那点位移不要，
         * 免得画面跳一下）；单击 / 双击照旧交给 [gestureDetector]。1 倍时单指一律不参与——
         * 竖向 pager 的「上下滑切视频」必须保持原样。
         */
        private fun handlePan(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastSingleX = downX
                    lastSingleY = downY
                    singlePanning = false
                    // 放大状态从按下就锁住 pager（1 倍时这里是空操作）
                    updateSwipeLock()
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    // 第二根手指按下：交给双指平移，单指拖动让位
                    singlePanning = false
                    lastFocusX = focusOf(event) { i -> event.getX(i) }
                    lastFocusY = focusOf(event) { i -> event.getY(i) }
                    // 先认下「两根手指」这件事；能不能真的平移看当前的缩放倍数，
                    // 缩放往往在按下之后才发生，所以这里不能只在捏合前放行
                    panning = true
                    updateSwipeLock()
                }

                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount >= 2) {
                        val fx = focusOf(event) { i -> event.getX(i) }
                        val fy = focusOf(event) { i -> event.getY(i) }
                        if (panning && currentScale > minScale) {
                            // 先抢在 pager 之前吃掉这次拖动，否则画面没动、视频先翻页了
                            updateSwipeLock()
                            translateX += fx - lastFocusX
                            translateY += fy - lastFocusY
                            applyScale()
                        }
                        lastFocusX = fx
                        lastFocusY = fy
                    } else if (event.pointerCount == 1 && currentScale > minScale && !isScaling) {
                        val x = event.x
                        val y = event.y
                        if (singlePanning) {
                            updateSwipeLock()
                            translateX += x - lastSingleX
                            translateY += y - lastSingleY
                            lastSingleX = x
                            lastSingleY = y
                            applyScale()
                        } else {
                            val dx = x - downX
                            val dy = y - downY
                            if (dx * dx + dy * dy > touchSlop * touchSlop) {
                                singlePanning = true
                                lastSingleX = x
                                lastSingleY = y
                                updateSwipeLock()
                            }
                        }
                    }
                }

                // 少一根手指就不再双指平移：放大时剩下的那根可以接着单指拖，1 倍时还给 pager
                MotionEvent.ACTION_POINTER_UP -> {
                    panning = false
                    singlePanning = false
                    val remaining = if (event.actionIndex == 0) 1 else 0
                    if (remaining < event.pointerCount) {
                        downX = event.getX(remaining)
                        downY = event.getY(remaining)
                        lastSingleX = downX
                        lastSingleY = downY
                    }
                    updateSwipeLock()
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    panning = false
                    singlePanning = false
                    updateSwipeLock()
                }
            }
        }

        private inline fun focusOf(event: MotionEvent, axis: (Int) -> Float): Float {
            var sum = 0f
            for (i in 0 until event.pointerCount) sum += axis(i)
            return sum / event.pointerCount.coerceAtLeast(1)
        }

        /** 只复位缩放与位移并释放翻页锁，保留手动旋转画面角度（反馈 #909）。 */
        private fun resetZoom() {
            currentScale = minScale
            translateX = 0f
            translateY = 0f
            panning = false
            singlePanning = false
            applyScale()
            updateSwipeLock()
        }

        /** 画面回到原始比例、居中（holder 复用换条目时调用）。 */
        private fun resetScale() {
            currentScale = minScale
            translateX = 0f
            translateY = 0f
            panning = false
            singlePanning = false
            if (currentRotation != 0) {
                currentRotation = 0
                // 旋转过就按未旋转的比例重摆布局：换到新的一条时画面方向跟着复原（反馈 #635）
                adjustVideoSize()
            }
            applyScale()
        }

        /**
         * 「更多 → 旋转画面」：点一下把画面绕自身中心顺时针转 90°，再点一下还原（反馈 #635）。
         *
         * 旋转后按旋转后的视觉比例重新适配屏幕（90° 时布局宽高轴互换），再夹一次位移。
         * 切到别的一条时由 [resetScale] 复原；同一条内重新绑定（如切清晰度）保持当前角度。
         * 旋转 / 还原都不弹提示（用户 26.12.16 拍板删掉「画面已旋转 90°」）。
         */
        internal fun rotateVideo() {
            currentRotation = ShortVideoLayoutMath.toggledRotation(currentRotation)
            adjustVideoSize()
            applyScale()
        }

        /**
         * 把缩放与位移落到 TextureView 上。
         *
         * 缩放 / 位移走 View 自身的 `scaleX/scaleY/translationX/translationY`，**不能**写进
         * [TextureView.setTransform]：纹理矩阵只决定「这张纹理怎么采样进本 View 的矩形」，
         * 绘制结果仍被裁在这块「视频内接矩形」里——放大后四周留黑一点没少，观感就是
         * 「被视频自己的黑边框住」。View 级缩放由父容器（整页，match_parent）裁剪，
         * 放大后的画面才能盖住留黑并铺满屏幕。
         *
         * 缩放绕 View 中心做；放大后画面比可视区多出来的那一半就是可拖动余量
         * （[ShortVideoLayoutMath.maxTranslate]），越界夹住，拖到头时画面边缘不会离开表盘
         * （反馈 #129）。
         */
        private fun applyScale() {
            textureView?.let { view ->
                view.rotation = currentRotation.toFloat()
                val w = view.width.toFloat()
                val h = view.height.toFloat()
                if (w <= 0f || h <= 0f) return@let
                // 可视区取整页而不是这块内接矩形：多出来的画面要能挪进四周的留黑里
                val areaW =
                    (if (itemView.width > 0) itemView.width else activity.contentWidth).toFloat()
                val areaH =
                    (if (itemView.height > 0) itemView.height else activity.contentHeight).toFloat()
                // 手动旋转 90/270 时 View 转了个直角，视觉上的宽高与布局宽高相反（反馈 #635）
                val quarterTurn = ShortVideoLayoutMath.isQuarterTurn(currentRotation)
                val visualW = if (quarterTurn) h else w
                val visualH = if (quarterTurn) w else h
                if (areaW > 0f) {
                    translateX = ShortVideoLayoutMath.clampTranslate(translateX, currentScale, visualW, areaW)
                }
                if (areaH > 0f) {
                    translateY = ShortVideoLayoutMath.clampTranslate(translateY, currentScale, visualH, areaH)
                }
                view.scaleX = currentScale
                view.scaleY = currentScale
                view.translationX = translateX
                view.translationY = translateY
                // 4.x 的最近邻采样偏置（见 TextureFilterPolicy）：纹理矩阵里只留这一层。
                // 1.0001 的缩放让 hwui 不再走「纯平移 + 尺寸相等」的最近邻快路径；偏置关掉时
                // 写回单位矩阵，覆盖上一次可能留下的偏置（设置页改完回前台重放一次即生效）。
                val bias = TextureFilterPolicy.scaleFactor(
                    SharedPreferencesUtil.getBoolean(
                        SettingsKeys.PLAYER_TEXTURE_LINEAR_FILTER,
                        TextureFilterPolicy.defaultEnabled(Build.VERSION.SDK_INT)
                    ),
                    Build.VERSION.SDK_INT,
                    true
                )
                val matrix = Matrix()
                if (bias != 1f) {
                    matrix.setScale(bias, bias, w / 2f, h / 2f)
                }
                view.setTransform(matrix)
            }
        }

        /** 回前台 / 设置变更后重放一次画面变换（[applyScale] 的对外入口，偏置开关即时生效）。 */
        fun refreshTransform() {
            applyScale()
        }

        fun updateTitle() {
            currentItem?.let { item ->
                textTitle.text = item.title
            }
        }

        private fun toggleBottomControl() {
            if (bottomControl?.visibility == View.VISIBLE) {
                hideBottomControl()
            } else {
                showBottomControl()
            }
        }

        private fun renderBars(visible: Boolean) {
            // 保留实际布局高度，圆屏留白和横竖屏切换后仍按同一块区域命中。
            top.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            bottomControl?.visibility = if (visible) View.VISIBLE else View.GONE
        }

        private fun cancelBarTimeout() {
            hideBottomRunnable?.let { mainHandler.removeCallbacks(it) }
            hideBottomRunnable = null
        }

        private fun showBottomControl() {
            cancelBarTimeout()
            renderBars(true)
            activity.isBottomControlVisible = true
            hideBottomRunnable = Runnable { if (isActive) hideBottomControl() }
            mainHandler.postDelayed(hideBottomRunnable!!, 10000)
        }

        private fun hideBottomControl() {
            cancelBarTimeout()
            renderBars(false)
            activity.isBottomControlVisible = false
        }

        /**
         * 取流失败的提示文案（反馈 #306）。
         *
         * 未登录时取流接口会回 -400（那份日志里 `csrf 为空` 刷了几十行），界面只表现为
         * 「加载视频失败」，用户无从下手。所以只在**取不到流**这条路径上把未登录的人指到登录，
         * 已登录时保持原文案不变；播放器报错（解码 / 传输失败）与登录无关，不走这里。
         *
         * 已知局限：只看本地 mid，cookie 已过期但 mid 还在的人仍会看到原文案——要区分这种情况，
         * 得先让接口层把 -400 这类错误码透上来。
         */
        private fun showPlaybackFailed(@StringRes loggedInTextRes: Int) {
            val loggedIn = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) != 0L
            MsgUtil.showMsg(
                activity.getString(
                    if (loggedIn) loggedInTextRes else R.string.uitext_shortvideoplayeractivity_005
                )
            )
        }

        private fun candidates(item: ShortVideoItem): List<String> {
            val primary = item.videoUrl
            // A preloader can be publishing a different address concurrently. Never combine
            // the old primary with backup URLs from another response/quality.
            val backupList = item.videoUrlCandidates.takeIf { it.firstOrNull() == primary }.orEmpty()
            return shortVideoMediaCandidates(primary, backupList, NetWorkUtil::isBilibiliHost)
        }

        private fun resolveDetached(item: ShortVideoItem, quality: Int): ShortVideoItem? =
            if (feedSource is AuthorFeedSource) feedSource.resolveDetached(item, quality)
            else feedSource.resolvePlayable(item, quality)

        private fun publishBoundSource(playable: ShortVideoItem) {
            boundItem?.let { original ->
                cacheResolved(original, playable)
                (feedSource as? AuthorFeedSource)?.publishDetached(original, playable)
                if (original.cid <= 0 && playable.cid > 0) boundItem = playable
            }
        }

        private fun cacheResolved(target: ShortVideoItem, playable: ShortVideoItem) {
            if (target.aid != playable.aid || (target.cid > 0 && target.cid != playable.cid)) return
            target.videoUrlCandidates = playable.videoUrlCandidates
            target.danmakuUrl = playable.danmakuUrl
            target.qnValueList = playable.qnValueList
            target.qnStrList = playable.qnStrList
            target.currentQuality = playable.currentQuality
            target.videoUrl = playable.videoUrl
        }

        /** All writes to the active holder are main-thread-owned and generation checked. */
        private fun resolvePlaybackSource(item: ShortVideoItem, fresh: Boolean, initialQn: Int? = null) {
            if (sourceLoading) return
            sourceLoading = true
            sourceRefreshPending = fresh
            startFailed = false
            lastBufferingVisible = true
            bufferingIndicator.visibility = View.VISIBLE
            playIcon.visibility = View.GONE
            val generation = feedRelay.generation
            val rawRequestedQn = item.currentQuality.takeIf { it > 0 } ?: -1
            val requestedQn = initialQn ?: if (rawRequestedQn > 0) {
                WeakNetworkPolicy.capShortVideoQuality(
                    qn = rawRequestedQn,
                    quality = WeakNetworkMonitor.currentQuality(),
                    recentMediaKbps = WeakNetworkMonitor.recentMediaKbps()
                )
            } else rawRequestedQn
            val request = item.copy(videoUrl = "", videoUrlCandidates = emptyList())
            CenterThreadPool.run {
                val playable = try {
                    resolveDetached(request, requestedQn)
                } catch (e: Exception) {
                    Logu.w("ShortVideo", "取流失败：${e.javaClass.simpleName}")
                    null
                }
                mainHandler.post {
                    if (generation != feedRelay.generation || currentItem != item || !isActive) return@post
                    sourceLoading = false
                    sourceRefreshPending = false
                    val currentCappedQn = if (rawRequestedQn > 0) {
                        WeakNetworkPolicy.capShortVideoQuality(
                            qn = rawRequestedQn,
                            quality = WeakNetworkMonitor.currentQuality(),
                            recentMediaKbps = WeakNetworkMonitor.recentMediaKbps()
                        )
                    } else rawRequestedQn
                    val valid = playable != null && playable.aid == item.aid &&
                        (item.cid <= 0 || playable.cid == item.cid) &&
                        (!fresh || WeakNetworkPolicy.isFreshQualityAcceptable(
                            requestedQn = requestedQn,
                            currentCappedQn = currentCappedQn,
                            actualQn = playable.currentQuality
                        ))
                    val urls = if (valid) startupRecovery.remaining(candidates(playable!!)) else emptyList()
                    if (urls.isNotEmpty() && playable != null) {
                        // Only publish the unfailed candidates from this generation. They all
                        // continue to refer to the same server-selected part and quality.
                        playable.videoUrl = urls.first()
                        playable.videoUrlCandidates = urls
                        cacheResolved(item, playable)
                        publishBoundSource(playable)
                        currentItem = playable
                        initPlayer(playable, urls)
                    } else {
                        showRetryableFailure(notify = fresh)
                        if (!fresh) showPlaybackFailed(R.string.uitext_shortvideoplayeractivity_002)
                    }
                }
            }
        }

        private fun invalidateSource(item: ShortVideoItem) {
            val cached = boundItem
            if (cached != null && cached.aid == item.aid &&
                (cached.cid <= 0 || cached.cid == item.cid) && cached.videoUrl == item.videoUrl) {
                cached.videoUrl = ""
                cached.videoUrlCandidates = emptyList()
            }
            item.videoUrl = ""
            item.videoUrlCandidates = emptyList()
        }

        private fun cancelPrepareWatchdog() {
            prepareWatchdogJob?.cancel()
            prepareWatchdogJob = null
        }

        private fun resetStallBaseline() = watchdog.resetBaseline()

        private fun stopMonitoring() {
            stallJob?.cancel()
            stallJob = null
            cancelPrepareWatchdog()
            resetStallBaseline()
        }

        private fun resetWatchdog() {
            stopMonitoring()
            watchdog.reset()
        }

        private fun startMonitoredPlayback() {
            if (!isActive || paused) return
            if (stallJob?.isActive == true && playerBridge.state.value.isPlaying) return
            stallJob?.cancel()
            playerBridge.start()
            // 由实际播放器的拆除/暂停取消。仅切画质请求也会推进 relay 代数，
            // 请求失败、继续使用原播放器时仍需监测。
            stallJob = playerScope.launch {
                val pos = watchdog.awaitStall(
                    now = SystemClock::elapsedRealtime,
                    position = {
                        if (!this@PageHolder.isActive || paused || !isPrepared || sourceLoading ||
                            startFailed || isSeeking || newUi?.isScrubbing == true
                        ) null else watchdog.samplePosition(playerBridge.state.value)
                    },
                    weak = { WeakNetworkMonitor.isWeakOrOffline() }
                )
                handleTimeout("stall@${pos}ms")
            }
        }

        private fun handleTimeout(reason: String) {
            if (!isActive || paused || sourceLoading || startFailed) return
            if (watchdog.reserve(SystemClock.elapsedRealtime())) {
                recoverPlayback(reason)
            } else {
                // 自动恢复已用尽，交还明确的手动重试入口。
                dropPlaybackForRetry()
                showRetryableFailure()
            }
        }

        /** 起播准备超时兜底：代理等上游首字节时 IJK 的 timeout 管不到回环，必须这边给上限。 */
        private fun startPrepareWatchdog(generation: Long) {
            cancelPrepareWatchdog()
            if (paused || !isActive) return
            prepareWatchdogJob = playerScope.launch {
                delay(prepareTimeoutMs())
                if (generation != feedRelay.generation || !this@PageHolder.isActive || isPrepared || startFailed || sourceLoading) {
                    return@launch
                }
                handleTimeout("prepare timeout")
            }
        }

        /** 自动换源重连：放弃卡死的回环代理与播放器，重新取流起播。 */
        private fun recoverPlayback(reason: String) {
            val item = currentItem ?: return
            if (!isActive || sourceLoading || startFailed) return
            val resumePos = if (isPrepared && !isSeeking) positionMs() else 0L
            val keepPosition = resumePos > 1000L && (videoAll <= 0 || resumePos < videoAll - 1500L)
            Logu.w("ShortVideo", "自动恢复播放($reason) aid=${item.aid}")
            dropPlaybackForRetry()
            startupRecovery.reset()
            if (keepPosition && boundPosition >= 0) {
                requestInitialSeek(boundPosition, resumePos)
            }
            refreshPlaybackSource(item)
        }

        private fun refreshPlaybackSource(item: ShortVideoItem) {
            invalidateSource(item)
            resolvePlaybackSource(item, fresh = true)
        }

        private fun retryPlaybackManually() {
            val item = currentItem ?: return
            if (!isActive || sourceLoading || !startFailed) return
            dropPlaybackForRetry()
            paused = false
            watchdog.reset()
            startupRecovery.beginManualRefresh()
            codecFallbackTried = false
            refreshPlaybackSource(item)
        }

        /** Retire only the failed native player, not the item, active page or UI settings. */
        private fun dropPlaybackForRetry(nativePrepareFailed: Boolean = false) {
            stopMonitoring()
            feedRelay.close()
            sourceLoading = false
            sourceRefreshPending = false
            stateJob?.cancel()
            stateJob = null
            cancelPendingDanmakuLoad()
            isLoadingDanmaku = false
            try { danmakuManager?.release() } catch (_: Exception) {}
            danmakuManager = null
            danmakuView = null
            playerBridge.release(reset = !nativePrepareFailed)
            textureView?.surfaceTextureListener = null
            releaseTextureSurface()
            videoContainer.removeAllViews()
            textureView = null
            needsRepaint = false
            playerReady = false
            isPrepared = false
            renderedFrame = false
            isPlaying = false
        }

        private fun showRetryableFailure(resourceFailure: Boolean = false, notify: Boolean = true) {
            startFailed = true
            if (!resourceFailure) currentItem?.let(::invalidateSource)
            sourceLoading = false
            sourceRefreshPending = false
            lastBufferingVisible = false
            bufferingIndicator.visibility = View.GONE
            isPlaying = false
            playIcon.visibility = View.VISIBLE
            buttonVideo?.setImageResource(R.drawable.btn_player_play)
            newUi?.syncPlayback()
            if (!notify) return
            if (resourceFailure) {
                MsgUtil.showMsg(UiText.of("播放器资源不足，请稍后手动重试"))
            } else {
                MsgUtil.showMsg(UiText.of("播放失败，点击播放重试"))
            }
        }

        fun setupPlayer() {
            val item = currentItem ?: return
            if (sourceLoading || playerReady || startFailed) return
            val start = WeakNetworkPolicy.shortVideoStart(
                startupRecovery.remaining(candidates(item)), item.currentQuality,
                WeakNetworkMonitor.currentQuality(), WeakNetworkMonitor.recentMediaKbps()
            )
            if (start.urls.isNotEmpty()) initPlayer(item, start.urls)
            else resolvePlaybackSource(item, fresh = false, initialQn = start.qn)
        }

        /** 当前播放进度（毫秒）；「只看 TA」续播保存位置用。播放器没起来时返回 0。 */
        fun positionMs(): Long {
            if (!playerReady) return 0L
            return try {
                playerBridge.currentPosition
            } catch (e: Exception) {
                videoNow.toLong()
            }
        }

        private fun initPlayer(item: ShortVideoItem, urls: List<String> = candidates(item)) {
            if (playerReady) return
            if (urls.isEmpty()) {
                showRetryableFailure()
                return
            }
            startFailed = false
            renderedFrame = false
            attemptedUrls = urls

            // 新建播放器 = 新的 surface 生命周期：上一条（或上一次挂载）丢过的 surface 不算数，
            // 否则第一次挂载就会被判成「丢过 surface」而多 seek 一次
            needsRepaint = false

            // 与 lastBufferingVisible 同步，避免状态收集因“值相同”而不再纠正可见性
            lastBufferingVisible = true
            bufferingIndicator.visibility = View.VISIBLE

            try {
                // 原生库不可用时 createPlayer 返回 false 而不是抛异常（它抛的是
                // UnsatisfiedLinkError，属于 Error，下面这个 catch (e: Exception) 兜不住）：
                // 这里必须提前退出，否则后面 textureView / danmakuManager / setDataSource
                // 全是对着空播放器操作。
                // 解码方式与长视频同口径；已经回退过软解的这一次不再要求硬解（反馈 #454）
                val useHardware = ShortVideoCodecFallbackPolicy.useHardware(
                    userPrefersHardware(), codecFallbackTried
                )
                if (!playerBridge.createPlayer(activity, shortVideoOptions(useHardware))) {
                    lastBufferingVisible = false
                    bufferingIndicator.visibility = View.GONE
                    isPlaying = false
                    // 26.12.12：与长视频 / 听歌同一套分情形文案（装错 ABI / 被改包 / 安装损坏）
                    MsgUtil.showMsgLong(IjkNativeLibs.failureText(activity))
                    return
                }

                val view = ensureTextureView()
                // bind 时提前建好的 TextureView 可能在播放器创建之前就已经拿到 Surface，
                // 当时 playerBridge 还没有播放器，setSurface 是空操作；这里补挂一次。
                val existingSurface = textureSurface
                if (existingSurface != null && textureSurfaceToken === view.surfaceTexture) {
                    playerBridge.setSurface(existingSurface)
                }

                // 初始化弹幕视图
                danmakuView = itemView.findViewById(R.id.danmakuView)
                danmakuManager = DanmakuManager(danmakuView!!).also { manager ->
                    // 弹幕时间轴跟随播放器位置（而不是墙钟），见 DanmakuManager.bindMediaClock
                    // 与 DanmakuFlameMaster 的 MediaClockSync。两个 provider 跑在 DFM 渲染线程上，
                    // 只读主线程采样出来的内存值。
                    manager.bindMediaClock(
                        { if (isPrepared) videoNow.toLong() else -1L },
                        { isPrepared && isPlaying }
                    )
                }
                // 短视频弹幕默认不跟长视频共用「15 行 + 允许重叠」，改用独立的一份保守档
                // （开关与取值都在 player/ShortVideoDanmakuPolicy；关掉开关这里就是 null = 照旧）
                danmakuManager?.init(ShortVideoDanmakuPolicy.overrideOrNull())
                // 每条视频都会新建 DanmakuManager（默认可见），要把当前开关带过去；
                // prepare 前的 hide() 只记状态，真正隐藏由 DanmakuManager.prepared() 补上
                if (!isDanmakuVisible) danmakuManager?.hide()
                // 相邻页可能在用户切换开关之前就 bind 过，图标以开播这一刻为准
                buttonDanmaku?.setImageResource(if (isDanmakuVisible) R.drawable.icon_player_danmaku_on else R.drawable.icon_player_danmaku_off)
                // 弹幕 View 是 initPlayer 里才取到的，此时补一次圆屏留白（bind 时它还可能是 null）
                if (newUi == null) applyRoundInsets()

                playerBridge.setOnFirstFrame {
                    if (!renderedFrame) resetStallBaseline()
                    renderedFrame = true
                    if (isActive && boundPosition >= 0) onPlaybackFirstFrame?.invoke(boundPosition)
                    // 弹幕等首帧之后再过一会儿加载：DFM 建线程、解析分段、建绘制缓存和首屏绘制
                    // 都要吃 CPU/GPU，紧挨着起播会和视频首帧解码抢资源，弱性能手表上会明显掉帧。
                    scheduleDanmakuLoad(item)
                }
                playerBridge.setOnPrepared {
                    isPrepared = true
                    cancelPrepareWatchdog()
                    resetStallBaseline()
                    // prepare 完成时还没有 surface（页面还没上屏，或 surface 已被摘掉）：
                    // 等它真的挂上来时要强制出一帧，否则 mediacodec 没有输出目标，起来就是黑的
                    if (textureSurface == null) needsRepaint = true
                    val st = playerBridge.state.value
                    videoAll = st.duration.toInt()
                    progressStr = StringUtil.toTime(videoAll / 1000)
                    // 换了视频要复位进度去重标记，否则新视频的文本要等整秒变化才刷新
                    videoNowLast = -1
                    videoNowLastSec = -1
                    if (newUi == null) videoProgress?.max = videoAll

                    lastBufferingVisible = false
                    bufferingIndicator.visibility = View.GONE
                    coverImage.visibility = View.GONE
                    playIcon.visibility = View.GONE

                    // 尺寸从 state 现取（含旋转角）：prepare 时容器元数据没带分辨率的话，
                    // 这里会先按退化比例摆好，等 setOnVideoSizeChanged 补上尺寸再纠正。
                    applyVideoSizeFromState(st)
                    // 长按三倍速可能在本条 prepare 之前就按下了：这时直接下发 currentSpeed
                    // 会把正在生效的 boost 压回 1x，按钮还停在 3.0x（假倍速）。所以按
                    // speedBoosted 现状决定下发哪个值。
                    applySpeedToPlayers(if (speedBoosted) boostSpeed else currentSpeed)
                    // 无极调音：新播放器要套用存档增益（换页/回收重建都走这里）
                    applyStoredVolumeGain()

                    // 「只看 TA」续播：换源重建播放器后回到进入前的进度（一次性消费）。
                    // 弹幕不用单独 seek：它跟的是媒体时钟（videoNow），状态收集会采到 seek 后的位置
                    val initialSeek = consumeInitialSeek(boundPosition)
                    if (initialSeek > 0) {
                        try {
                            playerBridge.seekTo(initialSeek)
                        } catch (e: Exception) {
                            Logu.e("ShortVideo", "只看 TA 续播定位失败: ${e.message}")
                        }
                    }

                    // 只有当前页面活跃时才自动播放，防止弱网延迟准备导致两个视频同时播放
                    if (isActive && !paused) {
                        fun startPreparedNow() {
                            reapplyVolumeGain()
                            startMonitoredPlayback()
                            isPlaying = true
                            buttonVideo?.setImageResource(R.drawable.btn_player_pause)
                            playIcon.visibility = View.GONE
                            newUi?.syncPlayback()
                            activity.syncKeepScreenOn()
                            danmakuManager?.resume()
                        }
                        val intercepted = activity.interceptSpeakerWarnIfNeeded(gainToSend()) {
                            if (isActive && isPrepared && !paused) startPreparedNow()
                        }
                        if (!intercepted) {
                            startPreparedNow()
                        } else {
                            isPlaying = false
                            buttonVideo?.setImageResource(R.drawable.btn_player_play)
                            playIcon.visibility = View.VISIBLE
                        }
                        // 不在这里提前 resume 弹幕：此刻 `loadDanmaku(item)` 还没跑，
                        // `DanmakuManager.resume()` 会因 isPrepared=false 直接返回（空操作）。
                        // 弹幕真正的起播由 `DanmakuManager.prepared()` 回调负责。
                    } else {
                        // 页面不活跃，暂停准备就绪
                        isPlaying = false
                        buttonVideo?.setImageResource(R.drawable.btn_player_play)
                        playIcon.visibility = View.VISIBLE
                    }

                    startStateCollection()
                    // 出帧即通知信息流收加载层；播放态同步进新版状态机（否则中心键/静置计时都按旧态走）
                    onFirstFrame?.invoke()
                    newUi?.syncPlayback()
                }

                playerBridge.setOnCompletion {
                    stopMonitoring()
                    // 不再循环当前条：交给 Activity 决定「切下一条 / 相关推荐续接 / 停下」
                    // （旧实现是 seekTo(0) 无限循环同一条，与手机版行为不一致）
                    isPlaying = false
                    buttonVideo?.setImageResource(R.drawable.btn_player_play)
                    playIcon.visibility = View.VISIBLE
                    newUi?.syncPlayback()
                    danmakuManager?.pause()
                    activity.onVideoCompleted(boundPosition)
                }

                playerBridge.setScreenOnWhilePlaying(true)

                // IJK 只接收回环地址；登录凭据不交给原生播放器。
                val address = feedRelay.open(urls, SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""))
                playerBridge.setDataSource(address)
                if (!submitNativePrepare(
                        submit = { playerBridge.prepareAsync() },
                        allocationFailed = {
                            dropPlaybackForRetry(nativePrepareFailed = true)
                            showRetryableFailure(resourceFailure = true)
                        }
                    )) return

                startPrepareWatchdog(feedRelay.generation)
                playerReady = true

            } catch (e: Exception) {
                dropPlaybackForRetry()
                Logu.e("ShortVideo", "Player init error: ${e.javaClass.simpleName}")
                showRetryableFailure()
            }
        }

        /**
         * 把 [st] 包出来的 Surface 挂到播放器上，再按 [ShortVideoSurfaceRebindPolicy] 决定要不要
         * 「强制出帧 / 接着播」。
         *
         * 幂等：页面滑回来时「surface 回调」与「onPageSelected → setActive(true)」的先后顺序
         * 并不确定，两条路径最终都落到这里。重复调用不会重复建 Surface，也不会重复 seek。
         */
        private fun bindTextureSurface(st: SurfaceTexture) {
            if (textureSurfaceToken !== st) {
                // 换了纹理：先把旧包装从播放器上摘下来再释放，
                // 否则播放器可能还在持有一个已被 release 的 Surface
                playerBridge.setSurface(null)
                releaseTextureSurface()
                textureSurface = Surface(st)
                textureSurfaceToken = st
            }
            val surface = textureSurface ?: return
            playerBridge.setSurface(surface)

            val action = ShortVideoSurfaceRebindPolicy.decide(
                hasTexture = true,
                needsRepaint = needsRepaint,
                isPrepared = isPrepared,
                isActive = isActive,
                // 横滑到详情页时宿主不在第 0 页：这一页就算重新拿到 surface 也不许自己起播
                // （否则详情页背景音会响，破坏「滑去详情页暂停」这个既有行为）
                feedVisible = activity.currentShellPage() == 0
            )
            // 先落标记再执行动作：repaint 里的 play() 不能再走一次「补 surface」
            needsRepaint = false

            when (action) {
                ShortVideoSurfaceAction.ATTACH_REPAINT ->
                    repaintAfterSurfaceRebind(startAfter = false)

                ShortVideoSurfaceAction.ATTACH_REPAINT_AND_START ->
                    repaintAfterSurfaceRebind(startAfter = true)

                ShortVideoSurfaceAction.ATTACH_ONLY,
                ShortVideoSurfaceAction.NONE -> Unit
            }
        }

        /**
         * 幂等入口：确保「该往哪画」这件事当前是接好的。
         *
         * 由 [setActive] 在页面变活跃时调用。正常情况下 surface 回调已经处理过，这里直接返回；
         * 只有回调顺序被打乱（surface 就绪早于 / 晚于页面活跃）时才真去补一次，
         * 避免「播放器在播、画面却全黑、也没有任何回调能救回来」这种状态。
         */
        fun ensureSurfaceReady() {
            val st = textureView?.surfaceTexture ?: return
            val bound = textureSurface
            // 已经挂在同一个 SurfaceTexture 上且没丢过：不重复 setSurface（重复会触发一次 flush）
            if (bound != null && textureSurfaceToken === st && !needsRepaint) return
            bindTextureSurface(st)
        }

        /**
         * 换过 surface 之后强制出一帧。
         *
         * 只 `setSurface` 是不够的：mediacodec 的输出链路在换 surface 后不会主动重绘上一帧，
         * 而暂停中的播放器更是一个新帧都不解 —— 页面就停在纯黑（封面在 prepare 时已隐藏，
         * 页底是 `@android:color/black`）。长视频那边同样是重挂后 seek 回当前位置强制出画面
         * （`PlayerActivity` 的 `onSurfaceReattached`）。
         */
        private fun repaintAfterSurfaceRebind(startAfter: Boolean) {
            if (!isPrepared) return
            // 以播放器真实位置为准，拿不到时才退回最近一次采样值
            val target = playerBridge.currentPosition.takeIf { it > 0L } ?: videoNow.toLong()
            // 刚 prepare 完还没出过任何一帧（surface 比 prepare 晚到）：不要 seek(0)，
            // 起播瞬间的 seek 会清解码器、多等一个关键帧，反而卡一下；直接挂上 surface 起播即可。
            if (target > 0L || renderedFrame) {
                try {
                    resetStallBaseline()
                    playerBridge.seekTo(target)
                    danmakuManager?.seekTo(target)
                } catch (e: Exception) {
                    Logu.e("ShortVideo", "重挂 surface 后强制出帧失败: ${e.message}")
                }
            }
            if (startAfter) play()
        }

        /** 放掉当前 Surface 包装；SurfaceTexture 本身归 TextureView 管，这里不碰。 */
        private fun releaseTextureSurface() {
            try {
                textureSurface?.release()
            } catch (e: Exception) {
                Logu.e("ShortVideo", "释放 Surface 异常: ${e.message}")
            }
            textureSurface = null
            textureSurfaceToken = null
        }

        /**
         * 首帧后延迟加载弹幕。延迟期间换条/回收会取消；同一条只调度一次。
         */
        private fun scheduleDanmakuLoad(item: ShortVideoItem) {
            if (isLoadingDanmaku || danmakuLoadAid == item.aid) return
            danmakuLoadAid = item.aid
            val task = Runnable {
                pendingDanmakuLoad = null
                if (currentItem?.aid != item.aid || !playerReady || !isPrepared) return@Runnable
                loadDanmaku(item)
            }
            pendingDanmakuLoad = task
            mainHandler.postDelayed(task, DANMAKU_LOAD_DELAY_MS)
        }

        private fun cancelPendingDanmakuLoad() {
            pendingDanmakuLoad?.let { mainHandler.removeCallbacks(it) }
            pendingDanmakuLoad = null
            danmakuLoadAid = -1L
        }

        /**
         * 异步加载弹幕数据。
         *
         * **优先走新版 protobuf 分段接口**：`PlayerApi` 给短视频设的弹幕地址是
         * `https://comment.bilibili.com/{cid}.xml`（旧版 XML 接口），B站已基本停用该接口，
         * 这正是短视频"一直没有弹幕"的根因——普通播放器早已切到 `downdanmuNew()` 的分段接口，
         * 短视频没跟上。分段接口确实拿不到数据时才回退旧版 XML。
         */
        private fun loadDanmaku(item: ShortVideoItem) {
            if (isLoadingDanmaku) return
            if (item.aid <= 0 || item.cid <= 0) return

            // 弹幕数量保护：策略在调用线程取好（换条目就换一份），后台线程里只查数量与判定
            val policy = danmakuPolicyFor(item)

            isLoadingDanmaku = true
            CenterThreadPool.run {
                try {
                    if (policy.needsCount()) {
                        val count = DanmakuApi.getVideoDanmakuCount(item.aid)
                        if (count >= 0) policy.setCount(count) else policy.setCountUnavailable()
                    }
                    if (!policy.shouldLoad()) {
                        // 超过阈值：跳过自动加载，把本页弹幕同步成「关」并提示一次（点弹幕按钮可强制加载）
                        if (policy.isSuppressed()) showDanmakuGuardHintOnce(policy.knownCount())
                        return@run
                    }
                    // 短视频时长通常几十秒到几分钟；取不到时长时按 10 分钟算，只会多请求 1 个分段
                    val durationSec = (playerBridge.state.value.duration / 1000).toInt()
                    val segments = DanmakuApi.getAllVideoDanmaku(
                        item.aid, item.cid, if (durationSec > 0) durationSec else 600
                    )
                    if (segments.isNotEmpty()) {
                        mainHandler.post {
                            // 后台请求回来时 holder 可能已经换条：只给发起请求的那条装载
                            if (currentItem?.aid == item.aid && currentItem?.cid == item.cid) {
                                danmakuManager?.loadFromProtobufSegments(segments)
                            }
                        }
                        return@run
                    }
                    loadDanmakuFromXml(item)
                } catch (e: Exception) {
                    Logu.e("ShortVideo", "弹幕分段加载失败，回退旧版: ${e.message}")
                    try {
                        loadDanmakuFromXml(item)
                    } catch (e2: Exception) {
                        Logu.e("ShortVideo", "弹幕加载失败: ${e2.message}")
                    }
                } finally {
                    isLoadingDanmaku = false
                }
            }
        }

        /**
         * 取当前条目的弹幕数量保护策略；条目变了（holder 复用）就换一份新的。
         *
         * 与长视频共用同一个开关（DanmakuLoadPolicy.KEY_PROTECT）与同一个阈值。这里恒为
         * 「要弹幕」：本页每条视频都会在 onPrepared 里加载弹幕数据，开关只决定显示与否、
         * 不影响加载（与接入前一致），所以不能拿 isDanmakuVisible 当「要不要加载」。
         */
        private fun danmakuPolicyFor(item: ShortVideoItem): DanmakuLoadPolicy {
            val current = danmakuLoadPolicy
            if (current != null && danmakuPolicyAid == item.aid && danmakuPolicyCid == item.cid) {
                return current
            }
            return DanmakuLoadPolicy(
                requestedInitially = true,
                protectLargeVideos = SharedPreferencesUtil.getBoolean(
                    DanmakuLoadPolicy.KEY_PROTECT,
                    DanmakuLoadPolicy.DEFAULT_PROTECT
                )
            ).also {
                danmakuLoadPolicy = it
                danmakuPolicyAid = item.aid
                danmakuPolicyCid = item.cid
            }
        }

        /**
         * 「弹幕过多已跳过」的一次性提示，同时把本页的弹幕视图与按钮同步成「关」。
         *
         * 只动本页、不改 Activity 上那个跨条开关：一条被抑制不该把后面所有条目的弹幕都关掉。
         * 后台线程可调（内部回主线程）。
         */
        private fun showDanmakuGuardHintOnce(count: Long) {
            mainHandler.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                danmakuManager?.hide()
                buttonDanmaku?.setImageResource(R.drawable.icon_player_danmaku_off)
                // 弹幕开关本来就关着的用户没打算看弹幕，别拿「点按钮可强制加载」去打扰他（26.12.10 拍板）；
                // 上面把本页视图与按钮同步成「关」照旧要做
                if (!isDanmakuVisible) return@post
                if (activity.danmakuGuardHintShown) return@post
                activity.danmakuGuardHintShown = true
                val shownCount = if (count > 0) count else DanmakuLoadPolicy.AUTO_LOAD_LIMIT
                MsgUtil.showMsg(activity.getString(R.string.player_port_danmaku_guard_hint, shownCount))
            }
        }

        /**
         * 手动强制加载被数量保护跳过的弹幕（由弹幕按钮进入），语义与长视频一致：
         * 手动选择优先，本条后续不再抑制。
         */
        private fun forceLoadDanmaku() {
            val policy = danmakuLoadPolicy ?: return
            val item = currentItem ?: return
            policy.forceLoad()
            activity.danmakuGuardHintShown = true
            isDanmakuVisible = true
            danmakuManager?.show()
            buttonDanmaku?.setImageResource(R.drawable.icon_player_danmaku_on)
            SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, true)
            MsgUtil.showMsg(activity.getString(R.string.player_port_danmaku_force_loading))
            loadDanmaku(item)
        }

        /** 旧版 XML 弹幕回退路径。 */
        private fun loadDanmakuFromXml(item: ShortVideoItem) {
            val danmakuUrl = item.danmakuUrl
            if (danmakuUrl.isEmpty()) return
            // 统一走 DanmakuFileFetcher：非 2xx / 空正文直接抛 IOException，由上层 catch 记日志；
            // 旧实现不判状态码，404/412 的 HTML 错误页会被解压后喂给解析器（调研清单第 1 条）
            val decompressed = DanmakuFileFetcher.fetch(danmakuUrl, NetWorkUtil.webHeaders)
            val inputStream = java.io.ByteArrayInputStream(decompressed)
            // 必须回主线程：DanmakuManager.createParser 内部用的是进程级单例
            // BiliDanmakuLoader（dataSource 是它的实例字段），并发调用会互相覆盖；
            // 真正的 XML 解析是懒执行的，在 DanmakuView 自己的渲染线程上做，不在这里
            mainHandler.post {
                if (currentItem?.aid == item.aid && currentItem?.cid == item.cid) {
                    danmakuManager?.loadFromXmlInput(inputStream)
                }
            }
        }

        private fun startStateCollection() {
            stateJob?.cancel()
            stateJob = playerScope.launch {
                playerBridge.state.collect { st ->
                    // 播放准备就绪后，用桥接层的缓冲/播放状态驱动缓冲指示器
                    if (st.isPrepared) {
                        val bufferingVisible = st.isBuffering && !st.isPlaying
                        // 只有目标可见性变化时才动 View，避免每 250ms 一次多余的调用与布局失效
                        if (bufferingVisible != lastBufferingVisible) {
                            lastBufferingVisible = bufferingVisible
                            bufferingIndicator.visibility =
                                if (bufferingVisible) View.VISIBLE else View.GONE
                        }
                    }
                    // 进度更新（替代原来的 Timer 轮询）
                    if (isPrepared && isPlaying && !isSeeking) {
                        val pos = st.currentPosition.toInt()
                        if (pos != videoNowLast) {
                            videoNowLast = pos
                            // 弹幕时钟以 videoNow 为时间源（见上面的 bindMediaClock），
                            // 这里只需保证它是最新采样值，**不再做周期性 seekTo 吸附**
                            // —— 吸附会清空屏上弹幕，表现就是「弹幕闪一下又没了」。
                            videoNow = pos
                            // 进度条每 250ms 刷（要平滑），但文本一秒才变一次，
                            // 所以只在整秒变化时才做字符串拼接与 setText
                            if (newUi != null) newUi?.onProgress(pos, videoAll, isPlaying)
                            else videoProgress?.progress = pos
                            val sec = pos / 1000
                            if (sec != videoNowLastSec) {
                                videoNowLastSec = sec
                                if (newUi == null) textProgress?.text = StringUtil.toTime(sec) + "/" + progressStr
                            }
                        }
                    }
                    // 尺寸晚到 / 中途变化（旋转信息后到、换分辨率、onPrepared 时为 0）：
                    // 把 state 当唯一数据源，真正变化时重摆画面。这是「画面被拉伸铺满整屏」
                    // 的兜底 —— 以前 state 里的尺寸更新没有任何消费者。
                    applyVideoSizeFromState(st)
                    // 真值兜底：isPlaying 是「保持亮屏」的判据，必须跟播放器实际状态对齐。
                    // 只靠各处显式赋值会漏（例如 start() 被调用但播放器已经自己停了）。
                    val realPlaying = playerBridge.isPlaying
                    if (realPlaying != isPlaying) {
                        isPlaying = realPlaying
                        // 缓冲中的短暂停摆不算「暂停」：不据此弹中心键/控件层，等缓冲结束再对齐
                        if (!st.isBuffering) newUi?.syncPlayback()
                    }
                }
            }
        }

        /**
         * 按 `playerBridge.state` 里的视频尺寸重摆画面（幂等，可反复调用）。
         *
         * 以前只在 `onPrepared` 里读一次尺寸：容器元数据没带分辨率（`probesize` / `analyzeduration`
         * 压得很小、非 MP4 流）时 `videoWidth/videoHeight` 为 0，`adjustVideoSize()` 静默早退，
         * TextureView 就留在 `MATCH_PARENT` —— 用户看到的就是「画面被强行拉伸铺满整屏」。
         * 而 `IjkPlayerBridge` 的 `setOnVideoSizeChangedListener` 虽然会更新 state，
         * mediacodec 路径下却基本不会再补发尺寸，所以这里**必须**把 state 当唯一数据源，
         * 播放期间每轮采样都检查一次（真正变化才重摆）。
         *
         * 旋转 90/270 时交换宽高：容器给的是未旋转尺寸，解码器出的是旋转后的帧
         * （`mediacodec-auto-rotate=1` + `ffpipenode_android_mediacodec_vdec.c` 的
         * `frame_rotate_degrees` 分支），不交换同样表现为「比例被拉伸」。
         */
        private fun applyVideoSizeFromState(st: PlayerState) {
            val rotated = ShortVideoLayoutMath.swapsWidthHeight(st.rotationDegrees)
            val width = if (rotated) st.videoHeight else st.videoWidth
            val height = if (rotated) st.videoWidth else st.videoHeight
            val known = width > 0 && height > 0
            if (known) fallbackRatio = width.toFloat() / height.toFloat()

            if (known) {
                videoWidth = width
                videoHeight = height
                if (width == appliedVideoWidth && height == appliedVideoHeight) return
                appliedVideoWidth = width
                appliedVideoHeight = height
                Logu.v(
                    "ShortVideo",
                    "画面尺寸: ${width}x$height（旋转 ${st.rotationDegrees}°，" +
                        "区域 ${itemView.width}x${itemView.height}）"
                )
            } else {
                // 尺寸确实未知：先用退化比例占位，别把画面拉满整屏；
                // 尺寸晚到时下一轮采样会再进来纠正。
                videoWidth = 0
                videoHeight = 0
                appliedVideoWidth = 0
                appliedVideoHeight = 0
            }
            adjustVideoSize()
        }

        /**
         * 按当前 [videoWidth]/[videoHeight]（未知时按 [fallbackRatio]）在可用区域内等比居中。
         *
         * 可用区域优先取 `itemView` 实测尺寸（含界面边距/系统栏），还没量出来就用
         * BaseActivity 算好的内容区尺寸；不能用整屏尺寸，否则开了界面边距/圆屏后画面会被裁。
         */
        private fun adjustVideoSize() {
            val texture = textureView ?: return
            val params = texture.layoutParams as? FrameLayout.LayoutParams ?: return

            val areaW = if (itemView.width > 0) itemView.width else activity.contentWidth
            val areaH = if (itemView.height > 0) itemView.height else activity.contentHeight
            if (areaW <= 0 || areaH <= 0) return

            val ratio =
                if (videoWidth > 0 && videoHeight > 0) videoWidth.toFloat() / videoHeight.toFloat()
                else fallbackRatio
            // 用户手动旋转 90/270 后视觉上的宽高比反过来（反馈 #635）
            val visualRatio = if (ShortVideoLayoutMath.isQuarterTurn(currentRotation)) 1f / ratio else ratio

            // 尺寸计算是纯逻辑（`ShortVideoLayoutMath`，有 JVM 单测）：这里只负责取区域、
            // 写 layoutParams 并居中。圆屏直径取屏幕短边——圆屏手表是方形屏，短边即直径；
            // 非方形的手机/模拟器上取长边（例如 1440x2560 的 2560）会算出比屏幕还大的内接矩形。
            val visual =
                if (activity.roundAdapted) {
                    ShortVideoLayoutMath.fitRound(
                        visualRatio, minOf(activity.screenWidth, activity.screenHeight), areaW, areaH
                    )
                } else {
                    ShortVideoLayoutMath.fit(visualRatio, areaW, areaH)
                } ?: return
            // 返回的是 TextureView 旋转前的布局宽高：手动旋转 90/270 时与视觉宽高互换
            val size = ShortVideoLayoutMath.rotatedLayoutSize(visual[0], visual[1], currentRotation)

            val width = size[0]
            val height = size[1]
            if (params.width == width && params.height == height) return

            params.width = width
            params.height = height
            params.gravity = Gravity.CENTER
            texture.layoutParams = params
            // 新的 layoutParams 要等下一帧布局才生效；缩放矩阵的 pivot 取 view 宽高，
            // 必须等布局完成后再重算，否则处于双指缩放状态时重摆会把画面推出中心。
            texture.post { applyScale() }
        }

        /**
         * 重算这一页顶栏的双击伪装手势：开着就装，关掉就摘。
         *
         * 短视频页的顶栏在 RecyclerView 的 item 里，`BaseActivity` 的 `findViewById(R.id.top)`
         * 找不到它，所以这一页必须自己接。`DisguiseGesture.install` 内部会判开关，
         * 但**已装上的触摸层不会自动消失**，所以关闭时还要显式 `detach`——
         * 否则单击顶栏会一直多等一个双击判定窗口。
         */
        fun isNewUi(): Boolean = newUi != null

        fun syncDisguiseGesture() {
            if (DisguisePrefs.isEnabled()) DisguiseGesture.install(activity, top)
            else DisguiseGesture.detach(top)
        }

        fun play() {
            if (activity.speakerWarnPending || paused || !isActive) return
            // 还没 prepare 时 `start()` 是空操作，但以前这里仍把 isPlaying 标成 true：
            // 它是「保持亮屏」的判据，于是取流 / prepare 失败或还没完成时窗口会一直挂着
            // KEEP_SCREEN_ON。真正起播交给 onPrepared 的 isActive 分支。
            if (!isPrepared) {
                isPlaying = false
                return
            }
            // 起播前把画面通道再确认一次：回滑回来时 surface 可能刚被摘掉或还没挂上，
            // 直接 start() 只会播出声音、画面停在黑帧（反馈 #167）
            ensureSurfaceReady()
            startMonitoredPlayback()
            // 每次真正开始出声都补发一次增益：setVolume 打在没有播放器实例时是空操作（#373）
            reapplyVolumeGain()
            isPlaying = true
            newUi?.syncPlayback()
            buttonVideo?.setImageResource(R.drawable.btn_player_pause)
            playIcon.visibility = View.GONE
            danmakuManager?.resume()
        }

        fun pause() {
            paused = true
            stopMonitoring()
            try {
                playerBridge.pause()
            } catch (e: Exception) {
                Logu.e("ShortVideo", "暂停播放器异常: ${e.message}")
            }
            isPlaying = false
            newUi?.syncPlayback()
            try {
                buttonVideo?.setImageResource(R.drawable.btn_player_play)
                playIcon.visibility = View.VISIBLE
            } catch (e: Exception) {
                Logu.e("ShortVideo", "更新UI异常: ${e.message}")
            }
            try {
                danmakuManager?.pause()
            } catch (e: Exception) {
                Logu.e("ShortVideo", "暂停弹幕异常: ${e.message}")
            }
        }

        fun resume() {
            if (activity.speakerWarnPending || !isActive) return
            paused = false
            if (playerReady && !isPrepared && !startFailed) startPrepareWatchdog(feedRelay.generation)
            if (isPrepared) {
                // 手动点播放 / 回前台续播：surface 可能还没挂回来，先补好通道再 start，
                // 否则只有声音没有画面（反馈 #167）
                ensureSurfaceReady()
                // 已经播到结尾（自动接续失败停住的情况）：先回到开头，否则 start() 会立刻再次触发完成
                if (videoAll > 0 && videoNow >= videoAll - 250) {
                    playerBridge.seekTo(0)
                    danmakuManager?.seekTo(0)
                }
                resetStallBaseline()
                startMonitoredPlayback()
                // 回滑回来 / 回前台续播也补发一次：播放器可能在这期间被重建过，增益会是满格（#373）
                reapplyVolumeGain()
                isPlaying = true
                buttonVideo?.setImageResource(R.drawable.btn_player_pause)
                playIcon.visibility = View.GONE
                newUi?.syncPlayback()
                danmakuManager?.resume()
            }
        }

        /**
         * 设置页面活跃状态。当页面变为活跃时恢复播放，变为非活跃时暂停。
         */
        fun setActive(active: Boolean) {
            // Swiping away during a pending re-fetch invalidates the result. Ordinary prepared
            // pages retain their paused player and can be resumed without a network request.
            if (!active && sourceLoading) {
                feedRelay.advance()
                sourceLoading = false
                if (!playerReady) {
                    startFailed = sourceRefreshPending
                    lastBufferingVisible = false
                    bufferingIndicator.visibility = View.GONE
                    playIcon.visibility = View.VISIBLE
                }
                sourceRefreshPending = false
            }
            if (active && !isActive) paused = false
            isActive = active
            if (!active) cancelBarTimeout()
            if (active && newUi == null) renderBars(activity.isBottomControlVisible)
            if (active && paused) return
            if (active) {
                if (playerReady && !isPrepared && !startFailed) startPrepareWatchdog(feedRelay.generation)
                // 回滑回到这一页：它的 surface 可能已经随页面 detach 被摘掉，
                // 这里先把画面通道补好再决定起播，否则 start() 出的是黑帧（反馈 #167）
                ensureSurfaceReady()
                if (isPrepared && !isPlaying && !activity.speakerWarnPending) {
                    resetStallBaseline()
                    startMonitoredPlayback()
                    reapplyVolumeGain()
                    isPlaying = true
                    buttonVideo?.setImageResource(R.drawable.btn_player_pause)
                    playIcon.visibility = View.GONE
                    danmakuManager?.resume()
                }
            } else {
                stopMonitoring()
                isSeeking = false
                if (isPlaying || playerBridge.state.value.isPlaying) {
                    playerBridge.pause()
                    isPlaying = false
                    buttonVideo?.setImageResource(R.drawable.btn_player_play)
                    playIcon.visibility = View.VISIBLE
                    danmakuManager?.pause()
                }
            }
            newUi?.syncPlayback()
        }

        fun wantsPlayback(): Boolean = isActive && !paused && !startFailed &&
            (sourceLoading || (playerReady && !isPrepared) || playerBridge.state.value.isPlaying)

        fun isPlaying(): Boolean {
            return isPlaying
        }

        fun releasePlayer() {
            resetWatchdog()
            paused = false
            isSeeking = false
            currentItem = null
            boundItem = null
            sourceLoading = false
            sourceRefreshPending = false
            startFailed = false
            cancelPendingDanmakuLoad()
            isLoadingDanmaku = false
            startupRecovery.reset()
            attemptedUrls = emptyList()
            renderedFrame = false
            feedRelay.close()
            newUi?.release()
            newUi = null
            stateJob?.cancel()
            stateJob = null

            try {
                danmakuManager?.release()
            } catch (e: Exception) {
                Logu.e("ShortVideo", "释放弹幕异常: ${e.message}")
            }
            danmakuManager = null
            danmakuView = null

            try {
                playerBridge.release()
            } catch (e: Exception) {
                Logu.e("ShortVideo", "释放播放器异常: ${e.message}")
            }
            playerReady = false
            textureView?.surfaceTextureListener = null
            releaseTextureSurface()
            needsRepaint = false
            textureView = null
            isPrepared = false
            isPlaying = false
            cancelBarTimeout()
            isActive = false
            currentScale = 1.0f
            // 尺寸随播放器一起作废：holder 会被复用，留着上一条的尺寸会让下一次
            // updateVideoSize() 用错比例（去重字段也要一起清）。
            videoWidth = 0
            videoHeight = 0
            appliedVideoWidth = 0
            appliedVideoHeight = 0
            fallbackRatio = ShortVideoLayoutMath.DEFAULT_RATIO
            // 若在"转圈可见"状态下被回收，必须同步复位，否则指示器会一直转到下次 initPlayer
            lastBufferingVisible = false
            bufferingIndicator.visibility = View.GONE
            videoNowLast = -1
            videoNowLastSec = -1

            hideBottomRunnable?.let { mainHandler.removeCallbacks(it) }
            hideBottomRunnable = null
            hideVolumeRunnable?.let { mainHandler.removeCallbacks(it) }
            hideVolumeRunnable = null

            videoContainer.removeAllViews()
        }

        /** 可用区域尺寸变了：从 state 现取尺寸重摆一次（`onConfigurationChanged` 会转过来）。 */
        fun updateVideoSize() {
            applyVideoSizeFromState(playerBridge.state.value)
        }
    }

    companion object {
        private const val TAG = "ShortVideoAdapter"

        /** 首帧出后再等这么久才加载弹幕，错开起播最吃 CPU/带宽的那一段。 */
        private const val DANMAKU_LOAD_DELAY_MS = 600L

        /** 起播迟迟不 prepared 的兜底超时（弱网代理吊死时 IJK 不会自己报错）。 */
        private const val PREPARE_TIMEOUT_MS = 14_000L

        /** 弱网起播超时：几十 KB/s 下首段与首字节都要等，不能按正常网速掐断慢速下载。 */
        private const val PREPARE_TIMEOUT_WEAK_MS = 35_000L

        private fun prepareTimeoutMs(): Long =
            if (WeakNetworkMonitor.isWeakOrOffline()) PREPARE_TIMEOUT_WEAK_MS else PREPARE_TIMEOUT_MS

    }
}
