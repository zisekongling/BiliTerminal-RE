package com.RobinNotBad.BiliClient.activity.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.AnimationDrawable
import android.graphics.drawable.Drawable
import android.media.AudioDeviceCallback
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.util.DisplayMetrics
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.ViewPointAdapter
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.event.SnackEvent
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.InteractionVideoData
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.model.ViewPoint
import com.RobinNotBad.BiliClient.player.AudioFocusPolicy
import com.RobinNotBad.BiliClient.player.DashCloudConfig
import com.RobinNotBad.BiliClient.player.DashPlaybackProxy
import com.RobinNotBad.BiliClient.player.DashPreload
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy
import com.RobinNotBad.BiliClient.player.DashSettings
import com.RobinNotBad.BiliClient.player.DanmakuLoadPolicy
import com.RobinNotBad.BiliClient.player.DanmakuManager
import com.RobinNotBad.BiliClient.player.DanmakuStreamLoader
import com.RobinNotBad.BiliClient.player.PlayQueue
import com.RobinNotBad.BiliClient.player.PlaySessionStore
import com.RobinNotBad.BiliClient.player.PlayerButtonSlots
import com.RobinNotBad.BiliClient.player.PlayerDefaults
import com.RobinNotBad.BiliClient.player.PlayerErrorPolicy
import com.RobinNotBad.BiliClient.player.PlayerNewUiController
import com.RobinNotBad.BiliClient.player.PlayerSeekCancelHitPolicy
import com.RobinNotBad.BiliClient.player.PlayerSpeedPolicy
import com.RobinNotBad.BiliClient.player.PlayerSurfaceBinder
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.player.PlayerVolumePolicy
import com.RobinNotBad.BiliClient.player.SeekSettleHoldPolicy
import com.RobinNotBad.BiliClient.player.SwipeSeekPlayheadPolicy
import com.RobinNotBad.BiliClient.player.ViewPointSkip
import com.RobinNotBad.BiliClient.player.VodPrepareTimeoutPolicy
import com.RobinNotBad.BiliClient.service.PlaybackService
import com.RobinNotBad.BiliClient.ui.widget.HighEnergyProgressBar
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.KeyActionBinder
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.view.EditorEnterKeyGuard
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.google.android.material.snackbar.Snackbar
import java.io.File
import java.util.Timer
import kotlin.math.abs
import master.flame.danmaku.controller.IDanmakuView
import okhttp3.WebSocket
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * 普通播放器的 Android 入口与运行时状态。各功能文件使用此实例作为接收者，
 * 保留原本的初始化次序、线程与回调生命周期，不各自复制一份播放状态。
 */
class PlayerActivity : Activity(), IMediaPlayer.OnPreparedListener, OptionalFeatures.ResolveHintHost {
    /** 可选输入模块通过反射调用，只负责应用页面已有的缩放限制。 */
    @androidx.annotation.Keep
    fun scaleContentBy(factor: Float): Boolean {
        if (!factor.isFinite() || factor <= 0f) return false
        if (!::layout_video.isInitialized || layout_video.visibility != View.VISIBLE ||
            !SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true) ||
            !PlayerLockPolicy.scaleAllowed(lockPhase) ||
            (::layout_card_bg.isInitialized && layout_card_bg.visibility == View.VISIBLE)
        ) return false
        val current = PlayerZoomPolicy.clampScale(layout_video.scaleX)
        return applyVideoScale(current, PlayerZoomPolicy.clampScale(current * factor))
    }

    // @Volatile：PlaybackService 的定时线程会读它（见下方「后台播放服务（PlaybackService）状态桥」），
    // 不加的话主线程写的值不保证被服务线程看见。
    @Volatile
    internal var destroyed = false

    internal var ijkPlayer: IjkMediaPlayer? = null
    internal var mDanmakuView: IDanmakuView? = null
    // 弹幕配置/解析/回调统一交给 DanmakuManager（方案 B），Activity 只保留视图引用做显隐与布局
    internal var danmakuManager: DanmakuManager? = null

    internal var surfaceView: SurfaceView? = null
    internal var textureView: TextureView? = null
    // Surface 就绪改为事件回调：取代原来「每 200ms 轮询 surface」的 surfaceTimer。
    // 原实现每次 setDisplay()（首播/切清晰度/切分页/切听视频模式）都要新建一个 Timer 线程，
    // 且 surface 未就绪时最长要等满一个轮询周期（200ms）才开始 prepareAsync，直接拖慢首帧。
    internal var surfaceBinder: PlayerSurfaceBinder? = null

    internal val subtitleController = PlayerSubtitleController(
        activity = this,
        isOnlineVideo = { isOnlineVideo },
        aid = { aid },
        cid = { cid },
        danmakuFile = { danmakuFile },
        subtitleText = { text_subtitle },
        subtitleButton = { btn_subtitle },
        card = { card_subtitle },
        cardScrim = { layout_card_bg }
    )

    internal lateinit var layout_control: RelativeLayout
    internal lateinit var layout_top: RelativeLayout
    internal lateinit var layout_video: RelativeLayout
    internal lateinit var layout_card_bg: RelativeLayout
    internal lateinit var layout_audio_only: RelativeLayout
    internal lateinit var layout_speed: LinearLayout
    internal lateinit var right_control: LinearLayout
    internal lateinit var loading_info: LinearLayout
    internal lateinit var bottom_buttons: RelativeLayout
    // 槽位容器：按钮放哪几个、怎么排，由用户布局决定（见 player/PlayerButtonSlots.kt）
    internal lateinit var button_pool: LinearLayout
    internal lateinit var left_column_slots: LinearLayout
    internal lateinit var left_group_scroll: HorizontalScrollView
    internal lateinit var left_group_slots: LinearLayout
    internal lateinit var right_column_slots: LinearLayout
    internal lateinit var right_group_scroll: HorizontalScrollView
    internal lateinit var right_group_slots: LinearLayout
    internal lateinit var bottom_left_slots: LinearLayout
    internal lateinit var bottom_right_slots: LinearLayout
    internal lateinit var bottom_group_scroll: HorizontalScrollView
    internal lateinit var bottom_group_slots: LinearLayout
    internal var buttonSlots: PlayerButtonSlots? = null

    /** 四个区的容量是否已经按这台机器的实际可用尺寸量过（反馈 #453，一次页面生命周期里只量一次）。 */
    internal var capacityResolved = false
    internal var newPlayerUi: PlayerNewUiController? = null

    /**
     * 封面色取色的 Glide 目标。
     *
     * 必须持有引用：`Glide.with(applicationContext)` 的 RequestManager 是进程级的，不随本页销毁自动
     * 清理；匿名 target 不 clear 会让资源一直处于 acquired 状态，触发 Glide 的
     * `Cannot recycle a resource while it is still acquired`（控制台崩溃 #402/#403/#409/#411）。
     */
    internal var coverTintTarget: CustomTarget<Bitmap>? = null
    internal lateinit var card_subtitle: LinearLayout
    internal lateinit var card_danmaku_send: LinearLayout
    /** 「跳到指定时间」的页内输入卡片（QQ#9；26.11.14 从独立 Activity 改成与发弹幕同构的卡片）。 */
    internal lateinit var card_jump_time: LinearLayout
    internal lateinit var jump_time_edit: EditText
    internal lateinit var card_page_selector: LinearLayout
    internal lateinit var card_quality_selector: LinearLayout
    internal lateinit var card_viewpoint_selector: LinearLayout

    internal lateinit var img_loading: ImageView
    internal var anim_loading: AnimationDrawable? = null
    internal lateinit var btn_control: ImageButton
    internal lateinit var btn_danmaku: ImageButton
    internal lateinit var btn_loop: ImageButton
    internal lateinit var btn_rotate: ImageButton
    internal lateinit var btn_subtitle: ImageButton
    internal lateinit var btn_danmaku_send: ImageButton

    internal lateinit var btn_audio_only: ImageButton
    internal lateinit var btn_page_selector: ImageButton
    internal lateinit var btn_auto_next: ImageButton
    internal lateinit var btn_quality: ImageButton
    internal lateinit var btn_viewpoint: ImageButton
    internal lateinit var btn_debug: ImageButton
    internal lateinit var lock_btn: ImageButton
    internal lateinit var lock_overlay: View
    internal lateinit var left_control: LinearLayout
    /** 锁定期间锁定按钮的落脚点（root 层，压在 lock_overlay 之上）；见 [parkLockButton]。 */
    internal lateinit var lock_holder: FrameLayout
    /** 当前生效的按钮布局；锁定态要靠它判断锁定按钮被摆在哪一区。 */
    internal var playerUiLayout: PlayerUiLayout.Layout = PlayerUiLayout.DEFAULT
    /** 播放器菜单里的「跳到指定时间」（QQ#9）；非直播时由 onPrepared 置为可见。图标按钮，文字在 contentDescription。 */
    internal lateinit var jump_time_btn: ImageButton
    internal lateinit var seekbar_progress: HighEnergyProgressBar
    internal lateinit var seekbar_speed: SeekBar
    internal lateinit var text_progress: TextView
    /**
     * 直播间「刷新」键（控制台反馈）：直播时顶替进度条的那颗小胶囊，只在直播页出现。
     *
     * 存在的理由：直播从后台切回时会从切出那一帧继续播、不是最新帧，回前台的自动重连
     * 也不保证落在最新位置，用户需要一颗能手动校准的键（见 [refreshLiveStream]）。
     */
    internal lateinit var btn_live_refresh: TextView
    /** 连播队列按钮：图标按钮，当前模式写在 contentDescription 里（见 [updateQueueModeButton]）。 */
    internal lateinit var queue_mode_btn: ImageButton
    /**
     * G02 ±N 秒快退 / 快进按钮（26.11.13）。
     *
     * 文字按钮：格子里的文字是「«10s / 10s»」，步长来自设置 [SettingsKeys.PLAYER_SEEK_STEP_SECONDS]，
     * 每次 [refreshSeekButtons] 重算。直播没有时间点，onPrepared 的直播分支统一置 GONE。
     */
    internal lateinit var seek_back_btn: TextView
    internal lateinit var seek_forward_btn: TextView

    /**
     * 26.11.15 新增的 7 个动作类按钮：睡眠定时 / 点赞 / 投币 / 收藏 / 下载 / 上一个 / 下一个。
     *
     * 它们没有可调设置，点一下直接产生动作（或弹出本页共用的一张 [action_card]）。
     * 默认都不占槽位——收在「更多」收纳格里，用户想固定住再自己摆出来。
     */
    internal lateinit var btn_sleep_timer: ImageButton
    internal lateinit var btn_like: ImageButton
    internal lateinit var btn_coin: ImageButton
    internal lateinit var btn_favorite: ImageButton
    internal lateinit var btn_download: ImageButton
    internal lateinit var btn_prev_video: ImageButton
    internal lateinit var btn_next_video: ImageButton

    /** 放大（反馈 #293）：默认连收纳格都不进，用户摆进槽位才出现；图标随放大状态换。 */
    internal lateinit var btn_zoom: ImageButton

    /**
     * [refreshZoomIcon] 上次画出来的放大状态。
     *
     * 缩放过程中 [clampVideoOffset] 会被反复调用（每一帧捏合都调一次），图标状态没变时不该再
     * 去 setImageResource——那会白白重新生成一次 Drawable 再重绘。null 表示还没画过。
     */
    internal var zoomIconZoomed: Boolean? = null

    /** 睡眠定时 / 投币 / 收藏共用的那张卡片（标题与按钮行都在代码里填）。 */
    internal lateinit var action_card: LinearLayout
    internal lateinit var action_card_title: TextView
    internal lateinit var action_card_options: LinearLayout

    /** 点赞状态：`null` 表示还没查过 relation 接口，第一次点会先查再写。 */
    internal var liked: Boolean? = null

    /** 睡眠定时：剩下的分钟数（0 = 没设定）与那次待执行的暂停任务。 */
    internal var sleepTimerMinutes: Int = 0
    internal var sleepTimerRunnable: Runnable? = null
    internal lateinit var text_online: TextView
    internal lateinit var text_volume: TextView
    internal lateinit var loading_text0: TextView
    internal lateinit var loading_text1: TextView
    internal lateinit var text_speed: TextView
    internal lateinit var text_newspeed: TextView

    internal val batteryUi = PlayerBatteryUi(
        activity = this,
        handler = { mainHandler },
        destroyed = { destroyed },
        cardOpen = { ::layout_card_bg.isInitialized && layout_card_bg.visibility == View.VISIBLE },
        playback = {
            PlayerBatteryUi.Playback(
                audioOnly = isAudioOnlyMode,
                localAudioFile = isLocalAudioFile,
                live = isLiveMode,
                prepared = isPrepared,
                locked = PlayerLockPolicy.isLocked(lockPhase),
            )
        },
        switchToAudioOnly = ::toggleAudioOnlyMode,
    )

    /**
     * 「无极调音」弹层（`layout_volume`）：软件增益滑条 0~100%，长按音量 +/- 打开。
     *
     * 与 [text_volume]（系统媒体音量提示）是两套东西：短按音量键仍调系统音量，
     * 长按弹这个滑条调播放器自己的输出电平（见 [applyVolumeGain]）。
     */
    internal lateinit var layout_volume: LinearLayout
    internal lateinit var seekbar_volume: SeekBar
    internal lateinit var text_volume_title: TextView
    internal lateinit var text_newvolume: TextView

    /** 当前软件增益（百分比 0~100），唯一真相；换算/钳制见 [PlayerVolumePolicy]。 */
    internal var volumeGainPercent = PlayerVolumePolicy.DEFAULT_PERCENT

    /** 这一次是「静音播放」进来的（详情页按钮或「默认静音播放」）：只影响本次播放，不落盘。 */
    internal var silentStart = false

    /** 静音起播后用户动过调音（滑条 / 音量键 / 数值输入）：动了才允许把增益落盘。 */
    internal var volumeTouchedByUser = false

    /** 被「静音播放」置零的系统媒体音量原值；-1 = 没有待还原的值。 */
    internal var mutedSystemVolume = -1

    /** 调音面板为「听准音量」暂停了视频：收起面板时要恢复播放。 */
    internal var pausedByVolumePanel = false

    /** 静音起播的提示只说一次：切清晰度/重试会重建播放器再走一遍 onPrepared。 */
    internal var silentHintShown = false

    /** 未连耳机外放提醒（反馈 #501）：每次进播放页只判一次；弹窗等待期间暂停起播。 */
    internal var speakerWarnChecked = false
    internal var awaitingSpeakerConfirm = false
    /** 只当「可关闭的句柄」用：弹窗本身一律由 [TerminalDialog.actionList] 造，这里存基类即可。 */
    internal var speakerWarnDialog: android.app.Dialog? = null
    /** 「仅蓝牙」档（反馈 #460）要跟着蓝牙插拔重算增益，这个回调句柄在 onDestroy 里注销。 */
    internal var audioDeviceCallback: AudioDeviceCallback? = null

    @JvmField var text_title: TextView? = null
    internal lateinit var text_subtitle: TextView
    internal lateinit var text_audio_title: TextView
    internal lateinit var text_audio_subtitle: TextView

    internal var progressRunnable: Runnable? = null
    internal var speedTimer: Timer? = null
    internal var loadingRunnable: Runnable? = null
    internal var onlineTimer: Timer? = null
    internal var mainHandler: Handler? = null

    internal var speedHintOriginalParent: ViewGroup? = null
    internal var speedHintOriginalIndex: Int = -1
    internal var speedHintOriginalLp: ViewGroup.LayoutParams? = null

    /** 影子按钮的状态对齐定时器（同一按钮放多份时才有活干，见 [PlayerButtonSlots.syncMirrors]）。 */
    internal var mirrorSyncTimer: Runnable? = null
    internal var resizePostRunnable: Runnable? = null // 改变视频尺寸后的位置延时修正，避免快速旋转时叠加
    internal var video_url: String? = null
    internal var danmaku_url: String = ""
    internal val mediaControls = PlayerMediaControls(this, ::playbackNotificationEnabled)

    /**
     * 连播队列（顺序/倒序/随机/单曲），来源为当前页的 pagenames/cids 或懒加载的 UP 主投稿。
     *
     * null 表示"没有可连播的列表"：单条视频、或列表只有一项且没加载 UP 主投稿时。
     * 队列与虚拟合集层（[returnPlaylist]、[enterCollectionPlaylist]）是并存的两层：
     * 后者决定"当前能切哪些 P"，本队列只决定"播完之后下一个是谁"。
     */
    internal val queueSession = PlayerQueueSession()
    internal val queueSources = PlayerQueueSources(this)
    internal val playQueue: PlayQueue? get() = queueSession.queue

    /** 上一次播放会话落盘的时间（墙钟），用于 15 秒节流 */
    internal var lastSessionSaveAt = 0L

    /**
     * 直播的"实际看了多久"（毫秒）。直播没有进度可续，但看过 5 秒以上仍值得给「继续播放」
     * 一个回直播间的入口。
     *
     * 只在 [progressChange] 的播放分支里按墙钟累计：暂停/缓冲时那个循环会停掉，
     * 恢复后的第一拍间隔超过 [LIVE_WATCH_TICK_GAP_MS] 就只当重新计时，不把停着的那段算进来。
     */
    internal var liveWatchedMs = 0L
    internal var liveWatchTickAt = 0L

    /**
     * 弹幕分段窗口加载器（批次 2，见 [DanmakuStreamLoader]）。
     *
     * 与 [danmakuManager] 同生命周期：`bindDanmakuView()` 里创建、`releaseDanmaku()` 里释放。
     * 旧链路是"整段视频的 6 分钟分段全下完"；窗口链路只保证当前位置前后各 2 段，
     * 首窗口失败时由调用方回退整段/XML 链路。
     */
    internal var danmakuStreamLoader: DanmakuStreamLoader? = null

    @Volatile // 被 PlaybackService 定时线程读（serviceIsPlaying）
    internal var isPlaying: Boolean = false
    // 主线程写、弹幕渲染线程读（见 bindDanmakuView 里的位置回调），必须 volatile，
    // 否则弹幕线程可能长时间读到过期的 true，继续把重建窗口期的脏位置灌进 DanmakuTimer
    // 另：PlaybackService 的定时线程也会读它（serviceIsPlaying），同样需要可见性保证
    @Volatile
    internal var isPrepared: Boolean = false
    internal var hasDanmaku: Boolean = false

    /**
     * 第三方弹幕（弹弹play）标记：换源播放时私有侧带 `third_party_danmaku=true`，
     * 弹幕 XML 由私有侧异步准备好后再回灌（见 [applyThirdPartyDanmaku]）。
     * 置位时本页**不下载** B 站弹幕，也不显示发送弹幕按钮。
     */
    internal var thirdPartyDanmaku = false
    internal var thirdPartyDanmakuBgmId = 0L
    internal var thirdPartyDanmakuEpisode = 0
    internal var thirdPartyDanmakuTitle: String? = null
    internal var thirdPartyDanmakuAltTitle: String? = null
    internal var isOnlineVideo: Boolean = false
    internal var isLiveMode: Boolean = false

    // ---- Surface 重建 / 暂停态重绘 / 直播后台恢复状态 ----
    internal var isInForeground: Boolean = false
    internal var surfaceDetached: Boolean = false
    internal var pausedByBackground: Boolean = false
    internal var liveWentBackground: Boolean = false
    internal var liveReconnectDeferred: Boolean = false
    internal var liveReconnectGeneration: Int = 0
    internal var isBuffering: Boolean = false
    internal var bufferingStartPosMs: Int = 0
    internal var bufferingAdvanceTicks: Int = 0
    internal var pausedSurfaceRepainting: Boolean = false
    internal var pausedSurfaceRepaintGeneration: Int = 0
    internal var pausedSurfaceRepaintTimeout: Runnable? = null
    internal var pausedSurfaceRepaintStartMs: Long = 0L
    internal var vodWentBackgroundWhilePaused: Boolean = false
    internal var livePrepareWatchdog: Runnable? = null
    internal var liveUrlRefreshedInCycle: Boolean = false
    /** 上次被接受的「手动刷新直播流」时刻（`SystemClock.elapsedRealtime()`，0 = 还没点过），见 [refreshLiveStream]。 */
    internal var liveRefreshTapMs: Long = 0L

    // ---- 点播回前台续播（反馈 #524）----
    /**
     * 「用户或别的应用主动暂停过」：回前台不得自动续播。
     *
     * 覆盖通知栏/手表媒体卡片暂停、播放键与双击、睡眠定时、音量面板、音频焦点丢失、退出收尾；
     * 只有 onPause 的后台策略暂停不算（那条路给 [playerPause] 传 byBackgroundPolicy = true）。
     * 回前台决策后与 [playerResume] 里清掉。
     */
    internal var autoResumeVetoed: Boolean = false
    /** 回前台续播后的「出帧看门狗」：迟迟没有画面就按既有手段重建播放器，别停在黑屏。 */
    internal var vodResumeWatchdog: Runnable? = null
    internal var vodResumeWatchdogGeneration: Int = 0
    /** 续播后是否收到过渲染帧回调。 */
    internal var vodResumeFrameRendered: Boolean = false
    /** 续播时的播放位置，用来看门狗触发时位置有没有推进。 */
    internal var vodResumeStartPosMs: Int = 0

    /**
     * 是否在等私有侧解析「备用片源」（见 OptionalFeatures.requestThirdPartyResolve）。
     *
     * 这类播放请求本身没有 url：私有侧只带「片名 + 第几集」进来，播放页先照常初始化、
     * 停在载入中，等解析出真正的地址后再 setDisplay。
     */
    internal var waitingThirdPartySource: Boolean = false
    internal var isSeeking: Boolean = false
    internal var firstFrameSeen = false
    internal var firstFrameStartPosition: Int? = null
    internal var firstFrameRetryUsed = false
    internal var danmakuPausedForBackground: Boolean = false
    internal var autoAudioOnlyForBackground: Boolean = false
    internal var pendingInternalResumeMs: Long = -1L
    internal var lastProgressTextSec: Int = -1
    internal var lastProgressTextSaved: Long = -1L
    internal var lastProgressTextTotalMs: Long = -1L
    internal var lastProgressTextRound: Boolean = false
    internal var isDanmakuVisible: Boolean = false

    /**
     * 最近一次「有意跳转」的目标位置，配合 [seekSettleUntilMs] 只给回跳守卫用。
     *
     * -1 表示还没发生过任何有意跳转。写入口只有 [markSeekTarget] 一处。
     */
    internal var intendedSeekTargetMs: Int = -1

    /**
     * 有意跳转的「静默截止时刻」（[android.os.SystemClock.elapsedRealtime]）。
     *
     * 存在的理由：`markSeekTarget` 只是把 `video_now` 改成新位置，而 IJK 的 seek 是**异步**的。
     * 落地前的那一两拍 `progressChange` 读到的还是旧位置，于是 `previousVideoNow` 被推高、
     * 下一拍照常比较出一次「倒退」——补 `markSeekTarget` 本身并不足以消掉那条假回跳日志
     * （控制台反馈 #297 里那行 `播放位置回跳>从 14798ms 退到 0ms`）。
     */
    internal var seekSettleUntilMs: Long = 0L

    /**
     * 最近一次有意跳转**发起时**的位置（毫秒），配合 [intendedSeekTargetMs] 判断读数落在目标哪一侧。

     * -1 表示没有待落地的跳转。写入口只有 [markSeekTarget]。
     */
    internal var seekHoldFromMs: Int = -1

    /**
     * 「钉住目标位置」的截止时刻（[android.os.SystemClock.elapsedRealtime]），见 [SeekSettleHoldPolicy]。
     *
     * 与 [seekSettleUntilMs] 不是一回事：那个只是「不把这段回落记成回跳」的日志静默期（1.5s），
     * 这个真的要拦住 `video_now` 的写入（最多 [SEEK_HOLD_MAX_MS]）。
     */
    internal var seekHoldUntilMs: Long = 0L

    /** 播放页触摸锁定的当前状态（状态转移见 [PlayerLockPolicy]）。 */
    internal var lockPhase = PlayerLockPolicy.Phase.UNLOCKED

    /** 锁定期间被拦下的 [finish]，解锁后补执行，避免系统主动的退出请求被永久吞掉。 */
    internal var pendingFinish = false
    internal var isAudioOnlyMode = false
    internal var isLocalAudioFile = false

    /**
     * 当前这个「听视频模式」是不是因为这份本地缓存只有音轨才自动打开的（反馈 #325）。
     *
     * 有它才能安全地退出：缓存文件夹连播时，从纯音频切到视频要自动回落成视频模式；
     * 但用户自己点开听视频模式看普通视频时，换页不能替他做主关掉。
     */
    internal var audioOnlyForcedByFile = false
    internal var audioTrackUrl: String? = null // DASH外部音频轨道
    internal var audioPlayer: android.media.MediaPlayer? = null // 外部音频播放器

    /**
     * 当前这份本地缓存是不是「音轨分离」——此刻倍速被锁在 1x（反馈 #231）。
     *
     * 为什么必须锁：双文件的音频挂在第二路 [android.media.MediaPlayer] 上，而倍速只作用在主播放器的
     * 视频流（IJK 的 setSpeed），音轨仍按原速走。用户报的就是「倍速下音画不同步」。
     * 锁的判定与解除全在 [initAudioTrack] 里（每次重建都重新算一遍），其余入口只读它。
     */
    internal var externalAudioSpeedLocked = false

    /** 「已锁 1 倍速」的提示只弹一次，别让切清晰度这种重建反复打扰。 */
    internal var externalAudioSpeedHintShown = false

    /**
     * 是否已经向外挂音轨下发过非 1x 的倍速（PlaybackParams）。
     * 为 false 时 1x 不需要下发（MediaPlayer 默认就是 1x），避免在不支持变速的设备上一进播放页就弹回退提示。
     */
    internal var externalAudioSpeedApplied = false

    /**
     * 锁之前用户选的倍速（真值，不是档位下标）；-1 = 没记过。解锁时还回去。
     *
     * 反馈 #287 起倍速可以是任意数值（如 1.37），下标表达不了，所以这里存 Float。
     */
    internal var speedBeforeExternalAudioLock = -1f

    /**
     * 外挂音轨此刻是否真的在跑（由 [syncExternalAudioPlayback] / [playerPause] 维护）。
     *
     * 为什么不用 `MediaPlayer.isPlaying`：那是每次都要走 binder 的调用，而这个标志在
     * 250ms 定时器里每轮都要读；更关键的是它**不表达我们的意图**——静音期间这条音轨
     * 会被主动暂停（见 [AudioSeekVolumePolicy]），但"视频还在播"，两者不是一回事。
     */
    internal var externalAudioRunning: Boolean = false

    /**
     * 外部音频轨道的「seek 冷却截止时刻」（`SystemClock.elapsedRealtime()`）。
     * `MediaPlayer.seekTo` 是异步的：seek 还没落地时 `currentPosition` 仍停在旧位置，
     * 此时若继续按 800ms 偏差校正就会对同一次拖动再 seek 一遍，听感是"拖完停两次"。
     * 由 [seekToPosition] 写入，[progressChange] 的音频校正读取。
     */
    internal var audioResyncSuppressMs: Long = 0L

    /** 本次列出的附加标注点的键（与看点列表尾部一一对应，点过后回传给覆盖层）。 */
    internal var segmentHighlightKeys: List<String> = emptyList()

    companion object {
        /** `onSaveInstanceState` 保存的播放位置（毫秒），用于系统重建本页后回到原位 */
        internal const val STATE_POSITION = "player_state_position"

        /**
         * 看点卡片里「附加标注点」这一行的 [ViewPoint.type]。
         *
         * 取负数是刻意的：B 站自己的 `view_points` 用 1（片头）/2（片尾）等正数，
         * 负数不会再撞上以后新增的类型，也不会被 [ViewPointSkip.buildSegments] 的
         * `type` 判断误当成片头片尾。
         */
        internal const val VIEWPOINT_TYPE_EXT = -1

        /**
         * 「先跳播放页、再解析备用片源」的 Intent 标记（由私有侧设置）。
         *
         * 置位时 Intent 里没有 url，本页会先进入载入中，再让私有侧异步解析出地址。
         */
        internal const val EXTRA_THIRD_PARTY_PENDING = "third_party_pending"

        /**
         * 「换源播放 + 第三方弹幕」的 Intent 标记（由私有侧设置）。
         *
         * 置位时不下载 B 站弹幕，改为让私有侧按 bgm 条目 / 标题去弹弹play 拉弹幕，
         * 写好 B 站格式 XML 后通过 [applyThirdPartyDanmaku] 回灌。
         */
        internal const val EXTRA_THIRD_PARTY_DANMAKU = "third_party_danmaku"

        /** 自动恢复的最多次数，超过就只提示、交回给用户手动重试 */
        internal const val MAX_STALL_RETRY = 3

        /**
         * 弹幕整条链路都失败后的自动重试次数上限。
         *
         * 弱网下弹幕接口往往先失败、过一会儿又能通（26.11.21 反馈：视频和弹幕都在放，界面却一直
         * 弹「网络错误」）。改成静默重试，恢复后能自己把这几分钟的弹幕补回来。
         */
        internal const val DANMAKU_RETRY_LIMIT = 3

        /** 两次弹幕重试的间隔，与 DanmakuStreamLoader 的冷却时间取同一个量级。 */
        internal const val DANMAKU_RETRY_DELAY_MS = 20_000L

        /** 两次自动恢复之间的最小间隔，避免刚重建完又被判停滞 */
        internal const val STALL_RETRY_COOLDOWN_MS = 15_000L

        /**
         * seek 之后外部音频轨道偏差校正的冷却时长（毫秒）。
         * 要盖住 `MediaPlayer.seekTo` 的异步窗口：seek 完 currentPosition 才会跳到新位置，
         * 冷却太短仍会在 seek 落地前触发二次校正（重复 seek 造成可闻停顿）。
         */
        internal const val AUDIO_RESYNC_COOLDOWN_MS = 1_200L

        /**
         * 弹幕时钟偏差超过这个值就认为"媒体时钟没接上"（体检日志的判据）。
         *
         * 正常值只来自「250ms 采样 + 40ms/帧蠕动」，即 ±300ms 量级，所以 500ms 已是异常。
         */
        internal const val DANMAKU_DRIFT_ALERT_MS = 500L

        /**
         * 弹幕时钟体检日志的最小间隔（毫秒）。
         *
         * 只在偏差超标时打，且限到这个频率：日志要拼字符串 + 写文件，健康状态下不该白烧；
         * 而不限频时，媒体时钟真没接上会变成每 250ms（一个采样周期）一条。
         */
        internal const val DANMAKU_DRIFT_LOG_INTERVAL_MS = 5_000L

        /**
         * 播放位置「回跳」告警阈值（毫秒，反馈 #215）。
         *
         * 正常播放位置只会单调前进；用户自己拖进度条走的是 [seekToVideo]，那条路会先把
         * [video_now] 同步到目标位置。所以播放器报出来的位置比上一帧还小这么多，只可能是
         * 播放器自身往回跳（解码器重定位、缓存文件索引异常、看门狗重建后的续播点）。
         */
        internal const val POSITION_BACKJUMP_ALERT_MS = 3_000

        /** 回跳 / seek 落点告警的最小间隔（毫秒），真出问题时也不至于每 250ms 刷一条。 */
        internal const val POSITION_BACKJUMP_LOG_INTERVAL_MS = 3_000L

        /** seek 之后隔多久去实测落点（毫秒）。IJK 的 seek 是异步的，太早取到的还是旧位置。 */
        internal const val SEEK_LANDING_CHECK_MS = 1_500L

        /**
         * 有意跳转之后，多久内不把「回落到目标位置」记成回跳（毫秒）。
         *
         * 取与 [SEEK_LANDING_CHECK_MS] 同量级，因为 IJK 的 seek 一般在那之前就落到目标位置了。
         *
         * **真正的兜底不是这个时限，而是 [isSeekSettlingInto] 的第二条条件**——读数必须贴住
         * [intendedSeekTargetMs]。窗口过后读数还离目标很远，照样按回跳报警；所以这里不必为了
         * 「怕漏报」而延长，延长只会把「seek 落地后播放器真自己乱跳」也一起压下去。
         *
         * 反过来说，也不能指望日志补证据：重播（REPEAT_ONE）与单曲循环那两条路径只调
         * [markSeekTarget] + `ijkPlayer.seekTo(0)`，不经 [seekToVideo]，没有「进度条 seek 落点」
         * 那条 W 日志可依赖。
         */
        internal const val SEEK_SETTLE_SUPPRESS_MS = SEEK_LANDING_CHECK_MS

        /**
         * [isSeekSettlingInto] 判「读数已贴住目标位置」的容差（毫秒）。
         *
         * 与回跳阈值 [POSITION_BACKJUMP_ALERT_MS] 同值：本来就小于阈值的偏差不会被判成回跳，
         * 所以容差收紧也不增加报警，取同一个数只是让「多大的偏差算贴住」和「多大的偏差算回跳」
         * 出自同一处，将来调阈值时两边不会打架。
         */
        internal const val SEEK_SETTLE_TOLERANCE_MS = POSITION_BACKJUMP_ALERT_MS

        /**
         * 一次有意跳转最多把进度条「钉」在目标位置上多久（毫秒，反馈 #383）。
         *
         * IJK 的 seek 落地时间取决于解码器重定位与文件读取速度：在线流几百毫秒，本地缓存在
         * 32GB 低端机（反馈 #383 的 XTC msm8937）的 eMMC 上可能到秒级。这段时间里若把播放器
         * 报出来的旧位置写回 [video_now]，进度条就会「松手弹回拖动前、再跳过去」——用户说的乱跳。
         *
         * 上限的意义：seek 真失败时不能永远骗自己，宁可让进度条跳一下。超时会留一条 W 日志。
         */
        internal const val SEEK_HOLD_MAX_MS = SeekSettleHoldPolicy.DEFAULT_MAX_HOLD_MS

        /**
         * G07「高能条本地兜底」等弹幕装载的时间（毫秒）。
         *
         * 高能数据在页面初始化早期就请求，而弹幕要等播放器 prepare、DFM 再 prepare 之后才装载完；
         * 取太早只会拿到空快照。一次性延迟，不做轮询——没有数据的视频也不该被反复吵。
         */
        internal const val DENSITY_FALLBACK_DELAY_MS = 6_000L

        /**
         * G06「封面取色」的采样边长（像素）。
         *
         * 只为了取一个颜色，解 48×48 就够了：投票算法对分辨率不敏感，
         * 而封面原图动辄 1080p，解全尺寸再多缩一遍纯属浪费手表的内存和电。
         */
        internal const val COVER_TINT_SAMPLE_PX = 48

        /**
         * 「点弹幕空降」允许的最大按压时长（毫秒）。
         *
         * 只认短促点击：拖动进度、双击、长按都会走到 ACTION_UP，若不筛时长，
         * 松手那一刻就会被当成一次空降点击。
         */
        internal const val DANMAKU_TAP_MAX_MS = 300L

        /** 恢复后位置又前进了这么多毫秒，才算"真的播起来了"，恢复计数清零 */
        internal const val STALL_RECOVERED_MS = 5_000

        /**
         * 本地视频续播位置的周期落盘间隔（毫秒）。
         *
         * 只靠退出钩子会丢位置：被系统直接杀进程时 onPause/onStop 里写的已经是最后一次，
         * 之后播放的那一截就没了。15 秒与投稿视频的在线心跳同频，最大丢失量可接受。
         */
        internal const val LOCAL_PROGRESS_SAVE_INTERVAL_MS = 15_000L

        /**
         * 自动跳转之后，片头/片尾判定暂停多久（毫秒）。
         *
         * 要盖住「`markSeekTarget` 写了新位置、IJK 的异步 seek 还没落地」那段窗口：窗口内
         * `progressChange` 会把 `video_now` 拉回旧位置，旧位置若仍在片段内就会再判一次。
         * 取 600ms（约 2 个定时器周期），且**必须显著短于片头/片尾之间的间隔**，
         * 否则连续两段（片头紧接着片尾）时后一段会被静默期吃掉。
         */
        internal const val SKIP_QUIET_AFTER_SEEK_MS = 600L

        /**
         * 字幕底边距（dp）：控制栏「显示」时取 [SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP]，
         * 要让字幕浮在底部控制栏之上（＝控制栏 59dp + 进度文字约 17dp，与 `activity_player.xml`
         * 里字幕的初始 76dp 对齐）；控制栏「收起/锁定」时底下没有控制栏占位，取较小的
         * [SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP]（仅留进度文字那段 17dp），字幕随之下沉贴近屏幕底部。
         */
        internal const val SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP = 76f
        internal const val SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP = 17f

        /**
         * 影子按钮状态对齐的节拍（毫秒）。播放页改按钮状态的地方很散（起播、切弹幕、切循环……），
         * 逐个接线容易漏；同一个按钮放多份时，影子每 400ms 抄一次真身的图标/文字/显隐。
         * 一个按钮只放一份（绝大多数情况）时 `syncMirrors()` 第一行就返回，白跑的代价可以忽略。
         */
        internal const val MIRROR_SYNC_INTERVAL_MS = 400L

        /**
         * 播放会话哨兵的周期落盘间隔（毫秒）。
         *
         * 与本地续播位置同频：都靠 250ms 定时器节流，最大丢失量 15 秒；比每次位置变化都写盘
         * 省得多（SharedPreferences 的 apply 虽然是异步的，但序列化 + 队列压力仍在主线程）。
         */
        internal const val SESSION_SAVE_INTERVAL_MS = 15_000L

        /**
         * 直播观看时长累计允许的单拍最大间隔（毫秒）。
         *
         * progressChange 后台保活时降频到 1 秒一拍（[PlayerBackgroundAudioPolicy.POLL_BACKGROUND_MS]），
         * 取 2 秒留足余量；超过它说明循环停过（暂停/缓冲），只当重新计时。
         */
        internal const val LIVE_WATCH_TICK_GAP_MS = 2_000L

        /** 连播队列 token 的 Intent 键：会话恢复时由 [PlaySessionStore] 取出后带进来 */
        internal const val EXTRA_PLAY_QUEUE_TOKEN = "play_queue_token"

        /** 上一次选的连播模式（顺序/倒序/随机/单曲），跨视频记住用户的偏好 */
        internal const val KEY_PLAY_QUEUE_MODE = "player_play_queue_mode"
    }

    @Volatile // 被 PlaybackService 定时线程读（serviceDurationMs）
    internal var video_all: Int = 0
    // 主线程的 progressChange 定时器写、弹幕渲染线程读（见 bindDanmakuView 的位置回调），
    // 必须 volatile：弹幕线程不再直接调 ijkPlayer.currentPosition（那是取原生锁的 JNI 调用），
    // 只读这个内存值，没有 volatile 可能长期读到 0 / 过期位置，导致弹幕时间轴错乱。
    // 另：PlaybackService 的定时线程也会读它（servicePositionMs），同样需要可见性保证
    @Volatile
    internal var video_now: Int = 0
    internal var video_now_last: Int = 0
    /** 上次打印弹幕时钟偏差的时间（弹幕跟随媒体时钟的体检日志，见 progressChange）。 */
    internal var danmakuDriftLogMs: Long = 0

    /** 上次打印「播放位置回跳」告警的时间（反馈 #215 的现场证据，见 progressChange）。 */
    internal var positionBackjumpLogMs: Long = 0
    internal var lastMediaSessionSecond: Int = -1 // 上次上报 MediaSession 的整秒数，用于抑制重复 Binder IPC
    internal var progress_history: Long = 0
    /** 手动切入本地 P 的断点，绑定到本次 prepare；自动下一 P 留 0。 */
    internal var pendingLocalPageResumeMs: Long = 0L
    /**
     * 「从指定位置起播」的目标位置（毫秒，0 = 没有）。来自 AI 总结章节、评论区时间戳这类
     * 用户明确点的时间点，与 progress_history（观看历史）不是一回事：它优先级更高，
     * 且只在第一次 onPrepared 用一次——切 P、换清晰度都会再走一次 onPrepared，
     * 留着重放会把用户一次次拽回同一个位置。
     */
    internal var pendingExplicitSeekMs: Long = 0
    internal var progress_str: String = ""
    /**
     * 本页是一次「系统重建」（走了 onSaveInstanceState 恢复）而非首次进入。
     * 重建后必须回到原位，且不该再提示"已从上次的位置播放"。
     */
    internal var restoredFromSaveState: Boolean = false

    /**
     * 本地/缓存视频所在的目录（`.video_meta.json` 就在其中）；在线视频（含直播）为 null。
     *
     * 单文件、DASH（video.mp4 + audio.m4a）、多P 的某个分P、虚拟合集里的某个条目，
     * 传进来的 `video_url` 都指向各自的目录，所以这里靠 url 反推目录，入口侧一行都不用改。
     * 播放器内切P 时由 [doSwitchPage] 重新计算。
     */
    internal var localMediaDir: File? = null

    /**
     * 这条本地视频是从**别的分支的缓存目录**里直接播的（缓存页的「外部」条目）。
     *
     * 只读来源：续播位置照旧读（那是对方自己写的），但**绝不回写** —— 写进去就是改了别人分支
     * 的数据，而且对方下次启动会看到一个它没存过的进度。由 CacheListAdapter 起播时带
     * \`external_read_only\` 标记。
     */
    internal var externalReadOnly = false

    /** 「别的分支的缓存根」绝对路径（第一次判「这一页能不能写」时算一遍并缓存）。 */
    internal var externalCacheRootPaths: List<String>? = null

    /** 上次落盘的本地续播位置（毫秒）；-1 表示本次会话还没写过，用于跨路径去重。 */
    internal var lastSavedLocalProgressMs: Long = -1L
    /** 上次落盘的墙钟时刻，用于周期落盘的 15 秒节流。 */
    internal var lastLocalProgressSaveAt: Long = 0L

    internal var screen_width: Int = 0
    internal var screen_height: Int = 0
    internal var video_width: Int = 0
    internal var video_height: Int = 0

    /**
     * 上一次拿到的**有效**源视频尺寸（来自 `ijkPlayer.videoWidth/videoHeight`）。
     *
     * #31：播放器重建窗口期（载入中切后台再回来、Surface 重建）`videoWidth/videoHeight`
     * 可能还是 0，`changeVideoSize()` 若直接早退就会把"歪掉的旧布局"留在屏幕上。
     * 缓存一份已知有效值兜底，判据在 [PlayerScreenMetricsPolicy.resolveSourceSize]。
     */
    internal var srcVideoWidth: Int = 0
    internal var srcVideoHeight: Int = 0

    internal var audioManager: AudioManager? = null

    // ---- 音频焦点 ----
    /** 当前是否持有音频焦点（幂等 request/abandon 用：播放器重建会重复走 request）。 */
    internal var hasAudioFocus: Boolean = false
    /** 焦点回调实例；abandon 必须传同一个实例，所以缓存下来，销毁/放弃后置空。 */
    internal var audioFocusListener: AudioManager.OnAudioFocusChangeListener? = null
    /**
     * 这次暂停属于「短暂让路」（`LOSS_TRANSIENT`：来电、导航、输入法语音输入），
     * 拿回焦点后要自动续播。见 [AudioFocusPolicy.Action.PAUSE_AND_RESUME_ON_GAIN] 与反馈 #411。
     */
    internal var resumeOnFocusGain: Boolean = false

    internal var scaleGestureDetector: ScaleGestureDetector? = null
    internal var scaleGestureListener: ViewScaleGestureListener? = null
    /** 这一串触摸事件是否已经由 layout_control 的监听器喂给 [scaleGestureDetector]（见 [dispatchTouchEvent]）。 */
    internal var scaleFedByControlListener: Boolean = false
    /** 「缩放已关闭」的提示每次进播放页只弹一次。 */
    private var scaleOffHintShown: Boolean = false
    internal var doubleTapGestureDetector: GestureDetector? = null
    internal var previousX: Float = 0f
    internal var previousY: Float = 0f
    internal var gesture_moved: Boolean = false
    // 只表示「这一轮触摸里捏合过」，仅用于吞掉手势结束时的那次点击（ACTION_UP 一到就复位）。
    // 判断「画面现在是否仍缩放」一律走 isVideoZoomed()，别再用这个标志。
    internal var gesture_scaled: Boolean = false
    internal var gesture_click_disabled: Boolean = false
    internal var video_origX: Float = 0f
    internal var video_origY: Float = 0f
    /**
     * 已排队、还没执行的双击副作用（暂停 / 快进 / 恢复缩放），见 [scheduleDoubleTapAction]。
     */
    internal var pendingDoubleTap: Runnable? = null
    internal var doubleTapDueAt = 0L
    internal var onLongClick: Boolean = false

    // ==================== 缩放诊断（反馈 #128 / #102） ====================
    // 这两位用户报的是「捏合有时候能放大、有时候没反应，换显示方式也一样」，代码里的缩放链路是完整的，
    // 找不出必然失效的分支，所以这一轮**只加观测、不改行为**：开关沿用「互动视频调试」
    // （[SettingsKeys.PLAYER_INTERACTION_DEBUG]），关掉时一行都不打；拼装与判读在
    // [PlayerZoomDiagnostics]（纯函数，有 JVM 单测），这里只负责读现场、打日志、留快照。
    /** 这次事件被哪个分支提前 return 抢走了（点弹幕空降 / 长按切视频），没被抢走为 null。 */
    internal var zoomDiagSwallowedBy: PlayerTouchBranch? = null
    /** 最近一次 MOVE 落在哪个分支。 */
    internal var zoomDiagBranch: PlayerTouchBranch = PlayerTouchBranch.NONE
    /** 上一条 MOVE 日志的时间：MOVE 按 [zoomDiagMoveLogIntervalMs] 节流，避免每个 MOVE 一条。 */
    internal var zoomDiagLastMoveLogAt: Long = 0L
    /** 上一次打过的状态签名：听视频 / 锁定这类状态变化只在真正变化时打一条。 */
    internal var zoomDiagLastStateKey: String = ""
    internal val zoomDiagMoveLogIntervalMs = 800L

    // ==================== 长按后纵向划切视频（task-14 ③） ====================
    /** 长按已触发后，是否已经开始记录「切视频划动」的起点。 */
    internal var longPressSwitchTracking: Boolean = false
    /** 这一轮触摸里已经切过视频：后续 MOVE 不再重复触发。 */
    internal var longPressSwitchConsumed: Boolean = false
    internal var longPressSwitchStartX: Float = 0f
    internal var longPressSwitchStartY: Float = 0f
    internal var longPressSwitchStartAt: Long = 0L

    // ==================== 点弹幕空降（task-14 ②） ====================
    /** 本轮按下的坐标/时间：ACTION_UP 时用来区分「点」与「滑」。 */
    internal var danmakuTapDownX: Float = 0f
    internal var danmakuTapDownY: Float = 0f
    internal var danmakuTapDownAt: Long = 0L

    // 左右滑动控制进度
    internal var swipeSeekEnabled: Boolean = false
    internal var swipeSeekActive: Boolean = false
    internal var swipeSeekStartX: Float = 0f
    internal var swipeSeekStartPos: Long = 0L
    internal var swipeSeekTarget: Long = 0L
    internal val swipeSeekThreshold = 24f
    /** 横滑调进度的灵敏度倍率（反馈 #94a）；每次手势激活时重读存档，见 [handleSwipeSeekTouch]。 */
    internal var swipeSeekScale: Float = PlayerSwipeSeekScalePolicy.DEFAULT_SCALE
    internal lateinit var swipe_seek_overlay: View
    /** 浮层下排：「目标时间 / 总时长 · 百分比」。 */
    internal lateinit var swipe_seek_text: TextView
    /** 浮层上排：相对本次横划起点的加减秒数。 */
    internal lateinit var swipe_seek_delta: TextView
    /** 浮层中排：进度条轨道（宽度定值）与按百分比改宽的填充条。 */
    internal lateinit var swipe_seek_bar: FrameLayout
    internal lateinit var swipe_seek_bar_fill: View
    /** 浮层中排那根「当前播放位置」竖线（填充条是拖动目标，它是现在播到哪）。 */
    internal lateinit var swipe_seek_playhead: View
    /** 横划调进度时底部中央的「取消」胶囊（反馈 #449）。 */
    internal lateinit var seek_cancel_hint: TextView
    /** 这次横划已经被划进「取消」胶囊作废，松手不跳转（反馈 #449）。 */
    internal var swipeSeekCancelled: Boolean = false
    /** 上面那个胶囊的**窗口**坐标矩形（`getGlobalVisibleRect` 的返回值），避免每个 MOVE 都去查一次视图树。 */
    internal val swipeSeekCancelRect = Rect()
    /** 窗口左上角在屏幕上的位置，用来把 `rawX/rawY`（屏幕坐标）换算成窗口坐标，见 [PlayerSeekCancelHitPolicy]。 */
    internal val swipeSeekWindowOrigin = IntArray(2)

    /**
     * 滑条的 8 个档位。反馈 #287 起它不再是「全部可选值」，只是滑条刻度；
     * 真值可以是任意 0.25~4.0 的数值（见 [applySpeed]），标签由 [PlayerSpeedPolicy.label] 生成。
     */
    internal val speed_values = floatArrayOf(0.5F, 0.75F, 1.0F, 1.25F, 1.5F, 1.75F, 2.0F, 3.0F)

    /**
     * 当前真正生效的倍速。
     *
     * 为什么必须单独记：自定义值（如 1.37）在滑条上没有对应档位，靠 `speed_values[progress]`
     * 反查会得到 1.25 或 1.5，长按加速结束、外挂音轨解锁这类「还回去」的场景就会还错。
     */
    internal var currentSpeed = PlayerSpeedPolicy.DEFAULT_SPEED

    internal var finishWatching = false
    // 播放器错误态：onError 里置位。
    // 必须记录这个状态：IJK 的 setOnErrorListener 若返回 false，IjkMediaPlayer 会改发 onCompletion
    // （ijkplayer-java/.../IjkMediaPlayer.java:1013-1017），于是"解码/加载失败"被伪装成"这集播完"，
    // 还会自动跳下一 P。置位后 controlVideo() 会把"点播放"当成重试，走 retryAfterPlayerError() 重新载入。
    internal var playerError = false

    // ---- 点播起播准备超时（反馈 #511）----
    // prepareAsync() 既不回调 onPrepared 也不回调 onError（或者等 surface 一直等不到）时，
    // 既有的停滞看门狗因为 !isPrepared 直接返回，界面会永远转圈。这里给「这一轮准备」兜一个上限，
    // 判据在 VodPrepareTimeoutPolicy（纯函数、有单测），这里只放状态与计时。
    /** 当前挂着的准备超时看门狗；null 表示没挂。 */
    internal var vodPrepareWatchdog: Runnable? = null
    /** 换代计数：撤掉之后，迟到触发的那一条直接作废。 */
    internal var vodPrepareWatchdogGeneration = 0
    /** 这一轮准备是否还没出结果；切后台撤掉看门狗后，回前台靠它决定要不要重新挂。 */
    internal var vodPreparePending = false

    // ---- -10000 的自动重试预算（26.11.30，反馈 #335）----
    // 在线视频遇到"线路没给数据"这类错误时先静默重试，重试用尽才弹引导。判据在 PlayerErrorPolicy，
    // 这里只放状态。预算会在"真的又播起来一段"之后归还（见 checkStall），否则一次坏节点会吃掉整集的预算。
    /** 本轮已经自动重试过几次 */
    internal var autoRetryUsed = 0
    /** 上一次自动重试时的播放位置，用于判断"是不是真的播起来了" */
    internal var autoRetryBaselineMs = 0L
    /** 本轮是否已经弹过引导：同一串 onError 回调不许连弹 */
    internal var retryGuideShown = false
    internal var prepareTimeoutDialog: android.app.Dialog? = null

    internal var loop_enabled: Boolean = false
    internal var auto_next_enabled = false

    // ---- 位置停滞看门狗（弱网，见 docs/superpowers/specs/2026-10-11-player-network-resilience.md 的 P0-3）----
    // IJK 没有任何"位置 N 秒不前进"的看门狗：弱网下连接可能还在、但一个字节都不来，
    // 于是既不回调 onError、也不走 onCompletion，界面永远停在转圈上（用户看到的就是"卡死"）。
    // 这里复用已有的 250ms 主线程定时器做判定：位置长时间不动 → 自动重连。
    /** 上一次观测到的位置（判定"有没有前进"） */
    internal var stallLastPosition: Int = -1
    /** 上一次发现位置前进的时间（elapsedRealtime） */
    internal var stallLastAdvanceMs: Long = 0L
    /** 连续自动恢复的次数（真正播起来一段后清零） */
    internal var stallRetryCount: Int = 0
    /** 上次自动恢复时的时间与位置，用于冷却与"是否真的播起来了" */
    internal var stallRetryMs: Long = 0L
    internal var stallRetryPosition: Int = 0
    /** 放弃自动恢复后只提示一次 */
    internal var stallGaveUp = false
    /** 直播候选地址表与当前下标（由 LiveInfoActivity 经 PlayerData/Intent 传入） */
    internal var liveUrlCandidates: ArrayList<String> = ArrayList()
    internal var liveCandidateIndex: Int = 0

    /**
     * 点播的候选线路表（主线路在前 + 同一次 playurl 的 `backup_url`），由
     * PlayerApi.buildTerminalPlayerIntent 随 Intent 带进来（反馈 #381）。
     * 出错时先在这张表里换线，换完了才回头重新取流。
     */
    internal var videoUrlCandidates: ArrayList<String> = ArrayList()
    /** 本次播放试过的点播线路地址，换线时跳过；重新取流后清空（地址全变了） */
    internal val videoLineTried = HashSet<String>()
    /** 本次播放已确认「不给数据」的 host；重新取流时按它避开同一台机器，记忆保留到本次播放结束 */
    internal val videoDeadHosts = HashSet<String>()

    /** 停滞多久算"卡死"：直播比点播更早介入（直播没有"等缓冲"的价值，越等越落后） */
    internal val stallTimeoutMs: Long get() = if (isLiveMode) 20_000L else 30_000L

    internal var danmakuFile: File? = null

    // ---- 弹幕数量保护（任务 3）----
    /**
     * 数量保护状态机：先查总数，超过阈值就不自动加载；用户点弹幕按钮可手动强制加载。
     * 判据与计数解析都在纯类 [DanmakuLoadPolicy] 里，这里只负责接线与提示。
     */
    internal var danmakuLoadPolicy: DanmakuLoadPolicy? = null

    /** [danmakuLoadPolicy] 的数量结论对应的 cid：切分P/切互动分支后数量要重查。 */
    internal var danmakuPolicyCid: Long = 0L

    /** 已知的弹幕总数（[DanmakuLoadPolicy.COUNT_UNKNOWN] = 未知），仅用于提示文案。 */
    internal var knownDanmakuCount: Long = DanmakuLoadPolicy.COUNT_UNKNOWN

    /** 「弹幕过多已跳过」的一次性提示是否弹过（每页一次，别切P就 toast 一次）。 */
    internal var danmakuGuardHintShown: Boolean = false

    /** 弹幕是否正在加载：手动强制加载与自动加载可能撞车，用它避免重复拉同一批分段。 */
    internal var danmakuLoading: Boolean = false

    internal var screen_landscape: Boolean = false
    internal var screen_round: Boolean = false

    /** 「播放默认值 → 屏幕方向」的模式值（见 [PlayerDefaults.resolveLandscape]）。 */
    internal var playerOrientationMode: String = SettingsKeys.PLAYER_DEFAULT_ORIENTATION_PORTRAIT

    /**
     * 「按视频分辨率选择」是否已经判过一次方向。
     *
     * 必须只做一次：`changeVideoSize()` 会被 `onConfigurationChanged` 再次调到，
     * 若不设标志，转屏 → 重新判定 → 再转屏 会来回抖。用户之后手动旋转也不该被拽回来。
     */
    internal var autoOrientationApplied: Boolean = false

    /**
     * 首次 prepare 时是否已把「播放默认值 → 倍速」设到滑条上。
     *
     * 重建播放器会再次走 `onPrepared`，只有第一次才该套用默认值，之后要沿用用户本次会话的选择。
     */
    internal var speedDefaultApplied: Boolean = false

    @Volatile
    @JvmField var online_number: String = "0"

    internal var aid: Long = 0
    internal var cid: Long = 0
    /** 当前登录账号的 mid（**不是**作者）：只给直播弹幕握手包当 uid 用。 */
    internal var mid: Long = 0

    /**
     * 这条视频的 UP 主 mid —— 连播「按 UP 主投稿续播」唯一的作者来源。
     *
     * 曾经这里直接用 [mid]（登录账号）当作者，结果连播拉的是登录账号自己的投稿、
     * 连播层标题也变成自己的昵称（26.11.06 修）。入口由 `VideoInfo.toPlayerData` 从
     * `staff[0]` 填，随 Intent / 会话哨兵传进来；0 表示入口不知道，点连播时按 aid 现查一次
     * （[resolveUploaderMid]）。切换分P/合集条目后若拿到了新作者，也会跟着更新。
     */
    internal var uploaderMid: Long = 0

    // 番剧(PGC)专用维度：投稿视频的进度上报只有 aid/cid 两个维度，
    // 番剧必须走心跳接口并带上 epid/sid/sub_type，否则观看记录与续播进度都不会被服务端更新
    // （表现就是"在终端里看的番剧，历史里不出现，下次还得从头播"）
    internal var epid: Long = 0
    internal var seasonId: Long = 0
    internal var seasonType: Int = 0

    /**
     * 本次播放是不是**番剧/影视（PGC）**。自动跳过片头片尾的「首道闸」就靠它
     * （反馈 #99：UGC 稿件的 `view_points` 是分段章节，不是片头片尾，见 [isPgcPlayback]）。
     *
     * 判据以启动方写进 Intent 的 `PlayerData.isBangumi` 标记为主，**epid 兜底**：
     * 标记由 `PlayerApi.buildTerminalPlayerIntent` 统一写入（所有入口自动带上），
     * 旧入口没带时退回看 epid——它只有番剧才非 0。seasonId 不当判据（番剧也可能只带 epid）。
     */
    internal var pgcPlaybackFlag: Boolean = false

    // ---- 播放中周期上报 / 切P·退出即时上报的状态（详见 maybeReportProgress / reportProgressNow）----
    // 与上次上报位置的差值上限，达到才再报一次，避免每 250ms 一个请求。
    // 番剧压到 5 秒：一集十几分钟看两眼就退的人不少，间隔太长时"最后一次有效心跳"还没发出去就退出了，
    // 服务端记的"看到哪"会明显落后，续播位置不准；投稿视频维持 15 秒（远端口径）
    internal val progressReportIntervalMs: Long
        get() = if (epid != 0L) 5000L else 15000L
    // 上次上报时的播放位置（毫秒），初值 -1 让"刚开播"也能自然等到播满一个间隔才首报
    internal var lastReportedProgressMs: Long = -1L
    // 上次上报出去的秒数，用于跨路径去重：onPause/onStop/onDestroy/finish 会连着走，
    // 不拦就会把同一个位置重复写三次
    internal var lastReportedProgressSec: Long = -1L
    // 未登录只提示一次，否则每次周期上报都会刷一条日志
    internal var notLoggedInWarned: Boolean = false

    /**
     * 本次的 pagenames/cids 是不是"收藏夹虚拟合集"。
     *
     * 由构建方通过 Intent 显式告知（见 [PlayerData.virtualCollection]）。**不要改回
     * `aid != cids[i]` 那种猜测**：真实多P 的 av 号与 cid 永不相等，会恒判为虚拟合集，
     * 切P 时把 cid 当 aid 去查 → 62002 → cid 落 0 → 取流 -400 → 切P 失败卡住。
     */
    internal var isVirtualCollectionMode: Boolean = false

    /**
     * 本次是否「列表场景」（收藏夹虚拟合集 / 缓存文件夹虚拟合集，反馈 #417）。
     *
     * 列表场景的循环与连播单独记一份「上次值」，不污染单视频播放的那份。只在 getExtras()
     * 里按 Intent 定一次：播放器内部再进的合集层 / 分P层不改变它（那属于单条视频内部的事）。
     */
    internal var isListScene: Boolean = false

    /** 当前播放列表对应的真实合集 id（`ugc_season.id`）；0 = 不是合集。见 [syncToCollection]。 */
    internal var collectionId: Long = 0L

    /** 当前合集的标题，只用于选集卡片上显示"现在在哪一层"。 */
    internal var collectionTitle: String? = null

    /**
     * 当前播放列表是不是"某个多P视频的分P层"；0 = 不是，否则是该视频的 aid。
     *
     * <p>第二类"文件夹"（第一类是合集）。合集层存合集 id、这一层存视频 aid，id 空间不同，
     * 所以各占一个字段；选集卡片按"哪个非 0"决定显示哪一层。
     * 与合集层的差别：这一层的 `cids` 是真 cid，所以 [isVirtualCollectionMode] 为 false。
     */
    internal var multiPageAid: Long = 0L

    /** 分P层对应视频的标题，只用于选集卡片标题（切分P 后 [videoTitle] 会变成分P 标题）。 */
    internal var multiPageTitle: String? = null

    /**
     * **根目录层**（收藏夹虚拟合集）的名字，只用于选集卡片标题。
     *
     * <p>不能用 [videoTitle]：它会被 `doSwitchPage` 改成**当前条目/分P 的标题**，于是从嵌套层返回后
     * 卡片会显示成「黑马程序员Java…（1/20）」——看着像个"文件夹名"，其实是列表里的某一条，很误导。
     */
    internal var rootTitle: String? = null

    /**
     * 当前这条能不能"进得去"——能的话选集卡片上多一行「进入分P / 进入合集」。
     *
     * <p>**进入是用户主动点的，不自动**（26.10.16 用户明确要求）：自动进入会在你只是想在收藏夹里
     * 顺着听的时候，突然被换成一门 105 讲课程的分P 列表，且收藏夹里排在后面的条目全被跳过。
     * 所以这里只**记录**"这条可进入"，等用户在选集卡片上点那行才真的换列表。
     *
     * <p>两者互斥且合集优先：合集是外层"一系列视频"，分P 是内层"一个视频的段落"。
     * 每次切到根目录层的条目都会重算（`null` = 这条是普通单视频，进不去）。
     */
    internal var enterableCollection: Collection? = null
    internal var enterableMultiPage: VideoInfo? = null

    /**
     * 本地缓存文件夹连播的**根层条目表**（见 [LocalPlaylistEntry]）；null = 不是文件夹连播。
     *
     * <p>本地这条链与在线收藏夹是**同构的两层**，区别只是本地没有服务端可查：
     * 根层一项 = 夹里的一个缓存视频（[pagenames] 就是各条标题），某一项本身是多P 时，
     * 选集卡片上多一行「进入分P（N）」，点进去才换成它的 P1..Pn。
     *
     * <p>26.11.13 之前没有这一层：根层每条只有「一个标题 + 一个文件」，
     * `LocalVideo.pageList` 完全没用上，于是文件夹里的多P 缓存只能播 P1。
     */
    internal var localPlaylist: ArrayList<LocalPlaylistEntry>? = null

    /** 正在看某一项的分P 层时 = 该项在 [localPlaylist] 里的下标；-1 = 当前在根层 */
    internal var localLayerIndex = -1

    /** 从分P 层返回根层时要回到的根层下标（自动连播时 = 它的下一项） */
    internal var localRootResumeIndex = -1

    /** 根层当前这条能不能"进入分P"（页数 > 1）；null = 进不去 */
    internal var enterableLocalEntry: LocalPlaylistEntry? = null

    /**
     * 一层返回栈：从收藏夹连播自动切进合集时，收藏夹那条播放列表存在这里，
     * 合集播完后再弹回来继续。见 [returnToCallerPlaylist]。
     */
    internal var returnPlaylist: PlayerData? = null

    internal var pagenames: ArrayList<String>? = null
    internal var cids: ArrayList<Long>? = null
    internal var currentPageIndex = 0
    @Volatile // 被 PlaybackService 定时线程读（serviceTitle）
    internal var videoTitle: String? = null

    internal var qnStrList: Array<String>? = null
    internal var qnValueList: IntArray? = null
    internal var currentQuality = 0

    internal data class DebugPair(val av: Long, val page: Long, val original: String,
        val videos: List<String>, val audios: List<String>, val label: String, val durationMs: Long,
        val servedQn: Int = 0)
    internal var debugPair: DebugPair? = null
    internal var dashProxy: DashPlaybackProxy? = null
    /** 从「开始播放」到首帧真正渲染（MEDIA_INFO_VIDEO_RENDERING_START）的耗时，看板显示用。 */
    @Volatile internal var firstFrameStartMs = 0L
    @Volatile internal var firstFrameCostMs = -1L
    internal fun markPlayStart() {
        firstFrameStartMs = android.os.SystemClock.elapsedRealtime()
        firstFrameCostMs = -1L
    }
    /** 自动选流取回的 DASH 首片（来自 [DashPreloadManager]）：代理起播时直接吐内存，首帧不等网络。 */
    internal var dashPreload: DashPreload? = null
    /** 这条视频真正支持的清晰度（dash.videoStreams），切清晰度面板只列能播的档。 */
    @Volatile internal var dashSupportedQn: List<Int>? = null
    /** DASH 档位 → 实际高度（像素），面板显示名用（非标准 qn 靠它命名，如「100P」）。 */
    @Volatile internal var dashQnHeights: Map<Int, Int> = emptyMap()
    /** 自动选流（1080P+ 走 DASH）的取流代次：每次发起 +1，旧回调直接丢。 */
    @Volatile internal var dashRouteToken = 0
    /** 已经为哪个地址做过自动选流（成功或失败都算），防止 startPrepare 反复触发。 */
    @Volatile internal var dashRouteUrl: String? = null
    @Volatile internal var dashFetchingUrl: String? = null
    internal var board: TextView? = null
    internal var expandedStats = false
    internal var fetchingPair = false
    internal var streamInfo = ""
    internal var pairPlayer: IjkMediaPlayer? = null
    internal data class PerfSample(val ts: Long, val group: String, val decodeFps: Float, val outputFps: Float,
        val vCacheMs: Long, val aCacheMs: Long, val cpuPct: Float, val pssKb: Int, val avDelay: Float, val avDiff: Float)
    internal val perfSamples = ArrayList<PerfSample>()
    internal var lastPerfSampleTs = 0L
    internal var lastPerfCpuMs = -1L
    internal var exportBtn: TextView? = null
    /**
     * 能走 DASH 自动选流的在线点播（含番剧/影视）。
     * 26.12.17：番剧/电影的高清档位（1080P 及以上）现在也走 PGC DASH，不再被排除在外。
     */
    internal fun dashVod() = isOnlineVideo && !isLiveMode && !isAudioOnlyMode &&
        !isShortVideoMode && !thirdPartyDanmaku && !waitingThirdPartySource && aid > 0 && cid > 0

    /** 调试用：普通 UGC 在线点播（不含番剧，性能板/调试数据里的历史口径保持只统计投稿视频）。 */
    internal fun debugVod() = dashVod() && !isPgcPlayback()

    internal fun installStats() {
        val d = resources.displayMetrics.density
        val view = TextView(this).apply {
            textSize = 11f
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xb0202530.toInt())
            setPadding((7*d).toInt(), (4*d).toInt(), (7*d).toInt(), (4*d).toInt())
            text = "FPS"
            setOnClickListener { expandedStats = !expandedStats; refreshStats() }
            setOnLongClickListener { chooseInput(); true }
        }
        board = view
        addContentView(view, FrameLayout.LayoutParams(-2,-2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (12*d).toInt()
        })
        val btn = TextView(this).apply {
            textSize = 11f
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xb0202530.toInt())
            setPadding((7*d).toInt(), (4*d).toInt(), (7*d).toInt(), (4*d).toInt())
            text = "导出报告"
            setOnClickListener { exportPerfReport() }
        }
        exportBtn = btn
        addContentView(btn, FrameLayout.LayoutParams(-2,-2, Gravity.TOP or Gravity.END).apply {
            topMargin = (12*d).toInt(); rightMargin = (8*d).toInt()
        })
        view.post(object: Runnable {
            override fun run() {
                if (destroyed || isFinishing || board !== view) return
                if (expandedStats && view.isShown) refreshStats()
                view.postDelayed(this, 1000)
            }
        })
    }

    internal fun rendererName(mp: IjkMediaPlayer): String = when (mp.getReBiliRenderer()) {
        1 -> "Vulkan"; 2 -> "ES2"; 3 -> "ES3"; 4 -> "硬解直出"; 5 -> "原生窗口"; else -> "未知"
    }

    internal fun playPathName(mp: IjkMediaPlayer): String {
        if (mp === pairPlayer) return "DASH " + debugPair?.label.orEmpty()
        return if (debugVod()) "合流 Q$currentQuality" else "IJK"
    }

    internal fun recordPerfSample(mp: IjkMediaPlayer, now: Long) {
        val cpuMs = android.os.Process.getElapsedCpuTime()
        val cpuPct = if (lastPerfCpuMs >= 0 && lastPerfSampleTs > 0 && now > lastPerfSampleTs)
            (cpuMs - lastPerfCpuMs) * 100f / (now - lastPerfSampleTs) else -1f
        lastPerfCpuMs = cpuMs
        lastPerfSampleTs = now
        val pssKb = runCatching {
            val mi = android.os.Debug.MemoryInfo()
            android.os.Debug.getMemoryInfo(mi)
            mi.totalPss
        }.getOrDefault(0)
        val dec = when (mp.videoDecoder) { 1 -> "软解"; 2 -> "硬解"; else -> "未知" }
        perfSamples.add(PerfSample(now, "${playPathName(mp)} / ${rendererName(mp)} / $dec",
            mp.videoDecodeFramesPerSecond, mp.videoOutputFramesPerSecond,
            mp.videoCachedDuration, mp.audioCachedDuration, cpuPct, pssKb, mp.avDelay, mp.avDiff))
    }

    internal fun refreshStats() {
        val v = board ?: return
        if (!expandedStats) { v.text = "FPS"; return }
        val mp = ijkPlayer
        val path = if (mp != null) playPathName(mp) + " · " + rendererName(mp)
            else if (debugVod()) "合流 Q$currentQuality" else "IJK"
        val stats = if (mp == null || !isPrepared) "准备中" else runCatching {
            val dec = when (mp.videoDecoder) { 1 -> "软解"; 2 -> "硬解"; else -> "未知" }
            String.format(java.util.Locale.US, "%d×%d %s\n解码 %.1f / 输出 %.1f fps\n缓存 V%d A%d ms\n音画延迟 %.0f / 时钟差 %.0f ms",
                mp.videoWidth, mp.videoHeight, dec, mp.videoDecodeFramesPerSecond,
                mp.videoOutputFramesPerSecond, mp.videoCachedDuration, mp.audioCachedDuration,
                mp.avDelay * 1000f, mp.avDiff * 1000f) +
                "\n首帧 " + (if (firstFrameCostMs >= 0L) "${firstFrameCostMs} ms" else "—")
        }.getOrDefault("暂无统计")
        if (mp != null && isPrepared) {
            val now = System.currentTimeMillis()
            if (now - lastPerfSampleTs >= 900) recordPerfSample(mp, now)
        }
        v.text = "$path\n$stats\n" + (if (fetchingPair) "取流中…" else "$streamInfo 长按切流")
    }

    internal fun switchRenderer(mp: IjkMediaPlayer, mode: Int) {
        if (ijkPlayer !== mp) return
        val ok = runCatching { mp.setReBiliRenderer(mode) }.isSuccess
        if (!ok) { noticeStats("切换渲染失败"); return }
        Logu.w("播放", "DASH>渲染切到 ${rendererName(mp)}（请求 mode=$mode）")
        expandedStats = true
        refreshStats()
        noticeStats("渲染：${when (mode) { 1 -> "Vulkan"; 3 -> "ES3"; 2 -> "ES2"; else -> mode.toString() }}（下一帧生效）")
    }

    internal fun exportPerfReport() {
        val sb = StringBuilder()
        val dateFmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        sb.appendLine("RE:哔哩终端 播放性能报告")
        sb.appendLine("时间: " + dateFmt.format(java.util.Date()))
        sb.appendLine("设备: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()
        sb.appendLine("版本: $ver")
        val mp = ijkPlayer
        if (mp != null && isPrepared) {
            sb.appendLine("当前: " + playPathName(mp) + " / 渲染 " + rendererName(mp) + " / " + mp.videoWidth + "×" + mp.videoHeight)
        sb.appendLine("首帧耗时: " + (if (firstFrameCostMs >= 0L) "${firstFrameCostMs} ms（从开始播放到首帧渲染）" else "未记录"))
        }
        sb.appendLine("说明: CPU% = 进程 CPU 时间增量 / 墙钟时间增量（多线程可超过 100%）；PSS 来自 Debug.MemoryInfo；")
        sb.appendLine("      每组每 1 秒采一个样本，首样本无 CPU 值；音画延迟 / 时钟差为播放器 avdelay / avdiff 属性，内核输出单位为秒，此处 ×1000 换算成 ms；")
        sb.appendLine("      时钟差 = 视频时钟 − 音频时钟（音频为主时钟时为正表示视频超前）。")
        sb.appendLine()
        val groups = perfSamples.groupBy { it.group }
        if (groups.isEmpty()) {
            sb.appendLine("（还没有采到样本：先点一下看板展开统计并保持展开至少两秒）")
        } else {
            sb.appendLine("== 分组汇总 ==")
            groups.forEach { (group, list) ->
                val cpu = list.map { it.cpuPct }.filter { it >= 0f }
                sb.appendLine("[$group]")
                sb.appendLine("  样本: ${list.size} 个，约 ${(list.last().ts - list.first().ts) / 1000} 秒")
                if (cpu.isNotEmpty()) sb.appendLine(String.format(java.util.Locale.US, "  CPU: 平均 %.1f%% / 最高 %.1f%%", cpu.average(), cpu.maxOrNull() ?: 0f))
                sb.appendLine(String.format(java.util.Locale.US, "  解码 fps: 平均 %.1f / 最低 %.1f", list.map { it.decodeFps }.average(), list.minOf { it.decodeFps }))
                sb.appendLine(String.format(java.util.Locale.US, "  输出 fps: 平均 %.1f / 最低 %.1f", list.map { it.outputFps }.average(), list.minOf { it.outputFps }))
                sb.appendLine(String.format(java.util.Locale.US, "  缓存: 视频 %.0f ms / 音频 %.0f ms", list.map { it.vCacheMs }.average(), list.map { it.aCacheMs }.average()))
                sb.appendLine(String.format(java.util.Locale.US, "  内存 PSS: 平均 %.1f MB / 最高 %.1f MB", list.map { it.pssKb }.average() / 1024, list.maxOf { it.pssKb } / 1024f))
                sb.appendLine(String.format(java.util.Locale.US, "  音画延迟: 平均 %.0f ms / 时钟差: 平均 %.0f ms", list.map { it.avDelay }.average() * 1000, list.map { it.avDiff }.average() * 1000))
            }
            sb.appendLine()
            sb.appendLine("== 原始样本（时间 | 组 | 解码fps | 输出fps | 缓存V ms | 缓存A ms | CPU% | PSS MB | 音画延迟 ms | 时钟差 ms）==")
            val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            perfSamples.takeLast(900).forEach { s ->
                sb.appendLine(String.format(java.util.Locale.US, "%s | %s | %.1f | %.1f | %d | %d | %.0f | %.0f | %.0f | %.0f",
                    fmt.format(java.util.Date(s.ts)), s.group, s.decodeFps, s.outputFps, s.vCacheMs, s.aCacheMs,
                    s.cpuPct, s.pssKb / 1024f, s.avDelay * 1000f, s.avDiff * 1000f))
            }
        }
        val dir = getExternalFilesDir(null) ?: filesDir
        val name = "perf-report-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + ".txt"
        val file = File(dir, name)
        runCatching { file.writeText(sb.toString()) }
            .onSuccess {
                Logu.i("播放", "按性能报告> $file")
                noticeStats("已导出：$file")
            }
            .onFailure { noticeStats("导出失败：${it.message}") }
    }

    internal fun noticeStats(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
    internal fun chooseInput() {
        expandedStats = true
        refreshStats()
        if (!debugVod()) { noticeStats("仅普通在线点播支持切流"); return }
        if (fetchingPair) return
        val original = video_url ?: return
        val id = aid
        val page = cid
        val account = mid
        val before = ijkPlayer ?: return
        val items = ArrayList<String>()
        if (pairPlayer === before) {
            items += "切回合流"
            items += "重新选 DASH 轨道"
        } else items += "选 DASH 轨道"
        items += "渲染 Vulkan"
        items += "渲染 ES3"
        items += "渲染 ES2"
        items += "导出性能报告"
        TerminalDialog.menu(this, items = items) { n ->
            if (ijkPlayer !== before || destroyed) return@menu
            when (items[n]) {
                "切回合流" -> returnToMuxed("")
                "重新选 DASH 轨道", "选 DASH 轨道" -> fetchPairs(id, page, account, original, before)
                "渲染 Vulkan" -> switchRenderer(before, 1)
                "渲染 ES3" -> switchRenderer(before, 3)
                "渲染 ES2" -> switchRenderer(before, 2)
                "导出性能报告" -> exportPerfReport()
            }
        }.show()
    }

    internal fun fetchPairs(id: Long, page: Long, account: Long, original: String, before: IjkMediaPlayer) {
        fun valid() = !destroyed && !isFinishing && debugVod() && id == aid && page == cid &&
            original == video_url && before === ijkPlayer
        fetchingPair = true
        refreshStats()
        Thread {
            val result = runCatching {
                val data = PlayerData()
                data.aid=id; data.cid=page; data.mid=account; data.qn=120
                PlayerApi.getVideoDash(data,false)
                val dash = requireNotNull(data.dashData)
                val audio = dash.audioStreams.orEmpty().filter { it.baseUrl.orEmpty().startsWith("https://") &&
                    it.codecs.orEmpty().startsWith("mp4a") }.maxByOrNull { it.bandwidth } ?: error("audio")
                dash.videoStreams.orEmpty().filter { it.baseUrl.orEmpty().startsWith("https://") &&
                    it.codecid in listOf(7,12) && it.id <= 120 }.sortedByDescending { it.id }.map {
                    val name = when(it.id) {120 -> "4K"; 116 -> "1080P60"; 112 -> "1080P+"; else -> "${it.height}P"}
                    val codec = if (it.codecid==7) "AVC" else "HEVC"
                    val videoUrls = (listOf(it.baseUrl) + it.backupUrl.orEmpty()).filter { u -> u.startsWith("https://") }
                    val audioUrls = (listOf(audio.baseUrl) + audio.backupUrl.orEmpty()).filter { u -> u.startsWith("https://") }
                    DebugPair(id,page,original,videoUrls,audioUrls,"$name $codec",dash.duration*1000L)
                }.distinctBy { it.label }
            }.getOrNull()
            runOnUiThread {
                fetchingPair=false
                if (!valid()) return@runOnUiThread
                refreshStats()
                if (result.isNullOrEmpty()) { noticeStats("未取到可用 DASH 音视频轨道"); return@runOnUiThread }
                TerminalDialog.menu(this, title = "DASH · 选择轨道", items = result.map { it.label }) { n ->
                    if (valid()) {
                        streamInfo=""
                        debugPair=result[n]
                        playUrlOnUi(original,null,"DASH")
                    }
                }.show()
            }
        }.start()
    }
    internal fun returnToMuxed(reason: String) {
        val pair = debugPair ?: return
        debugPair = null
        pairPlayer = null
        streamInfo = reason
        if (reason.isNotBlank()) noticeStats(reason)
        playUrlOnUi(pair.original,null,"合流", if(isPrepared) video_now.toLong() else progress_history)
    }

    fun autoDashWanted(): Boolean =
        isOnlineVideo && dashVod() && DashSettings.enabled() &&
            DashRoutingPolicy.useDash(currentQuality, true, DashSettings.thresholdQn()) &&
            !isAudioOnlyMode && !isShortVideoMode

    /**
     * 自动选流（1080P+ 走 DASH，用户 26.12.16 定的规则）。
     *
     * 后台线程取 DASH 音视频轨道 → 按当前清晰度挑一档（这条视频没有这一档就就近回退，
     * 实际档位写回 [currentQuality]，切清晰度面板据此显示）→ 主线程装进 [debugPair] 再开播。
     * 取不到就保持合流，不打断播放。预热命中时直接用 [DashPreloadManager] 的结果，不再发请求。
     */
    fun startDashRoute(url: String) {
        dashFetchingUrl = url
        val token = ++dashRouteToken
        val id = aid
        val page = cid
        val account = mid
        val qn = currentQuality
        val cached = DashPreloadManager.take(id, page)?.takeIf { it.qn == qn }
        Thread {
            var route: DebugPair? = null
            var preload: DashPreload? = null
            var supported: List<Int>? = null
            var heights: Map<Int, Int>? = null
            runCatching {
                if (cached != null) {
                    route = DebugPair(id, page, url, cached.videos, cached.audios, cached.label,
                        cached.durationMs, qn)
                    preload = cached
                    if (cached.supportedQn.isNotEmpty()) supported = cached.supportedQn
                    if (cached.qnHeights.isNotEmpty()) heights = cached.qnHeights
                    Logu.i("播放", "DASH>预热命中 ${cached.label}")
                } else {
                    val data = PlayerData()
                    data.aid = id
                    data.cid = page
                    data.mid = account
                    data.qn = qn
                    if (isPgcPlayback()) {
                        data.type = PlayerData.TYPE_BANGUMI
                        data.epid = epid
                        data.seasonId = seasonId
                        data.seasonType = seasonType
                    }
                    PlayerApi.getVideoDash(data, false)
                    val dash = data.dashData
                    if (dash != null) {
                        supported = recordDashSupport(dash.videoStreams)
                        route = routeFromDash(data, url, qn)
                    }
                }
            }.onFailure { Logu.w("播放", "DASH>自动选流失败 ${it.javaClass.simpleName}: ${it.message}") }
            runOnUiThread {
                if (destroyed || isFinishing || token != dashRouteToken) return@runOnUiThread
                dashFetchingUrl = null
                dashRouteUrl = url
                if (supported != null) dashSupportedQn = supported
                if (heights != null) dashQnHeights = heights
                if (route != null) {
                    debugPair = route
                    dashPreload = preload
                    if (route.servedQn > 0 && route.servedQn != currentQuality) {
                        Logu.i("播放", "DASH>清晰度回退到 ${route.label}（请求 $qn）")
                        currentQuality = route.servedQn
                    }
                    Logu.w("播放", "DASH>自动选流 ${route.label} 时长=${route.durationMs}ms 候选 V${route.videos.size} A${route.audios.size}")
                }
                if (video_url == url) MPPrepare(url)
            }
        }.start()
    }

    /**
     * 后台线程里按指定清晰度取一次 DASH 轨道（切清晰度用）。
     * 取不到返回 null，调用方保持合流。
     */
    internal fun buildDashRoute(original: String, qn: Int): DebugPair? {
        val data = PlayerData()
        data.aid = aid
        data.cid = cid
        data.mid = mid
        data.qn = qn
        if (isPgcPlayback()) {
            data.type = PlayerData.TYPE_BANGUMI
            data.epid = epid
            data.seasonId = seasonId
            data.seasonType = seasonType
        }
        PlayerApi.getVideoDash(data, false)
        val dash = data.dashData ?: return null
        return routeFromDash(data, original, qn)
    }

    /**
     * 用已经取到的 [PlayerData.dashData] 组一条 DASH 路由（不重复请求）。
     * 番剧与投稿视频共用：记录真实可播档位 → 挑视频/音频 → 收集候选线路。
     * 返回 null 表示没有可用轨道（调用方保持合流）。
     */
    internal fun routeFromDash(playerData: PlayerData, original: String, qn: Int): DebugPair? {
        val dash = playerData.dashData ?: return null
        recordDashSupport(dash.videoStreams)
        val video = DashRoutingPolicy.pickVideo(dash, qn, DashSettings.preferHevc()) ?: return null
        val audio = DashRoutingPolicy.pickAudio(dash) ?: return null
        val videos = DashRoutingPolicy.candidates(video.baseUrl, video.backupUrl)
        val audios = DashRoutingPolicy.candidates(audio.baseUrl, audio.backupUrl)
        if (videos.isEmpty() || audios.isEmpty()) return null
        val codec = if (video.codecid == 12) "HEVC" else "AVC"
        val label = DashRoutingPolicy.qnName(video.id, video.height) + " " + codec
        return DebugPair(playerData.aid, playerData.cid, original, videos, audios, label, dash.duration * 1000L, video.id)
    }

    /**
     * 记下这条视频真正可播的 DASH 档位（主/备线路至少有一条 https 且编码为 AVC/HEVC），
     * 连同各档高度一起存，清晰度面板与 [resolveSupportedQuality] 都以它为准。
     */
    fun recordDashSupport(streams: List<com.RobinNotBad.BiliClient.model.DashVideoStream>?): List<Int> {
        val playable = streams.orEmpty().filter {
            it.baseUrl.orEmpty().startsWith("https://") && (it.codecid == 7 || it.codecid == 12)
        }
        val qns = playable.map { it.id }.distinct().sortedDescending()
        if (qns.isNotEmpty()) {
            dashSupportedQn = qns
            dashQnHeights = playable.associate { it.id to it.height }
        }
        return qns
    }

    /** 换 P / 换视频 / 互动跳转：上一份视频的 DASH 档位、候选与进行中的取流全部作废。 */
    fun resetDashState() {
        dashRouteToken++
        dashRouteUrl = null
        dashFetchingUrl = null
        dashSupportedQn = null
        dashQnHeights = emptyMap()
        debugPair = null
        dashPreload = null
        runCatching { dashProxy?.close() }
        dashProxy = null
    }

    /** 把用户选的清晰度落到这条视频真正支持的一档上（未知时原样返回）。 */
    fun resolveSupportedQuality(target: Int): Int {
        val known = dashSupportedQn
        if (known != null && known.isNotEmpty()) return DashRoutingPolicy.resolveQn(target, known)
        val values = qnValueList
        if (values != null && values.isNotEmpty()) return DashRoutingPolicy.resolveQn(target, values.toList())
        return target
    }

    internal var interactionData: InteractionVideoData? = null
    internal val interactionExpressions = PlayerInteractionExpressions { interactionData }
    internal var interactionGraphVersion: Long = 0
    internal var currentEdgeId: Long = 0
    internal var initialEdgeId: Long = 0
    internal var currentQuestion: InteractionVideoData.InteractionQuestion? = null
    internal var questionShown = false
    internal var interactionChoiceLayout: LinearLayout? = null

    internal var isShortVideoMode = false
    internal lateinit var btn_video_info: TextView

    internal var viewPoints: MutableList<ViewPoint>? = null
    internal var viewPointAdapter: ViewPointAdapter? = null

    /**
     * 自动跳过片头片尾的状态机（片段表 + 已处理集合 + 在途请求代次）。
     *
     * #34：这三样以前是本类里三个散装字段，切 P 时只把 `viewPoints` 置空、片段表还留着，
     * 于是新一P 播到上一P 的片头秒数时会**凭空跳一下**；迟到的 `view_points` 响应也会
     * 覆盖当前集。现在它们只在 [SkipDecider] 里改，生命周期（换P 清空、迟到响应丢弃）
     * 由那个纯类负责，本类只调它。判定细节见 [SkipDecider] 的类注释。
     */
    internal val skipDecider = SkipDecider()

    /**
     * 「询问」档已经问过的片段 key（[ViewPointSkip.keyOf]）。
     *
     * 生命周期与 [skipDecider] 对齐：换P/换集时和 `skipDecider.reset()` 一起清空，
     * 保证「每集只问一次」而不是「整个播放器只问一次」。
     */
    internal val askedSkipKeys = HashSet<String>()

    /**
     * 自动跳过判定的静默期截止时刻（`SystemClock.elapsedRealtime()`，0 = 不静默）。
     *
     * 跳转后 `video_now` 先写、IJK 的 `seekTo` 后落地，落地前 `currentPosition` 仍返回旧位置；
     * 旧位置若还在片段内就会触发下一轮判定 —— 用户看到的是「跳完又跳回去」。
     * 这是**时间**维度的一道兜底，与 [SkipDecider] 的「片段只跳一次」互补。
     */
    internal var skipQuietUntilMs: Long = 0L

    /**
     * 本次 `seekToVideo` 调用是否来自自动跳过，供 [markSeekTarget] 判断要不要起静默期。
     *
     * 用字段而不是给 `markSeekTarget` 加参数：它在别处还有调用点（重播、切页、恢复现场），
     * 那些位置默认不该起静默期，加默认参数反而容易漏掉真正的调用者意图。
     */
    internal var pendingSeekIsAutoSkip: Boolean = false

    /**
     * 附加标注覆盖层（片头片尾之外的另一路社区标注）。
     *
     * 公开侧不知道它从哪来、怎么算：分段、颜色、提示文案、要不要跳都由覆盖层决定，
     * 播放页只负责把结果画到进度条 / 顶栏 / 看点卡片上，并照指示 seek。
     * 覆盖层不在场时为 null：不跳过、无标记、无提示、无胶囊。
     */
    internal var segmentOverlay: OptionalFeatures.SegmentOverlay? = null

    /** 覆盖层向播放页要的信息与动作。 */
    internal val segmentOverlayHost = object : OptionalFeatures.SegmentOverlayHost {
        override fun uiContext(): Context = this@PlayerActivity

        override fun runOnUiThread(action: Runnable) {
            this@PlayerActivity.runOnUiThread(action)
        }

        override fun contentView(): View? = findViewById(android.R.id.content)

        override fun seekToMs(ms: Long, userInitiated: Boolean) {
            seekToPosition(ms, userInitiated)
        }

        override fun toast(text: String) {
            MsgUtil.showMsg(UiText.of(text))
        }

        override fun refreshUi() {
            refreshSegmentOverlayUi()
        }

        override fun positionSec(): Double =
            if (::seekbar_progress.isInitialized) seekbar_progress.progress / 1000.0 else 0.0

        override fun durationSec(): Double = video_all / 1000.0

        override fun currentAid(): Long = aid

        override fun currentCid(): Long = localEffectiveCid()

        override fun currentBvid(): String = if (this@PlayerActivity.isOnlineVideo) resolveBvid() else ""

        override fun isPgcPlayback(): Boolean = this@PlayerActivity.isPgcPlayback()

        override fun isOnlineVideo(): Boolean = this@PlayerActivity.isOnlineVideo

        override fun isLiveMode(): Boolean = this@PlayerActivity.isLiveMode
    }


    /** 当前视频的 BV 号；空串表示入口没带，加载片段时按 aid 现查一次（见 [resolveBvid]）。 */
    internal var bvid: String = ""







    /** 本地缓存视频当前分 P 的真实 cid（来自 `segments.json` / `.video_meta.json`，供忽略集与过滤用）。 */
    internal var localSegmentCid: Long = 0L

    /** 本地缓存视频当前分 P 是否属于番剧/影视（用于控制 `view_points` 是否允许自动跳过片头片尾）。 */
    internal var localSegmentIsPgc: Boolean = false

    /** 已完成本地 `segments.json` 加载的目录；用于换 P 去重与防迟到回灌。 */
    internal var localSegmentsLoadedDir: File? = null


    /**
     * 顶栏标题的**原始文本**（不含覆盖层挂的胶囊）。
     *
     * [text_title] 显示的是「胶囊 + 原标题」，而别处会把标题当数据读走（分享、会话恢复、
     * 听视频模式的窗口标题）——都读这个字段，免得「广告」两个字混进标题串里。
     */
    internal var playerTitleRaw: String = ""


    internal var eventBusInit = false

    @JvmField var liveWebSocket: WebSocket? = null
    @JvmField var liveDanmuClientListener: PlayerDanmuClientListener? = null
    /**
     * 「播放页返回键直接退出」是否开启（**默认关**，见 [SettingsKeys.PLAYER_BACK_KEY_EXIT]）。
     *
     * 26.11.14 按用户要求把默认值从开改成关：默认回到「旧语义」——开着「左右滑动控制进度」时
     * 返回键仍会被吞掉、窗口右滑也不退出（见 [onBackPressed] 与 [onCreate] 里的 noSwipe 注释）。
     * 这个默认值必须与 [com.RobinNotBad.BiliClient.player.PlayerSettingsGroups] 里那条
     * SettingSection 的 defaultValue 保持一致（设置页开关的初值读的是那一份）。
     */
    internal fun backKeyExitEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_BACK_KEY_EXIT, false)

    override fun onBackPressed() {
        // 触摸锁定期间不允许离开播放页：先把锁定按钮点出来作为反馈（再点它才解锁）
        if (interceptLockedExit()) return
        // 反馈 #117 / #135 / #139②：以前这里是「开了左右滑动控制进度就吞掉返回键」，再叠一道
        // 全局「禁用返回键」，两条都开着时播放页就彻底退不出去（表现为卡死）。默认开的开关让
        // 外部返回键 / 侧键 / 表冠返回直接退出，两个旧开关都不再拦；关掉时保持旧语义。
        if (backKeyExitEnabled()) {
            super.onBackPressed()
            return
        }
        // 开启「左右滑动控制进度」时视频页屏蔽返回键：否则系统返回 / 手表自带右滑返回会在滑动调进度时
        // 直接退出播放器（issue #1）。蓝牙/表冠的返回键、系统级返回都走这里。
        if (swipeSeekEnabled) return
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.BACK_DISABLE, false)) {
            super.onBackPressed()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        // forceDark：播放器永远暗色（黑底、白图标），不随「亮色模式」切换，见 ColorMode
        super.attachBaseContext(BiliTerminal.getFitDisplayContext(newBase, forceDark = true))
    }

    override fun onCreate(savedInstanceState: Bundle?) = onCreateImpl(savedInstanceState) { super.onCreate(savedInstanceState) }

    // 保留入口供普通播放器控件可见性回归测试调用。
    private fun showcon() = showconImpl()

    internal val progressbarEnable = Runnable { seekbar_progress.isEnabled = true }

    internal val hidecon = Runnable {
        // 锁定期间由锁定状态自己管显隐，别让自动隐藏去动控制栏（会顶掉浮现中的锁定按钮）
        if (PlayerLockPolicy.isLocked(lockPhase)) return@Runnable
        // 反馈 #449：正在拖进度条时绝不自动隐藏。控制栏一收起，进度条会被置 GONE，
        // 拖到一半的触摸随之被系统 CANCEL，onStopTrackingTouch 不再回调，isSeeking 就永久卡在 true。
        if (isSeeking) return@Runnable
        newPlayerUi?.let { ui ->
            // 设计稿 NOTES.paused：暂停时控件常驻，自动隐藏会被新版控制器拒掉。
            // 被拒就整段跳过——否则倍速文字 / 锁定按钮 / 字幕边距被连带收掉，画面上只剩一半控件。
            if (!ui.setControlsVisible(false)) return@Runnable
            if (isPrepared && !isAudioOnlyMode) {
                text_speed.visibility = View.GONE
                btn_debug.visibility = View.GONE
            }
            lock_btn.visibility = View.GONE
            setSubtitleBottomMargin(SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP)
            return@Runnable
        }
        right_control.visibility = View.GONE
        left_control.visibility = View.GONE
        layout_top.visibility = View.GONE
        bottom_buttons.visibility = View.GONE
        seekbar_progress.visibility = View.GONE
        btn_live_refresh.visibility = View.GONE
        // 控制栏自动隐藏时，无极调音弹层也要收掉：它盖住画面且拦截触摸，留着就点不到播放区。
        if (::layout_volume.isInitialized && layout_volume.visibility == View.VISIBLE) {
            layout_volume.removeCallbacks(hideVolumePanel)
            layout_volume.visibility = View.GONE
            persistVolumeGain()
        }
        if (isPrepared && !isAudioOnlyMode) {
            btn_debug.visibility = View.GONE
        }
        // 控制栏收起后底下没了控制栏占位，字幕下沉到贴近屏幕底部；锁定态同样走这里，字幕保持可见且落在低位
        setSubtitleBottomMargin(SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP)
        if (screen_round) {
            text_progress.gravity = Gravity.CENTER
            text_progress.setPadding(0, 0, 0, ToolsUtil.dp2px(8f))
            if (onlineTimer != null) text_online.visibility = View.GONE
        }
        // 控制栏收起时把展开的组一并收回：组的展开条悬在列旁，留着会盖在画面上
        buttonSlots?.collapseAll()
    }

    internal val alignOnLayoutChange =
        View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (top != oldTop || bottom != oldBottom) applyLeftControlAlignment()
        }

    /** 浮现中的锁定按钮到点自动隐去。 */
    internal val hideLockIcon = Runnable {
        applyLockPhase(PlayerLockPolicy.phaseAfterTimeout(lockPhase))
    }

    /**
     * 私有侧更新「备用片源解析到哪一步了」的提示（26.11.06）。
     *
     * <p>以前这段进度显示在独立的等待页里；现在就在本页载入界面上跑，用户看到的是播放器自己的
     * 载入动画 + 一行状态文案，不再中途跳页。文案由 [OptionalFeatures.updateThirdPartyResolveHint]
     * 推过来，为空时显示默认的「解析中」。
     */
    override fun showResolveHint(text: CharSequence?) = showResolveHintImpl(text)

    /**
     * 进度上报连续失败的次数。
     *
     * 只用来给日志降噪：弱网下每 20 秒失败一次，前几次按 warn 记，之后降到 debug。
     * 上报失败不影响观看，所以不再弹窗（26.11.21 反馈）。
     */
    @Volatile
    internal var progressReportFailCount = 0

    /** 弹幕重试已经失败的次数与它对应的 cid（换视频就重新计数）。 */
    internal var danmakuRetryCount = 0
    internal var danmakuRetryCid = 0L

    internal val danmakuRetryRunnable = Runnable {
        if (destroyed) return@Runnable
        // 换了分P/换了视频，这次重试已经没有意义（新的一轮会自己拉）
        if (danmakuRetryCid != cid) return@Runnable
        Logu.d("弹幕", "第 " + danmakuRetryCount + " 次重试拉取弹幕")
        CenterThreadPool.run { loadDanmakuWithGuard() }
    }

    /** 私有侧写好弹幕 XML 后的回灌入口：在本页自己的弹幕管理器上加载。 */
    fun applyThirdPartyDanmaku(file: File) = applyThirdPartyDanmakuImpl(file)

    /**
     * 弹幕链路已统一到 [DanmakuManager]（方案 B：两个播放器共用一套弹幕栈）。
     * 保留同名公开方法只是为了不改动 `PlayerDanmuClientListener` 等既有调用方。
     */
    fun addDanmaku(text: String?, color: Int) = addDanmakuImpl(text, color)

    fun addDanmaku(text: String?, color: Int, textSize: Int, type: Int, backgroundColor: Int) = addDanmakuImpl(text, color, textSize, type, backgroundColor)

    fun controlVideo() = controlVideoImpl()

    fun changeVolume(addOrCut: Boolean) = changeVolumeImpl(addOrCut)

    internal val hideVolume = Runnable { text_volume.visibility = View.GONE }

    /** 收起面板并落盘。用 `layout_volume` 这个 View 投递，onDestroy 才可以用同一个 View 移除。 */
    internal val hideVolumePanel = Runnable { hideVolumePanelNow() }

    /** 无操作自动收起时长（毫秒）。 */
    internal val VOLUME_PANEL_AUTO_HIDE_MS = 4_000L

    /** 松手后多久收起（毫秒）：留一点时间让用户看到调完的百分比。 */
    internal val VOLUME_PANEL_HIDE_AFTER_TRACK_MS = 1_200L

    /**
     * 手动旋转（「旋转按钮」+ `dev_player_rotate_software` 打开时走这条）。
     *
     * 软件旋屏不改窗口方向，只把 `root_layout` 转 90° 并互换逻辑宽高，
     * 所以尺寸计算必须走 [PlayerScreenMetricsPolicy.screenSize]（真旋转时**不能**再互换，
     * 那种情况 `DisplayMetrics` 本身已经是横屏值）。
     */

    //======= 音频焦点 =======

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Logu.v("开始旋转屏幕")

        val displayMetrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(displayMetrics)
        screen_width = displayMetrics.widthPixels
        screen_height = displayMetrics.heightPixels
        changeVideoSize()

        // 新版控制层的所有落点都锚在屏幕边缘（距底 58 / 28 / 8），屏幕一转向这些值就全变了。
        // 不在这里重排的话，竖屏时按 800+dp 高度算出来的底栏在横屏（380dp）下会整体落到屏幕外——
        // 实测横屏下进度行在 y≈680dp、整个 overlay 只剩上半截可见。老版走 XML 布局自适应，不需要。
        newPlayerUi?.let {
            findViewById<View>(R.id.root_layout)?.post { applyPlayerButtonLayout() }
        }

        Logu.v("旋转屏幕结束")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Logu.v("onNewIntent")
        finish()
    }

    //======= 后台播放服务（PlaybackService）状态桥 =======
    // 播放器实例与全部播放状态仍只归本页持有，服务只是"保活 + 通知栏遥控"的壳。
    // 下面这些方法会被服务每秒的定时线程调用，所以只允许读内存字段，
    // 绝不能在服务线程里做 ijkPlayer.currentPosition 这类 JNI 调用（会取原生锁）。
    // 需要动手作的一律 runOnUiThread 回主线程。

    fun serviceGone(): Boolean = destroyed

    fun serviceIsPlaying(): Boolean = isPlaying && isPrepared && !destroyed

    fun serviceTitle(): String = videoTitle ?: ""

    fun servicePositionMs(): Int = video_now

    fun serviceDurationMs(): Int = video_all

    fun serviceTogglePlay() {
        runOnUiThread { if (!destroyed && !isFinishing) controlVideo() }
    }

    fun serviceStopPlayback() {
        runOnUiThread { if (!isFinishing) finish() }
    }

    fun serviceReportNow() {
        runOnUiThread { reportProgressNow(true, UiText.of("后台服务兜底")) }
    }

    override fun onSaveInstanceState(outState: Bundle) = onSaveInstanceStateImpl(outState) { super.onSaveInstanceState(outState) }

    /**
     * 表冠缩放的**优先入口**（开关由可选功能门面决定，未接入时入口不生效）。
     *
     * 为什么要抢在 dispatch 这一层：本工程已有一条「页面级表冠兜底」装在 DecorView 上
     * （[com.RobinNotBad.BiliClient.activity.base.BaseActivity] 的 installRotaryFallback），
     * 而 DecorView 的 generic motion 监听器在冒泡到 Activity.`onGenericMotionEvent` **之前**
     * 就会执行。播放页的布局里有横向滚动区与卡片列表，兜底会先把这一格当成「滚动」吃掉，
     * 放大就再也轮不到。所以在 dispatch 层先给缩放一次优先权；没消费就原样交下去，
     * 兜底该滚什么还滚什么（开关关着时 [rotaryZoom] 第一句就返回 false，等价于没写这段）。
     */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (com.RobinNotBad.BiliClient.util.OptionalFeatures.dispatchOptionalMotion(window.decorView, event, this)) return true
        if (rotaryZoom(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    /**
     * 常规入口：只有「在第一轮 dispatch 里没被消费」的事件会到这里。
     *
     * [rotaryZoom] 未消费时不会改任何状态（所有拦截分支都在落地之前返回），所以这里再问一次
     * 不会出现「同一格放两次」。
     */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (rotaryZoom(event)) return true
        return super.onGenericMotionEvent(event)
    }

    /**
     * 缩放的兜底入口（反馈 #184 / #128 / #102）。
     *
     * 手势判定原本只挂在 `layout_control` 的 OnTouchListener 上，而 View 的 OnTouchListener 只有
     * 在「这一串事件由它自己处理」时才会被调用——第一根手指只要落在按钮、进度条、横向滚动区
     * 这些可点击子视图上，监听器整串都收不到，两根手指都按在屏幕上也不会被认成捏合。手表屏小、
     * 底部按钮区占比大，于是表现成「有时完全没反应，换个位置捏又能用」。
     *
     * 这里在 Activity 层补一次投喂：凡是没被上面的监听器喂过的事件都补喂给 detector，保证手势层
     * 能看到完整的多指序列。卡片打开时（[layout_card_bg] 的遮罩）不补喂，免得捏合穿透到视频上。
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 系统取消手势时，GestureDetector 不保证转发 onDoubleTapEvent。
        if (ev.actionMasked == MotionEvent.ACTION_CANCEL) cancelPendingDoubleTap()
        scaleFedByControlListener = false
        val handled = super.dispatchTouchEvent(ev)
        val cardOpen = ::layout_card_bg.isInitialized && layout_card_bg.visibility == View.VISIBLE
        // 锁定态不补喂（26.11.21 反馈：锁屏后仍能缩放）。遮罩把 layout_control 藏起来以后，
        // 兜底投喂原样把双指事件交给 detector，等于绕过锁定；锁定的约定是「只留一个解锁图标」。
        val locked = PlayerLockPolicy.isLocked(lockPhase)
        if (!cardOpen && !locked) {
            val detector = scaleGestureDetector
            if (detector != null && !scaleFedByControlListener) {
                detector.onTouchEvent(ev)
                // 兜底投喂同样要「认出缩放就取消待执行的双击」（反馈 #479）
                if (scaleGestureListener?.scaling == true) cancelPendingDoubleTap()
            } else if (detector == null && ev.pointerCount >= 2 && !scaleOffHintShown) {
                // 缩放开关关着时手势层根本没建，捏合完全没反应也没有任何提示，这里补一条说明。
                scaleOffHintShown = true
                MsgUtil.showMsg(getString(R.string.player_scale_off_hint))
            }
        }
        return handled
    }

    override fun onPause() = onPauseImpl { super.onPause() }

    override fun onResume() = onResumeImpl { super.onResume() }

    override fun onStop() = onStopImpl { super.onStop() }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        OptionalFeatures.handleInteractionTimelineJump(this, requestCode, resultCode, data)
    }

    override fun onDestroy() = onDestroyImpl { super.onDestroy() }

    /**
     * 拖动预览的附加画面由 `PlayerNewUiController` 持有（它要按当前位置换内容）。
     * 这里只记「已经为哪个 cid 取过」，切集换了 cid 才重新取。
     */
    internal var seekThumbCid = 0L

    /**
     * 兜住平台「回车推进焦点」自己抛的 ISE（线上崩溃 #66，成因见 [EditorEnterKeyGuard]）。
     *
     * 播放页**不继承 BaseActivity**（直接 extends Activity，见类声明），所以基类那层
     * dispatchKeyEvent 兜底覆盖不到它；而播放页恰好有单行输入框 `danmaku_send_edit` 与
     * `jump_time_edit`（`activity_player.xml`，都是 singleLine + 无 OnEditorActionListener），
     * 正是平台那条 `shouldAdvanceFocusOnEnter()` 为真的形态，必须单独兜一次。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 联动按键：播放页直接继承 Activity（不经过 BaseActivity），基类那一层的挂点管不到这里，
        // 所以在分发入口单独问一次。两个让位条件：
        // - 焦点在输入框（发弹幕、跳转时间）：那时按键要照常打字，不能被绑定的动作抢走；
        // - 播放器已锁定：锁定期间所有实体键都不响应（与 onKeyDown 的判据保持一致）。
        if (currentFocus !is EditText &&
            !PlayerLockPolicy.shouldBlockPlaybackInput(lockPhase) &&
            KeyActionBinder.handle(this, event.keyCode, event)
        ) return true
        return try {
            super.dispatchKeyEvent(event)
        } catch (e: IllegalStateException) {
            if (!EditorEnterKeyGuard.swallowFocusSearchFailure("PlayerActivity", e)) throw e
            true
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // 锁定期间播放器按键（表冠/方向键/确认键）一律不响应，必须先解锁
        if (PlayerLockPolicy.shouldBlockPlaybackInput(lockPhase)) return super.onKeyDown(keyCode, event)
        // 调音面板开着时，音量键按 1% 微调并吃掉按键（见 adjustGainByKey）；
        // 面板没开就还给系统，保持短按调系统音量、长按弹面板的老手感
        if (adjustGainByKey(keyCode)) return true
        if (isPrepared)
            when (keyCode) {
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> controlVideo()
                // 相对位移的起点用 video_now，避免在主线程上取 native 锁（顺带去掉 ijkPlayer 的非空断言）
                KeyEvent.KEYCODE_DPAD_LEFT -> seekToPosition(video_now - 10000L)
                KeyEvent.KEYCODE_DPAD_RIGHT -> seekToPosition(video_now + 10000L)
                KeyEvent.KEYCODE_DPAD_UP -> changeVolume(true)
                KeyEvent.KEYCODE_DPAD_DOWN -> changeVolume(false)
                // API19 没有 MediaSession（媒体控件默认也不开），耳机线控/蓝牙的媒体键由这里兜底。
                // 有会话的设备上，MediaSession 回调会先把事件吃掉，同一条逻辑两处共用。
                KeyEvent.KEYCODE_MEDIA_NEXT ->
                    if (playNextFromQueue()) true else super.onKeyDown(keyCode, event)
                KeyEvent.KEYCODE_MEDIA_PREVIOUS ->
                    if (playPreviousFromQueue()) true else super.onKeyDown(keyCode, event)
                KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    controlVideo()
                    true
                }
            }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * 把小进度条上那道「当前播放位置」竖线挪到 [video_now] 对应的位置。
     *
     * 中排填充条画的是**拖动目标**（手指推到哪），这根线画的是**现在播到哪**：
     * 横划期间视频还在原位置放着，两道参照叠在同一条轨道上，才看得出这一下划了多远、
     * 要往回划多少。换算交给 [SwipeSeekPlayheadPolicy]（纯函数，边界有单测）。
     *
     * 位置用 video_now 而不是拖动目标——目标那个数每隔一帧都在变，标上去等于第二根填充条。
     */
    /** 1 倍速在 speed_values 里的下标：音轨分离的缓存只能停在这一档。 */
    internal val speedNormalIndex: Int
        get() = speed_values.indexOfFirst { abs(it - 1.0F) < 0.001F }.takeIf { it >= 0 } ?: 2

    override fun onStart() = onStartImpl { super.onStart() }

    @Subscribe(threadMode = ThreadMode.MAIN, sticky = true)
    fun onEvent(snackEvent: SnackEvent) {
        if (isFinishing) return
        Logu.v("event", "onEvent")

        val currentTime = System.currentTimeMillis()

        val duration = when {
            snackEvent.duration > 0 -> snackEvent.duration
            snackEvent.duration == Snackbar.LENGTH_SHORT -> 1950
            snackEvent.duration == Snackbar.LENGTH_INDEFINITE -> Int.MAX_VALUE
            else -> 2750
        }

        val endTime = snackEvent.startTime + duration
        if (currentTime >= endTime) {
            EventBus.getDefault().removeStickyEvent(snackEvent)
        } else {
            MsgUtil.toast(snackEvent.message)
        }
    }

    internal fun eventBusEnabled(): Boolean {
        return SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SNACKBAR_ENABLE, true)
    }

    override fun onPrepared(mediaPlayer: IMediaPlayer) = onPreparedImpl(mediaPlayer)

    override fun finish() = finishImpl { super.finish() }

    // 页面异步绑定：沿用 lateinit 的真实初始化状态，不读取未绑定视图。
    internal val hasBound_action_card: Boolean get() = ::action_card.isInitialized
    internal val hasBound_btn_audio_only: Boolean get() = ::btn_audio_only.isInitialized
    internal val hasBound_btn_danmaku: Boolean get() = ::btn_danmaku.isInitialized
    internal val hasBound_btn_debug: Boolean get() = ::btn_debug.isInitialized
    internal val hasBound_btn_like: Boolean get() = ::btn_like.isInitialized
    internal val hasBound_btn_sleep_timer: Boolean get() = ::btn_sleep_timer.isInitialized
    internal val hasBound_btn_subtitle: Boolean get() = ::btn_subtitle.isInitialized
    internal val hasBound_btn_video_info: Boolean get() = ::btn_video_info.isInitialized
    internal val hasBound_btn_viewpoint: Boolean get() = ::btn_viewpoint.isInitialized
    internal val hasBound_btn_zoom: Boolean get() = ::btn_zoom.isInitialized
    internal val hasBound_button_pool: Boolean get() = ::button_pool.isInitialized
    internal val hasBound_layout_card_bg: Boolean get() = ::layout_card_bg.isInitialized
    internal val hasBound_layout_control: Boolean get() = ::layout_control.isInitialized
    internal val hasBound_layout_top: Boolean get() = ::layout_top.isInitialized
    internal val hasBound_layout_video: Boolean get() = ::layout_video.isInitialized
    internal val hasBound_layout_volume: Boolean get() = ::layout_volume.isInitialized
    internal val hasBound_lock_holder: Boolean get() = ::lock_holder.isInitialized
    internal val hasBound_seek_back_btn: Boolean get() = ::seek_back_btn.isInitialized
    internal val hasBound_seek_forward_btn: Boolean get() = ::seek_forward_btn.isInitialized
    internal val hasBound_seekbar_progress: Boolean get() = ::seekbar_progress.isInitialized
    internal val hasBound_seekbar_volume: Boolean get() = ::seekbar_volume.isInitialized
    internal val hasBound_swipe_seek_overlay: Boolean get() = ::swipe_seek_overlay.isInitialized
    internal val hasBound_text_audio_title: Boolean get() = ::text_audio_title.isInitialized
    internal val hasBound_text_progress: Boolean get() = ::text_progress.isInitialized
    internal val hasBound_text_speed: Boolean get() = ::text_speed.isInitialized
    internal val hasBound_text_subtitle: Boolean get() = ::text_subtitle.isInitialized
    internal val hasBound_text_volume: Boolean get() = ::text_volume.isInitialized

}
