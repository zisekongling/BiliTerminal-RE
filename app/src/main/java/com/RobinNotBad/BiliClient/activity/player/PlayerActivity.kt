package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.AnimationDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceCallback
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.InteractionDebugActivity
import com.RobinNotBad.BiliClient.activity.video.MultiPageResumePolicy
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.adapter.QualitySelectorAdapter
import com.RobinNotBad.BiliClient.adapter.ViewPointAdapter
import com.RobinNotBad.BiliClient.api.ConfInfoApi
import com.RobinNotBad.BiliClient.api.DanmakuApi
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.api.HistoryApi
import com.RobinNotBad.BiliClient.api.InteractionVideoApi
import com.RobinNotBad.BiliClient.api.LikeCoinFavApi
import com.RobinNotBad.BiliClient.api.LiveApi
import com.RobinNotBad.BiliClient.api.LiveDanmakuApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.event.SnackEvent
import com.RobinNotBad.BiliClient.model.HighEnergyData
import com.RobinNotBad.BiliClient.model.InteractionVideoData
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.LocalPageMedia
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.Stats
import com.RobinNotBad.BiliClient.model.Subtitle
import com.RobinNotBad.BiliClient.model.SubtitleLink
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.model.ViewPoint
import com.RobinNotBad.BiliClient.player.AudioFocusPolicy
import com.RobinNotBad.BiliClient.player.CoverTintPolicy
import com.RobinNotBad.BiliClient.player.DashCloudConfig
import com.RobinNotBad.BiliClient.player.DanmakuLoadPolicy
import com.RobinNotBad.BiliClient.player.DanmakuDensityHighEnergy
import com.RobinNotBad.BiliClient.player.PlayerSeekCancelHitPolicy
import com.RobinNotBad.BiliClient.player.PlayerSeekDamping
import com.RobinNotBad.BiliClient.player.PlayerSeekStepPolicy
import com.RobinNotBad.BiliClient.player.DanmakuXmlCounter
import com.RobinNotBad.BiliClient.player.DanmakuManager
import com.RobinNotBad.BiliClient.player.DanmakuStreamLoader
import com.RobinNotBad.BiliClient.player.DanmakuWindow
import com.RobinNotBad.BiliClient.player.BangumiProgressStore
import com.RobinNotBad.BiliClient.player.MultiPageProgressStore
import com.RobinNotBad.BiliClient.player.CollectionAutoPlayPolicy
import com.RobinNotBad.BiliClient.player.CollectionResumeStore
import com.RobinNotBad.BiliClient.player.PlayQueue
import com.RobinNotBad.BiliClient.player.PlayQueueItem
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.PlayQueueSource
import com.RobinNotBad.BiliClient.player.PlaySession
import com.RobinNotBad.BiliClient.player.PlaySessionStore
import com.RobinNotBad.BiliClient.player.ResumeEligibility
import com.RobinNotBad.BiliClient.player.PlayerQueueAuthorPolicy
import com.RobinNotBad.BiliClient.player.IjkNativeLibs
import com.RobinNotBad.BiliClient.player.PlayerDefaults
import com.RobinNotBad.BiliClient.player.PlayerErrorPolicy
import com.RobinNotBad.BiliClient.player.PlayerDisplayModePolicy
import com.RobinNotBad.BiliClient.player.PlayerSoftwareRotatePolicy
import com.RobinNotBad.BiliClient.player.TextureFilterPolicy
import com.RobinNotBad.BiliClient.player.PlayerButtonSlots
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerCardChromePolicy
import com.RobinNotBad.BiliClient.player.PlayerNewUiController
import com.RobinNotBad.BiliClient.player.PlayerUiSwitch
import com.RobinNotBad.BiliClient.player.PlayerLineFailoverPolicy
import com.RobinNotBad.BiliClient.player.PlayerLivePolicy
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.player.PlayerRequestPolicy
import com.RobinNotBad.BiliClient.player.DashPlaybackProxy
import com.RobinNotBad.BiliClient.player.DashPreload
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy
import com.RobinNotBad.BiliClient.player.DashSettings
import com.RobinNotBad.BiliClient.player.QualityAccessPolicy
import com.RobinNotBad.BiliClient.player.LocalAudioTrackPolicy
import com.RobinNotBad.BiliClient.player.ForegroundResumeAction
import com.RobinNotBad.BiliClient.player.PlayerSurfaceBinder
import com.RobinNotBad.BiliClient.player.PlayerSurfaceRebindPolicy
import com.RobinNotBad.BiliClient.player.LiveRefreshPolicy
import com.RobinNotBad.BiliClient.player.SurfaceReattachAction
import com.RobinNotBad.BiliClient.player.VodResumeWatchdogAction
import com.RobinNotBad.BiliClient.player.MediaVolumeRestorer
import com.RobinNotBad.BiliClient.player.PlaybackVolumeMode
import com.RobinNotBad.BiliClient.player.VodPrepareTimeoutPolicy
import com.RobinNotBad.BiliClient.player.PlayerVolumePolicy
import com.RobinNotBad.BiliClient.player.PlayerVolumeStore
import com.RobinNotBad.BiliClient.player.SilentPlayPolicy
import com.RobinNotBad.BiliClient.player.SpeakerWarnPolicy
import com.RobinNotBad.BiliClient.player.SkipCancelPolicy
import com.RobinNotBad.BiliClient.player.SkipOpEdPrefs
import com.RobinNotBad.BiliClient.player.SkipOpEdPolicy
import com.RobinNotBad.BiliClient.player.LongPressSwitchPolicy
import com.RobinNotBad.BiliClient.player.BatteryAudioSavePolicy
import com.RobinNotBad.BiliClient.player.BatteryDisplayPolicy
import com.RobinNotBad.BiliClient.player.DanmakuTimestampPolicy
import com.RobinNotBad.BiliClient.player.ViewPointSkip
import com.RobinNotBad.BiliClient.player.PlayerSpeedPolicy
import com.RobinNotBad.BiliClient.player.PlayerBufferPolicy
import com.RobinNotBad.BiliClient.player.SurfaceTarget
import com.RobinNotBad.BiliClient.player.SeekSettleHoldPolicy
import com.RobinNotBad.BiliClient.player.SwipeSeekPlayheadPolicy
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.service.PlaybackService
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.ui.widget.BatteryView
import com.RobinNotBad.BiliClient.ui.widget.HighEnergyProgressBar
import com.RobinNotBad.BiliClient.ui.widget.RadiusBackgroundSpan
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryZoomPolicy
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.AudioOutputDetector
import com.RobinNotBad.BiliClient.util.BatteryLowPolicy
import com.RobinNotBad.BiliClient.util.CacheAudioRepair
import com.RobinNotBad.BiliClient.util.CachePathResolver
import com.RobinNotBad.BiliClient.util.CacheSegmentStore
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CookieDomainPolicy
import com.RobinNotBad.BiliClient.util.DanmakuFileFetcher
import com.RobinNotBad.BiliClient.util.DisguiseGesture
import com.RobinNotBad.BiliClient.util.DisguisePrefs
import com.RobinNotBad.BiliClient.util.DisguiseSilencer
import com.RobinNotBad.BiliClient.util.ExternalCacheRoots
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.KeyActionBinder
import com.RobinNotBad.BiliClient.util.Haptics
import com.RobinNotBad.BiliClient.util.live.LiveStreamSelector
import com.RobinNotBad.BiliClient.util.LocalVideoProgress
import com.RobinNotBad.BiliClient.util.LocalAudioOnlyPolicy
import com.RobinNotBad.BiliClient.util.BluetoothOutput
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.PageOrderStore
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.PlaybackKeepAliveGuide
import com.RobinNotBad.BiliClient.util.PlaybackNotificationPolicy
import com.RobinNotBad.BiliClient.util.QuickPhrasePolicy
import com.RobinNotBad.BiliClient.util.QuickPhraseStore
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import com.RobinNotBad.BiliClient.util.watch.WatchLogStore
import com.RobinNotBad.BiliClient.util.view.CardScrimLayout
import com.RobinNotBad.BiliClient.util.view.EditorEnterKeyGuard
import com.RobinNotBad.BiliClient.util.view.TextInsertion
import com.google.android.material.snackbar.Snackbar
import master.flame.danmaku.controller.IDanmakuView
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.IDanmakuIterator
import master.flame.danmaku.danmaku.model.IDanmakus
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.json.JSONObject
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import tv.danmaku.ijk.media.player.misc.ITrackInfo
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.Pattern
import kotlin.math.abs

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
    private var destroyed = false

    private var ijkPlayer: IjkMediaPlayer? = null
    private var mDanmakuView: IDanmakuView? = null
    // 弹幕配置/解析/回调统一交给 DanmakuManager（方案 B），Activity 只保留视图引用做显隐与布局
    private var danmakuManager: DanmakuManager? = null

    private var surfaceView: SurfaceView? = null
    private var textureView: TextureView? = null
    // Surface 就绪改为事件回调：取代原来「每 200ms 轮询 surface」的 surfaceTimer。
    // 原实现每次 setDisplay()（首播/切清晰度/切分页/切听视频模式）都要新建一个 Timer 线程，
    // 且 surface 未就绪时最长要等满一个轮询周期（200ms）才开始 prepareAsync，直接拖慢首帧。
    private var surfaceBinder: PlayerSurfaceBinder? = null

    private var subtitleLinks: Array<SubtitleLink>? = null
    private var subtitles: Array<Subtitle>? = null
    private var subtitle_curr_index: Int = 0
    private var subtitle_shown_index: Int = -2 // 当前已展示的字幕下标，-2 表示尚未展示过任何字幕，-1 表示当前不显示
    private var subtitle_count: Int = 0
    private var subtitle_delta: Float = 0f

    private lateinit var layout_control: RelativeLayout
    private lateinit var layout_top: RelativeLayout
    private lateinit var layout_video: RelativeLayout
    private lateinit var layout_card_bg: RelativeLayout
    private lateinit var layout_audio_only: RelativeLayout
    private lateinit var layout_speed: LinearLayout
    private lateinit var right_control: LinearLayout
    private lateinit var loading_info: LinearLayout
    private lateinit var bottom_buttons: RelativeLayout
    // 槽位容器：按钮放哪几个、怎么排，由用户布局决定（见 player/PlayerButtonSlots.kt）
    private lateinit var button_pool: LinearLayout
    private lateinit var left_column_slots: LinearLayout
    private lateinit var left_group_scroll: HorizontalScrollView
    private lateinit var left_group_slots: LinearLayout
    private lateinit var right_column_slots: LinearLayout
    private lateinit var right_group_scroll: HorizontalScrollView
    private lateinit var right_group_slots: LinearLayout
    private lateinit var bottom_left_slots: LinearLayout
    private lateinit var bottom_right_slots: LinearLayout
    private lateinit var bottom_group_scroll: HorizontalScrollView
    private lateinit var bottom_group_slots: LinearLayout
    private var buttonSlots: PlayerButtonSlots? = null

    /** 四个区的容量是否已经按这台机器的实际可用尺寸量过（反馈 #453，一次页面生命周期里只量一次）。 */
    private var capacityResolved = false
    private var newPlayerUi: PlayerNewUiController? = null

    /**
     * 封面色取色的 Glide 目标。
     *
     * 必须持有引用：`Glide.with(applicationContext)` 的 RequestManager 是进程级的，不随本页销毁自动
     * 清理；匿名 target 不 clear 会让资源一直处于 acquired 状态，触发 Glide 的
     * `Cannot recycle a resource while it is still acquired`（控制台崩溃 #402/#403/#409/#411）。
     */
    private var coverTintTarget: CustomTarget<Bitmap>? = null
    private lateinit var card_subtitle: LinearLayout
    private lateinit var card_danmaku_send: LinearLayout
    /** 「跳到指定时间」的页内输入卡片（QQ#9；26.11.14 从独立 Activity 改成与发弹幕同构的卡片）。 */
    private lateinit var card_jump_time: LinearLayout
    private lateinit var jump_time_edit: EditText
    private lateinit var card_page_selector: LinearLayout
    private lateinit var card_quality_selector: LinearLayout
    private lateinit var card_viewpoint_selector: LinearLayout

    private lateinit var img_loading: ImageView
    private var anim_loading: AnimationDrawable? = null
    private lateinit var btn_control: ImageButton
    private lateinit var btn_danmaku: ImageButton
    private lateinit var btn_loop: ImageButton
    private lateinit var btn_rotate: ImageButton
    private lateinit var btn_subtitle: ImageButton
    private lateinit var btn_danmaku_send: ImageButton

    private lateinit var btn_audio_only: ImageButton
    private lateinit var btn_page_selector: ImageButton
    private lateinit var btn_auto_next: ImageButton
    private lateinit var btn_quality: ImageButton
    private lateinit var btn_viewpoint: ImageButton
    private lateinit var btn_debug: ImageButton
    private lateinit var lock_btn: ImageButton
    private lateinit var lock_overlay: View
    private lateinit var left_control: LinearLayout
    /** 锁定期间锁定按钮的落脚点（root 层，压在 lock_overlay 之上）；见 [parkLockButton]。 */
    private lateinit var lock_holder: FrameLayout
    /** 当前生效的按钮布局；锁定态要靠它判断锁定按钮被摆在哪一区。 */
    private var playerUiLayout: PlayerUiLayout.Layout = PlayerUiLayout.DEFAULT
    /** 播放器菜单里的「跳到指定时间」（QQ#9）；非直播时由 onPrepared 置为可见。图标按钮，文字在 contentDescription。 */
    private lateinit var jump_time_btn: ImageButton
    private lateinit var seekbar_progress: HighEnergyProgressBar
    private lateinit var seekbar_speed: SeekBar
    private lateinit var text_progress: TextView
    /**
     * 直播间「刷新」键（控制台反馈）：直播时顶替进度条的那颗小胶囊，只在直播页出现。
     *
     * 存在的理由：直播从后台切回时会从切出那一帧继续播、不是最新帧，回前台的自动重连
     * 也不保证落在最新位置，用户需要一颗能手动校准的键（见 [refreshLiveStream]）。
     */
    private lateinit var btn_live_refresh: TextView
    /** 连播队列按钮：图标按钮，当前模式写在 contentDescription 里（见 [updateQueueModeButton]）。 */
    private lateinit var queue_mode_btn: ImageButton
    /**
     * G02 ±N 秒快退 / 快进按钮（26.11.13）。
     *
     * 文字按钮：格子里的文字是「«10s / 10s»」，步长来自设置 [SettingsKeys.PLAYER_SEEK_STEP_SECONDS]，
     * 每次 [refreshSeekButtons] 重算。直播没有时间点，onPrepared 的直播分支统一置 GONE。
     */
    private lateinit var seek_back_btn: TextView
    private lateinit var seek_forward_btn: TextView

    /**
     * 26.11.15 新增的 7 个动作类按钮：睡眠定时 / 点赞 / 投币 / 收藏 / 下载 / 上一个 / 下一个。
     *
     * 它们没有可调设置，点一下直接产生动作（或弹出本页共用的一张 [action_card]）。
     * 默认都不占槽位——收在「更多」收纳格里，用户想固定住再自己摆出来。
     */
    private lateinit var btn_sleep_timer: ImageButton
    private lateinit var btn_like: ImageButton
    private lateinit var btn_coin: ImageButton
    private lateinit var btn_favorite: ImageButton
    private lateinit var btn_download: ImageButton
    private lateinit var btn_prev_video: ImageButton
    private lateinit var btn_next_video: ImageButton

    /** 放大（反馈 #293）：默认连收纳格都不进，用户摆进槽位才出现；图标随放大状态换。 */
    private lateinit var btn_zoom: ImageButton

    /**
     * [refreshZoomIcon] 上次画出来的放大状态。
     *
     * 缩放过程中 [clampVideoOffset] 会被反复调用（每一帧捏合都调一次），图标状态没变时不该再
     * 去 setImageResource——那会白白重新生成一次 Drawable 再重绘。null 表示还没画过。
     */
    private var zoomIconZoomed: Boolean? = null

    /** 睡眠定时 / 投币 / 收藏共用的那张卡片（标题与按钮行都在代码里填）。 */
    private lateinit var action_card: LinearLayout
    private lateinit var action_card_title: TextView
    private lateinit var action_card_options: LinearLayout

    /** 点赞状态：`null` 表示还没查过 relation 接口，第一次点会先查再写。 */
    private var liked: Boolean? = null

    /** 睡眠定时：剩下的分钟数（0 = 没设定）与那次待执行的暂停任务。 */
    private var sleepTimerMinutes: Int = 0
    private var sleepTimerRunnable: Runnable? = null
    private lateinit var text_online: TextView
    private lateinit var text_volume: TextView
    private lateinit var loading_text0: TextView
    private lateinit var loading_text1: TextView
    private lateinit var text_speed: TextView
    private lateinit var text_newspeed: TextView

    /** 低电量切听视频提醒条（26.12.08）。 */
    private lateinit var batteryAudioBanner: LinearLayout
    private lateinit var batteryAudioBannerText: TextView
    private var batteryPromptedThisSession = false
    private var batteryReceiverRegistered = false
    private var lastBatteryIntent: Intent? = null
    private val hideBatteryBannerRunnable = Runnable { hideBatteryAudioBanner() }
    private val batterySaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null || destroyed) return
            lastBatteryIntent = intent
            onBatteryChanged(intent)
        }
    }

    /**
     * 顶栏电量的唯一接线点：决定显示电池图标还是百分比数字，并刷新数值与配色。
     *
     * 「显示电量」关掉、或 API 21 以下取不到电量时两个控件都藏；「电量显示百分比」打开时电池图标
     * 让位给 [batteryPercentText]（文本与配色档位来自纯函数 [BatteryDisplayPolicy]，这里只负责取色与画闪电）。
     * onResume、控制栏浮现与电量广播都会走一遍，所以在设置页里改完返回播放页立即生效。
     */
    private fun applyBatteryDisplay() {
        if (!::batteryView.isInitialized || !::batteryPercentText.isInitialized) return
        // 取不到电量时（「显示电量」关掉，或这台机器两个来源都读不到）两个控件都藏：
        // 开关只负责「用户不想看」，读不到电量不该把数字画成 0%。
        val show = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_BATTERY, true)
        val percent = if (show) currentBatteryPercent() else -1
        if (percent < 0) {
            batteryView.visibility = View.GONE
            batteryPercentText.visibility = View.GONE
            return
        }
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_BATTERY_PERCENT, false)) {
            batteryView.setPower(percent)
            batteryView.visibility = View.VISIBLE
            batteryPercentText.visibility = View.GONE
            return
        }
        batteryView.visibility = View.GONE
        val text = BatteryDisplayPolicy.text(percent)
        if (text == null) {
            batteryPercentText.visibility = View.GONE
            return
        }
        val charging = isBatteryCharging()
        val colors = ColorScheme.darkColors()
        val color = when (BatteryDisplayPolicy.tone(percent, charging)) {
            BatteryDisplayPolicy.Tone.CHARGING -> colors.SUCCESS
            BatteryDisplayPolicy.Tone.LOW -> colors.ERROR
            BatteryDisplayPolicy.Tone.NORMAL -> colors.TEXT_PRIMARY
        }
        batteryPercentText.text = text
        batteryPercentText.setTextColor(color)
        val bolt = if (charging) StringUtil.getDrawable(this, R.drawable.island_icon_charging).mutate().apply {
            setColorFilter(color, PorterDuff.Mode.SRC_IN)
            val size = ToolsUtil.dp2px(8f)
            setBounds(0, 0, size, size)
        } else null
        TextViewCompat.setCompoundDrawablesRelative(batteryPercentText, bolt, null, null, null)
        batteryPercentText.visibility = View.VISIBLE
    }

    /**
     * 当前电量百分比，取不到返回 -1。
     *
     * 主路径是 API 21 起才有的 [BatteryManager.getIntProperty]；**21 以下 `getSystemService` 拿不到
     * BatteryManager**（[batteryManager] 恒为 null），26.12.13 反馈里安卓 4.4 定制儿童表的顶栏电量
     * 就整个不见了。这时退回 ACTION_BATTERY_CHANGED 粘性广播的 EXTRA_LEVEL / EXTRA_SCALE，
     * 与低电量提醒同一条 [BatteryLowPolicy.percentOf] 口径（不能把 level 直接当百分比）。
     */
    private fun currentBatteryPercent(): Int {
        val manager = batteryManager
        if (manager != null) {
            // 个别设备支持但没实现 BATTERY_PROPERTY_CAPACITY，返回 Int.MIN_VALUE 或直接抛
            val value = runCatching {
                manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrDefault(-1)
            if (value >= 0) return value
        }
        val intent = stickyBatteryIntent() ?: return -1
        return BatteryLowPolicy.percentOf(
            intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
        )
    }

    /**
     * 已经收到过的电量广播；还没有就现取一条粘性广播。
     *
     * `registerReceiver(null, …)` 只读粘性值、不留下监听（返回后立即失效），正好用来补首帧那一次取值。
     */
    private fun stickyBatteryIntent(): Intent? = lastBatteryIntent ?: runCatching {
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()

    /** 是否在充电：优先用已经收到的电量广播，没有就现取一条粘性广播。 */
    private fun isBatteryCharging(): Boolean {
        val intent = stickyBatteryIntent() ?: return false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    /**
     * 「无极调音」弹层（`layout_volume`）：软件增益滑条 0~100%，长按音量 +/- 打开。
     *
     * 与 [text_volume]（系统媒体音量提示）是两套东西：短按音量键仍调系统音量，
     * 长按弹这个滑条调播放器自己的输出电平（见 [applyVolumeGain]）。
     */
    private lateinit var layout_volume: LinearLayout
    private lateinit var seekbar_volume: SeekBar
    private lateinit var text_volume_title: TextView
    private lateinit var text_newvolume: TextView

    /** 当前软件增益（百分比 0~100），唯一真相；换算/钳制见 [PlayerVolumePolicy]。 */
    private var volumeGainPercent = PlayerVolumePolicy.DEFAULT_PERCENT

    /** 这一次是「静音播放」进来的（详情页按钮或「默认静音播放」）：只影响本次播放，不落盘。 */
    private var silentStart = false

    /** 静音起播后用户动过调音（滑条 / 音量键 / 数值输入）：动了才允许把增益落盘。 */
    private var volumeTouchedByUser = false

    /** 被「静音播放」置零的系统媒体音量原值；-1 = 没有待还原的值。 */
    private var mutedSystemVolume = -1

    /** 调音面板为「听准音量」暂停了视频：收起面板时要恢复播放。 */
    private var pausedByVolumePanel = false

    /** 静音起播的提示只说一次：切清晰度/重试会重建播放器再走一遍 onPrepared。 */
    private var silentHintShown = false

    /** 未连耳机外放提醒（反馈 #501）：每次进播放页只判一次；弹窗等待期间暂停起播。 */
    private var speakerWarnChecked = false
    private var awaitingSpeakerConfirm = false
    /** 只当「可关闭的句柄」用：弹窗本身一律由 [TerminalDialog.actionList] 造，这里存基类即可。 */
    private var speakerWarnDialog: android.app.Dialog? = null
    /** 「仅蓝牙」档（反馈 #460）要跟着蓝牙插拔重算增益，这个回调句柄在 onDestroy 里注销。 */
    private var audioDeviceCallback: AudioDeviceCallback? = null

    @JvmField var text_title: TextView? = null
    private lateinit var text_subtitle: TextView
    private lateinit var text_audio_title: TextView
    private lateinit var text_audio_subtitle: TextView

    private var progressRunnable: Runnable? = null
    private var speedTimer: Timer? = null
    private var loadingRunnable: Runnable? = null
    private var onlineTimer: Timer? = null
    private var mainHandler: Handler? = null

    private var speedHintOriginalParent: ViewGroup? = null
    private var speedHintOriginalIndex: Int = -1
    private var speedHintOriginalLp: ViewGroup.LayoutParams? = null

    /** 影子按钮的状态对齐定时器（同一按钮放多份时才有活干，见 [PlayerButtonSlots.syncMirrors]）。 */
    private var mirrorSyncTimer: Runnable? = null
    private var resizePostRunnable: Runnable? = null // 改变视频尺寸后的位置延时修正，避免快速旋转时叠加
    private var video_url: String? = null
    private var danmaku_url: String = ""
    /**
     * 系统媒体会话（[MediaSession]，API 21+）。
     *
     * **字段刻意声明成 [Any]**：MediaSession 是 API 21 才有的类，而本应用 minSdk 19。
     * 字段描述符里的类型在类加载/校验阶段就可能被解析，若这里写 `MediaSession?`，API 19
     * 设备加载本 Activity 时有 NoClassDefFoundError 风险（媒体控件默认关闭，但类照样要加载）。
     * 因此所有真实用法都放在 `SDK_INT >= LOLLIPOP` 的分支里，用局部 `as? MediaSession`
     * 强转后再操作；未初始化时字段为 null。
     */
    private var mediaSession: Any? = null

    /**
     * 取未初始化的会话对象（API 19 恒为 null）。
     *
     * 刻意返回 [Any] 而不是 MediaSession：方法签名里的类型同样会在链接/校验阶段参与解析，
     * 让 API21 的类名只出现在 `SDK_INT >= LOLLIPOP` 分支内的局部 `as? MediaSession`，
     * 才是 API19 上最稳妥的写法。调用方拿到后必须自行强转。
     */
    private fun mediaSessionOrNull(): Any? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) mediaSession else null

    /**
     * 连播队列（顺序/倒序/随机/单曲），来源为当前页的 pagenames/cids 或懒加载的 UP 主投稿。
     *
     * null 表示"没有可连播的列表"：单条视频、或列表只有一项且没加载 UP 主投稿时。
     * 队列与虚拟合集层（[returnPlaylist]、[enterCollectionPlaylist]）是并存的两层：
     * 后者决定"当前能切哪些 P"，本队列只决定"播完之后下一个是谁"。
     */
    private var playQueue: PlayQueue? = null

    /** 上一次播放会话落盘的时间（墙钟），用于 15 秒节流 */
    private var lastSessionSaveAt = 0L

    /**
     * 直播的"实际看了多久"（毫秒）。直播没有进度可续，但看过 5 秒以上仍值得给「继续播放」
     * 一个回直播间的入口。
     *
     * 只在 [progressChange] 的播放分支里按墙钟累计：暂停/缓冲时那个循环会停掉，
     * 恢复后的第一拍间隔超过 [LIVE_WATCH_TICK_GAP_MS] 就只当重新计时，不把停着的那段算进来。
     */
    private var liveWatchedMs = 0L
    private var liveWatchTickAt = 0L

    /** Intent/会话恢复带进来的队列 token，等 pagenames/cids 就绪后再 decode */
    private var pendingQueueToken: String? = null

    /** UP 主投稿队列是否正在加载，防止连点重复请求 */
    private var uploaderQueueLoading = false

    /** 「按所属合集连播」的查询是否在途（点连播 / 一集播完时各会查一次，避免重复发请求）。 */
    private var collectionQueueLoading = false

    /**
     * 弹幕分段窗口加载器（批次 2，见 [DanmakuStreamLoader]）。
     *
     * 与 [danmakuManager] 同生命周期：`bindDanmakuView()` 里创建、`releaseDanmaku()` 里释放。
     * 旧链路是"整段视频的 6 分钟分段全下完"；窗口链路只保证当前位置前后各 2 段，
     * 首窗口失败时由调用方回退整段/XML 链路。
     */
    private var danmakuStreamLoader: DanmakuStreamLoader? = null

    @Volatile // 被 PlaybackService 定时线程读（serviceIsPlaying）
    private var isPlaying: Boolean = false
    // 主线程写、弹幕渲染线程读（见 bindDanmakuView 里的位置回调），必须 volatile，
    // 否则弹幕线程可能长时间读到过期的 true，继续把重建窗口期的脏位置灌进 DanmakuTimer
    // 另：PlaybackService 的定时线程也会读它（serviceIsPlaying），同样需要可见性保证
    @Volatile
    private var isPrepared: Boolean = false
    private var hasDanmaku: Boolean = false

    /**
     * 第三方弹幕（弹弹play）标记：换源播放时私有侧带 `third_party_danmaku=true`，
     * 弹幕 XML 由私有侧异步准备好后再回灌（见 [applyThirdPartyDanmaku]）。
     * 置位时本页**不下载** B 站弹幕，也不显示发送弹幕按钮。
     */
    private var thirdPartyDanmaku = false
    private var thirdPartyDanmakuBgmId = 0L
    private var thirdPartyDanmakuEpisode = 0
    private var thirdPartyDanmakuTitle: String? = null
    private var thirdPartyDanmakuAltTitle: String? = null
    private var isOnlineVideo: Boolean = false
    private var isLiveMode: Boolean = false

    // ---- Surface 重建 / 暂停态重绘 / 直播后台恢复状态 ----
    private var isInForeground: Boolean = false
    private var surfaceDetached: Boolean = false
    private var pausedByBackground: Boolean = false
    private var liveWentBackground: Boolean = false
    private var liveReconnectDeferred: Boolean = false
    private var liveReconnectGeneration: Int = 0
    private var isBuffering: Boolean = false
    private var bufferingStartPosMs: Int = 0
    private var bufferingAdvanceTicks: Int = 0
    private var pausedSurfaceRepainting: Boolean = false
    private var pausedSurfaceRepaintGeneration: Int = 0
    private var pausedSurfaceRepaintTimeout: Runnable? = null
    private var pausedSurfaceRepaintStartMs: Long = 0L
    private var vodWentBackgroundWhilePaused: Boolean = false
    private var livePrepareWatchdog: Runnable? = null
    private var liveUrlRefreshedInCycle: Boolean = false
    /** 上次被接受的「手动刷新直播流」时刻（`SystemClock.elapsedRealtime()`，0 = 还没点过），见 [refreshLiveStream]。 */
    private var liveRefreshTapMs: Long = 0L

    // ---- 点播回前台续播（反馈 #524）----
    /**
     * 「用户或别的应用主动暂停过」：回前台不得自动续播。
     *
     * 覆盖通知栏/手表媒体卡片暂停、播放键与双击、睡眠定时、音量面板、音频焦点丢失、退出收尾；
     * 只有 onPause 的后台策略暂停不算（那条路给 [playerPause] 传 byBackgroundPolicy = true）。
     * 回前台决策后与 [playerResume] 里清掉。
     */
    private var autoResumeVetoed: Boolean = false
    /** 回前台续播后的「出帧看门狗」：迟迟没有画面就按既有手段重建播放器，别停在黑屏。 */
    private var vodResumeWatchdog: Runnable? = null
    private var vodResumeWatchdogGeneration: Int = 0
    /** 续播后是否收到过渲染帧回调。 */
    private var vodResumeFrameRendered: Boolean = false
    /** 续播时的播放位置，用来看门狗触发时位置有没有推进。 */
    private var vodResumeStartPosMs: Int = 0

    /**
     * 是否在等私有侧解析「备用片源」（见 OptionalFeatures.requestThirdPartyResolve）。
     *
     * 这类播放请求本身没有 url：私有侧只带「片名 + 第几集」进来，播放页先照常初始化、
     * 停在载入中，等解析出真正的地址后再 setDisplay。
     */
    private var waitingThirdPartySource: Boolean = false
    private var isSeeking: Boolean = false
    private var firstFrameSeen = false
    private var firstFrameStartPosition: Int? = null
    private var firstFrameRetryUsed = false
    private var danmakuPausedForBackground: Boolean = false
    private var autoAudioOnlyForBackground: Boolean = false
    private var pendingInternalResumeMs: Long = -1L
    private var lastProgressTextSec: Int = -1
    private var lastProgressTextSaved: Long = -1L
    private var lastProgressTextTotalMs: Long = -1L
    private var lastProgressTextRound: Boolean = false
    private var isDanmakuVisible: Boolean = false

    /**
     * 最近一次「有意跳转」的目标位置，配合 [seekSettleUntilMs] 只给回跳守卫用。
     *
     * -1 表示还没发生过任何有意跳转。写入口只有 [markSeekTarget] 一处。
     */
    private var intendedSeekTargetMs: Int = -1

    /**
     * 有意跳转的「静默截止时刻」（[android.os.SystemClock.elapsedRealtime]）。
     *
     * 存在的理由：`markSeekTarget` 只是把 `video_now` 改成新位置，而 IJK 的 seek 是**异步**的。
     * 落地前的那一两拍 `progressChange` 读到的还是旧位置，于是 `previousVideoNow` 被推高、
     * 下一拍照常比较出一次「倒退」——补 `markSeekTarget` 本身并不足以消掉那条假回跳日志
     * （控制台反馈 #297 里那行 `播放位置回跳>从 14798ms 退到 0ms`）。
     */
    private var seekSettleUntilMs: Long = 0L

    /**
     * 最近一次有意跳转**发起时**的位置（毫秒），配合 [intendedSeekTargetMs] 判断读数落在目标哪一侧。

     * -1 表示没有待落地的跳转。写入口只有 [markSeekTarget]。
     */
    private var seekHoldFromMs: Int = -1

    /**
     * 「钉住目标位置」的截止时刻（[android.os.SystemClock.elapsedRealtime]），见 [SeekSettleHoldPolicy]。
     *
     * 与 [seekSettleUntilMs] 不是一回事：那个只是「不把这段回落记成回跳」的日志静默期（1.5s），
     * 这个真的要拦住 `video_now` 的写入（最多 [SEEK_HOLD_MAX_MS]）。
     */
    private var seekHoldUntilMs: Long = 0L

    /** 播放页触摸锁定的当前状态（状态转移见 [PlayerLockPolicy]）。 */
    private var lockPhase = PlayerLockPolicy.Phase.UNLOCKED

    /** 锁定期间被拦下的 [finish]，解锁后补执行，避免系统主动的退出请求被永久吞掉。 */
    private var pendingFinish = false
    private var isAudioOnlyMode = false
    private var isLocalAudioFile = false

    /**
     * 当前这个「听视频模式」是不是因为这份本地缓存只有音轨才自动打开的（反馈 #325）。
     *
     * 有它才能安全地退出：缓存文件夹连播时，从纯音频切到视频要自动回落成视频模式；
     * 但用户自己点开听视频模式看普通视频时，换页不能替他做主关掉。
     */
    private var audioOnlyForcedByFile = false
    private var audioTrackUrl: String? = null // DASH外部音频轨道
    private var audioPlayer: android.media.MediaPlayer? = null // 外部音频播放器

    /**
     * 当前这份本地缓存是不是「音轨分离」——此刻倍速被锁在 1x（反馈 #231）。
     *
     * 为什么必须锁：双文件的音频挂在第二路 [android.media.MediaPlayer] 上，而倍速只作用在主播放器的
     * 视频流（IJK 的 setSpeed），音轨仍按原速走。用户报的就是「倍速下音画不同步」。
     * 锁的判定与解除全在 [initAudioTrack] 里（每次重建都重新算一遍），其余入口只读它。
     */
    private var externalAudioSpeedLocked = false

    /** 「已锁 1 倍速」的提示只弹一次，别让切清晰度这种重建反复打扰。 */
    private var externalAudioSpeedHintShown = false

    /**
     * 锁之前用户选的倍速（真值，不是档位下标）；-1 = 没记过。解锁时还回去。
     *
     * 反馈 #287 起倍速可以是任意数值（如 1.37），下标表达不了，所以这里存 Float。
     */
    private var speedBeforeExternalAudioLock = -1f

    /**
     * 外挂音轨此刻是否真的在跑（由 [syncExternalAudioPlayback] / [playerPause] 维护）。
     *
     * 为什么不用 `MediaPlayer.isPlaying`：那是每次都要走 binder 的调用，而这个标志在
     * 250ms 定时器里每轮都要读；更关键的是它**不表达我们的意图**——静音期间这条音轨
     * 会被主动暂停（见 [AudioSeekVolumePolicy]），但"视频还在播"，两者不是一回事。
     */
    private var externalAudioRunning: Boolean = false

    /**
     * 外部音频轨道的「seek 冷却截止时刻」（`SystemClock.elapsedRealtime()`）。
     * `MediaPlayer.seekTo` 是异步的：seek 还没落地时 `currentPosition` 仍停在旧位置，
     * 此时若继续按 800ms 偏差校正就会对同一次拖动再 seek 一遍，听感是"拖完停两次"。
     * 由 [seekToPosition] 写入，[progressChange] 的音频校正读取。
     */
    private var audioResyncSuppressMs: Long = 0L

    /** 本次列出的附加标注点的键（与看点列表尾部一一对应，点过后回传给覆盖层）。 */
    private var segmentHighlightKeys: List<String> = emptyList()

    companion object {
        /** `onSaveInstanceState` 保存的播放位置（毫秒），用于系统重建本页后回到原位 */
        private const val STATE_POSITION = "player_state_position"

        /**
         * 看点卡片里「附加标注点」这一行的 [ViewPoint.type]。
         *
         * 取负数是刻意的：B 站自己的 `view_points` 用 1（片头）/2（片尾）等正数，
         * 负数不会再撞上以后新增的类型，也不会被 [ViewPointSkip.buildSegments] 的
         * `type` 判断误当成片头片尾。
         */
        private const val VIEWPOINT_TYPE_EXT = -1

        /**
         * 「先跳播放页、再解析备用片源」的 Intent 标记（由私有侧设置）。
         *
         * 置位时 Intent 里没有 url，本页会先进入载入中，再让私有侧异步解析出地址。
         */
        private const val EXTRA_THIRD_PARTY_PENDING = "third_party_pending"

        /**
         * 「换源播放 + 第三方弹幕」的 Intent 标记（由私有侧设置）。
         *
         * 置位时不下载 B 站弹幕，改为让私有侧按 bgm 条目 / 标题去弹弹play 拉弹幕，
         * 写好 B 站格式 XML 后通过 [applyThirdPartyDanmaku] 回灌。
         */
        private const val EXTRA_THIRD_PARTY_DANMAKU = "third_party_danmaku"

        /** 自动恢复的最多次数，超过就只提示、交回给用户手动重试 */
        private const val MAX_STALL_RETRY = 3

        /**
         * 弹幕整条链路都失败后的自动重试次数上限。
         *
         * 弱网下弹幕接口往往先失败、过一会儿又能通（26.11.21 反馈：视频和弹幕都在放，界面却一直
         * 弹「网络错误」）。改成静默重试，恢复后能自己把这几分钟的弹幕补回来。
         */
        private const val DANMAKU_RETRY_LIMIT = 3

        /** 两次弹幕重试的间隔，与 DanmakuStreamLoader 的冷却时间取同一个量级。 */
        private const val DANMAKU_RETRY_DELAY_MS = 20_000L

        /** 两次自动恢复之间的最小间隔，避免刚重建完又被判停滞 */
        private const val STALL_RETRY_COOLDOWN_MS = 15_000L

        /**
         * seek 之后外部音频轨道偏差校正的冷却时长（毫秒）。
         * 要盖住 `MediaPlayer.seekTo` 的异步窗口：seek 完 currentPosition 才会跳到新位置，
         * 冷却太短仍会在 seek 落地前触发二次校正（重复 seek 造成可闻停顿）。
         */
        private const val AUDIO_RESYNC_COOLDOWN_MS = 1_200L

        /**
         * 弹幕时钟偏差超过这个值就认为"媒体时钟没接上"（体检日志的判据）。
         *
         * 正常值只来自「250ms 采样 + 40ms/帧蠕动」，即 ±300ms 量级，所以 500ms 已是异常。
         */
        private const val DANMAKU_DRIFT_ALERT_MS = 500L

        /**
         * 弹幕时钟体检日志的最小间隔（毫秒）。
         *
         * 只在偏差超标时打，且限到这个频率：日志要拼字符串 + 写文件，健康状态下不该白烧；
         * 而不限频时，媒体时钟真没接上会变成每 250ms（一个采样周期）一条。
         */
        private const val DANMAKU_DRIFT_LOG_INTERVAL_MS = 5_000L

        /**
         * 播放位置「回跳」告警阈值（毫秒，反馈 #215）。
         *
         * 正常播放位置只会单调前进；用户自己拖进度条走的是 [seekToVideo]，那条路会先把
         * [video_now] 同步到目标位置。所以播放器报出来的位置比上一帧还小这么多，只可能是
         * 播放器自身往回跳（解码器重定位、缓存文件索引异常、看门狗重建后的续播点）。
         */
        private const val POSITION_BACKJUMP_ALERT_MS = 3_000

        /** 回跳 / seek 落点告警的最小间隔（毫秒），真出问题时也不至于每 250ms 刷一条。 */
        private const val POSITION_BACKJUMP_LOG_INTERVAL_MS = 3_000L

        /** seek 之后隔多久去实测落点（毫秒）。IJK 的 seek 是异步的，太早取到的还是旧位置。 */
        private const val SEEK_LANDING_CHECK_MS = 1_500L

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
        private const val SEEK_SETTLE_SUPPRESS_MS = SEEK_LANDING_CHECK_MS

        /**
         * [isSeekSettlingInto] 判「读数已贴住目标位置」的容差（毫秒）。
         *
         * 与回跳阈值 [POSITION_BACKJUMP_ALERT_MS] 同值：本来就小于阈值的偏差不会被判成回跳，
         * 所以容差收紧也不增加报警，取同一个数只是让「多大的偏差算贴住」和「多大的偏差算回跳」
         * 出自同一处，将来调阈值时两边不会打架。
         */
        private const val SEEK_SETTLE_TOLERANCE_MS = POSITION_BACKJUMP_ALERT_MS

        /**
         * 一次有意跳转最多把进度条「钉」在目标位置上多久（毫秒，反馈 #383）。
         *
         * IJK 的 seek 落地时间取决于解码器重定位与文件读取速度：在线流几百毫秒，本地缓存在
         * 32GB 低端机（反馈 #383 的 XTC msm8937）的 eMMC 上可能到秒级。这段时间里若把播放器
         * 报出来的旧位置写回 [video_now]，进度条就会「松手弹回拖动前、再跳过去」——用户说的乱跳。
         *
         * 上限的意义：seek 真失败时不能永远骗自己，宁可让进度条跳一下。超时会留一条 W 日志。
         */
        private const val SEEK_HOLD_MAX_MS = SeekSettleHoldPolicy.DEFAULT_MAX_HOLD_MS

        /**
         * G07「高能条本地兜底」等弹幕装载的时间（毫秒）。
         *
         * 高能数据在页面初始化早期就请求，而弹幕要等播放器 prepare、DFM 再 prepare 之后才装载完；
         * 取太早只会拿到空快照。一次性延迟，不做轮询——没有数据的视频也不该被反复吵。
         */
        private const val DENSITY_FALLBACK_DELAY_MS = 6_000L

        /**
         * G06「封面取色」的采样边长（像素）。
         *
         * 只为了取一个颜色，解 48×48 就够了：投票算法对分辨率不敏感，
         * 而封面原图动辄 1080p，解全尺寸再多缩一遍纯属浪费手表的内存和电。
         */
        private const val COVER_TINT_SAMPLE_PX = 48

        /**
         * 「点弹幕空降」允许的最大按压时长（毫秒）。
         *
         * 只认短促点击：拖动进度、双击、长按都会走到 ACTION_UP，若不筛时长，
         * 松手那一刻就会被当成一次空降点击。
         */
        private const val DANMAKU_TAP_MAX_MS = 300L

        /** 恢复后位置又前进了这么多毫秒，才算"真的播起来了"，恢复计数清零 */
        private const val STALL_RECOVERED_MS = 5_000

        /**
         * 本地视频续播位置的周期落盘间隔（毫秒）。
         *
         * 只靠退出钩子会丢位置：被系统直接杀进程时 onPause/onStop 里写的已经是最后一次，
         * 之后播放的那一截就没了。15 秒与投稿视频的在线心跳同频，最大丢失量可接受。
         */
        private const val LOCAL_PROGRESS_SAVE_INTERVAL_MS = 15_000L

        /**
         * 自动跳转之后，片头/片尾判定暂停多久（毫秒）。
         *
         * 要盖住「`markSeekTarget` 写了新位置、IJK 的异步 seek 还没落地」那段窗口：窗口内
         * `progressChange` 会把 `video_now` 拉回旧位置，旧位置若仍在片段内就会再判一次。
         * 取 600ms（约 2 个定时器周期），且**必须显著短于片头/片尾之间的间隔**，
         * 否则连续两段（片头紧接着片尾）时后一段会被静默期吃掉。
         */
        private const val SKIP_QUIET_AFTER_SEEK_MS = 600L

        /**
         * 字幕底边距（dp）：控制栏「显示」时取 [SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP]，
         * 要让字幕浮在底部控制栏之上（＝控制栏 59dp + 进度文字约 17dp，与 `activity_player.xml`
         * 里字幕的初始 76dp 对齐）；控制栏「收起/锁定」时底下没有控制栏占位，取较小的
         * [SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP]（仅留进度文字那段 17dp），字幕随之下沉贴近屏幕底部。
         */
        private const val SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP = 76f
        private const val SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP = 17f

        /**
         * 影子按钮状态对齐的节拍（毫秒）。播放页改按钮状态的地方很散（起播、切弹幕、切循环……），
         * 逐个接线容易漏；同一个按钮放多份时，影子每 400ms 抄一次真身的图标/文字/显隐。
         * 一个按钮只放一份（绝大多数情况）时 `syncMirrors()` 第一行就返回，白跑的代价可以忽略。
         */
        private const val MIRROR_SYNC_INTERVAL_MS = 400L

        /**
         * 媒体控件通知 ID。1027 下载 / 1028 后台播放 / 1029 新消息 / 1030 追番更新已占用，勿改。
         */
        private const val NOTIFY_ID_MEDIA_CONTROL = 1031

        /** 媒体控件通知的渠道 ID；渠道名取 strings.xml 的 channel_media_control（「音乐播放」）。 */
        private const val CHANNEL_MEDIA_CONTROL = "channel_media_control"

        /**
         * 播放会话哨兵的周期落盘间隔（毫秒）。
         *
         * 与本地续播位置同频：都靠 250ms 定时器节流，最大丢失量 15 秒；比每次位置变化都写盘
         * 省得多（SharedPreferences 的 apply 虽然是异步的，但序列化 + 队列压力仍在主线程）。
         */
        private const val SESSION_SAVE_INTERVAL_MS = 15_000L

        /**
         * 直播观看时长累计允许的单拍最大间隔（毫秒）。
         *
         * progressChange 后台保活时降频到 1 秒一拍（[PlayerBackgroundAudioPolicy.POLL_BACKGROUND_MS]），
         * 取 2 秒留足余量；超过它说明循环停过（暂停/缓冲），只当重新计时。
         */
        private const val LIVE_WATCH_TICK_GAP_MS = 2_000L

        /** 连播队列 token 的 Intent 键：会话恢复时由 [PlaySessionStore] 取出后带进来 */
        private const val EXTRA_PLAY_QUEUE_TOKEN = "play_queue_token"

        /** 上一次选的连播模式（顺序/倒序/随机/单曲），跨视频记住用户的偏好 */
        private const val KEY_PLAY_QUEUE_MODE = "player_play_queue_mode"
    }

    @Volatile // 被 PlaybackService 定时线程读（serviceDurationMs）
    private var video_all: Int = 0
    // 主线程的 progressChange 定时器写、弹幕渲染线程读（见 bindDanmakuView 的位置回调），
    // 必须 volatile：弹幕线程不再直接调 ijkPlayer.currentPosition（那是取原生锁的 JNI 调用），
    // 只读这个内存值，没有 volatile 可能长期读到 0 / 过期位置，导致弹幕时间轴错乱。
    // 另：PlaybackService 的定时线程也会读它（servicePositionMs），同样需要可见性保证
    @Volatile
    private var video_now: Int = 0
    private var video_now_last: Int = 0
    /** 上次打印弹幕时钟偏差的时间（弹幕跟随媒体时钟的体检日志，见 progressChange）。 */
    private var danmakuDriftLogMs: Long = 0

    /** 上次打印「播放位置回跳」告警的时间（反馈 #215 的现场证据，见 progressChange）。 */
    private var positionBackjumpLogMs: Long = 0
    private var lastMediaSessionSecond: Int = -1 // 上次上报 MediaSession 的整秒数，用于抑制重复 Binder IPC
    private var progress_history: Long = 0
    /**
     * 「从指定位置起播」的目标位置（毫秒，0 = 没有）。来自 AI 总结章节、评论区时间戳这类
     * 用户明确点的时间点，与 progress_history（观看历史）不是一回事：它优先级更高，
     * 且只在第一次 onPrepared 用一次——切 P、换清晰度都会再走一次 onPrepared，
     * 留着重放会把用户一次次拽回同一个位置。
     */
    private var pendingExplicitSeekMs: Long = 0
    private var progress_str: String = ""
    /**
     * 本页是一次「系统重建」（走了 onSaveInstanceState 恢复）而非首次进入。
     * 重建后必须回到原位，且不该再提示"已从上次的位置播放"。
     */
    private var restoredFromSaveState: Boolean = false

    /**
     * 本地/缓存视频所在的目录（`.video_meta.json` 就在其中）；在线视频（含直播）为 null。
     *
     * 单文件、DASH（video.mp4 + audio.m4a）、多P 的某个分P、虚拟合集里的某个条目，
     * 传进来的 `video_url` 都指向各自的目录，所以这里靠 url 反推目录，入口侧一行都不用改。
     * 播放器内切P 时由 [doSwitchPage] 重新计算。
     */
    private var localMediaDir: File? = null

    /**
     * 这条本地视频是从**别的分支的缓存目录**里直接播的（缓存页的「外部」条目）。
     *
     * 只读来源：续播位置照旧读（那是对方自己写的），但**绝不回写** —— 写进去就是改了别人分支
     * 的数据，而且对方下次启动会看到一个它没存过的进度。由 CacheListAdapter 起播时带
     * \`external_read_only\` 标记。
     */
    private var externalReadOnly = false

    /** 「别的分支的缓存根」绝对路径（第一次判「这一页能不能写」时算一遍并缓存）。 */
    private var externalCacheRootPaths: List<String>? = null

    /** 上次落盘的本地续播位置（毫秒）；-1 表示本次会话还没写过，用于跨路径去重。 */
    private var lastSavedLocalProgressMs: Long = -1L
    /** 上次落盘的墙钟时刻，用于周期落盘的 15 秒节流。 */
    private var lastLocalProgressSaveAt: Long = 0L

    private var screen_width: Int = 0
    private var screen_height: Int = 0
    private var video_width: Int = 0
    private var video_height: Int = 0

    /**
     * 上一次拿到的**有效**源视频尺寸（来自 `ijkPlayer.videoWidth/videoHeight`）。
     *
     * #31：播放器重建窗口期（载入中切后台再回来、Surface 重建）`videoWidth/videoHeight`
     * 可能还是 0，`changeVideoSize()` 若直接早退就会把"歪掉的旧布局"留在屏幕上。
     * 缓存一份已知有效值兜底，判据在 [PlayerScreenMetricsPolicy.resolveSourceSize]。
     */
    private var srcVideoWidth: Int = 0
    private var srcVideoHeight: Int = 0

    private var audioManager: AudioManager? = null

    // ---- 音频焦点 ----
    /** 当前是否持有音频焦点（幂等 request/abandon 用：播放器重建会重复走 request）。 */
    private var hasAudioFocus: Boolean = false
    /** 焦点回调实例；abandon 必须传同一个实例，所以缓存下来，销毁/放弃后置空。 */
    private var audioFocusListener: AudioManager.OnAudioFocusChangeListener? = null
    /**
     * 这次暂停属于「短暂让路」（`LOSS_TRANSIENT`：来电、导航、输入法语音输入），
     * 拿回焦点后要自动续播。见 [AudioFocusPolicy.Action.PAUSE_AND_RESUME_ON_GAIN] 与反馈 #411。
     */
    private var resumeOnFocusGain: Boolean = false

    private var scaleGestureDetector: ScaleGestureDetector? = null
    private var scaleGestureListener: ViewScaleGestureListener? = null
    /** 这一串触摸事件是否已经由 layout_control 的监听器喂给 [scaleGestureDetector]（见 [dispatchTouchEvent]）。 */
    private var scaleFedByControlListener: Boolean = false
    /** 「缩放已关闭」的提示每次进播放页只弹一次。 */
    private var scaleOffHintShown: Boolean = false
    private var doubleTapGestureDetector: GestureDetector? = null
    private var previousX: Float = 0f
    private var previousY: Float = 0f
    private var gesture_moved: Boolean = false
    // 只表示「这一轮触摸里捏合过」，仅用于吞掉手势结束时的那次点击（ACTION_UP 一到就复位）。
    // 判断「画面现在是否仍缩放」一律走 isVideoZoomed()，别再用这个标志。
    private var gesture_scaled: Boolean = false
    private var gesture_click_disabled: Boolean = false
    private var video_origX: Float = 0f
    private var video_origY: Float = 0f
    /**
     * 已排队、还没执行的双击副作用（暂停 / 快进 / 恢复缩放），见 [scheduleDoubleTapAction]。
     */
    private var pendingDoubleTap: Runnable? = null
    private var doubleTapDueAt = 0L
    private var onLongClick: Boolean = false

    // ==================== 缩放诊断（反馈 #128 / #102） ====================
    // 这两位用户报的是「捏合有时候能放大、有时候没反应，换显示方式也一样」，代码里的缩放链路是完整的，
    // 找不出必然失效的分支，所以这一轮**只加观测、不改行为**：开关沿用「互动视频调试」
    // （[SettingsKeys.PLAYER_INTERACTION_DEBUG]），关掉时一行都不打；拼装与判读在
    // [PlayerZoomDiagnostics]（纯函数，有 JVM 单测），这里只负责读现场、打日志、留快照。
    /** 这次事件被哪个分支提前 return 抢走了（点弹幕空降 / 长按切视频），没被抢走为 null。 */
    private var zoomDiagSwallowedBy: PlayerTouchBranch? = null
    /** 最近一次 MOVE 落在哪个分支。 */
    private var zoomDiagBranch: PlayerTouchBranch = PlayerTouchBranch.NONE
    /** 上一条 MOVE 日志的时间：MOVE 按 [zoomDiagMoveLogIntervalMs] 节流，避免每个 MOVE 一条。 */
    private var zoomDiagLastMoveLogAt: Long = 0L
    /** 上一次打过的状态签名：听视频 / 锁定这类状态变化只在真正变化时打一条。 */
    private var zoomDiagLastStateKey: String = ""
    private val zoomDiagMoveLogIntervalMs = 800L

    // ==================== 长按后纵向划切视频（task-14 ③） ====================
    /** 长按已触发后，是否已经开始记录「切视频划动」的起点。 */
    private var longPressSwitchTracking: Boolean = false
    /** 这一轮触摸里已经切过视频：后续 MOVE 不再重复触发。 */
    private var longPressSwitchConsumed: Boolean = false
    private var longPressSwitchStartX: Float = 0f
    private var longPressSwitchStartY: Float = 0f
    private var longPressSwitchStartAt: Long = 0L

    // ==================== 点弹幕空降（task-14 ②） ====================
    /** 本轮按下的坐标/时间：ACTION_UP 时用来区分「点」与「滑」。 */
    private var danmakuTapDownX: Float = 0f
    private var danmakuTapDownY: Float = 0f
    private var danmakuTapDownAt: Long = 0L

    // 左右滑动控制进度
    private var swipeSeekEnabled: Boolean = false
    private var swipeSeekActive: Boolean = false
    private var swipeSeekStartX: Float = 0f
    private var swipeSeekStartPos: Long = 0L
    private var swipeSeekTarget: Long = 0L
    private val swipeSeekThreshold = 24f
    /** 横滑调进度的灵敏度倍率（反馈 #94a）；每次手势激活时重读存档，见 [handleSwipeSeekTouch]。 */
    private var swipeSeekScale: Float = PlayerSwipeSeekScalePolicy.DEFAULT_SCALE
    private lateinit var swipe_seek_overlay: View
    /** 浮层下排：「目标时间 / 总时长 · 百分比」。 */
    private lateinit var swipe_seek_text: TextView
    /** 浮层上排：相对本次横划起点的加减秒数。 */
    private lateinit var swipe_seek_delta: TextView
    /** 浮层中排：进度条轨道（宽度定值）与按百分比改宽的填充条。 */
    private lateinit var swipe_seek_bar: FrameLayout
    private lateinit var swipe_seek_bar_fill: View
    /** 浮层中排那根「当前播放位置」竖线（填充条是拖动目标，它是现在播到哪）。 */
    private lateinit var swipe_seek_playhead: View
    /** 横划调进度时底部中央的「取消」胶囊（反馈 #449）。 */
    private lateinit var seek_cancel_hint: TextView
    /** 这次横划已经被划进「取消」胶囊作废，松手不跳转（反馈 #449）。 */
    private var swipeSeekCancelled: Boolean = false
    /** 上面那个胶囊的**窗口**坐标矩形（`getGlobalVisibleRect` 的返回值），避免每个 MOVE 都去查一次视图树。 */
    private val swipeSeekCancelRect = Rect()
    /** 窗口左上角在屏幕上的位置，用来把 `rawX/rawY`（屏幕坐标）换算成窗口坐标，见 [PlayerSeekCancelHitPolicy]。 */
    private val swipeSeekWindowOrigin = IntArray(2)

    /**
     * 滑条的 8 个档位。反馈 #287 起它不再是「全部可选值」，只是滑条刻度；
     * 真值可以是任意 0.25~4.0 的数值（见 [applySpeed]），标签由 [PlayerSpeedPolicy.label] 生成。
     */
    private val speed_values = floatArrayOf(0.5F, 0.75F, 1.0F, 1.25F, 1.5F, 1.75F, 2.0F, 3.0F)

    /**
     * 当前真正生效的倍速。
     *
     * 为什么必须单独记：自定义值（如 1.37）在滑条上没有对应档位，靠 `speed_values[progress]`
     * 反查会得到 1.25 或 1.5，长按加速结束、外挂音轨解锁这类「还回去」的场景就会还错。
     */
    private var currentSpeed = PlayerSpeedPolicy.DEFAULT_SPEED

    private var finishWatching = false
    // 播放器错误态：onError 里置位。
    // 必须记录这个状态：IJK 的 setOnErrorListener 若返回 false，IjkMediaPlayer 会改发 onCompletion
    // （ijkplayer-java/.../IjkMediaPlayer.java:1013-1017），于是"解码/加载失败"被伪装成"这集播完"，
    // 还会自动跳下一 P。置位后 controlVideo() 会把"点播放"当成重试，走 retryAfterPlayerError() 重新载入。
    private var playerError = false

    // ---- 点播起播准备超时（反馈 #511）----
    // prepareAsync() 既不回调 onPrepared 也不回调 onError（或者等 surface 一直等不到）时，
    // 既有的停滞看门狗因为 !isPrepared 直接返回，界面会永远转圈。这里给「这一轮准备」兜一个上限，
    // 判据在 VodPrepareTimeoutPolicy（纯函数、有单测），这里只放状态与计时。
    /** 当前挂着的准备超时看门狗；null 表示没挂。 */
    private var vodPrepareWatchdog: Runnable? = null
    /** 换代计数：撤掉之后，迟到触发的那一条直接作废。 */
    private var vodPrepareWatchdogGeneration = 0
    /** 这一轮准备是否还没出结果；切后台撤掉看门狗后，回前台靠它决定要不要重新挂。 */
    private var vodPreparePending = false

    // ---- -10000 的自动重试预算（26.11.30，反馈 #335）----
    // 在线视频遇到"线路没给数据"这类错误时先静默重试，重试用尽才弹引导。判据在 PlayerErrorPolicy，
    // 这里只放状态。预算会在"真的又播起来一段"之后归还（见 checkStall），否则一次坏节点会吃掉整集的预算。
    /** 本轮已经自动重试过几次 */
    private var autoRetryUsed = 0
    /** 上一次自动重试时的播放位置，用于判断"是不是真的播起来了" */
    private var autoRetryBaselineMs = 0L
    /** 本轮是否已经弹过引导：同一串 onError 回调不许连弹 */
    private var retryGuideShown = false
    private var prepareTimeoutDialog: android.app.Dialog? = null

    private var loop_enabled: Boolean = false
    private var auto_next_enabled = false

    // ---- 位置停滞看门狗（弱网，见 docs/superpowers/specs/2026-10-11-player-network-resilience.md 的 P0-3）----
    // IJK 没有任何"位置 N 秒不前进"的看门狗：弱网下连接可能还在、但一个字节都不来，
    // 于是既不回调 onError、也不走 onCompletion，界面永远停在转圈上（用户看到的就是"卡死"）。
    // 这里复用已有的 250ms 主线程定时器做判定：位置长时间不动 → 自动重连。
    /** 上一次观测到的位置（判定"有没有前进"） */
    private var stallLastPosition: Int = -1
    /** 上一次发现位置前进的时间（elapsedRealtime） */
    private var stallLastAdvanceMs: Long = 0L
    /** 连续自动恢复的次数（真正播起来一段后清零） */
    private var stallRetryCount: Int = 0
    /** 上次自动恢复时的时间与位置，用于冷却与"是否真的播起来了" */
    private var stallRetryMs: Long = 0L
    private var stallRetryPosition: Int = 0
    /** 放弃自动恢复后只提示一次 */
    private var stallGaveUp = false
    /** 直播候选地址表与当前下标（由 LiveInfoActivity 经 PlayerData/Intent 传入） */
    private var liveUrlCandidates: ArrayList<String> = ArrayList()
    private var liveCandidateIndex: Int = 0

    /**
     * 点播的候选线路表（主线路在前 + 同一次 playurl 的 `backup_url`），由
     * PlayerApi.buildTerminalPlayerIntent 随 Intent 带进来（反馈 #381）。
     * 出错时先在这张表里换线，换完了才回头重新取流。
     */
    private var videoUrlCandidates: ArrayList<String> = ArrayList()
    /** 本次播放试过的点播线路地址，换线时跳过；重新取流后清空（地址全变了） */
    private val videoLineTried = HashSet<String>()
    /** 本次播放已确认「不给数据」的 host；重新取流时按它避开同一台机器，记忆保留到本次播放结束 */
    private val videoDeadHosts = HashSet<String>()

    /** 停滞多久算"卡死"：直播比点播更早介入（直播没有"等缓冲"的价值，越等越落后） */
    private val stallTimeoutMs: Long get() = if (isLiveMode) 20_000L else 30_000L

    private lateinit var batteryView: BatteryView
    private var batteryManager: BatteryManager? = null

    /** 「电量显示百分比」开关打开时顶替 [batteryView] 的文字控件，两者互斥。 */
    private lateinit var batteryPercentText: TextView

    private var danmakuFile: File? = null

    // ---- 弹幕数量保护（任务 3）----
    /**
     * 数量保护状态机：先查总数，超过阈值就不自动加载；用户点弹幕按钮可手动强制加载。
     * 判据与计数解析都在纯类 [DanmakuLoadPolicy] 里，这里只负责接线与提示。
     */
    private var danmakuLoadPolicy: DanmakuLoadPolicy? = null

    /** [danmakuLoadPolicy] 的数量结论对应的 cid：切分P/切互动分支后数量要重查。 */
    private var danmakuPolicyCid: Long = 0L

    /** 已知的弹幕总数（[DanmakuLoadPolicy.COUNT_UNKNOWN] = 未知），仅用于提示文案。 */
    private var knownDanmakuCount: Long = DanmakuLoadPolicy.COUNT_UNKNOWN

    /** 「弹幕过多已跳过」的一次性提示是否弹过（每页一次，别切P就 toast 一次）。 */
    private var danmakuGuardHintShown: Boolean = false

    /** 弹幕是否正在加载：手动强制加载与自动加载可能撞车，用它避免重复拉同一批分段。 */
    private var danmakuLoading: Boolean = false

    private var screen_landscape: Boolean = false
    private var screen_round: Boolean = false

    /** 「播放默认值 → 屏幕方向」的模式值（见 [PlayerDefaults.resolveLandscape]）。 */
    private var playerOrientationMode: String = SettingsKeys.PLAYER_DEFAULT_ORIENTATION_PORTRAIT

    /**
     * 「按视频分辨率选择」是否已经判过一次方向。
     *
     * 必须只做一次：`changeVideoSize()` 会被 `onConfigurationChanged` 再次调到，
     * 若不设标志，转屏 → 重新判定 → 再转屏 会来回抖。用户之后手动旋转也不该被拽回来。
     */
    private var autoOrientationApplied: Boolean = false

    /**
     * 首次 prepare 时是否已把「播放默认值 → 倍速」设到滑条上。
     *
     * 重建播放器会再次走 `onPrepared`，只有第一次才该套用默认值，之后要沿用用户本次会话的选择。
     */
    private var speedDefaultApplied: Boolean = false

    @JvmField var online_number: String = "0"

    private var aid: Long = 0
    private var cid: Long = 0
    /** 当前登录账号的 mid（**不是**作者）：只给直播弹幕握手包当 uid 用。 */
    private var mid: Long = 0

    /**
     * 这条视频的 UP 主 mid —— 连播「按 UP 主投稿续播」唯一的作者来源。
     *
     * 曾经这里直接用 [mid]（登录账号）当作者，结果连播拉的是登录账号自己的投稿、
     * 连播层标题也变成自己的昵称（26.11.06 修）。入口由 `VideoInfo.toPlayerData` 从
     * `staff[0]` 填，随 Intent / 会话哨兵传进来；0 表示入口不知道，点连播时按 aid 现查一次
     * （[resolveUploaderMid]）。切换分P/合集条目后若拿到了新作者，也会跟着更新。
     */
    private var uploaderMid: Long = 0

    // 番剧(PGC)专用维度：投稿视频的进度上报只有 aid/cid 两个维度，
    // 番剧必须走心跳接口并带上 epid/sid/sub_type，否则观看记录与续播进度都不会被服务端更新
    // （表现就是"在终端里看的番剧，历史里不出现，下次还得从头播"）
    private var epid: Long = 0
    private var seasonId: Long = 0
    private var seasonType: Int = 0

    /**
     * 本次播放是不是**番剧/影视（PGC）**。自动跳过片头片尾的「首道闸」就靠它
     * （反馈 #99：UGC 稿件的 `view_points` 是分段章节，不是片头片尾，见 [isPgcPlayback]）。
     *
     * 判据以启动方写进 Intent 的 `PlayerData.isBangumi` 标记为主，**epid 兜底**：
     * 标记由 `PlayerApi.buildTerminalPlayerIntent` 统一写入（所有入口自动带上），
     * 旧入口没带时退回看 epid——它只有番剧才非 0。seasonId 不当判据（番剧也可能只带 epid）。
     */
    private var pgcPlaybackFlag: Boolean = false

    // ---- 播放中周期上报 / 切P·退出即时上报的状态（详见 maybeReportProgress / reportProgressNow）----
    // 与上次上报位置的差值上限，达到才再报一次，避免每 250ms 一个请求。
    // 番剧压到 5 秒：一集十几分钟看两眼就退的人不少，间隔太长时"最后一次有效心跳"还没发出去就退出了，
    // 服务端记的"看到哪"会明显落后，续播位置不准；投稿视频维持 15 秒（远端口径）
    private val progressReportIntervalMs: Long
        get() = if (epid != 0L) 5000L else 15000L
    // 上次上报时的播放位置（毫秒），初值 -1 让"刚开播"也能自然等到播满一个间隔才首报
    private var lastReportedProgressMs: Long = -1L
    // 上次上报出去的秒数，用于跨路径去重：onPause/onStop/onDestroy/finish 会连着走，
    // 不拦就会把同一个位置重复写三次
    private var lastReportedProgressSec: Long = -1L
    // 未登录只提示一次，否则每次周期上报都会刷一条日志
    private var notLoggedInWarned: Boolean = false

    /**
     * 本次的 pagenames/cids 是不是"收藏夹虚拟合集"。
     *
     * 由构建方通过 Intent 显式告知（见 [PlayerData.virtualCollection]）。**不要改回
     * `aid != cids[i]` 那种猜测**：真实多P 的 av 号与 cid 永不相等，会恒判为虚拟合集，
     * 切P 时把 cid 当 aid 去查 → 62002 → cid 落 0 → 取流 -400 → 切P 失败卡住。
     */
    private var isVirtualCollectionMode: Boolean = false

    /**
     * 本次是否「列表场景」（收藏夹虚拟合集 / 缓存文件夹虚拟合集，反馈 #417）。
     *
     * 列表场景的循环与连播单独记一份「上次值」，不污染单视频播放的那份。只在 getExtras()
     * 里按 Intent 定一次：播放器内部再进的合集层 / 分P层不改变它（那属于单条视频内部的事）。
     */
    private var isListScene: Boolean = false

    /** 当前播放列表对应的真实合集 id（`ugc_season.id`）；0 = 不是合集。见 [syncToCollection]。 */
    private var collectionId: Long = 0L

    /** 当前合集的标题，只用于选集卡片上显示"现在在哪一层"。 */
    private var collectionTitle: String? = null

    /**
     * 当前播放列表是不是"某个多P视频的分P层"；0 = 不是，否则是该视频的 aid。
     *
     * <p>第二类"文件夹"（第一类是合集）。合集层存合集 id、这一层存视频 aid，id 空间不同，
     * 所以各占一个字段；选集卡片按"哪个非 0"决定显示哪一层。
     * 与合集层的差别：这一层的 `cids` 是真 cid，所以 [isVirtualCollectionMode] 为 false。
     */
    private var multiPageAid: Long = 0L

    /** 分P层对应视频的标题，只用于选集卡片标题（切分P 后 [videoTitle] 会变成分P 标题）。 */
    private var multiPageTitle: String? = null

    /**
     * **根目录层**（收藏夹虚拟合集）的名字，只用于选集卡片标题。
     *
     * <p>不能用 [videoTitle]：它会被 `doSwitchPage` 改成**当前条目/分P 的标题**，于是从嵌套层返回后
     * 卡片会显示成「黑马程序员Java…（1/20）」——看着像个"文件夹名"，其实是列表里的某一条，很误导。
     */
    private var rootTitle: String? = null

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
    private var enterableCollection: Collection? = null
    private var enterableMultiPage: VideoInfo? = null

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
    private var localPlaylist: ArrayList<LocalPlaylistEntry>? = null

    /** 正在看某一项的分P 层时 = 该项在 [localPlaylist] 里的下标；-1 = 当前在根层 */
    private var localLayerIndex = -1

    /** 从分P 层返回根层时要回到的根层下标（自动连播时 = 它的下一项） */
    private var localRootResumeIndex = -1

    /** 根层当前这条能不能"进入分P"（页数 > 1）；null = 进不去 */
    private var enterableLocalEntry: LocalPlaylistEntry? = null

    /**
     * 重算"当前这条能不能进得去"。**必须在主线程调用**（选集卡片直接读这两个字段）。
     *
     * <p>合集优先于分P：合集是外层"一系列视频"，分P 是内层"一个视频的段落"。
     * 传 null（普通单视频 / 分P层内部）即清空。
     */
    private fun updateEnterable(videoInfo: VideoInfo?) {
        val collection = videoInfo?.collection
        // 只有一集的"合集"不值得套一层，否则用户会莫名看到选集卡片换了个标题
        enterableCollection = collection?.takeIf { Collection.toPlaylist(it).size > 1 }
        enterableMultiPage = if (enterableCollection == null &&
            videoInfo != null && videoInfo.cids.size > 1
        ) videoInfo else null
    }

    /**
     * 一层返回栈：从收藏夹连播自动切进合集时，收藏夹那条播放列表存在这里，
     * 合集播完后再弹回来继续。见 [returnToCallerPlaylist]。
     */
    private var returnPlaylist: PlayerData? = null

    private var pagenames: ArrayList<String>? = null
    private var cids: ArrayList<Long>? = null
    private var currentPageIndex = 0
    @Volatile // 被 PlaybackService 定时线程读（serviceTitle）
    private var videoTitle: String? = null

    private var qnStrList: Array<String>? = null
    private var qnValueList: IntArray? = null
    private data class DebugPair(val av: Long, val page: Long, val original: String,
        val videos: List<String>, val audios: List<String>, val label: String, val durationMs: Long,
        val servedQn: Int = 0)
    private var debugPair: DebugPair? = null
    private var dashProxy: DashPlaybackProxy? = null
    /** 从「开始播放」到首帧真正渲染（MEDIA_INFO_VIDEO_RENDERING_START）的耗时，看板显示用。 */
    @Volatile private var firstFrameStartMs = 0L
    @Volatile private var firstFrameCostMs = -1L
    private fun markPlayStart() {
        firstFrameStartMs = android.os.SystemClock.elapsedRealtime()
        firstFrameCostMs = -1L
    }
    /** 自动选流取回的 DASH 首片（来自 [DashPreloadManager]）：代理起播时直接吐内存，首帧不等网络。 */
    private var dashPreload: DashPreload? = null
    /** 这条视频真正支持的清晰度（dash.videoStreams），切清晰度面板只列能播的档。 */
    @Volatile private var dashSupportedQn: List<Int>? = null
    /** DASH 档位 → 实际高度（像素），面板显示名用（非标准 qn 靠它命名，如「100P」）。 */
    @Volatile private var dashQnHeights: Map<Int, Int> = emptyMap()
    /** 自动选流（1080P+ 走 DASH）的取流代次：每次发起 +1，旧回调直接丢。 */
    @Volatile private var dashRouteToken = 0
    /** 已经为哪个地址做过自动选流（成功或失败都算），防止 startPrepare 反复触发。 */
    @Volatile private var dashRouteUrl: String? = null
    @Volatile private var dashFetchingUrl: String? = null
    private var board: TextView? = null
    private var expandedStats = false
    private var fetchingPair = false
    private var streamInfo = ""
    private var pairPlayer: IjkMediaPlayer? = null
    private data class PerfSample(val ts: Long, val group: String, val decodeFps: Float, val outputFps: Float,
        val vCacheMs: Long, val aCacheMs: Long, val cpuPct: Float, val pssKb: Int, val avDelay: Float, val avDiff: Float)
    private val perfSamples = ArrayList<PerfSample>()
    private var lastPerfSampleTs = 0L
    private var lastPerfCpuMs = -1L
    private var exportBtn: TextView? = null
    /**
     * 能走 DASH 自动选流的在线点播（含番剧/影视）。
     * 26.12.17：番剧/电影的高清档位（1080P 及以上）现在也走 PGC DASH，不再被排除在外。
     */
    private fun dashVod() = isOnlineVideo && !isLiveMode && !isAudioOnlyMode &&
        !isShortVideoMode && !thirdPartyDanmaku && !waitingThirdPartySource && aid > 0 && cid > 0

    /** 调试用：普通 UGC 在线点播（不含番剧，性能板/调试数据里的历史口径保持只统计投稿视频）。 */
    private fun debugVod() = dashVod() && !isPgcPlayback()

    private fun installStats() {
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

    private fun rendererName(mp: IjkMediaPlayer): String = when (mp.getReBiliRenderer()) {
        1 -> "Vulkan"; 2 -> "ES2"; 3 -> "ES3"; 4 -> "硬解直出"; 5 -> "原生窗口"; else -> "未知"
    }

    private fun playPathName(mp: IjkMediaPlayer): String {
        if (mp === pairPlayer) return "DASH " + debugPair?.label.orEmpty()
        return if (debugVod()) "合流 Q$currentQuality" else "IJK"
    }

    private fun recordPerfSample(mp: IjkMediaPlayer, now: Long) {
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

    private fun refreshStats() {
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

    private fun switchRenderer(mp: IjkMediaPlayer, mode: Int) {
        if (ijkPlayer !== mp) return
        val ok = runCatching { mp.setReBiliRenderer(mode) }.isSuccess
        if (!ok) { noticeStats("切换渲染失败"); return }
        Logu.w("播放", "DASH>渲染切到 ${rendererName(mp)}（请求 mode=$mode）")
        expandedStats = true
        refreshStats()
        noticeStats("渲染：${when (mode) { 1 -> "Vulkan"; 3 -> "ES3"; 2 -> "ES2"; else -> mode.toString() }}（下一帧生效）")
    }

    private fun exportPerfReport() {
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

    private fun noticeStats(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
    private fun chooseInput() {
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

    private fun fetchPairs(id: Long, page: Long, account: Long, original: String, before: IjkMediaPlayer) {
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
    private fun returnToMuxed(reason: String) {
        val pair = debugPair ?: return
        debugPair = null
        pairPlayer = null
        streamInfo = reason
        if (reason.isNotBlank()) noticeStats(reason)
        playUrlOnUi(pair.original,null,"合流", if(isPrepared) video_now.toLong() else progress_history)
    }

    private var currentQuality = 0

    private var interactionData: InteractionVideoData? = null
    private var interactionGraphVersion: Long = 0
    private var currentEdgeId: Long = 0
    private var initialEdgeId: Long = 0
    private var currentQuestion: InteractionVideoData.InteractionQuestion? = null
    private var questionShown = false
    private var interactionChoiceLayout: LinearLayout? = null

    private var isShortVideoMode = false
    private lateinit var btn_video_info: TextView

    private var viewPoints: MutableList<ViewPoint>? = null
    private var viewPointAdapter: ViewPointAdapter? = null

    /**
     * 自动跳过片头片尾的状态机（片段表 + 已处理集合 + 在途请求代次）。
     *
     * #34：这三样以前是本类里三个散装字段，切 P 时只把 `viewPoints` 置空、片段表还留着，
     * 于是新一P 播到上一P 的片头秒数时会**凭空跳一下**；迟到的 `view_points` 响应也会
     * 覆盖当前集。现在它们只在 [SkipDecider] 里改，生命周期（换P 清空、迟到响应丢弃）
     * 由那个纯类负责，本类只调它。判定细节见 [SkipDecider] 的类注释。
     */
    private val skipDecider = SkipDecider()

    /**
     * 「询问」档已经问过的片段 key（[ViewPointSkip.keyOf]）。
     *
     * 生命周期与 [skipDecider] 对齐：换P/换集时和 `skipDecider.reset()` 一起清空，
     * 保证「每集只问一次」而不是「整个播放器只问一次」。
     */
    private val askedSkipKeys = HashSet<String>()

    /**
     * 自动跳过判定的静默期截止时刻（`SystemClock.elapsedRealtime()`，0 = 不静默）。
     *
     * 跳转后 `video_now` 先写、IJK 的 `seekTo` 后落地，落地前 `currentPosition` 仍返回旧位置；
     * 旧位置若还在片段内就会触发下一轮判定 —— 用户看到的是「跳完又跳回去」。
     * 这是**时间**维度的一道兜底，与 [SkipDecider] 的「片段只跳一次」互补。
     */
    private var skipQuietUntilMs: Long = 0L

    /**
     * 本次 `seekToVideo` 调用是否来自自动跳过，供 [markSeekTarget] 判断要不要起静默期。
     *
     * 用字段而不是给 `markSeekTarget` 加参数：它在别处还有调用点（重播、切页、恢复现场），
     * 那些位置默认不该起静默期，加默认参数反而容易漏掉真正的调用者意图。
     */
    private var pendingSeekIsAutoSkip: Boolean = false

    /**
     * 附加标注覆盖层（片头片尾之外的另一路社区标注）。
     *
     * 公开侧不知道它从哪来、怎么算：分段、颜色、提示文案、要不要跳都由覆盖层决定，
     * 播放页只负责把结果画到进度条 / 顶栏 / 看点卡片上，并照指示 seek。
     * 覆盖层不在场时为 null：不跳过、无标记、无提示、无胶囊。
     */
    private var segmentOverlay: OptionalFeatures.SegmentOverlay? = null

    /** 覆盖层向播放页要的信息与动作。 */
    private val segmentOverlayHost = object : OptionalFeatures.SegmentOverlayHost {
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

    /** 懒创建覆盖层（挂上 host 才可用）；创建不出来就一直走「没有标注」那条路。 */
    private fun ensureSegmentOverlay(): OptionalFeatures.SegmentOverlay? {
        if (segmentOverlay == null && !destroyed) {
            val created = OptionalFeatures.createSegmentOverlay() ?: return null
            created.attach(segmentOverlayHost)
            segmentOverlay = created
        }
        return segmentOverlay
    }

    /** 覆盖层状态变了：重画标记、进度文案、看点按钮与顶栏。 */
    private fun refreshSegmentOverlayUi() {
        refreshSegmentMarks()
        refreshProgressText()
        refreshViewPointButton()
        renderPlayerTitle()
    }

    /** 有效 cid：本地缓存优先用 `segments.json` / `.video_meta.json` 里记录的真实 cid。 */
    private fun localEffectiveCid(): Long =
        if (isOnlineVideo) cid else if (localSegmentCid > 0L) localSegmentCid else cid


    /** 当前视频的 BV 号；空串表示入口没带，加载片段时按 aid 现查一次（见 [resolveBvid]）。 */
    private var bvid: String = ""







    /** 本地缓存视频当前分 P 的真实 cid（来自 `segments.json` / `.video_meta.json`，供忽略集与过滤用）。 */
    private var localSegmentCid: Long = 0L

    /** 本地缓存视频当前分 P 是否属于番剧/影视（用于控制 `view_points` 是否允许自动跳过片头片尾）。 */
    private var localSegmentIsPgc: Boolean = false

    /** 已完成本地 `segments.json` 加载的目录；用于换 P 去重与防迟到回灌。 */
    private var localSegmentsLoadedDir: File? = null


    /**
     * 顶栏标题的**原始文本**（不含覆盖层挂的胶囊）。
     *
     * [text_title] 显示的是「胶囊 + 原标题」，而别处会把标题当数据读走（分享、会话恢复、
     * 听视频模式的窗口标题）——都读这个字段，免得「广告」两个字混进标题串里。
     */
    private var playerTitleRaw: String = ""


    private var eventBusInit = false

    @JvmField var liveWebSocket: WebSocket? = null
    private var okHttpClient: OkHttpClient? = null
    private var subtitle_selected = -1

    /**
     * 字幕下载的代次号：每发起一次 [getSubtitle] 自增，回来时对不上就丢弃。
     *
     * 没有它的时候，一次慢请求（自动中文字幕那条尤其慢）可能在用户已经选了「不显示字幕」之后才回来，
     * 把刚关掉的字幕又塞回屏幕 —— 用户看到的就是「关了还是有字幕」（反馈 #202）。
     */
    private val subtitleLoadToken = AtomicInteger(0)

    /**
     * 用户在这一P里显式关过字幕（选了「不显示字幕」）。
     *
     * 换画质 / 换线路会重建播放器、重新 prepare 并再跑一次 [maybeAutoSubtitle]，
     * 没有这个标记就会把用户刚关掉的字幕按设置自动打开。换P / 换视频时清掉（新的一P仍按默认值来）。
     */
    private var subtitleUserOff = false

    /**
     * 「播放页返回键直接退出」是否开启（**默认关**，见 [SettingsKeys.PLAYER_BACK_KEY_EXIT]）。
     *
     * 26.11.14 按用户要求把默认值从开改成关：默认回到「旧语义」——开着「左右滑动控制进度」时
     * 返回键仍会被吞掉、窗口右滑也不退出（见 [onBackPressed] 与 [onCreate] 里的 noSwipe 注释）。
     * 这个默认值必须与 [com.RobinNotBad.BiliClient.player.PlayerSettingsGroups] 里那条
     * SettingSection 的 defaultValue 保持一致（设置页开关的初值读的是那一份）。
     */
    private fun backKeyExitEnabled(): Boolean =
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

    private fun getExtras(): Boolean {
        val intent = intent ?: return false

        // 「先跳播放页、再解析备用片源」：私有侧带 third_party_pending=true，此时没有 url，
        // 真实地址要在页面初始化完之后由私有侧异步给出（见 beginPendingThirdPartyResolve）。
        // 一并固定下来：本页只在准备阶段读它，解析成功后 waitingThirdPartySource 归 false。
        waitingThirdPartySource = intent.getBooleanExtra(EXTRA_THIRD_PARTY_PENDING, false)

        video_url = intent.getStringExtra("url")
        danmaku_url = intent.getStringExtra("danmaku") ?: ""
        val title = intent.getStringExtra("title")

        if (video_url == null) {
            // 其它入口（详情页、收藏夹、直播、本地播放）都必须给 url，缺了就是脏 Intent
            if (!waitingThirdPartySource) return false
            video_url = ""
        }
        if (danmaku_url.isNotEmpty()) Logu.v("弹幕", danmaku_url)
        Logu.v("视频", video_url)
        Logu.v("标题", title)
        setPlayerTitle(title)
        videoTitle = title
        // 从根目录层起播时，Intent 的 title 就是收藏夹名（见 FavoriteVideoListActivity
        // 的 "$folderName（虚拟合集）"）；返回嵌套层时会被覆盖成返回栈里的 title
        rootTitle = title

        aid = intent.getLongExtra("aid", 0)
        cid = intent.getLongExtra("cid", 0)
        mid = intent.getLongExtra("mid", 0)
        // 作者 mid 与登录 mid 是两个 extra：缺了（旧 Intent / 外部入口）就留 0，点连播时按 aid 现查
        uploaderMid = intent.getLongExtra("uploader_mid", 0)
        // BV 号：附加标注查询只认它（播放接口只给 aid/cid）。
        // 详情页入口由 PlayerApi.buildTerminalPlayerIntent 带上；历史/缓存/番剧等入口没有，
        // 加载片段时会按 aid 现查一次（缺了只是查不到，不影响播放）。
        bvid = intent.getStringExtra("bvid").orEmpty()
        // 番剧心跳的三个维度。PlayerApi.jumpToPlayer 没有传，由 JumpToPlayerActivity.jump() 补进 Intent；
        // 缺了它们就退化成投稿上报，番剧观看记录不会被更新
        epid = intent.getLongExtra("epid", 0)
        seasonId = intent.getLongExtra("seasonId", 0)
        seasonType = intent.getIntExtra("seasonType", 0)
        // 番剧（PGC）标记，用于自动跳过片头片尾的首道闸（见 pgcPlaybackFlag / isPgcPlayback()）。
        // **以 type 标记为主、epid 兜底**：`PlayerApi.buildTerminalPlayerIntent` 现在会写
        // `is_bangumi`（= PlayerData.isBangumi），所有入口自动带上；旧入口/旧 Intent 没带时
        // 退回看 epid——它同样只有番剧才非 0（补在 buildTerminalPlayerIntent 与 JumpToPlayerActivity
        // 两处，见那边的注释）。seasonId **不能**当判据：缺季信息时番剧也可能只有 epid。
        // 两者都没有就按 UGC 处理（fail-closed）：判错方向宁可不跳，也不能把普通投稿跳飞。
        pgcPlaybackFlag = intent.getBooleanExtra("is_bangumi", false) ||
                intent.getLongExtra("epid", 0L) > 0L

        // 静音播放：详情页那颗「静音播放」按钮与设置里的「默认静音播放」已经由
        // PlayerApi.buildTerminalPlayerIntent 并成一个布尔 extra（所有入口自动带上），
        // 这里只负责接住。走 Intent 而不是 SP：它是一次性的，放进偏好会串到下一场播放。
        silentStart = intent.getBooleanExtra(PlayerData.EXTRA_START_MUTED, false)

        progress_history = intent.getIntExtra("progress", 0).toLong()
        pendingExplicitSeekMs = intent.getIntExtra("seek_to_ms", 0).toLong()
        Logu.d("history", progress_history.toString())
        // 进入视频播放前先暂停后台听歌服务，防止双路叠音及抢占 MediaSession
        AudioPlayerService.pauseIfPlaying()

        isLiveMode = intent.getBooleanExtra("live_mode", false)
        // 直播候选地址表（LiveInfoActivity 用 util/live/LiveStreamSelector 排好序后随 Intent 传入）：
        // 弱网下换 CDN / 换 HLS 就靠它，不必回头再请求一次取流接口
        liveUrlCandidates = intent.getStringArrayListExtra("live_url_candidates") ?: ArrayList()
        if (isLiveMode && liveUrlCandidates.isNotEmpty()) {
            liveCandidateIndex = liveUrlCandidates.indexOf(video_url.orEmpty()).takeIf { it >= 0 } ?: 0
            Logu.d("直播候选", "${liveUrlCandidates.size} 条，当前 $liveCandidateIndex")
        }
        // 点播候选线路表（反馈 #381）：同一次 playurl 的主线路 + backup_url。旧 Intent 没有这张表，
        // 缺失时只剩「重新取流」一条路，行为与改动前一致。
        videoUrlCandidates = intent.getStringArrayListExtra("url_candidates") ?: ArrayList()
        if (!isLiveMode && videoUrlCandidates.isNotEmpty()) {
            Logu.d("线路候选", "${videoUrlCandidates.size} 条")
        }
        // 待解析的备用片源：地址还没来，但内容一定是在线流（不是本地文件），
        // 所以这里先按在线处理；解析成功后会补上真实 url（见 beginPendingThirdPartyResolve）
        isOnlineVideo = waitingThirdPartySource || video_url!!.contains("http")
        hasDanmaku = danmaku_url.isNotEmpty()

        // 换源播放的第三方弹幕：弹幕文件由私有侧异步准备，这里只记参数（见 attachThirdPartyDanmaku）
        thirdPartyDanmaku = intent.getBooleanExtra(EXTRA_THIRD_PARTY_DANMAKU, false)
        if (thirdPartyDanmaku) {
            thirdPartyDanmakuBgmId = intent.getLongExtra("danmaku_bgm_id", 0L)
            thirdPartyDanmakuEpisode = intent.getIntExtra("danmaku_episode", 0)
            thirdPartyDanmakuTitle = intent.getStringExtra("danmaku_title")
            thirdPartyDanmakuAltTitle = intent.getStringExtra("danmaku_alt_title")
            // 先假定有弹幕：等私有侧回灌失败再翻回 false（本地分支的既有写法同理）
            hasDanmaku = true
        }

        // 弹幕数量保护：状态机在这里建（此时 hasDanmaku 已定稿）。
        // 在线视频在加载弹幕前先查总数；本地/旧接口弹幕由 XML 流式计数兜底；第三方弹幕直接放行。
        danmakuLoadPolicy = DanmakuLoadPolicy(
            requestedInitially = hasDanmaku,
            protectLargeVideos = SharedPreferencesUtil.getBoolean(
                DanmakuLoadPolicy.KEY_PROTECT,
                DanmakuLoadPolicy.DEFAULT_PROTECT
            )
        )

        // 本地/缓存视频没有服务端历史可读，续播位置就存在视频目录的 `.video_meta.json` 里
        // （见 util/VideoMetaManager.readResumeMs）。Intent 里没带 progress 时用它补上，
        // 后面的续播逻辑（onPrepared 里那段）与在线视频完全共用。
        if (!isOnlineVideo) {
            localMediaDir = File(video_url!!).absoluteFile.parentFile
            externalReadOnly = intent.getBooleanExtra("external_read_only", false)
            if (progress_history <= 0) {
                val savedMs = localMediaDir?.let { VideoMetaManager.readResumeMs(it) } ?: 0L
                if (savedMs > 0) {
                    progress_history = savedMs
                    Logu.d("本地续播", savedMs.toString())
                }
            }
        }

        if (intent.hasExtra("pagenames")) {
            pagenames = intent.getStringArrayListExtra("pagenames")
            if (intent.hasExtra("cids")) {
                val cidList = ArrayList<Long>()
                val cidArray = intent.getLongArrayExtra("cids")
                if (cidArray != null) {
                    for (c in cidArray) cidList.add(c)
                }
                cids = cidList
            } else {
                cids = ArrayList()
            }
            isVirtualCollectionMode = intent.getBooleanExtra("virtual_collection", false)
            // #83：「当前第几P」以 cid 为准纠正一次。入口若给了正确的 cid 却带着旧下标，
            // 选集卡片会高亮错一P、自动连播也会从错的"下一P"开始（判据在 MultiPageResumePolicy）。
            currentPageIndex = MultiPageResumePolicy.alignPageIndex(
                cids,
                cid,
                intent.getIntExtra("currentPageIndex", 0),
                isVirtualCollectionMode
            )
            // 合集层 / 分P层由选集卡片上的「进入…」在播放器内部建立，不由 Intent 预置
            @Suppress("DEPRECATION")
            updateEnterable(intent.getParcelableExtra("enterable_info"))
        }

        // 本地缓存文件夹连播（LocalListActivity.playVirtualCollection）：根层条目表随 Intent 进来。
        // 上面那段 pagenames 只是"各条标题"，这里多出来的是「每条自己的 P1..Pn 各读哪个文件」——
        // 本地文件没法像在线那样按 aid/cid 现取，只能构建合集时一起带进来。
        @Suppress("DEPRECATION", "UNCHECKED_CAST")
        val localEntries = intent.getSerializableExtra(LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST)
            as? ArrayList<LocalPlaylistEntry>
        if (localEntries != null) {
            localPlaylist = localEntries
            // 根层标题：playerData.title 带「合集」后缀，只适合播放页标题，卡片上要纯文件夹名
            rootTitle = intent.getStringExtra(LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST_TITLE)
                ?: videoTitle
            enterableLocalEntry = localEntries.getOrNull(currentPageIndex)
                ?.takeIf { it.pageCount() > 1 }
        }

        initialEdgeId = intent.getLongExtra("edgeId", 0)
        if (initialEdgeId > 0) {
            currentEdgeId = initialEdgeId
        }

        if (intent.hasExtra("qnStrList") && intent.hasExtra("qnValueList")) {
            qnStrList = intent.getStringArrayExtra("qnStrList")
            qnValueList = intent.getIntArrayExtra("qnValueList")
            currentQuality = intent.getIntExtra(
                "currentQuality",
                startupDefaultQn()
            )
        }

        isShortVideoMode = intent.getBooleanExtra("isShortVideoMode", false)

        // 连播队列：优先取"上一层带进来的 token"（进程重建/会话恢复），其次取会话哨兵落盘的那份。
        // 这里只记录待恢复的 token，真正的恢复要等 pagenames/cids 就绪后（restoreQueueTokenIfMatches），
        // 且 token 里必须能找到当前视频，否则宁可丢弃——避免把上一个视频的队列带进新视频。
        pendingQueueToken = intent.getStringExtra(EXTRA_PLAY_QUEUE_TOKEN)
            ?: PlaySessionStore.queueToken()
        rebuildQueueFromPlaylist(detectQueueSource(), currentPageIndex)

        // 反馈 #417：列表场景的循环 / 连播各记一份「上次值」，与单视频播放分开
        isListScene = PlayerDefaults.isListScene(isVirtualCollectionMode, localPlaylist != null)

        return true
    }

    /**
     * 读「上次值」：列表场景优先用列表那份，没写过则回落到全局那份；其余场景只用全局那份。
     *
     * 反馈 #417 之前只有一个全局记录位，在收藏夹合集里关掉循环，会把单视频播放的初值一起带过去。
     */
    private fun sceneLastUsed(globalKey: String, listKey: String): Boolean {
        val globalLastUsed = SharedPreferencesUtil.getBoolean(globalKey, false)
        if (!isListScene) return globalLastUsed
        val listLastUsed =
            if (SharedPreferencesUtil.contains(listKey)) SharedPreferencesUtil.getBoolean(listKey, false) else null
        return PlayerDefaults.resolveSceneLastUsed(globalLastUsed, listLastUsed)
    }

    /** 写「上次值」：列表场景写列表那份，其余写全局那份，两套互不影响。 */
    private fun rememberSceneLastUsed(globalKey: String, listKey: String, value: Boolean) {
        SharedPreferencesUtil.putBoolean(PlayerDefaults.lastUsedKey(isListScene, globalKey, listKey), value)
    }

    /**
     * 读「模式」：列表场景看合集专属那两项（反馈 #417），没设过或选了「跟随单视频」就回落全局模式；
     * 其余场景只用全局模式。
     */
    private fun sceneMode(globalMode: String, listKey: String): String {
        if (!isListScene) return globalMode
        return PlayerDefaults.resolveSceneMode(globalMode, SharedPreferencesUtil.getString(listKey, ""))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Logu.v("加载", "加载")
        val theme = SharedPreferencesUtil.getString(ColorScheme.PREF_KEY_THEME, ColorScheme.THEME_DEFAULT)
        // 主题映射统一在 ColorScheme.themeResId（此前这里复制了一份与 BaseActivity 相同的 when）
        //
        // 系统窗口层的右滑返回（android:windowSwipeToDismiss）在两层之间权衡：
        // - 开着它（noSwipe = false）时，手表自带的「右滑返回」直接 finish 播放页，用户有退路；
        //   代价是窗口层会抢走横滑手势（放大后拖不动画面，与 issue #1 同一个成因）。
        // - 关着它（noSwipe = true）时横滑全归播放页自己用，代价是「右滑退出」这条退路消失。
        //
        // 26.10.22 起曾**无条件**关掉它，于是两个开关都关着的用户连右滑都退不出去（#117/#135/#139②）。
        // 现在按「播放页返回键直接退出」开关取值（该开关 26.11.14 起默认关，所以默认就是下面第一条）：
        // - 开关关着（默认）→ 与 26.10.22 之后一致：noSwipe = true（放大后可拖动、右滑不退出）；
        // - 开关开着 且 开了「左右滑动控制进度」→ 仍然 noSwipe = true：横滑得留给滑动调进度（issue #1），
        //   这时退出走返回键（见 onBackPressed），不会被困住；
        // - 开关开着 且 没开滑动调进度 → 不再关窗口右滑返回，给手表「右滑退出」这条退路。
        swipeSeekEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SWIPE_SEEK, false)
        val noSwipe = swipeSeekEnabled || !backKeyExitEnabled()
        setTheme(ColorScheme.themeResId(theme, noSwipe = noSwipe))
        // 界面风格（Material 3 / 经典）：播放器恒暗色（ColorMode 的 forceDark 取上下文），故 light 固定
        // false，与「颜色模式」无关；覆盖层换的是播放器皮肤属性与卡片/按钮样式，见 UiStyle。
        UiStyle.applyTo(this, light = false)
        super.onCreate(savedInstanceState)

        // 账号状态（登录 / 大会员）后台刷新一次：清晰度面板的锁态读 AccountStateStore.cached()，
        // 而缓存此前只有清晰度设置页会刷新，大会员没进过那页就会被误锁 1080P60 / 4K。
        // 面板仍然读缓存、不等网络；这里只是让缓存有机会在用户点开面板前更新（整个生命周期只调一次）。
        CenterThreadPool.run { AccountStateStore.refresh() }
        // DASH 云控：启动时没拉成（网络慢 / 失败）时，进播放页再给一次 30 分钟节流内的机会
        CenterThreadPool.run { DashCloudConfig.refreshIfStale() }

        // 「播放默认值 → 屏幕方向」：横屏/竖屏立即生效；「按视频分辨率选择」要先拿到视频宽高
        // （见 changeVideoSize），所以这里先按竖屏进，等 prepare 后再切过去。
        // 旧实现里全局「界面横屏」(ui_landscape) 会强制播放器横屏；改造后播放器的方向由它自己的
        // 默认值决定，未设置时用旧的 player_autolandscape 迁移过来（行为与升级前一致）。
        playerOrientationMode = SharedPreferencesUtil.getString(
            SettingsKeys.PLAYER_DEFAULT_ORIENTATION, defaultOrientationMode()
        )
        screen_landscape = PlayerDefaults.resolveLandscape(playerOrientationMode, 0, 0)
        if (SharedPreferencesUtil.getBoolean("dev_player_rotate_software", false) && screen_landscape) {
            MsgUtil.showMsg(UiText.of("不支持默认横屏！"))
            screen_landscape = false
            // 走软件旋屏兼容方案时不能要求系统转屏，但方向必须**显式**钉成竖屏：
            // 原来这个分支什么都不设，页面会沿用设备当前方向，和 screen_landscape=false 打架
            // （布局按竖屏算、窗口却是横的），横屏播放表现就更乱了（反馈 #117）。
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            requestedOrientation = if (screen_landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

        setContentView(R.layout.activity_player)
        if (com.RobinNotBad.BiliClient.BuildConfig.DEBUG) installStats()
        // 沉浸式全屏（26.11.14）：播放页不是 BaseActivity，得在这一页单独接一次。
        // 只压掉状态栏是不够的——手表底部的三键导航栏原来单独占一条黑边，隐藏后画面才铺到屏幕底边。
        // 开关关着时内部会把系统栏放回来，与改造前一致；控制栏单点击唤出 / 长按倍速 / 拖动进度条
        // 都走各自的触摸事件，不受系统栏显隐影响。
        ImmersiveMode.apply(this)
        findview()
        if (!getExtras()) {
            finish()
            return
        }

        // 系统重建本页时（内存压力、以及 configChanges 未覆盖的配置变化如深色模式/字体大小），
        // Intent 仍是"进入页面那一刻"的那一份，progress_history 会退回旧值 → 表现为位置莫名跳回。
        // 用 onSaveInstanceState 存下的真实位置覆盖它。
        if (savedInstanceState != null && !isLiveMode) {
            val savedPosition = savedInstanceState.getInt(STATE_POSITION, 0)
            if (savedPosition > 0) {
                progress_history = savedPosition.toLong()
                restoredFromSaveState = true
                Logu.d("恢复位置", savedPosition.toString())
            }
        }

        initUI()

        // 拖动预览的附加画面：cid 在 getExtras 里就多半已知（详情页入口会带），
        // 这里异步取一次，取不到就当作这个视频没有，预览退化成三行文字。
        loadSeekThumbIfNeeded()

        // 连播队列恢复：getExtras 里已经按当前列表重建过一次队列，这里再尝试用 token 覆盖，
        // 拿到"上次看的那条视频所在的整个队列"（进程重建后仍能继续连播）。
        restoreQueueTokenIfMatches()
        setupQueueButton()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.PLAYER_MEDIA_SESSION_ENABLE, false)) {
            initMediaSession()
        }

        // 原生库加载失败在个别设备上是常态（#48：dlopen 报 Bad file descriptor），
        // 必须走能兜住 Error 的路径——失败时提示用户并结束页面，绝不让 UnsatisfiedLinkError
        // 冒到主线程。往后的初始化（battery / 动画 / mainHandler / setDisplay 的定时任务）
        // 全都依赖 ijkPlayer 非空，所以这里直接 return，避免半初始化状态继续跑。
        ijkPlayer = createIjkPlayerOrBail() ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP)
            batteryManager = getSystemService(BATTERY_SERVICE) as BatteryManager
        // 电池图标 / 百分比数字谁上、显示多少，统一走 applyBatteryDisplay()
        applyBatteryDisplay()

        // 「播放默认值」：开/关直接决定，沿用上次读 PLAYER_LAST_*；lastUsed 的默认值取各功能的
        // 原默认值（循环/听视频原本都是 false），于是"选了沿用上次但还没有历史"时行为与改造前一致。
        // 反馈 #417 起，「合集：循环播放 / 合集：自动连播」两项还能把列表场景单独定死，
        // 它们没设过或选了「跟随单视频」时回落下面这两个全局模式。
        // 旧开关（player_loop / player_audio_only）只用来迁移默认模式，保证升级后行为不变。
        val globalLoopMode = SharedPreferencesUtil.getString(
            SettingsKeys.PLAYER_DEFAULT_LOOP,
            if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_LOOP, false))
                SettingsKeys.PLAYER_DEFAULT_MODE_ON else SettingsKeys.PLAYER_DEFAULT_MODE_OFF
        )
        val globalAutoNextMode = SharedPreferencesUtil.getString(
            SettingsKeys.PLAYER_DEFAULT_AUTONEXT, SettingsKeys.PLAYER_DEFAULT_MODE_OFF
        )
        loop_enabled = PlayerDefaults.resolveTriState(
            sceneMode(globalLoopMode, SettingsKeys.PLAYER_DEFAULT_LOOP_LIST),
            // 反馈 #417：列表场景用列表那份「上次值」，与单视频播放分开
            sceneLastUsed(SettingsKeys.PLAYER_LAST_LOOP, SettingsKeys.PLAYER_LAST_LOOP_LIST)
        )
        isAudioOnlyMode = PlayerDefaults.resolveTriState(
            SharedPreferencesUtil.getString(
                SettingsKeys.PLAYER_DEFAULT_AUDIO_ONLY,
                if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_AUDIO_ONLY, false))
                    SettingsKeys.PLAYER_DEFAULT_MODE_ON else SettingsKeys.PLAYER_DEFAULT_MODE_OFF
            ),
            SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_LAST_AUDIO_ONLY, false)
        )
        auto_next_enabled = PlayerDefaults.resolveTriState(
            sceneMode(globalAutoNextMode, SettingsKeys.PLAYER_DEFAULT_AUTONEXT_LIST),
            // 反馈 #417：同上，列表场景单独记一份
            sceneLastUsed(SettingsKeys.PLAYER_LAST_AUTONEXT, SettingsKeys.PLAYER_LAST_AUTONEXT_LIST)
        )
        isLocalAudioFile = intent.getBooleanExtra("audio_only", false)
        audioTrackUrl = intent.getStringExtra("audio_track_url")
        if (isLocalAudioFile) {
            isAudioOnlyMode = true
            audioOnlyForcedByFile = true
        }
        img_loading.setImageResource(R.drawable.loading_tv_shaking)
        anim_loading = img_loading.drawable as AnimationDrawable
        anim_loading!!.start()

        val cachepath = cacheDir
        if (!cachepath.exists()) cachepath.mkdirs()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        mainHandler = Handler(Looper.getMainLooper())

        setVideoGestures()
        initLockUi()
        // QQ#9：菜单里的「跳到指定时间」只接线，显隐等 onPrepared 拿到时长后再定（直播不显示）
        initJumpToTimeButton()
        // G02：±N 秒快退/快进（文字按钮，步长来自设置；显隐同样等 onPrepared）
        initSeekButtons()
        // 26.11.15：睡眠定时 / 点赞 / 投币 / 收藏 / 下载 / 上一个 / 下一个（默认收在「更多」里）
        initActionButtons()
        autohideReset()

        initSeekbars()
        // 无极调音的滑条/存档在 findview() 之后、开始播放之前就位：无网络、无播放器依赖，
        // 只读一次 SharedPreferences 并接线，放这里与 initSeekbars 并列最直观。
        initVolumePanel()
        // 倍速按钮在加载阶段就应按业务可见性显示，支持提前展开调整并显示预设倍速
        initSpeedButton()

        if (isLiveMode) {
            btn_control.visibility = View.GONE
            seekbar_progress.visibility = View.GONE
            seekbar_progress.isEnabled = false
            // 进页面时控制栏本身是可见的（XML 默认，到点才自动收），刷新键要一起露出来
            btn_live_refresh.visibility = View.VISIBLE
            prepareDanmaku { it.prepareEmpty() }
            // 新版直播态（设计稿 A2）：弧 / 进度行让位给「直播 pill + 人数」，中心键保留。
            // 必须放在上面 btn_control 置 GONE 之后——setLiveMode 会把中心键重新放出来。
            newPlayerUi?.setLiveMode(true)
        }

        layout_control.postDelayed({
            CenterThreadPool.run {
                if (isLiveMode) {
                    runOnUiThread {
                        text_speed.visibility = View.GONE
                        btn_quality.visibility = View.GONE
                        btn_loop.visibility = View.GONE
                        btn_audio_only.visibility = View.GONE
                        btn_auto_next.visibility = View.GONE
                        btn_page_selector.visibility = View.GONE
                        // 26.11.21（反馈 #262）：直播没有字幕轨，CC 按钮点了只会静默无反应，直接不给入口
                        refreshSubtitleButton()
                    }
                    setDisplay()
                    return@run
                }

                runOnUiThread {
                    loading_text0.text = UiText.of("装填弹幕中")
                    loading_text1.text = "(≧∇≦)"
                }
                loadDanmakuForCurrentSource()

                // 26.11.21（反馈 #262）：第三方直链（在线但没有 aid/cid）同样点不出字幕，按钮按需隐藏
                runOnUiThread { refreshSubtitleButton() }

                if (!destroyed) maybeAutoSubtitle()

                if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                    loadHighEnergyData()
                }

                if (!destroyed && isOnlineVideo && aid > 0 && cid > 0 && needViewPoints()) {
                    loadViewPoints()
                } else if (!destroyed && !isOnlineVideo && !isLiveMode) {
                    loadLocalSegments()
                }

                if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                    loadInteractionVideo()
                }

                // 待解析的备用片源没有地址，先让私有侧去解析，解析好再 setDisplay；
                // 其余情况照旧直接进播放准备
                if (!destroyed) {
                    // 解析链路要起 Activity、改加载文案，统一回主线程
                    if (waitingThirdPartySource) runOnUiThread { beginPendingThirdPartyResolve() }
                    else {
                        setDisplay()
                        if (thirdPartyDanmaku) runOnUiThread { attachThirdPartyDanmaku() }
                    }
                }
            }
        }, 60)
    }

    private fun findview() {
        layout_control = findViewById(R.id.control_layout)
        layout_top = findViewById(R.id.top)
        right_control = findViewById(R.id.right_control)
        layout_card_bg = findViewById(R.id.card_bg)
        // 卡片遮罩一显隐就同步新版控制层（反馈 #261），判定见 [PlayerCardChromePolicy]
        (layout_card_bg as? CardScrimLayout)?.onScrimVisibleChanged = { open -> onCardScrimChanged(open) }
        card_subtitle = findViewById(R.id.subtitle_card)
        card_danmaku_send = findViewById(R.id.danmaku_send_card)
        card_jump_time = findViewById(R.id.jump_time_card)
        jump_time_edit = findViewById(R.id.jump_time_edit)
        card_page_selector = findViewById(R.id.page_selector_card)
        card_quality_selector = findViewById(R.id.quality_selector_card)
        card_viewpoint_selector = findViewById(R.id.viewpoint_selector_card)
        layout_audio_only = findViewById(R.id.audio_only_layout)

        loading_info = findViewById(R.id.loading_info)

        img_loading = findViewById(R.id.circle)
        text_progress = findViewById(R.id.text_progress)
        text_online = findViewById(R.id.text_online)
        btn_danmaku = findViewById(R.id.danmaku_btn)
        btn_loop = findViewById(R.id.loop_btn)
        btn_rotate = findViewById(R.id.rotate_btn)
        btn_danmaku_send = findViewById(R.id.danmaku_send_btn)
        btn_subtitle = findViewById(R.id.subtitle_btn)
        btn_audio_only = findViewById(R.id.audio_only_btn)
        btn_control = findViewById(R.id.button_video)
        btn_page_selector = findViewById(R.id.button_page_selector)
        btn_auto_next = findViewById(R.id.auto_next_btn)
        btn_quality = findViewById(R.id.button_quality)
        btn_viewpoint = findViewById(R.id.viewpoint_btn)
        seekbar_progress = findViewById(R.id.videoprogress)
        btn_live_refresh = findViewById(R.id.btn_live_refresh)
        btn_live_refresh.setOnClickListener { refreshLiveStream() }
        applyCoverTint()
        swipe_seek_overlay = findViewById(R.id.swipe_seek_overlay)
        swipe_seek_text = findViewById(R.id.swipe_seek_text)
        swipe_seek_delta = findViewById(R.id.swipe_seek_delta)
        swipe_seek_bar = findViewById(R.id.swipe_seek_bar)
        swipe_seek_bar_fill = findViewById(R.id.swipe_seek_bar_fill)
        swipe_seek_playhead = findViewById(R.id.swipe_seek_playhead)
        styleSwipeSeekBar()
        seek_cancel_hint = findViewById(R.id.seek_cancel_hint)
        loading_text0 = findViewById(R.id.loading_text0)
        loading_text1 = findViewById(R.id.loading_text1)
        text_title = findViewById(R.id.text_title)
        text_volume = findViewById(R.id.showsound)
        layout_volume = findViewById(R.id.layout_volume)
        seekbar_volume = findViewById(R.id.seekbar_volume)
        text_volume_title = findViewById(R.id.text_volume_title)
        text_newvolume = findViewById(R.id.text_newvolume)
        layout_video = findViewById(R.id.videoArea)
        bindDanmakuView()
        batteryView = findViewById(R.id.battery)
        batteryPercentText = findViewById(R.id.battery_percent)

        text_speed = findViewById(R.id.text_speed)
        layout_speed = findViewById(R.id.layout_speed)
        seekbar_speed = findViewById(R.id.seekbar_speed)
        text_newspeed = findViewById(R.id.text_newspeed)
        bottom_buttons = findViewById(R.id.bottom_buttons)
        btn_debug = findViewById(R.id.btn_debug)
        lock_btn = findViewById(R.id.lock_btn)
        lock_overlay = findViewById(R.id.lock_overlay)
        lock_holder = findViewById(R.id.lock_holder)
        left_control = findViewById(R.id.left_control)

        text_subtitle = findViewById(R.id.text_subtitle)
        text_audio_title = findViewById(R.id.audio_title)
        text_audio_subtitle = findViewById(R.id.audio_subtitle)

        btn_video_info = findViewById(R.id.video_info_btn)
        jump_time_btn = findViewById(R.id.jump_time_btn)
        queue_mode_btn = findViewById(R.id.queue_mode_btn)
        seek_back_btn = findViewById(R.id.text_seek_back)
        seek_forward_btn = findViewById(R.id.text_seek_forward)

        btn_sleep_timer = findViewById(R.id.btn_sleep_timer)
        btn_like = findViewById(R.id.btn_like)
        btn_coin = findViewById(R.id.btn_coin)
        btn_favorite = findViewById(R.id.btn_favorite)
        btn_download = findViewById(R.id.btn_download)
        btn_prev_video = findViewById(R.id.btn_prev_video)
        btn_next_video = findViewById(R.id.btn_next_video)
        btn_zoom = findViewById(R.id.btn_zoom)
        action_card = findViewById(R.id.action_card)
        action_card_title = findViewById(R.id.action_card_title)
        action_card_options = findViewById(R.id.action_card_options)
        initBatteryAudioBanner()

        button_pool = findViewById(R.id.button_pool)
        left_column_slots = findViewById(R.id.left_column_slots)
        left_group_scroll = findViewById(R.id.left_group_scroll)
        left_group_slots = findViewById(R.id.left_group_slots)
        right_column_slots = findViewById(R.id.right_column_slots)
        right_group_scroll = findViewById(R.id.right_group_scroll)
        right_group_slots = findViewById(R.id.right_group_slots)
        bottom_left_slots = findViewById(R.id.bottom_left_slots)
        bottom_right_slots = findViewById(R.id.bottom_right_slots)
        bottom_group_scroll = findViewById(R.id.bottom_group_scroll)
        bottom_group_slots = findViewById(R.id.bottom_group_slots)
        isolateSharedBackgrounds(findViewById(R.id.root_layout))
        initButtonSlots()
        // 新版播放器把弹幕视口收进视频画面。设计稿的顶栏 / 底栏渐变要压在弹幕之上，但弹幕是
        // 独立 Surface，普通 View 盖不住它（「更多」面板同样只能靠 hide() 绕开），所以只能让
        // 弹幕本身不出画面。画面一变（换视频、捏合、圆/方屏切换）就重新对齐一次。
        layout_video.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyNewUiDanmakuViewport() }

        // 字幕字号来自设置页，这里先按存档刷一次；之后每次 onResume 再刷（改完设置返回即生效）
        applySubtitleTextSize()
    }

    /**
     * 把「被多个控件共用同一个实例」的背景拆开，一个控件一份。
     *
     * 用户反馈 #207（加载中点播放区的暂停键，画面里**两个**按钮一起出按下动画）真正的机制在这里：
     * 布局里这批按钮的背景都写 `?android:attr/selectableItemBackground`，而主题属性取到的
     * `Drawable` 是 **Resources 里缓存的那一个实例**——十几个按钮共用同一份 `RippleDrawable`。
     * 按下其中任意一个（或被同一个实例的容器按下），`setState(pressed)` 落在共享实例上，
     * 于是所有用这份背景的按钮一起画按下态，看起来就是「两个键同时按下」。
     *
     * 修法只做「拆共用」，不碰视觉：同一份 `ConstantState` 第一次出现时保持原样，后面再遇到的
     * 控件各自 `newDrawable().mutate()` 一份独立实例（位图仍共享，不额外占内存）。因此按钮的
     * 外观、ripple 颜色、圆角一个都不变，只是按下态不再串台。
     *
     * **别再改成「加载中把按钮 clickable 关掉」**：26.11.17 试过一版（当晚已撤），用户复看反而
     * 变成四个按钮一起亮。原因是 `ViewGroup.dispatchSetPressed()` 只把按下态传给**自己不可点**
     * 的子控件——AOSP 原话「Children that are clickable on their own should not show a pressed
     * state when their parent view does」。整屏的 `layout_control` 挂了 `setOnClickListener`
     * （`PlayerActivity.kt:2001`），点视频区域它自己会按下；按钮一旦不可点，就全都收下这个按下态。
     */
    private fun isolateSharedBackgrounds(root: View?) {
        if (root == null) return
        val seen = HashMap<Drawable.ConstantState, Drawable>()
        fun walk(view: View) {
            val bg = view.background
            if (bg != null) {
                val state = bg.constantState
                if (state != null) {
                    if (seen.containsKey(state)) {
                        // newDrawable 返回 null 时保持原样：宁可继续共用，也不能把背景弄丢
                        val isolated = state.newDrawable(view.resources)?.mutate()
                        if (isolated != null) view.background = isolated
                    } else {
                        seen[state] = bg
                    }
                }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
        }
        walk(root)
    }

    /**
     * 接线「按钮按用户布局摆放」。
     *
     * 左右两列是竖排图标，底部是横排；组展开条挂在同一侧的列旁边（右侧在左、左侧在右、
     * 底部在按钮行上方），所以四个区各自带一个展开条。
     *
     * **尺寸（26.11.08 回退到 11.02 口径；用户口径：全设备统一，不做屏宽分支）**：
     * 底部行的格子 32×37dp、相邻 6dp；左右两列格子 28×28dp、贴屏幕边缘、竖向 0 间距。
     * 26.11.07 曾把底部格子放大到 44dp、两列宽度 48dp 并按可用高度放大到 48dp，窄手表上确实更
     * 好按，但**宽屏上整条底栏与按钮簇都被撑大**，与 11.02 差别一眼可见（宽屏回归的主因之一），
     * 现在整批收回，格子尺寸就是 [initButtonSlots] 里 bind 的那几个数，没有按屏宽/可用高度分支。
     *
     * 每个区传三样东西：槽位容器、展开条**外壳**（ScrollView，显隐打在它身上）、展开条**内层**
     * （装按钮的 LinearLayout）。外壳在 XML 里默认 GONE，两种都要给——只给内层的话点了「更多」
     * 什么也弹不出来。
     */
    private fun initButtonSlots() {
        // 圆屏判定必须先落到 screen_round 上：新版控制器把屏形固化进构造参数
        // （尺寸、半径、弧进度全按它算，构造后不再更新），而 onCreate 里 screen_round
        // 的赋值在 initButtonSlots 之后，不在这里补读一次就会拿到默认的 false，
        // 于是圆屏手表按方屏布局摆按钮，底栏（y=252dp）直接掉到屏幕外。
        screen_round = SharedPreferencesUtil.getBoolean("player_ui_round", false)
        // 判据只有一个入口（[PlayerUiSwitch]）：总闸关着时这里恒为 false，设备上残留的
        // player_ui_new=true 一律不算数，走的还是下面那套旧按钮池。
        if (PlayerUiSwitch.isNewUiEnabled()) {
            newPlayerUi = PlayerNewUiController(
                this, findViewById(R.id.root_layout), button_pool, screen_round,
                layout_control, layout_top, bottom_buttons, findViewById(R.id.left_control), right_control,
                btn_control, seekbar_progress, text_progress, { key -> buttonViewById(key) },
                { showQualitySelectorCard() }, { showPageSelectorCard() },
                { currentQualityLabel() },
                { key ->
                    // 「更多」面板的开启态：设计稿只把这些画成粉色，判据沿用播放页自己的开关状态。
                    when (key) {
                        PlayerButtons.SUBTITLE -> subtitles != null && !subtitleUserOff
                        PlayerButtons.AUTO_NEXT -> auto_next_enabled
                        PlayerButtons.LOOP -> loop_enabled
                        else -> false
                    }
                },
                // 弹幕画在独立 surface 上，遮罩压不住它：面板开着就先把它藏起来。
                // 面板是模态的（设计稿里点格子或点空白才关），顺带把 4 秒自动隐藏停掉，否则面板会自己消失。
                {
                    shown -> if (shown) {
                        mDanmakuView?.hide()
                        layout_control.removeCallbacks(hidecon)
                    } else {
                        mDanmakuView?.show()
                        if (!PlayerLockPolicy.isLocked(lockPhase)) autohideReset()
                    }
                },
                // 圆弧 seek 的起止回调：与 seekbar_progress 的 onStart/StopTrackingTouch 同判据同链路
                {
                    isSeeking = true
                    newPlayerUi?.setSeekPreview(true, seekbar_progress.progress.toLong(), video_now.toLong(), video_all.toLong())
                },
                { pos ->
                    isSeeking = false
                    newPlayerUi?.setSeekPreview(false, 0L, 0L, 0L)
                    if (isPrepared && !destroyed) {
                        seekToVideo(pos.toLong())
                        autohideReset()
                    }
                },
                // 中心键的播放/暂停图标与弹幕按钮的高亮都按这两个真实状态取。
                { isPlaying },
                { isDanmakuVisible },
                // 槽位「这条视频能不能用」——只管业务可用性，**不许读 view.visibility**：
                // 控制层收起时 hidecon 会把 lock_btn / text_speed 置 GONE，那是暂时不显示，
                // 拿它当判据会让按钮在一次重摆后永久消失（圆屏上整列空掉）。
                { key -> slotAvailableFor(key) },
                // 直播在看人数：WS 的 WATCHED_CHANGE 写进 online_number（可能已带「万/亿」），
                // 新版直播态那行「直播 pill + 人数」借镜像心跳刷新它。
                { online_number }
            )
            // 直播态新版界面：老播放器的 text_online 不动，新版把那行换成 pill + 人数，
            // 旧 TextView 直接藏掉，避免两套人数叠在一起。
            if (isLiveMode) text_online.visibility = View.GONE
            // 26.11.21（反馈 #261）：新版控制层的 overlay 是 root_layout 的**最后一个**子 View
            // （PlayerNewUiController 构造末尾 root.addView(overlay)），于是它恒压在 XML 里定义的
            // 遮罩 card_bg 之上——直播点「发弹幕」时，锁定/更多那排按钮就浮在输入卡片上面。
            // 把 card_bg 整组提到 overlay 之后（卡片全是它的子 View），一次修好字幕/发弹幕/跳转/
            // 分P/清晰度/看点所有卡片；卡片可见期间那排按钮被遮罩压住，与旧界面行为一致。
            layout_card_bg.bringToFront()
            applyPlayerButtonLayout()
            return
        }
        // 26.12.11（反馈 #514）：旧版左列 left_control 在 XML 里是 root_layout 的**最后一个**子 View，
        // RelativeLayout 按子序绘制 → 它恒压在遮罩 card_bg 之上，点开「选择分P」时左列里的锁定按钮与
        // 倍速文字就画在分P列表上面。新版分支在上面早就把 card_bg 整组提到最前，但总闸
        // PlayerUiSwitch.EXPERIMENT_ENABLED = false，那条分支线上走不到；旧版这条一直没做，在这里补上，
        // 一次修好字幕 / 发弹幕 / 跳转 / 分P / 清晰度 / 看点所有卡片（卡片全是 card_bg 的子 View）。
        layout_card_bg.bringToFront()
        // 锁定态保持原样：全屏的 lock_overlay 要盖住所有控制元素并吞掉触摸（见 XML 里它的注释），
        // 锁定按钮锁定时停在 lock_holder 上——两者必须仍在 card_bg 之上，否则锁定态下异步弹出的卡片
        //（字幕列表回来、报错后选「切换清晰度」）会盖住解锁键。顺序与 XML 一致：遮罩在前、holder 在后。
        lock_overlay.bringToFront()
        lock_holder.bringToFront()
        val slots = PlayerButtonSlots(this, button_pool) { key -> buttonViewById(key) }
        // 左右两列：28×28dp，与 11.02 一致（图标与格子同大，不额外留内边距）。
        slots.bind(
            PlayerUiLayout.Region.LEFT, left_column_slots, left_group_scroll, left_group_slots,
            28f, 28f, 28f, 28f, PlayerButtonSlots.IconAlign.START
        )
        slots.bind(
            PlayerUiLayout.Region.RIGHT, right_column_slots, right_group_scroll, right_group_slots,
            28f, 28f, 28f, 28f, PlayerButtonSlots.IconAlign.END
        )
        // 底部两区：32×37dp，左右各 3dp 外边距 → 相邻按钮之间 6dp（11.02 的间距）
        slots.bind(
            PlayerUiLayout.Region.BOTTOM_LEFT, bottom_left_slots, bottom_group_scroll, bottom_group_slots,
            32f, 37f, 32f, 37f, marginHorizontalDp = 3f
        )
        slots.bind(
            PlayerUiLayout.Region.BOTTOM_RIGHT, bottom_right_slots, bottom_group_scroll, bottom_group_slots,
            32f, 37f, 32f, 37f, marginHorizontalDp = 3f
        )
        buttonSlots = slots
        // 展开/收起组会改变两侧列高，中线要重新对齐；展开条的层级也要跟着调整（见 applyLeftControlOrder）
        slots.onLayoutChanged = { alignLeftControlToRight(); applyLeftControlOrder() }
        applyPlayerButtonLayout()
        // 格数按这台机器实际放得下几格来算（反馈 #453）：顶部标题栏与底栏都是 wrap_content，
        // 首帧高度还是 0，所以放到 button_pool 的 post 里量一次；量到就写缓存并重摆一次。
        if (!capacityResolved) button_pool.post { resolveButtonCapacities() }
    }

    /** 按存档的布局重摆按钮；设置页改完布局回来，onResume 会再走一遍。 */
    /**
     * 新版底栏的清晰度槽位显示文字（设计稿画的是「720P」，不是那个三横线图标）。
     * 取当前 qn 在 [qnStrList] 里的名字，只留分辨率那一段（「1080P 高清」→「1080P」）。
     */
    private fun currentQualityLabel(): String? {
        val names = qnStrList ?: return null
        val values = qnValueList ?: return null
        val index = values.indexOf(currentQuality)
        if (index < 0 || index >= names.size) return null
        return names[index].substringBefore(' ').trim().takeIf { it.isNotEmpty() }
    }

    private fun applyPlayerButtonLayout() {
        unparkSpeedHintAfterLongPress()
        val newUi = newPlayerUi
        if (newUi != null) {
            playerUiLayout = PlayerUiLayout.load(
                { key -> SharedPreferencesUtil.getString(key, "") },
                { key, value -> SharedPreferencesUtil.putString(key, value) },
            )
            // 直播时底栏第 4 格（分 P）换成发弹幕（设计稿 BOTTOM_LIVE）；只改传给新版的副本，
            // 存档 playerUiLayout 本身不动，退出直播回到点播还是用户摆的那套。
            newUi.render(
                if (isLiveMode) PlayerLivePolicy.withLiveBottomSend(playerUiLayout) else playerUiLayout,
                screen_round
            )
            btn_quality.tag = PlayerNewUiController.NEW_QUALITY_TAG
            btn_page_selector.tag = PlayerNewUiController.NEW_PAGES_TAG
            startMirrorSync()
            if (lockPhase != PlayerLockPolicy.Phase.UNLOCKED) applyLockPhase(lockPhase)
            return
        }
        val slots = buttonSlots ?: return
        val layout = PlayerUiLayout.load(
            { key -> SharedPreferencesUtil.getString(key, "") },
            { key, value -> SharedPreferencesUtil.putString(key, value) },
        )
        playerUiLayout = layout
        slots.render(layout)
        // 锁定态里重摆（比如从设置页回来）：锁屏的图标已经搬到遮罩上，重摆会把它放回 control_layout
        // 里跟着一起藏掉，所以整段锁定态要重跑一遍，把图标再搬回来/按当前相位显隐
        if (lockPhase != PlayerLockPolicy.Phase.UNLOCKED) applyLockPhase(lockPhase)
        // 列高变了（组的展开条、格数），左右两列的中线要重新对齐
        alignLeftControlToRight()
        // 重摆之后影子可能刚出现/刚消失，对齐定时器要跟着重新判断
        startMirrorSync()
    }

    /**
     * 量一次「这台机器上四个区各放得下几格」，写进缓存后重摆一次（反馈 #453）。
     *
     * 原先容量是写死的（左右各 5 格、底部各 3 格）：手表屏幕小，多出来的格子被顶部标题栏和底栏
     * 压住，表现成「按钮不显示 / 点了没反应」（下载按钮就常被压住）。这里按**容器自己的实测尺寸**算：
     *
     * - 左右两列用右列 `right_control` 的高度（它正好锚在顶栏下沿与控制栏上沿之间），格高 28dp；
     * - **底部两区不做裁剪**：底栏本来就是横向滚动条（26.11.08），格子多了只是整行横滑，不会被旁边的
     *   控件压住；按宽度裁只会把按钮藏进收纳格、平白多一次点击（用户反馈：有的机器按键装不下）。
     *
     * 26.12.13（用户反馈：有的机器按键装不下）删掉了原实现凭屏高再减 16dp、宽度再乘 0.9 余量这两处缩水：容器量出来多少
     * 就是多少，小屏机器因此能多放一格。**格子尺寸仍是固定值**——26.11.08 被真机否掉的是
     * 「按容器高度放大格子」那套，这里只算格数。
     *
     * 放不下的槽位也不会再无声消失：被裁的按钮由 [PlayerButtonSlots.render] 收进本区收纳格
     * （见 [PlayerUiLayout.renderPlan]）。
     */
    private fun resolveButtonCapacities() {
        if (capacityResolved) return
        if (!::layout_top.isInitialized) return
        val bottomControl = findViewById<View>(R.id.bottom_control) ?: return
        val rightControl = findViewById<View>(R.id.right_control) ?: return
        val rootView = findViewById<View>(R.id.root_layout) ?: return
        val screenW = if (rootView.width > 0) rootView.width else resources.displayMetrics.widthPixels
        val screenH = if (rootView.height > 0) rootView.height else resources.displayMetrics.heightPixels
        // 首帧这两个高度可能还是 0（都是 wrap_content）：量到有效值之前不写缓存，也不重摆
        if (layout_top.height <= 0 || bottomControl.height <= 0 || screenW <= 0 || screenH <= 0) return
        val density = resources.displayMetrics.density
        // 两列：右列高度就是「顶栏下沿到控制栏上沿」，不必再从屏高里减一遍、也不用额外躲 8dp
        val columnHeightPx =
            if (rightControl.height > 0) rightControl.height
            else screenH - layout_top.height - bottomControl.height
        val availableHeightDp = columnHeightPx / density
        for (region in PlayerUiLayout.Region.values()) {
            val vertical =
                region == PlayerUiLayout.Region.LEFT || region == PlayerUiLayout.Region.RIGHT
            val capacity =
                if (vertical) PlayerUiLayout.capacityFor(region, availableHeightDp, 28f)
                else region.capacity
            SharedPreferencesUtil.putInt(PlayerUiLayout.capacityCacheKey(region), capacity)
            Logu.d(
                "slots",
                "capacity " + region.name + "=" + capacity +
                    if (vertical) " available=" + availableHeightDp + "dp cell=28dp"
                    else " 横向滚动，不裁"
            )
        }
        capacityResolved = true
        applyPlayerButtonLayout()
    }

    // ==================== 锁定按钮的临时落脚点 ====================

    /**
     * 锁定期间把锁定按钮搬到 root 层的 [lock_holder]。
     *
     * 右列与底部两区的槽位在 `control_layout` 里面，锁定会把整条控制栏藏掉；用户把锁定按钮摆到
     * 那儿的话，锁屏后按钮跟着消失、就解不开锁了。所以锁定时搬到遮罩之上，按它原来所在的那一区
     * 贴边摆；解锁后再按用户布局摆回去（[applyPlayerButtonLayout]）。
     */
    private fun parkLockButton() {
        newPlayerUi?.closeTransientPanels()
        if (lock_btn.parent === lock_holder) return
        // 新版按设计稿 lockView 摆：锁图标留在自己那一格（左列 r=94 θ=155 的位置），
        // 底下 34dp 圆底由 PlayerNewUiController 画；这里原地停靠，不再贴边。
        if (newPlayerUi != null && parkLockButtonInPlace()) return
        val gravity = lockButtonGravity()
        val side = ToolsUtil.dp2px(4f)
        // 贴在底部时要躲开底部的按钮行，别压在一起
        val bottom = if (gravity and Gravity.BOTTOM != 0) ToolsUtil.dp2px(12f) else side
        val lp = FrameLayout.LayoutParams(ToolsUtil.dp2px(28f), ToolsUtil.dp2px(28f), gravity)
        lp.setMargins(side, side, side, bottom)
        lock_btn.layoutParams = lp
        (lock_btn.parent as? ViewGroup)?.removeView(lock_btn)
        lock_holder.addView(lock_btn)
    }

    /** 新版锁定态：把按钮原地搬到遮罩层（坐标不变），成功返回 true。 */
    private fun parkLockButtonInPlace(): Boolean {
        val w = lock_btn.width
        val h = lock_btn.height
        if (w <= 0 || h <= 0) return false
        val here = IntArray(2)
        val holder = IntArray(2)
        lock_btn.getLocationOnScreen(here)
        lock_holder.getLocationOnScreen(holder)
        // 还没量过位置（0,0）时退回贴边兜底，否则锁图标会跑到左上角
        if (here[0] == 0 && here[1] == 0) return false
        val lp = FrameLayout.LayoutParams(w, h)
        lp.leftMargin = here[0] - holder[0]
        lp.topMargin = here[1] - holder[1]
        lock_btn.layoutParams = lp
        (lock_btn.parent as? ViewGroup)?.removeView(lock_btn)
        lock_holder.addView(lock_btn)
        return true
    }

    /** 解锁后把锁定按钮还给布局（重新摆一遍所有按钮最省事，也就一次 requestLayout 的量）。 */
    private fun unparkLockButton() {
        if (lock_btn.parent === lock_holder) applyPlayerButtonLayout()
    }

    /** 锁定按钮被用户摆在哪一区，锁定态就贴哪一边显示；找不到就退回原来的左侧中部。 */
    private fun lockButtonGravity(): Int {
        val region = PlayerUiLayout.Region.values().firstOrNull { r ->
            PlayerUiLayout.slots(playerUiLayout, r).any { slot ->
                when (slot) {
                    is PlayerUiLayout.Slot.Button -> slot.key == PlayerButtons.LOCK
                    is PlayerUiLayout.Slot.Group -> slot.keys.contains(PlayerButtons.LOCK)
                }
            }
        }
        return when (region) {
            PlayerUiLayout.Region.LEFT -> Gravity.START or Gravity.CENTER_VERTICAL
            PlayerUiLayout.Region.RIGHT -> Gravity.END or Gravity.CENTER_VERTICAL
            PlayerUiLayout.Region.BOTTOM_LEFT -> Gravity.BOTTOM or Gravity.START
            PlayerUiLayout.Region.BOTTOM_RIGHT -> Gravity.BOTTOM or Gravity.END
            null -> Gravity.START or Gravity.CENTER_VERTICAL
        }
    }

    /** key → 池子里的按钮本体。没接线的按钮（如当前视频不支持的）返回 null，槽位就留空。 */
    private fun buttonViewById(key: String): View? = when (key) {
        PlayerButtons.LOCK -> lock_btn
        PlayerButtons.SPEED -> text_speed
        PlayerButtons.DANMAKU -> btn_danmaku
        PlayerButtons.ROTATE -> btn_rotate
        PlayerButtons.DANMAKU_SEND -> btn_danmaku_send
        PlayerButtons.SUBTITLE -> btn_subtitle
        PlayerButtons.LOOP -> btn_loop
        PlayerButtons.AUDIO_ONLY -> btn_audio_only
        PlayerButtons.AUTO_NEXT -> btn_auto_next
        PlayerButtons.VIEWPOINT -> btn_viewpoint
        PlayerButtons.VIDEO_INFO -> btn_video_info
        PlayerButtons.JUMP_TIME -> jump_time_btn
        PlayerButtons.QUEUE_MODE -> queue_mode_btn
        PlayerButtons.QUALITY -> btn_quality
        PlayerButtons.SEEK_BACK -> seek_back_btn
        PlayerButtons.SEEK_FORWARD -> seek_forward_btn
        PlayerButtons.SOUND_CUT -> findViewById(R.id.button_sound_cut)
        PlayerButtons.SOUND_ADD -> findViewById(R.id.button_sound_add)
        PlayerButtons.PAGE_SELECTOR -> btn_page_selector
        PlayerButtons.SLEEP_TIMER -> btn_sleep_timer
        PlayerButtons.LIKE -> btn_like
        PlayerButtons.COIN -> btn_coin
        PlayerButtons.FAVORITE -> btn_favorite
        PlayerButtons.DOWNLOAD -> btn_download
        PlayerButtons.PREV_VIDEO -> btn_prev_video
        PlayerButtons.NEXT_VIDEO -> btn_next_video
        PlayerButtons.ZOOM -> btn_zoom
        else -> null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setVideoGestures() {
        val doubleTapSeekEnabled = SharedPreferencesUtil.getBoolean("player_doubletap_seek", false)
        swipeSeekEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SWIPE_SEEK, false)

        // 反馈 #479：双击判定只留这一条链路。以前 clickUI 还用自己记的时间戳再判一次，
        // 两套判据会对同一次点击给出不同结论（比如两下隔着大半个屏幕也算双击）；
        // 现在统一由 GestureDetector 认双击、副作用交给 scheduleDoubleTapAction 推迟执行，
        // 没开「双击快进」时它照样要认双击，所以这个检测器**无条件创建**。
        doubleTapGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                // 缩放诊断：双击也被手势层收走，落分支时要能看出来（只是字段赋值）
                zoomDiagBranch = PlayerTouchBranch.DOUBLE_TAP
                val seekByZone = doubleTapSeekEnabled && ijkPlayer != null && isPrepared && !isLiveMode
                // 「双击快进」开着但当前播放器还不能快进：保持旧行为——这次双击不生效，
                // 也别把随后的单击吞掉（gesture_click_disabled 不能置位）。
                if (doubleTapSeekEnabled && !seekByZone) return false
                // 双击正是缩放的起手式（第二次按下不抬手再上下拖），副作用必须晚一个双击超时
                // 再执行，这期间只要认出缩放就整段取消，见 [scheduleDoubleTapAction]。
                gesture_click_disabled = true
                scheduleDoubleTapAction(if (seekByZone) e.x else null)
                return true
            }

            override fun onDoubleTapEvent(e: MotionEvent): Boolean {
                val action = pendingDoubleTap ?: return false
                when (e.actionMasked) {
                    // #606：第二次按住超过双击窗口再拖动，仍可能是单指缩放。
                    // 抬手才允许执行，普通双击沿用原截止时刻，不额外多等一轮。
                    MotionEvent.ACTION_UP -> mainHandler?.postAtTime(action, doubleTapDueAt)
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancelPendingDoubleTap()
                }
                return true
            }
        })

        if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true)) {
            // 锁定态连「双击后再拖动」的单指快速缩放也不许（26.11.21 反馈）：判据交给监听器，
            // 触摸投喂路径以后再多一条也绕不过同一道门。
            scaleGestureListener = ViewScaleGestureListener(
                layout_video,
                onScaleChanged = { clampVideoOffset() },
                allowed = { PlayerLockPolicy.scaleAllowed(lockPhase) },
                onBoundary = { boundary -> onZoomBoundaryHint(boundary) }
            )
            scaleGestureDetector = ScaleGestureDetector(this, scaleGestureListener!!)

            val doublemove_enabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DOUBLEMOVE, true)

            layout_control.setOnTouchListener { v, event ->
                // 缩放诊断（反馈 #128 / #102）：开关打开时才收集现场；关掉时只多一次
                // SharedPreferences 读取和几个字段赋值，不拼字符串、不打日志。
                val zoomDiag = zoomDiagOn()
                if (zoomDiag && event.actionMasked == MotionEvent.ACTION_DOWN) zoomDiagOnGestureDown()
                // task-14 ②③：点弹幕空降 / 长按后纵向划切视频，先于缩放与横滑判定处理。
                if (handlePlayerTouchExtras(event)) {
                    // 被前面的分支提前 return 抢走了——「捏合没轮到判定」正是要留的证据
                    if (zoomDiag) zoomDiagOnGestureEnd()
                    return@setOnTouchListener true
                }
                doubleTapGestureDetector?.onTouchEvent(event)
                val action = event.actionMasked
                val pointerCount = event.pointerCount
                val singleTouch = pointerCount == 1
                val doubleTouch = pointerCount == 2

                scaleFedByControlListener = true
                scaleGestureDetector!!.onTouchEvent(event)
                val gesture_scaling = scaleGestureListener!!.scaling
                // 反馈 #479：一旦认出这是缩放手势，还没执行的双击副作用整段取消
                if (gesture_scaling) cancelPendingDoubleTap()

                if (!gesture_scaled && gesture_scaling) gesture_scaled = true

                when (action) {
                    MotionEvent.ACTION_MOVE -> {
                        if (singleTouch) {
                            if (gesture_scaling) {
                                videoMoveBy(0f, 0f)
                                if (zoomDiag) {
                                    zoomDiagBranch = PlayerTouchBranch.SCALE
                                    zoomDiagLogMove()
                                }
                            } else {
                                // 诊断要知道横滑门闸有没有吃掉这次 MOVE，所以先把结果存下来再判。
                                // 语义与原来的短路写法完全一致：只在「这一轮没在捏合」时才调它。
                                val seekHandled = handleSwipeSeekTouch(event)
                                if (!seekHandled &&
                                    (!isVideoZoomed() || doublemove_enabled)
                                ) {
                                    // 单指拖动只为查看放大后的画面：未缩放时 videoMoveBy 会被夹回原位，
                                    // 缩放后则取决于「缩放时可移动」。以前这里判 gesture_scaled，
                                    // 那个标志松手就复位，导致关掉「缩放时可移动」后仍能拖动。
                                    val currentX = event.getX(0)
                                    val currentY = event.getY(0)
                                    val deltaX = currentX - previousX
                                    val deltaY = currentY - previousY
                                    if (deltaX != 0f || deltaY != 0f) {
                                        videoMoveBy(deltaX, deltaY)
                                        previousX = currentX
                                        previousY = currentY
                                    }
                                    if (zoomDiag) {
                                        zoomDiagBranch = PlayerTouchBranch.DRAG
                                        zoomDiagLogMove()
                                    }
                                } else if (zoomDiag) {
                                    zoomDiagBranch =
                                        if (seekHandled) PlayerTouchBranch.SWIPE_SEEK else PlayerTouchBranch.NONE
                                    zoomDiagLogMove()
                                }
                            }
                        }
                        if (doubleTouch && doublemove_enabled) {
                            val currentX = (event.getX(0) + event.getX(1)) / 2
                            val currentY = (event.getY(0) + event.getY(1)) / 2
                            val deltaX = currentX - previousX
                            val deltaY = currentY - previousY
                            if (deltaX != 0f || deltaY != 0f) {
                                videoMoveBy(deltaX, deltaY)
                                previousX = currentX
                                previousY = currentY
                            }
                            if (zoomDiag && !gesture_scaling) {
                                zoomDiagBranch = PlayerTouchBranch.DRAG
                                zoomDiagLogMove()
                            }
                        }
                    }
                    MotionEvent.ACTION_DOWN -> {
                        if (singleTouch) {
                            previousX = event.getX(0)
                            previousY = event.getY(0)
                            handleSwipeSeekTouch(event)
                        }
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        if (doubleTouch) {
                            previousX = (event.getX(0) + event.getX(1)) / 2
                            previousY = (event.getY(0) + event.getY(1)) / 2
                        }
                    }
                    MotionEvent.ACTION_POINTER_UP -> {
                        if (doubleTouch) {
                            val index = event.actionIndex
                            previousX = event.getX(if (index == 0) 1 else 0)
                            previousY = event.getY(if (index == 0) 1 else 0)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        handleSwipeSeekTouch(event)
                        endLongPressBoost()
                        if (gesture_moved) gesture_moved = false
                        if (gesture_scaled) gesture_scaled = false
                    }
                }

                if (!gesture_click_disabled && (gesture_moved || gesture_scaled)) {
                    gesture_click_disabled = true
                    // 新版：手势结束后的收起同样是用户主动行为，暂停时也要生效。
                    newPlayerUi?.requestManualHide()
                    hidecon.run()
                }

                // 每次手势只打一条摘要（不是每个 MOVE 一条）
                if (zoomDiag && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                    zoomDiagOnGestureEnd()
                }

                false
            }
        } else {
            layout_control.setOnTouchListener { _, motionEvent ->
                // 缩放开关关着时手势层根本没建 ScaleGestureDetector，这里同样留一条现场，
                // 免得「设置里看着是开的、实际没生效」这种情况完全没证据。
                val zoomDiag = zoomDiagOn()
                if (zoomDiag && motionEvent.actionMasked == MotionEvent.ACTION_DOWN) zoomDiagOnGestureDown()
                if (handlePlayerTouchExtras(motionEvent)) {
                    if (zoomDiag) zoomDiagOnGestureEnd()
                    return@setOnTouchListener true
                }
                doubleTapGestureDetector?.onTouchEvent(motionEvent)
                handleSwipeSeekTouch(motionEvent)
                if (motionEvent.action == MotionEvent.ACTION_UP ||
                    motionEvent.action == MotionEvent.ACTION_CANCEL
                ) {
                    endLongPressBoost()
                    if (zoomDiag) zoomDiagOnGestureEnd()
                }
                false
            }
        }

        layout_control.setOnClickListener {
            if (gesture_click_disabled) gesture_click_disabled = false
            else clickUI()
        }
        layout_control.setOnLongClickListener {
            // 反馈 #231：音轨分离的缓存不能加速，长按加速一并关掉（否则声音会掉队）
            if (SharedPreferencesUtil.getBoolean("player_longclick", true) && ijkPlayer != null && isPlaying &&
                !isLiveMode && !externalAudioSpeedLocked
            ) {
                if (!onLongClick && !gesture_click_disabled) {
                    hidecon.run()
                    // #61：倍率来自设置页，每次长按重读（改完即生效），默认 3.0 与改造前一致
                    val boostSpeed = longPressSpeed()
                    ijkPlayer?.setSpeed(boostSpeed)
                    danmakuManager?.setSpeed(boostSpeed)
                    text_speed.text = PlayerLongPressPolicy.labelOf(boostSpeed)
                    // task-14 ④：长按提示尺寸可调（80%~150%），且长按会先 hidecon 把控制层与左列藏掉，
                    // 将 text_speed 临时停靠到 lock_holder，确保无论倍速按钮摆在哪一区甚至未摆进布局，都能看到提示。
                    applyLongPressHintScale()
                    parkSpeedHintForLongPress()
                    onLongClick = true
                    Logu.v("gesture", "longclick_down speed=$boostSpeed")
                    return@setOnLongClickListener true
                }
                return@setOnLongClickListener false
            }
            false
        }
    }

    private fun autohideReset() {
        layout_control.removeCallbacks(hidecon)
        layout_control.postDelayed(hidecon, 4000)
    }

    /**
     * 单击：收放控制栏。**不再兼职判双击**（反馈 #479）。
     *
     * 双击只由 [doubleTapGestureDetector] 识别（副作用统一推迟到 [scheduleDoubleTapAction]），
     * 这里要是再按自己的时间戳判一次，就变成两套判据：一次「看着像双击」的点击会被两处
     * 各判一次，结论还可能相反——那正是双击暂停与双击后拖动缩放互相打架的来源。
     */
    private fun clickUI() {
        if (layout_top.visibility == View.GONE) showcon()
        else {
            // 新版：单击属于用户主动收起，暂停时也得收得掉（常驻只针对自动隐藏）。
            newPlayerUi?.requestManualHide()
            hidecon.run()
        }
    }

    private fun handleDoubleTapAction() {
        // 普通双击与快进手势的中间区域共用一套判据；手动旋转不属于缩放。
        val action = PlayerDoubleTapPolicy.resolve(
            restoreScaleFirst = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DOUBLETAP_RESTORE_SCREEN, false),
            scaleEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true),
            scaleX = layout_video.scaleX,
            scaleY = layout_video.scaleY,
            isLive = isLiveMode
        )
        when (action) {
            PlayerDoubleTapPolicy.Action.RESET_SCALE -> {
                layout_video.scaleX = 1f
                layout_video.scaleY = 1f
                layout_video.x = video_origX
                layout_video.y = video_origY
                refreshZoomIcon()
            }
            PlayerDoubleTapPolicy.Action.TOGGLE_PLAYBACK -> {
                if (isPlaying) playerPause()
                else playerResume()
                showcon()
            }
            PlayerDoubleTapPolicy.Action.IGNORE -> Unit
        }
    }

    /**
     * 把双击的副作用推迟一个双击超时（约 300ms）再执行（反馈 #479：缩放卡住 / 缩放不了）。
     *
     * 第二次按下后直到抬手，只要 [ViewScaleGestureListener.scaling] 变成 true，
     * 两条触摸投喂路径都会调 [cancelPendingDoubleTap]，暂停 / 快进 / 恢复缩放整段不执行。以前的
     * 顺序是「双击先暂停 → 手指接着拖动缩放」，用户看到的就是「一点就暂停，然后缩不了」。
     * 代价：双击响应晚约 300ms。
     *
     * @param tapX 双击落点的 x（像素，快进三分区用）；传 null 表示按「中间那一档」处理
     *             （恢复缩放 / 暂停续播）——没开「双击快进」时走的就是这条。
     */
    private fun scheduleDoubleTapAction(tapX: Float?) {
        cancelPendingDoubleTap()
        doubleTapDueAt = android.os.SystemClock.uptimeMillis() + ViewConfiguration.getDoubleTapTimeout()
        val runnable = Runnable {
            pendingDoubleTap = null
            if (tapX == null) {
                handleDoubleTapAction()
                return@Runnable
            }
            val player = ijkPlayer ?: return@Runnable
            if (!isPrepared || isLiveMode) return@Runnable
            val viewWidth = layout_control.width.toFloat()
            if (viewWidth <= 0f) return@Runnable
            // 起点取主线程进度定时器维护的 video_now，不读 player.currentPosition：
            // 后者是取 native 锁的 JNI 调用，缓冲 / seek 期间可能阻塞主线程
            val currentPosition = video_now.toLong()
            // 秒数每跳一格都要读一次存档里的最新值（设置页改完立刻生效）
            val seekOffset = SharedPreferencesUtil.getInt("player_doubletap_seek_seconds", 10) * 1000L
            val third = viewWidth / 3.0f
            when {
                tapX > third * 2 -> {
                    var newPosition = currentPosition + seekOffset
                    val duration = player.duration
                    if (newPosition > duration) newPosition = duration
                    seekToPosition(newPosition)
                }
                tapX < third -> {
                    var newPosition = currentPosition - seekOffset
                    if (newPosition < 0) newPosition = 0
                    seekToPosition(newPosition)
                }
                else -> handleDoubleTapAction()
            }
        }
        pendingDoubleTap = runnable
    }

    /** 取消还没执行的双击副作用；没排队时什么都不做。 */
    private fun cancelPendingDoubleTap() {
        pendingDoubleTap?.let { mainHandler?.removeCallbacks(it) }
        pendingDoubleTap = null
    }

    /**
     * 缩放到上下限时的提示（反馈 #479）。
     *
     * 震动在 [Haptics] 里做，这里只判开关；日志不管开关都打，方便 logcat 核对 400ms 节流。
     */
    private fun onZoomBoundaryHint(boundary: PlayerZoomPolicy.Boundary) {
        Logu.d("zoom", "boundary " + boundary.name)
        // 默认关，与设置页 PlayerSettingsGroups.zoomBoundaryHint 的默认值必须一致
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_ZOOM_BOUNDARY_HINT, false)) return
        Haptics.tick()
    }

    @SuppressLint("SetTextI18n")
    private fun showcon() {
        // 锁定期间控制栏必须整体保持隐藏，任何「显示控制栏」的路径都在这里被挡掉
        if (PlayerLockPolicy.isLocked(lockPhase)) return
        if (newPlayerUi != null) {
            newPlayerUi?.setControlsVisible(true)
            if (!isLiveMode && !isAudioOnlyMode) {
                text_speed.visibility = View.VISIBLE
                if (isPrepared) updateDebugButtonVisibility()
            }
            lock_btn.visibility = View.VISIBLE
            setSubtitleBottomMargin(SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP)
            autohideReset()
            return
        }
        right_control.visibility = View.VISIBLE
        left_control.visibility = View.VISIBLE
        layout_top.visibility = View.VISIBLE
        bottom_buttons.visibility = View.VISIBLE
        if (isLiveMode) {
            // 直播没有进度概念：进度条整条让位给「刷新」键（控制台反馈——从后台切回时
            // 画面会停在切出那一帧，用户要一颗能手动校准到最新帧的键）
            seekbar_progress.visibility = View.GONE
            btn_live_refresh.visibility = View.VISIBLE
        } else {
            btn_live_refresh.visibility = View.GONE
            seekbar_progress.visibility = View.VISIBLE
            seekbar_progress.isEnabled = false
            seekbar_progress.postDelayed(progressbarEnable, 200)
        }
        if (!isLiveMode && !isAudioOnlyMode) {
            text_speed.visibility = View.VISIBLE
            if (isPrepared) updateDebugButtonVisibility()
        }
        applyBatteryDisplay()
        if (screen_round) {
            text_progress.gravity = Gravity.NO_GRAVITY
            text_progress.setPadding(ToolsUtil.dp2px(24f), 0, 0, 0)
            if (onlineTimer != null) text_online.visibility = View.VISIBLE
        }

        // 锁定按钮在 control_layout 之外（锁定时要把整条控制栏一起藏掉），显隐要跟控制栏同步
        lock_btn.visibility = View.VISIBLE

        // 控制栏浮现，字幕要抬高到控制栏之上，否则会被控制栏盖住
        setSubtitleBottomMargin(SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP)

        buttonSlots?.syncMirrors()
        autohideReset()
    }

    /**
     * 字幕在 control_layout 之外（锁定时不被整条控制栏一起置 GONE），底边距不会随控制栏显隐自动变化，
     * 所以这里手动调：控制栏收起后底下腾出空间，字幕要下沉，不能继续悬在控制栏原来的高度。
     */
    private fun setSubtitleBottomMargin(marginDp: Float) {
        val lp = text_subtitle.layoutParams as RelativeLayout.LayoutParams
        lp.bottomMargin = ToolsUtil.dp2px(marginDp)
        text_subtitle.layoutParams = lp
    }

    private val progressbarEnable = Runnable { seekbar_progress.isEnabled = true }

    private val hidecon = Runnable {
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

    // ==================== 播放页触摸锁定（防误触） ====================

    /**
     * 接线锁定相关的两个控件。
     *
     * 布局层级（`activity_player.xml` 末尾）：`lock_overlay` 全屏盖住 `control_layout` 与各种弹层，
     * `lock_btn` 声明在它之后、画在它上面——所以锁定时只有左下/左侧这个按钮可点。
     */
    private fun initLockUi() {
        lock_overlay.setOnClickListener { onLockScreenTap() }
        lock_btn.setOnClickListener { onLockButtonClick() }
        // 两列的格子数、组展开条都会改它们的高度与位置，布局一变就重新对齐一次。
        // 比较的是窗口坐标里两条列的中线（两列不在同一个 parent 下，raw top 不可比）；
        // translationY 不改 layout bounds，不会自激。
        left_control.addOnLayoutChangeListener(alignOnLayoutChange)
        right_control.addOnLayoutChangeListener(alignOnLayoutChange)
        // 调试按钮贴在左列上方，它自己的布局一变（显隐、尺寸）也要重贴一次；
        // translationY 不改 layout bounds，不会自激。
        btn_debug.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (top != oldTop || bottom != oldBottom) alignDebugButtonAboveLeftControl()
        }
        alignLeftControlToRight()
    }

    private val alignOnLayoutChange =
        View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (top != oldTop || bottom != oldBottom) applyLeftControlAlignment()
        }

    /**
     * 把左侧按钮列对齐到右侧竖列（弹幕/旋转/更多）的竖向中线。
     *
     * 右列的上下锚点（`top` 与 `bottom_control`）都在 `control_layout` 内部，位于 root 层的
     * `left_control` 够不到它们，所以这里量两条列在**窗口坐标**里的中线差、用 translationY 平移。
     * 列高可变（格子数、组展开），因此布局变化时由 [alignOnLayoutChange] 重新量，不是一次性的。
     */
    private fun alignLeftControlToRight() {
        left_control.post { applyLeftControlAlignment() }
    }

    /**
     * 按「哪条展开条开着」调整左列在 root 里的绘制次序（RelativeLayout 按子序绘制）。
     *
     * 左列 `left_control` 在 XML 里是 `root_layout` 的最后一个子 View，默认压在控制层 `control_layout`
     * 之上；而右列 / 底部的「更多」展开条都长在控制层里面。窄屏上展开条会一路顶到屏幕左缘（默认右列
     * 组 9 颗按钮约 296dp，手表 213dp 宽放不下），左列的锁定按钮与倍速文字就正好画在展开条最左边那
     * 一格上面——用户看到的就是「更多展开的列表叠在普通按钮底下」。
     *
     * - 右列 / 底部的展开条开着：把左列挪到控制层**之前**，让展开条盖在左列上面；
     * - 左列自己的展开条开着、或三条都没开：左列回到控制层**之后**（默认次序），随后把卡片层与锁定
     *   两层重新提到最前（见 #514：它们必须一直压在左列上面）。
     *
     * 只改绘制次序，不动几何：左列对齐右列中线用的是 translationY，RelativeLayout 的锚点也只看布局
     * 位置，所以屏幕上不会跳。
     */
    private fun applyLeftControlOrder() {
        val root = left_control.parent as? ViewGroup ?: return
        val controlIndex = root.indexOfChild(layout_control)
        if (controlIndex < 0) return
        val leftStripOpen = left_group_scroll.visibility == View.VISIBLE
        val otherStripOpen = right_group_scroll.visibility == View.VISIBLE ||
                bottom_group_scroll.visibility == View.VISIBLE
        val wantAbove = leftStripOpen || !otherStripOpen
        if (wantAbove == (root.indexOfChild(left_control) > controlIndex)) return
        if (wantAbove) {
            root.bringChildToFront(left_control)
            layout_card_bg.bringToFront()
            lock_overlay.bringToFront()
            lock_holder.bringToFront()
        } else {
            // 只挪左列这一个 View，其余兄弟的次序不变
            root.removeView(left_control)
            root.addView(left_control, controlIndex)
        }
    }

    /** 按「两条列中线差」平移左列；量不到（还没布局）就跳过。 */
    private fun applyLeftControlAlignment() {
        if (left_control.height <= 0 || right_control.height <= 0) return
        val leftLoc = IntArray(2)
        val rightLoc = IntArray(2)
        left_control.getLocationInWindow(leftLoc)
        right_control.getLocationInWindow(rightLoc)
        val dy = (rightLoc[1] + right_control.height / 2f) -
                (leftLoc[1] + left_control.height / 2f)
        // getLocationInWindow 已经把当前 translationY 算进去，所以这里加的是差值
        left_control.translationY += dy
        // 左列挪了，钉在它正上方的调试按钮也得跟着挪
        alignDebugButtonAboveLeftControl()
    }

    /**
     * 把互动视频调试按钮贴到左列「实际」顶边之上（反馈 #330）。
     *
     * XML 里它已经锚在 `left_control` 之上，但 RelativeLayout 只认布局位置：左列为了对齐右列
     * 中线会被整体 translationY 平移（见 [applyLeftControlAlignment]），平移之后锚点就差了一截。
     * 手表 396×396 上那 56dp 的左列正好压在 48dp 的按钮上，只露出底部一条边——用户报的就是
     * 「调试按钮被挡住」。这里按窗口坐标把这截补回来，并夹在顶栏下方，免得左列塞满格子时把
     * 按钮顶出屏幕。
     */
    private fun alignDebugButtonAboveLeftControl() {
        if (!::btn_debug.isInitialized || btn_debug.visibility != View.VISIBLE) return
        if (left_control.height <= 0 || btn_debug.height <= 0) return
        val gap = ToolsUtil.dp2px(4f)
        val leftLoc = IntArray(2)
        val debugLoc = IntArray(2)
        left_control.getLocationInWindow(leftLoc)
        btn_debug.getLocationInWindow(debugLoc)
        // getLocationInWindow 已经把当前 translationY 算进去，所以这里加的是差值
        var dy = (leftLoc[1] - gap) - (debugLoc[1] + btn_debug.height)
        if (layout_top.visibility == View.VISIBLE && layout_top.height > 0) {
            val topLoc = IntArray(2)
            layout_top.getLocationInWindow(topLoc)
            val minTop = topLoc[1] + layout_top.height + gap
            val newTop = debugLoc[1] + dy
            if (newTop < minTop) dy += minTop - newTop
        }
        if (dy != 0) btn_debug.translationY += dy
    }

    /** 浮现中的锁定按钮到点自动隐去。 */
    private val hideLockIcon = Runnable {
        applyLockPhase(PlayerLockPolicy.phaseAfterTimeout(lockPhase))
    }

    private fun onLockButtonClick() {
        val before = lockPhase
        val next = PlayerLockPolicy.phaseAfterLockButtonClick(before)
        applyLockPhase(next)
        if (before == PlayerLockPolicy.Phase.UNLOCKED) {
            Logu.d("锁定", "锁定播放画面")
            showLockHintIfNeeded()
        } else {
            Logu.d("锁定", "解锁播放画面")
            // 锁定期间被拦下的 finish（系统重建、外部调用等）在解锁后补执行，别把退出请求吞掉
            if (pendingFinish) {
                pendingFinish = false
                finish()
            }
        }
    }

    private fun onLockScreenTap() {
        applyLockPhase(PlayerLockPolicy.phaseAfterScreenTap(lockPhase), PlayerLockPolicy.ICON_VISIBLE_MS)
    }

    /**
     * 把锁定状态落到视图上；[autoHideMs] > 0 时在这么多毫秒后自动隐去浮现的按钮。
     *
     * 状态只由 [PlayerLockPolicy] 决定，这里不重复判断"该不该锁"。
     */
    private fun applyLockPhase(phase: PlayerLockPolicy.Phase, autoHideMs: Long = 0L) {
        // 26.11.06 起「显示锁定按钮」开关由布局取代：锁定按钮放没放进槽位是用户的自由，
        // 没放就点不到、也就进不了锁定态，不再需要开关关闭时的死锁互斥。
        val target = phase
        lockPhase = target
        if (PlayerLockPolicy.isLocked(target)) {
            if (onLongClick) endLongPressBoost()
            hideBatteryAudioBanner()
        }
        mainHandler?.removeCallbacks(hideLockIcon)
        when (target) {
            PlayerLockPolicy.Phase.UNLOCKED -> {
                newPlayerUi?.setLocked(false)
                lock_overlay.visibility = View.GONE
                // 整条控制栏在锁定时被藏掉，解锁时连 button 组一起恢复，再走既有的 4 秒自动隐藏
                layout_control.visibility = View.VISIBLE
                left_control.visibility = View.VISIBLE
                // 图标画的是「当前状态」：未锁定＝开锁，锁定＝闭锁（26.10.21 用户反馈原先把状态画反了）
                lock_btn.setImageResource(R.drawable.icon_player_unlock)
                lock_btn.contentDescription = getString(R.string.desc_player_lock_locked)
                // 锁定态把按钮压暗了，解锁后恢复不透明（它在控制栏里，本来就随时可点）
                lock_btn.alpha = 1f
                // 锁定时锁定按钮被临时搬到了遮罩层，解锁先按用户布局摆回它的格子，再显示控制栏，
                // 这样图标一出现就在自己的格子里，不会先在右边闪一下
                unparkLockButton()
                showcon()
                // 解锁后 control_layout 重新可见，右列位置可能变过，重新对齐左列
                alignLeftControlToRight()
            }

            PlayerLockPolicy.Phase.LOCKED_HIDDEN -> {
                newPlayerUi?.setLocked(true)
                lock_overlay.visibility = View.VISIBLE
                layout_control.visibility = View.GONE
                // 左列在 control_layout 外面，锁定时要单独藏，否则用户摆进去的按钮会浮在遮罩上
                left_control.visibility = View.GONE
                // 调试按钮同理：它挂在左列上方、也在 root 层，不藏会浮在锁定遮罩之上
                btn_debug.visibility = View.GONE
                // 反馈 #139②：以前这里把锁定按钮彻底 GONE，锁定后画面毫无反馈，用户以为卡死。
                // 现在按钮压暗常驻（还要搬到遮罩层上，否则摆在被藏掉的 control_layout 里就点不到）。
                parkLockButton()
                lock_btn.visibility = View.VISIBLE
                // 设计稿 lockView 把锁定态画成常亮（34dp 圆底 + 开锁图标），不再有「点一下才亮」；
                // 旧版播放器保持原来的压暗（防烧屏），两版互不影响。
                lock_btn.alpha = if (newPlayerUi != null) 1f else PlayerLockPolicy.IDLE_ICON_ALPHA
                // 倍速文字现在挂在左侧列里，不随 control_layout 一起隐藏，得单独收掉
                text_speed.visibility = View.GONE
                // 锁定时控制栏整体 GONE 而字幕仍显示，底下没了控制栏占位，字幕要下沉到低位
                setSubtitleBottomMargin(SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP)
                lock_btn.setImageResource(R.drawable.icon_player_lock)
                lock_btn.contentDescription = getString(R.string.desc_player_lock_unlocked)
            }

            PlayerLockPolicy.Phase.LOCKED_ICON_VISIBLE -> {
                newPlayerUi?.setLocked(true)
                lock_overlay.visibility = View.VISIBLE
                layout_control.visibility = View.GONE
                left_control.visibility = View.GONE
                // 调试按钮跟左列一样在 root 层，锁定时单独藏，别让它浮在遮罩上
                btn_debug.visibility = View.GONE
                // 锁定按钮搬到遮罩之上：它可能被摆在被藏起来的 control_layout 里，留原处就点不到
                parkLockButton()
                lock_btn.visibility = View.VISIBLE
                lock_btn.alpha = 1f
                text_speed.visibility = View.GONE
                // 锁定时控制栏整体 GONE 而字幕仍显示，底下没了控制栏占位，字幕要下沉到低位
                setSubtitleBottomMargin(SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP)
                lock_btn.setImageResource(R.drawable.icon_player_lock)
                lock_btn.contentDescription = getString(R.string.desc_player_lock_unlocked)
            }
        }
        // 锁定瞬间可能正好捏到一半：手势层之后收不到事件，把「正在缩放」标志清掉，
        // 免得解锁后的第一串单指拖动被当成上一轮缩放的尾巴。
        if (!PlayerLockPolicy.scaleAllowed(target)) scaleGestureListener?.scaling = false
        if (autoHideMs > 0L) mainHandler?.postDelayed(hideLockIcon, autoHideMs)
        // 锁定/解锁改了 control_layout 的可见性，正是「捏合没反应」的可疑时机，状态变了留一条
        zoomDiagTraceState("lock")
    }

    private fun showLockHintIfNeeded() {
        // 26.11.19 debug 包不弹任何自动提示：锁定说明只弹一次，早退必须放在记账（putBoolean）之前——
        // 否则调试包会把「已提示过」的位置吃掉，换回 release 包就再也不弹了。
        if (BiliTerminal.isAutoPopupSuppressed()) return
        if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_LOCK_HINT_SHOWN, false)) return
        SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LOCK_HINT_SHOWN, true)
        MsgUtil.showMsg(getString(R.string.msg_player_lock_hint))
    }

    /**
     * 锁定期间尝试离开播放页：拦住，并让锁定按钮浮现作为反馈。
     *
     * 反馈 #139②：只把按钮亮起来还不够——用户按了返回没反应，第一反应仍是「卡死了」。
     * 所以压暗态被按出返回时额外弹一条文字提示，明确告诉用户现在是「锁定」、怎么解锁。
     *
     * @return true 表示这次退出已被拦下，调用方必须直接返回。
     */
    private fun interceptLockedExit(): Boolean {
        if (!PlayerLockPolicy.shouldSwallowExit(lockPhase)) return false
        val before = lockPhase
        applyLockPhase(PlayerLockPolicy.phaseAfterExitAttempt(lockPhase), PlayerLockPolicy.EXIT_HINT_MS)
        // 只在「从压暗常驻转成浮现」这一下提示，连按返回键不会刷屏
        if (before == PlayerLockPolicy.Phase.LOCKED_HIDDEN) {
            MsgUtil.showMsg(getString(R.string.msg_player_locked_exit_hint))
        }
        // 新版：顶部胶囊提示此时已经淡出了，按返回被拦下要再提示一遍怎么解锁（1.5 秒后再淡出）。
        newPlayerUi?.showLockHint()
        return true
    }

    // ==================== 精确空降（QQ 反馈 #9） ====================

    /**
     * 接线「跳到指定时间」：点开的是**页内输入卡片**（与「发送弹幕」同一套逻辑），确认后直接 seek。
     *
     * 为什么不再是另开 Activity（26.11.14 改）：以前这里 `startActivityForResult` 打开
     * 一个整页的输入 Activity，播放页被盖住时 Surface 会被销毁，回来必须重新挂载并 seek 才可能出画；
     * 手表上这条恢复路径不一定成功，用户看到的就是「时间输完了、跳过去了，视频流没了」——
     * 和「离开播放器再回来画面消失」的既有毛病叠在一起，这个功能就完全没法用。
     * 卡片留在本页，Surface 不销毁，也就没有恢复问题。
     *
     * 显隐不在这里定：直播没有「时间点」概念，等 onPrepared 拿到 duration 后再按 [isLiveMode] 决定。
     */
    private fun initJumpToTimeButton() {
        jump_time_btn.visibility = if (isLiveMode) View.GONE else View.VISIBLE
        jump_time_btn.setOnClickListener { showJumpTimeCard() }
        findViewById<View>(R.id.jump_time_confirm).setOnClickListener { confirmJumpTime() }
    }

    /**
     * 打开「跳到指定时间」卡片：遮罩 + 卡片，并预填当前播放位置。
     *
     * 预填的意义：手表上从头敲一串时间太费劲，给个「当前位置」当底稿再改更省事
     * （见 [PlayerJumpTimePolicy.prefillText]）。位置取 `video_now` 而不是 `ijkPlayer.currentPosition`
     * ——后者在 seek 落地前仍返回旧值（见 [seekToVideo] 的注释），而 `video_now` 是已对齐的媒体时钟。
     * 0 位置（未 prepare / 直播）不预填，保持空框 + 提示语。
     */
    private fun showJumpTimeCard() {
        // 同一时刻只留一张卡片：与「发送弹幕」互斥，否则两张卡片会叠在屏幕正中
        hideBatteryAudioBanner()
        card_danmaku_send.visibility = View.GONE
        layout_card_bg.visibility = View.VISIBLE
        card_jump_time.visibility = View.VISIBLE
        jump_time_edit.setText(PlayerJumpTimePolicy.prefillText(video_now.toLong()).orEmpty())
        // 光标落在末尾（不整串选中），方便接着往后补位，与旧整页输入页的行为一致
        jump_time_edit.setSelection(jump_time_edit.text.length)
        autohideReset()
    }

    /**
     * 确认「跳到指定时间」。
     *
     * 校验规则与旧的整页输入页路径保持一致：非法输入提示后**卡片留在原地**（方便改错），
     * 合法但越界钳到末尾并明确告知，免得用户输入 99:99 却停在结尾、看起来像没生效。
     */
    private fun confirmJumpTime() {
        // 直播/未 prepare 时 duration<=0，没有「时间点」概念；菜单虽然已隐藏，这里再兜一次时序缝隙
        val durationMs = ijkPlayer?.duration ?: 0L
        if (durationMs <= 0L) {
            hideAllCards()
            return
        }
        val seconds = PlayerJumpTimePolicy.parseToSeconds(jump_time_edit.text.toString())
        if (seconds == null) {
            MsgUtil.showMsg(getString(R.string.msg_player_jump_invalid))
            return
        }
        val targetMs = PlayerJumpTimePolicy.clampMs(seconds * 1000L, durationMs) ?: return
        if (seconds * 1000L > durationMs) MsgUtil.showMsg(getString(R.string.msg_player_jump_out_of_range))
        hideAllCards()
        seekToPosition(targetMs)
        autohideReset()
    }

    /**
     * 卡片遮罩开合时同步新版控制层（反馈 #261「锁定按钮在弹幕输入框的上方」）。
     *
     * 遮罩虽然已被 bringToFront 到 overlay 之上（0787a4e3），但它半透明（经典 #70000000 /
     * M3 #D6000000），底下那排锁定、更多按钮照样透出来，位置正好压在屏幕正中的输入卡片上。
     * 所以卡片打开期间把整层按钮收起，关掉再放回来——判定在 [PlayerCardChromePolicy] 里。
     * 旧界面不涉及：[newPlayerUi] 为 null；那里的控制层在 XML 里声明在 card_bg 之前，本来就在它下面
     * （只有左列 left_control 声明在它之后，靠 initButtonSlots 旧版分支的 bringToFront 才在下面，见 #514）。
     */
    private fun onCardScrimChanged(open: Boolean) {
        val ui = newPlayerUi ?: return
        when (PlayerCardChromePolicy.actionFor(open, PlayerLockPolicy.isLocked(lockPhase))) {
            PlayerCardChromePolicy.Action.HIDE_CONTROLS -> {
                // 播放中直接 setControlsVisible(false) 会被 PlayerNewUiControlPolicy.autoHideAllowed 拒掉，
                // 先置「用户主动收起」意图才收得动（与 clickUI 单击收起同一条路）
                ui.requestManualHide()
                ui.setControlsVisible(false)
            }

            PlayerCardChromePolicy.Action.RESTORE_CONTROLS -> {
                ui.setControlsVisible(true)
                autohideReset()
            }

            PlayerCardChromePolicy.Action.NONE -> Unit
        }
    }

    /**
     * 收起遮罩与所有页内卡片（字幕 / 发弹幕 / 跳转时间 / 分P / 清晰度 / 看点）。
     *
     * 点遮罩、以及任何一张卡片确认之后都走这里，避免以后再加卡片时漏掉一处隐藏（漏了就会
     * 留下半透明的卡片压着画面）。
     */
    private fun hideAllCards() {
        newPlayerUi?.closeTransientPanels()
        layout_card_bg.visibility = View.GONE
        card_subtitle.visibility = View.GONE
        card_danmaku_send.visibility = View.GONE
        card_jump_time.visibility = View.GONE
        card_page_selector.visibility = View.GONE
        card_quality_selector.visibility = View.GONE
        card_viewpoint_selector.visibility = View.GONE
        // 26.11.15：睡眠定时 / 投币 / 收藏共用这张，漏掉它就会留一层半透明卡片压着画面
        if (::action_card.isInitialized) action_card.visibility = View.GONE
    }

    private fun initSpeedButton() {
        text_speed.visibility = if (!isLiveMode && !isAudioOnlyMode) View.VISIBLE else View.GONE
        text_speed.setOnClickListener { layout_speed.visibility = View.VISIBLE }
        // 反馈 #287：长按倍速文字直接输数值；新 UI 那个小字是独立控件，点它也能进。
        text_speed.setOnLongClickListener {
            showSpeedInputDialog()
            true
        }
        text_newspeed.setOnClickListener { showSpeedInputDialog() }
        layout_speed.setOnClickListener { layout_speed.visibility = View.GONE }
        if (!isLiveMode && !speedDefaultApplied) {
            speedDefaultApplied = true
            applyDefaultSpeed()
        }
        if (::button_pool.isInitialized) buttonSlots?.syncMirrors()
    }

    /**
     * G02：接线「±N 秒快退 / 快进」两个文字按钮（兄弟分支 cyq 的 `player_seek_buttons`）。
     *
     * 为什么单独做按钮而不是只靠手势：手表屏幕小，双击左右半边找不准；按住左右半边又是长按倍速。
     * 步长跟设置走（[SettingsKeys.PLAYER_SEEK_STEP_SECONDS]），点击时不弹提示——快进快退的手感
     * 就该是「按了就走」，位置由进度条与时间文字自己更新。
     *
     * 显隐不在这里定：直播没有时间点，由 onPrepared 与「跳到指定时间」一起置 GONE/可见。
     */
    private fun initSeekButtons() {
        val vis = if (isLiveMode) View.GONE else View.VISIBLE
        seek_back_btn.visibility = vis
        seek_forward_btn.visibility = vis
        seek_back_btn.setOnClickListener { seekByStep(-PlayerSeekStepPolicy.load()) }
        seek_forward_btn.setOnClickListener { seekByStep(PlayerSeekStepPolicy.load()) }
        refreshSeekButtons()
    }

    // ==================== 动作类按钮：睡眠定时 / 点赞 / 投币 / 收藏 / 下载 / 上一个 / 下一个 ====================

    /**
     * 接线 7 个动作类按钮（26.11.15）。
     *
     * 显隐不在这里定：它们是「点了才有用」的按钮，摆进槽位就该看得见。能不能用由点击时判断——
     * 直播、本地文件、未登录会直接给一句提示。这样不会出现「设置页摆了按钮、播放页却一片空白」，
     * 也不会让 slot 渲染逻辑再多一套隐藏规则。
     */
    private fun initActionButtons() {
        btn_sleep_timer.visibility = View.VISIBLE
        btn_like.visibility = View.VISIBLE
        btn_coin.visibility = View.VISIBLE
        btn_favorite.visibility = View.VISIBLE
        btn_download.visibility = View.VISIBLE
        btn_prev_video.visibility = View.VISIBLE
        btn_next_video.visibility = View.VISIBLE
        btn_zoom.visibility = View.VISIBLE
        btn_sleep_timer.setOnClickListener { showSleepTimerCard() }
        btn_like.setOnClickListener { toggleLike() }
        btn_coin.setOnClickListener { showCoinCard() }
        btn_favorite.setOnClickListener { showFavoriteCard() }
        btn_download.setOnClickListener { startDownloadCurrentVideo() }
        btn_prev_video.setOnClickListener { playPreviousVideo() }
        btn_next_video.setOnClickListener { playNextVideo() }
        btn_zoom.setOnClickListener { toggleVideoZoom() }

        // 听视频 / 视频信息 / 分P / 自动连播在 initUI 阶段就能判定可用性，避免加载期间一直隐藏
        if (!isLiveMode && !isLocalAudioFile) {
            updateAudioOnlyButton()
            btn_audio_only.setOnClickListener { toggleAudioOnlyMode() }
            btn_audio_only.visibility = View.VISIBLE
        } else {
            btn_audio_only.visibility = View.GONE
        }
        if (isOnlineVideo && !isLiveMode && aid > 0) {
            btn_video_info.visibility = View.VISIBLE
            btn_video_info.setOnClickListener {
                val intent = Intent(this, VideoInfoActivity::class.java)
                intent.putExtra("aid", aid)
                startActivity(intent)
            }
        } else {
            btn_video_info.visibility = View.GONE
        }
        refreshPageNavButtons()

        refreshSleepTimerIcon()
        refreshLikeIcon()
        refreshZoomIcon()
        if (::button_pool.isInitialized) buttonSlots?.syncMirrors()
    }

    /** 点赞 / 投币 / 收藏 / 下载只对在线视频有意义：直播没有稿件，本地文件没有 aid。 */
    private fun canUseVideoActions(): Boolean {
        if (!isOnlineVideo || isLiveMode || aid <= 0) {
            MsgUtil.showMsg(getString(R.string.player_action_unavailable))
            return false
        }
        return true
    }

    /** 这些动作都要 Cookie；未登录时接口只会返回空结果，先说清楚原因。 */
    private fun ensureLoggedIn(): Boolean {
        if (SharedPreferencesUtil.getLong("mid", 0) != 0L) return true
        MsgUtil.showMsg(getString(R.string.player_action_need_login))
        return false
    }

    /**
     * 动作类按钮共用的页内卡片。
     *
     * 睡眠定时 / 投币 / 收藏都只有「标题 + 若干整行按钮」，给它们各写一张 XML 卡片会让
     * `activity_player.xml` 再涨两百行，而三者永远不同时出现，所以共用一个壳子，
     * 行内容在代码里填（收藏夹有几个、定时给几档，都是运行时才知道的）。
     */
    private fun showActionCard(title: CharSequence) {
        // 先全关：同一时刻只留一张卡片，否则两张会叠在屏幕正中
        hideBatteryAudioBanner()
        hideAllCards()
        action_card_title.text = title
        action_card_options.removeAllViews()
        layout_card_bg.visibility = View.VISIBLE
        action_card.visibility = View.VISIBLE
        autohideReset()
    }

    /** 往当前动作卡片里加一整行按钮，样式跟「跳到指定时间」的确认键一致。 */
    private fun addActionRow(text: CharSequence, enabled: Boolean = true, onClick: () -> Unit) {
        val row = Button(this)
        row.text = text
        row.textSize = 13f
        row.isAllCaps = false
        row.gravity = Gravity.CENTER
        row.isEnabled = enabled
        row.alpha = if (enabled) 1f else 0.6f
        // 按压态底色跟界面风格走：M3 取 player_m3_action_background，经典取 background_card_borderless
        val actionBackground = ThemeAttrs.drawableRes(this, R.attr.playerActionBackground)
        if (actionBackground != 0) row.setBackgroundResource(actionBackground)
        row.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            resources.getDimensionPixelSize(R.dimen.touch_min)
        )
        if (enabled) row.setOnClickListener { onClick() }
        action_card_options.addView(row)
    }

    // ---------- 睡眠定时 ----------

    /**
     * 睡眠定时卡片。
     *
     * 为什么要这个按钮：手表场景基本是躺着戴耳机听，听完一集就睡着，没人会再抬手点暂停——
     * 让它自己停，比什么播放增强都实用。档位取整刻钟，够细又不用滑条。
     */
    private fun showSleepTimerCard() {
        showActionCard(getString(R.string.player_action_card_sleep_timer))
        for (minutes in intArrayOf(15, 30, 60, 90)) {
            addActionRow(getString(R.string.player_sleep_timer_minutes, minutes)) {
                startSleepTimer(minutes)
                hideAllCards()
            }
        }
        if (sleepTimerMinutes > 0) {
            addActionRow(getString(R.string.player_sleep_timer_off)) {
                cancelSleepTimer()
                MsgUtil.showMsg(getString(R.string.player_sleep_timer_cancelled))
                hideAllCards()
            }
        }
    }

    private fun startSleepTimer(minutes: Int) {
        cancelSleepTimer()
        sleepTimerMinutes = minutes
        val task = Runnable {
            sleepTimerRunnable = null
            sleepTimerMinutes = 0
            refreshSleepTimerIcon()
            if (isPlaying) {
                playerPause()
                updateMediaSessionPlaybackState()
            }
            MsgUtil.showMsg(getString(R.string.player_sleep_timer_fired))
            // 到点后的去向与上游一致：听视频只暂停、播放队列留着（睡着后再点开继续还在原处）；
            // 看视频则直接离开播放页——否则人已经睡了，屏幕还停在播放器上耗电。
            // finish() 内部会先 pause 再上报进度，锁定期间被拦下时也已经停声。
            if (!isAudioOnlyMode) finish()
        }
        sleepTimerRunnable = task
        mainHandler?.postDelayed(task, minutes * 60_000L)
        refreshSleepTimerIcon()
        MsgUtil.showMsg(getString(R.string.player_sleep_timer_set, minutes))
    }

    private fun cancelSleepTimer() {
        sleepTimerRunnable?.let { mainHandler?.removeCallbacks(it) }
        sleepTimerRunnable = null
        sleepTimerMinutes = 0
        refreshSleepTimerIcon()
    }

    /** 定时生效时换成「走时」图标，一眼能看出它还开着。影子靠 400ms 的镜像同步跟着换。 */
    private fun refreshSleepTimerIcon() {
        if (!::btn_sleep_timer.isInitialized) return
        btn_sleep_timer.setImageResource(
            if (sleepTimerMinutes > 0) R.drawable.icon_player_clock_fading else R.drawable.icon_time
        )
    }

    // ---------- 点赞 ----------

    /**
     * 点赞：一键切换。
     *
     * 状态口径：第一次点先查 `archive/relation`（[liked] 还是 `null` 的时候），之后按本地值翻转，
     * 这样「点一下就变」的手感不用等网络，且不会出现「连点两下把赞点掉又点回来还显示已赞」。
     */
    private fun toggleLike() {
        if (!canUseVideoActions() || !ensureLoggedIn()) return
        val targetAid = aid
        CenterThreadPool.run {
            val code: Int = try {
                val current = liked ?: queryLiked().also { liked = it }
                LikeCoinFavApi.like(targetAid, if (current) 0 else 1)
            } catch (e: Exception) {
                MsgUtil.err(UiText.of("点赞"), e)
                -1
            }
            if (code == 0) liked = liked != true
            val ok = code == 0
            val nowLiked = liked == true
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                refreshLikeIcon()
                MsgUtil.showMsg(
                    getString(
                        when {
                            !ok -> R.string.player_action_failed
                            nowLiked -> R.string.player_like_done
                            else -> R.string.player_like_cancelled
                        }
                    )
                )
            }
        }
    }

    /** 查「当前账号是否已点赞」。`getVideoStats` 要求 VideoInfo 带 stats 对象，这里现造一个壳。 */
    private fun queryLiked(): Boolean {
        val probe = VideoInfo()
        probe.aid = aid
        probe.stats = Stats()
        val result = LikeCoinFavApi.getVideoStats(probe)
        if (result.code != 0) return false
        return probe.stats.liked
    }

    private fun refreshLikeIcon() {
        if (!::btn_like.isInitialized) return
        btn_like.setImageResource(if (liked == true) R.drawable.icon_like_1 else R.drawable.icon_like_0)
    }

    // ---------- 投币 ----------

    private fun showCoinCard() {
        if (!canUseVideoActions() || !ensureLoggedIn()) return
        showActionCard(getString(R.string.player_action_card_coin))
        addActionRow(getString(R.string.player_coin_one)) {
            hideAllCards()
            sendCoin(1)
        }
        addActionRow(getString(R.string.player_coin_two)) {
            hideAllCards()
            sendCoin(2)
        }
    }

    private fun sendCoin(multiply: Int) {
        val targetAid = aid
        CenterThreadPool.run {
            val code: Int = try {
                LikeCoinFavApi.coin(targetAid, multiply)
            } catch (e: Exception) {
                MsgUtil.err(UiText.of("投币"), e)
                -1
            }
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                MsgUtil.showMsg(
                    getString(if (code == 0) R.string.player_coin_done else R.string.player_action_failed)
                )
            }
        }
    }

    // ---------- 收藏 ----------

    /**
     * 收藏卡片：列出「我的收藏夹」并标出这个视频已经在哪些夹子里。
     *
     * 用的是 `x/v3/fav/folder/created/list-all?rid=` 一次拉全（[FavoriteApi.getFavoriteState]），
     * 不先取用户信息再拼地址——手表上一次请求就能出结果，少一轮等待。
     */
    private fun showFavoriteCard() {
        if (!canUseVideoActions() || !ensureLoggedIn()) return
        showActionCard(getString(R.string.player_action_card_favorite))
        addActionRow(getString(R.string.player_favorite_loading), enabled = false) {}
        val targetAid = aid
        CenterThreadPool.run {
            val names = ArrayList<String>()
            val fids = ArrayList<Long>()
            val mediaIds = ArrayList<Long>()
            val states = ArrayList<Boolean>()
            val counts = ArrayList<Int>()
            val maxCounts = ArrayList<Int>()
            val ok: Boolean = try {
                FavoriteApi.getFavoriteState(targetAid, names, fids, mediaIds, states, counts, maxCounts)
                true
            } catch (e: Exception) {
                MsgUtil.err(UiText.of("收藏夹"), e)
                false
            }
            runOnUiThread {
                // 读列表期间用户可能已经把卡片关掉/换成别的卡片，别把迟到结果塞进去
                if (destroyed || !::action_card.isInitialized || action_card.visibility != View.VISIBLE) return@runOnUiThread
                action_card_options.removeAllViews()
                if (!ok || names.isEmpty()) {
                    addActionRow(getString(R.string.player_favorite_empty), enabled = false) {}
                    return@runOnUiThread
                }
                names.forEachIndexed { index, name ->
                    val collected = states.getOrElse(index) { false }
                    val mediaId = mediaIds.getOrElse(index) { 0L }
                    addActionRow(
                        if (collected) getString(R.string.player_favorite_in_folder, name) else name
                    ) {
                        hideAllCards()
                        toggleFavorite(targetAid, mediaId, collected)
                    }
                }
            }
        }
    }

    private fun toggleFavorite(targetAid: Long, mediaId: Long, collected: Boolean) {
        CenterThreadPool.run {
            val code: Int = try {
                if (collected) FavoriteApi.deleteFavorite(targetAid, mediaId)
                else FavoriteApi.addFavorite(targetAid, mediaId)
            } catch (e: Exception) {
                MsgUtil.err(UiText.of("收藏"), e)
                -1
            }
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                MsgUtil.showMsg(
                    getString(
                        when {
                            code != 0 -> R.string.player_action_failed
                            collected -> R.string.player_favorite_cancelled
                            else -> R.string.player_favorite_done
                        }
                    )
                )
            }
        }
    }

    // ---------- 下载 ----------

    /**
     * 下载当前这一集：走 [DownloadService] 的后台下载队列，和详情页「下载」按钮完全同一条链路。
     *
     * 为什么不用 [DownloadActivity] 那条老的前台链路：它要我们先把 `video_url` / `danmaku_url` 摘到手，
     * 而这两个地址是带时效签名的 —— 用户可能压根没等到起播就点了，或者地址已经过期；
     * 后台队列则是自己按 aid/cid 取流、失败能续传、还能在通知栏看到进度，手表上更合适。
     *
     * 封面是唯一拿不到的东西：`PlayerApi.jumpToPlayer` 不往播放页塞 `cover`，所以先看 Intent，
     * 没有就按 aid 补查一次（与 [resolveBvid] 同一口径，只查一次、不落缓存 —— 封面只有下载时用得上）。
     */
    private fun startDownloadCurrentVideo() {
        if (!canUseVideoActions()) return
        val targetAid = aid
        val targetCid = cid
        val parentTitle = playerTitleRaw.ifBlank { "av$targetAid" }
        val multiPage = hasMultiplePages()
        val names = pagenames
        val pageIndex = currentPageIndex
        val childTitle = if (multiPage && names != null && pageIndex in names.indices) names[pageIndex] else ""
        // 按当前清晰度入队；没定过清晰度就用设置里的起播默认值，别拿 0 去请求（0 等于「最低」）
        val qn = if (currentQuality > 0) currentQuality else startupDefaultQn()
        val cachedCover = intent?.getStringExtra("cover").orEmpty()
        CenterThreadPool.run {
            val cover = cachedCover.ifEmpty {
                try {
                    VideoInfoApi.getVideoInfo(targetAid)?.cover.orEmpty()
                } catch (e: Exception) {
                    Logu.w("Download", "查封面失败: " + e.message)
                    ""
                }
            }
            if (cover.isEmpty()) {
                runOnUiThread {
                    if (!destroyed) MsgUtil.showMsg(getString(R.string.player_download_need_cover))
                }
                return@run
            }
            if (childTitle.isNotEmpty()) {
                // 分P/合集：带上父标题，落盘结构与详情页下载的多P目录一致
                // 播放页逐集下载也要记页序（与 PlayerApi 的多P入口同口径），否则这条链路下的合集
                // 没有 .page_order.json，缓存页只能按文件系统顺序排 —— 用户看到的就是「合集不按分P排序」
                if (multiPage && names != null) PageOrderStore.remember(parentTitle, names)
                DownloadService.startDownload(parentTitle, childTitle, targetAid, targetCid, cover, qn, "video", "")
            } else {
                DownloadService.startDownload(parentTitle, targetAid, targetCid, cover, qn, "video", "")
            }
        }
    }

    // ---------- 上一个 / 下一个 ----------

    /**
     * 上一个 / 下一个：与耳机线控完全同一条路径（顺序见媒体会话的 onSkipToNext/onSkipToPrevious）。
     *
     * 为什么要有按钮：手表上滑动手势容易误触，耳机线控又常被外套挡住；
     * 把「切集」固定成一个格子，追番/听播单时就不用去找系统播放器控件了。
     */
    private fun playNextVideo() {
        if (playNextFromQueue()) return
        val names = pagenames
        if (names != null && hasMultiplePages() && currentPageIndex < names.size - 1) {
            switchToPage(currentPageIndex + 1)
            return
        }
        MsgUtil.showMsg(getString(R.string.player_switch_no_next))
    }

    private fun playPreviousVideo() {
        if (playPreviousFromQueue()) return
        if (hasMultiplePages() && currentPageIndex > 0) {
            switchToPage(currentPageIndex - 1)
            return
        }
        MsgUtil.showMsg(getString(R.string.player_switch_no_prev))
    }

    /** 按设置刷新两个按钮上的文字与无障碍描述（设置页改完步长回来要重算）。 */
    private fun refreshSeekButtons() {
        if (!::seek_back_btn.isInitialized || !::seek_forward_btn.isInitialized) return
        val step = PlayerSeekStepPolicy.load()
        seek_back_btn.text = PlayerSeekStepPolicy.label(getString(R.string.player_port_seek_label_back), step)
        seek_forward_btn.text = PlayerSeekStepPolicy.label(getString(R.string.player_port_seek_label_forward), step)
        seek_back_btn.contentDescription =
            getString(R.string.setting_player_btn_seek_back) + " " + step + "s"
        seek_forward_btn.contentDescription =
            getString(R.string.setting_player_btn_seek_forward) + " " + step + "s"
    }

    /**
     * 相对当前位置跳 [deltaSeconds] 秒（负数=快退），自动夹进 `[0, duration]`。
     *
     * 时长未知（直播 / 未 prepare）直接不动：夹到 0 或末尾会看起来像「点了没反应」或「莫名跳走」。
     */
    private fun seekByStep(deltaSeconds: Int) {
        val durationMs = ijkPlayer?.duration ?: 0L
        val target = PlayerJumpTimePolicy.clampMs(
            PlayerSeekStepPolicy.offsetMs(video_now.toLong(), deltaSeconds),
            durationMs
        ) ?: return
        if (target == video_now.toLong()) return
        seekToPosition(target, true)
        Logu.d("±N秒", (if (deltaSeconds < 0) "快退 " else "快进 ") + deltaSeconds + "s → " + target + "ms")
    }

    /**
     * 创建播放器实例；原生库不可用时提示用户并结束页面，返回 null。
     *
     * 为什么集中在这里而不是各调用点各写一遍 try/catch：
     * 1. `IjkMediaPlayer.loadLibrariesOnce` 抛的是 `UnsatisfiedLinkError`（继承自 `Error`，
     *    不是 `Exception`），本文件里既有的 `catch (e: Exception)` 一律兜不住；
     * 2. `IjkMediaPlayer()` 构造内部会**再加载一次**同样的库（`mIsLibLoaded` 在失败时仍为
     *    false），所以只包住 `loadLibrariesOnce` 不够，构造本身也必须兜住；
     * 3. [IjkNativeLibs] 会把"本进程已失败"锁死，避免用户每开一个页面就重试一遍、刷一遍日志。
     *
     * 注意：失败时**不抛异常**，所以调用方必须判空。
     */
    private fun createIjkPlayerOrBail(): IjkMediaPlayer? {
        firstFrameSeen = false
        firstFrameStartPosition = null
        if (!IjkNativeLibs.ensureLoaded(this)) {
            bailOnNativeFailure()
            return null
        }
        return try {
            IjkMediaPlayer()
        } catch (t: Throwable) {
            // 库加载成功、但构造内部（initNativeOnce 等）仍抛 Throwable：按"不可用"处理
            IjkNativeLibs.reportCreateFailure(this, t)
            bailOnNativeFailure()
            null
        }
    }

    /**
     * 原生库不可用时的统一降级：提示 + 尽量把视频交给外部播放器 + 退出播放页。
     *
     * 内部内核（ijk）是本项目唯一的播放内核，装到「只带 32 位播放器组件」的包里必然失败
     * （判据见 [PlayerCompatPolicy.shouldUsePlatformMediaPlayer]）。这时比「只报错就退出」更好的
     * 做法是把已经取到的直链交给用户自己选好的外部播放器（MTV / 凉腕），视频至少还能看；
     * 没选外部播放器（用的是内置、或在选择页）才退回纯退出。
     *
     * 诊断信息（ABI、库目录、每个 .so 的存在/可读/大小）已由 [IjkNativeLibs] 写日志并按需上报。
     *
     * 提示用 Toast 而不是 `MsgUtil.showMsgLong`：SnackEvent 走 EventBus sticky，而本页在
     * onCreate 里就 finish() 了（本页的 onEvent 见 `isFinishing` 直接 return、不消费事件），
     * 能不能弹出来取决于"上一个页面返回时还读不读得到这条 sticky"，不可靠；
     * Toast 与 Activity 生命周期无关，是这条"立刻退出"路径上唯一保证用户能看见的通道。
     */
    private fun bailOnNativeFailure() {
        Logu.e("PlayerActivity", "原生播放库不可用，无法创建播放器，退出播放页")
        val failure = IjkNativeLibs.failureText(this)
        // 外部播放器只在用户确实选了外部播放器时才有出口：内置内核失败还按"内置"去跳会原地打转。
        // 直链还没取到就没有可交出去的东西，直接走纯退出。
        val external = if (video_url.isNullOrEmpty()) null
        else runCatching { PlayerApi.buildExternalPlayerIntent(buildFallbackPlayerData()) }.getOrNull()
        if (external != null) {
            MsgUtil.toastLong(failure + "\n" + getString(R.string.msg_player_native_failed_external))
            startActivity(external)
            finish()
            return
        }
        MsgUtil.toastLong(failure)
        finish()
    }

    /**
     * 失败降级用的最小 PlayerData：外部播放器只认直链、标题、进度这几项。
     *
     * 播放页没有留着原始的 PlayerData（各入口都是取完字段就丢），这里按字段重建一份，
     * 只为把已取到的流交给外部播放器，不代表完整播放上下文。
     */
    private fun buildFallbackPlayerData(): PlayerData {
        val data = PlayerData()
        data.aid = aid
        data.cid = cid
        data.title = playerTitleRaw
        data.mid = mid
        data.uploaderMid = uploaderMid
        data.qn = currentQuality
        data.videoUrl = video_url
        data.danmakuUrl = danmaku_url
        data.progress = video_now
        return data
    }

    private fun setDisplay() {
        // 反馈 #511：这一轮「重新起播」从这里开始计时——等 surface 与 prepareAsync() 都在它后面，
        // 超时仍没有结果就弹错误引导，不再无限转圈。
        armVodPrepareWatchdog()

        Logu.v("创建播放器")
        Logu.v("url", video_url)

        runOnUiThread { loading_text0.text = UiText.of("初始化播放") }

        if (isAudioOnlyMode) {
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "vn", 1)
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_frame", 48)
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter", 48)
        } else {
            // 硬解默认值：用户显式设过 player_codec 就听用户的，没设过就是硬解。
            // 26.11.07 曾按设备档位默认软解，真机实测低端机软解 720P 只有 14~17fps，是那一版
            // 「有些设备放视频卡顿」的根因（详见 hardwareDecodeEnabled 的注释）。
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec",
                if (hardwareDecodeEnabled()) 1 else 0)
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter", 48)
            // 26.12.17：ijkplayer 的 `max-fps` 选项默认 31（ff_ffplay_options.h），软解时只要视频帧率
            // 超过它就置 is_video_high_fps，并强制 avctx->skip_frame=AVDISCARD_NONREF（连
            // skip_idct / skip_loop_filter 一起拉到 ALL）——60 帧流丢掉全部非参考帧，实际只剩
            // 约 30 帧，这就是「1080P60 档位解不了 60 帧」的根因（软解路，华为默认软解必中）。
            // 设 -1 关闭这道按帧率的强制丢帧；正常播放的同步丢帧仍由 framedrop 控制。
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "max-fps", -1L)
            // 26.12.17：DASH 长视频首帧慢（真机 4K AVC 报首帧 5.58s：解码已 71~74fps、视频缓存 4.7s、
            // 音频缓存 3.9s，但输出 fps 一直是 0）。根因是音频输出一起播就先跑了，音频主时钟超前
            // 视频时钟，video_thread 的 framedrop 提前丢帧 + video_refresh 迟到丢帧一路追时钟，
            // 直到视频时间戳追上音频才出首帧。RBC 原生库（ff_ffplay.c 的 video_preroll_frames 门控，
            // 默认 0=关）会在起播时先暂停音频输出，等画面队列攒够帧、音频解码队列也垫起来，
            // 再出首帧并释放音频，从而不让音频时钟领先。这里只在自动走 DASH 的在线点播上打开，
            // 合流 MP4 / 直播 / 短视频维持原行为。
            if (isOnlineVideo && !isLiveMode && autoDashWanted() && !isPgcPlayback()) {
                ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "video-preroll-frames", 4L)
            }
        }

        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles",
            if (SharedPreferencesUtil.getBoolean("player_audio", false)) 1 else 0)
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1)
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1)
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 4)
        // 起播时机由本类自己控：onPrepared 里 `if (isPlaying) ijkPlayer!!.start()`，续播走 playerResume()。
        // 开着自动起播（1）时 prepare 一完成原生层就开播，会绕过「未连耳机外放提醒」（反馈 #501）的拦截——
        // 弹窗还挂着、视频已经在放了。短视频 / IjkPlayerBridge / VideoPlayerCore 本来就设 0。
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 0)
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 100)
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1)
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_clear", 1)
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "fflags", "flush_packets")
        ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1)

        if (!isLiveMode) {
            // 不精确 seek（默认 0）会落到目标前最近的关键帧：切后台回来重挂 surface、
            // 用户拖进度条都会"往回跳一个 GOP"，表现为位置出错。VideoPlayerCore 也开了它
            // （player/VideoPlayerCore.kt:133）。直播不做 seek，故只在非直播下开。
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 1)
        }

        if (isOnlineVideo) {
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 1)
            ijkPlayer!!.setOption(
                IjkMediaPlayer.OPT_CATEGORY_PLAYER,
                "max-buffer-size",
                PlayerBufferPolicy.maxBufferBytesLongVideo(
                    PowerSaveManager.isEnabled(),
                    PerformanceManager.isLowPerfDevice(),
                    PerformanceManager.isEffectiveHighPerf()
                )
            )
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "user_agent", NetWorkUtil.USER_AGENT_WEB)
            // 弱网韧性（详见 docs/superpowers/specs/2026-10-11-player-network-resilience.md 的 P0-1）：
            // 1) rw_timeout：默认 0 = "读可以永久阻塞"，而且卡住时 IJK 不会回调 onError，
            //    界面上只会一直转圈 —— 这是弱网下直播/长视频"卡死不动"的直接原因；
            // 2) reconnect 只在"某次 read 返回负值"时才生效，而 chunked 直播（is_streamed=1）
            //    在 ffmpeg http.c 里还有一道 `!reconnect_streamed` 就 break 的判定，两者都要开；
            // 3) reconnect_delay_max 单位是秒（默认 120）。
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "rw_timeout", 10_000_000L)
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "addrinfo_timeout", 5_000_000L)
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_streamed", 1L)
            ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_delay_max", 5L)
            // 4) reconnect_at_eof：直播流被服务端"正常收尾"（chunked 响应干净 EOF）时，
            //    ffmpeg 会当成播完了，reconnect/reconnect_streamed 都不会触发。只有直播加这一项
            //    （spec 的 P0-1 明确要求，见 docs/superpowers/specs/2026-10-11-player-network-resilience.md
            //    §1 第 3 条、§4 P0-1）；点播的 EOF 就是真的播完，加了会无限重连，故只放在直播分支。
            if (isLiveMode) {
                ijkPlayer!!.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_at_eof", 1L)
            }
            Logu.v("设置ua")
        }

        Logu.v("准备设置显示")
        // 纯音频模式下禁止视频解码且不渲染画面（切后台/熄屏时也没有可用 Surface），
        // 跳过 surfaceBinder 直接开播，否则切后台自动转纯音频会永久卡在等 Surface。
        if (isAudioOnlyMode) {
            surfaceBinder?.cancelAwait()
            runOnUiThread {
                if (!destroyed && !isFinishing) startPrepare(video_url)
            }
        } else {
            // 事件驱动：surface 已就绪则同步立即挂载并 prepare，未就绪则等 surface 回调。
            // 不再轮询、不再新建 Timer 线程，也不再有最长 200ms 的首帧等待。
            surfaceBinder?.await()
        }
    }

    /** 把 IjkMediaPlayer 挂到当前 surface 上（SurfaceView 与 TextureView 两种模式）。 */
    private fun attachSurface(target: SurfaceTarget) {
        val player = ijkPlayer ?: return
        when (target) {
            is SurfaceTarget.Holder -> {
                Logu.v("surface", "挂载 SurfaceHolder")
                player.setDisplay(target.holder)
            }
            is SurfaceTarget.Texture -> {
                Logu.v("surfacetexture", "挂载 Surface")
                player.setSurface(target.surface)
            }
        }
    }

    /** surface 消失时解绑，避免 IJK 继续往已销毁的 surface 上画。 */
    private fun detachSurface() {
        val player = ijkPlayer ?: return
        if (textureView != null) player.setSurface(null) else player.setDisplay(null)
    }

    /**
     * 「先跳播放页、再解析备用片源」：把解析交给私有侧，解析好了才真正开始播放。
     *
     * 页面此时已经完整初始化（播放器实例、UI、弹幕线程都在），所以用户看到的是本页的
     * 载入中界面，而不是像以前那样先弹一个看不见的透明中转页、失败后连提示都没有。
     *
     * 失败时的 Toast 与「手动选源页」由私有侧负责（它才知道片名/别名），本页只收尾退出。
     */
    private fun beginPendingThirdPartyResolve() {
        if (destroyed) return
        runOnUiThread {
            loading_text0.text = getString(R.string.uitext_playeractivity_third_party_resolving)
            loading_text1.text = "(≧∇≦)"
        }
        val callback = object : OptionalFeatures.ThirdPartyResolveCallback {
            override fun onResolved(url: String, referer: String?) {
                runOnUiThread {
                    if (destroyed || isFinishing) return@runOnUiThread
                    if (url.isBlank()) {
                        finish()
                        return@runOnUiThread
                    }
                    waitingThirdPartySource = false
                    if (!referer.isNullOrBlank()) {
                        // 解析结果自带 Referer 时随 Intent 一起带上，MPPrepare 会按
                        // 「内容来源是否为 B 站」决定要不要再补 B 站 Referer/Cookie
                        intent.putExtra("third_party_referer", referer)
                    }
                    video_url = url
                    isOnlineVideo = true
                    Logu.d("备用片源", url)
                    setDisplay()
                }
            }

            override fun onFailed() {
                runOnUiThread {
                    if (destroyed || isFinishing) return@runOnUiThread
                    waitingThirdPartySource = false
                    finish()
                }
            }
        }
        val taken = OptionalFeatures.requestThirdPartyResolve(this, intent, callback)
        if (!taken) {
            // 公开构建（没有私有侧）本该拦在上游入口，走到这里说明 Intent 是脏的
            runOnUiThread {
                if (!destroyed && !isFinishing) {
                    MsgUtil.showMsgLong(getString(R.string.msg_third_party_no_source))
                    finish()
                }
            }
        }
    }

    /**
     * 私有侧更新「备用片源解析到哪一步了」的提示（26.11.06）。
     *
     * <p>以前这段进度显示在独立的等待页里；现在就在本页载入界面上跑，用户看到的是播放器自己的
     * 载入动画 + 一行状态文案，不再中途跳页。文案由 [OptionalFeatures.updateThirdPartyResolveHint]
     * 推过来，为空时显示默认的「解析中」。
     */
    override fun showResolveHint(text: CharSequence?) {
        updateResolveHint(text)
    }

    private fun updateResolveHint(text: CharSequence?) {
        if (destroyed) return
        runOnUiThread {
            if (destroyed || isFinishing) return@runOnUiThread
            loading_info.visibility = View.VISIBLE
            anim_loading?.start()
            loading_text0.text = text?.takeIf { it.isNotBlank() }
                ?: getString(R.string.uitext_playeractivity_third_party_resolving)
        }
    }

    /**
     * 这条地址该带哪些请求头。播放器加载与「换线前的探测」必须用同一份：探测要是少了 Referer/Cookie，
     * 拿到的 403 未必是线路真死，换线就会把好线路当成坏的（反馈 #381）。
     */
    private fun headersFor(url: String): HashMap<String, String> {
        // Referer 与 Cookie 分开判（26.11.04）：B 站 playurl 高峰会返回 mcdn/PCDN 直链
        // （*.edge.mountaintoys.cn 等），这些 host 不在 isBilibiliHost 白名单里，但防盗链
        // 仍然要 Referer，缺了直接 403 → IJK 报 -10000。Cookie 是凭证，继续按白名单门控。
        // 判据与理由见 player/PlayerRequestPolicy。
        val bilibiliHost = isBilibiliHost(url)
        return PlayerRequestPolicy.buildHeaders(
            thirdParty = PlayerRequestPolicy.isThirdPartySource(isLiveMode, aid, cid, bilibiliHost),
            bilibiliHost = bilibiliHost,
            // Cookie 只发给 https：NSC 允许 bilibili 系域走明文，只按 host 门控会在明文直链上泄露凭证。
            secure = url.startsWith("https://", ignoreCase = true),
            cookies = SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""),
            thirdPartyReferer = intent.getStringExtra("third_party_referer"),
            thirdPartyUserAgent = intent.getStringExtra("third_party_user_agent")
        )
    }

    private fun MPPrepare(nowurl: String) {
        // 新建加载前中止上一次暂停重绘与残留缓冲计数，避免超时回调或进度判定误伤新实例
        cancelPausedSurfaceRepaint(restoreVolume = false)
        cancelLivePrepareWatchdog()
        cancelVodResumeWatchdog()
        isBuffering = false
        bufferingAdvanceTicks = 0
        // 重载期间不能让上一轮的外部音频继续出声；onPrepared 会按新媒体轨道重新选择。
        releaseAudioTrack()
        ijkPlayer!!.setOnPreparedListener(this)
        // 任何一次新的载入（切P / 切清晰度 / 出错重试）都要清掉上一次的错误态，
        // 否则重试后 controlVideo() 仍会认为处于错误态而再次走重新载入分支。
        playerError = false

        if (isLiveMode) {
            runOnUiThread { loading_text0.text = UiText.of("载入直播中") }
            danmuSocketConnect()
        } else
            runOnUiThread { loading_text0.text = UiText.of("载入视频中") }
        try {
            if (isOnlineVideo) {
        val pair = debugPair?.takeIf { dashVod() && it.av == aid && it.page == cid && it.original == nowurl }
                val mp = ijkPlayer!!
                if (pair != null) {
                    try {
                        pairPlayer = mp
                        if (pair.servedQn > 0 && pair.servedQn != currentQuality) currentQuality = pair.servedQn
                        dashProxy?.close()
                        dashProxy = null
                        val preload = dashPreload?.takeIf {
                            it.aid == aid && it.cid == cid && it.videos.firstOrNull() == pair.videos.firstOrNull()
                        }
                        val proxy = DashPlaybackProxy(pair.videos, pair.audios, pair.durationMs,
                            SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""), preload)
                        if (preload != null) dashPreload = null
                        dashProxy = proxy
                        Logu.w("播放", "DASH>回环代理 ${pair.label} 时长=${pair.durationMs}ms 候选 V${pair.videos.size} A${pair.audios.size}")
                        mp.setDataSource(proxy.url())
                    } catch (e: Exception) {
                        Logu.w("播放", "DASH>代理失败 ${e.javaClass.simpleName}: ${e.message}")
                        dashProxy?.close()
                        dashProxy = null
                        pairPlayer = null
                        if (!isAudioOnlyMode) debugPair = null
                        streamInfo = "DASH 代理失败，已切回合流"
                        mp.setDataSource(nowurl, headersFor(nowurl))
                    }
                } else {
                    pairPlayer = null
                    if (!isAudioOnlyMode) debugPair = null
                    mp.setDataSource(nowurl, headersFor(nowurl))
                }
            } else
                ijkPlayer!!.setDataSource(nowurl)
        } catch (e: IOException) {
            e.printStackTrace()
        }

        ijkPlayer!!.setOnCompletionListener { completedPlayer ->
            if (destroyed || completedPlayer !== ijkPlayer) return@setOnCompletionListener
            if (pausedSurfaceRepainting) {
                finishPausedSurfaceRepaint(pausedSurfaceRepaintGeneration, pausePlayer = true)
                return@setOnCompletionListener
            }
            finishWatching = true
            // 看完立刻上报 -1（"已看完"）：退出路径补报的是当前位置，服务端只会记成
            // "看到最后几秒"，续播就停在本集末尾而不是接着看下一集。番剧（epid）才有这个语义
            if (epid != 0L) {
                reportProgressNow(true, "看完上报")
                // 本地也记成"已看完"：服务端写失败（风控/离线）时下一集仍能从头开始
                BangumiProgressStore.markCompleted(epid)
            }
            // 多P 投稿看完：本地按 aid:cid 记成"已看完"，下次进来从头播（反馈 #517 第三层）
            if (isMultiPageSubmission()) MultiPageProgressStore.markCompleted(aid, cid, video_all.toLong())
            // 本地视频没有服务端，直接落盘"看完"：下次进来从头播（loop/自动连播不受影响，
            // 重新播起来后周期落盘会再把真实位置写回去）
            if (!isOnlineVideo) saveLocalProgressNow("看完清零")

            if (interactionData != null && interactionData!!.edges != null &&
                interactionData!!.edges!!.questions != null && !questionShown) {
                checkEndInteractionQuestions()
                if (questionShown) {
                    isPlaying = false
                    isBuffering = false
                    syncKeepScreenOn()
                    pauseOnlineTimer()
                    releaseAudioTrack()
                    if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
                    btn_control.setImageResource(R.drawable.btn_player_play)
                    // 停在互动选项上不再出声：焦点还回去
                    abandonAudioFocus()
                    return@setOnCompletionListener
                }
            }

            // 连播队列优先：用户在队列按钮里明确选了倒序/随机/单曲，就按队列走。
            // 顺序模式落回原有 loop/自动下一P 逻辑，保证不选队列时行为与升级前一致。
            val queue = playQueue
            if (queue != null && queue.size > 1) {
                if (queue.mode == PlayQueueMode.REPEAT_ONE) {
                    finishWatching = false
                    // 必须走 markSeekTarget：video_now 是媒体时钟与进度条的唯一时间源，
                    // 只 seekTo 不更新它，它会停在片尾直到下次采样——progressChange 那里的
                    // 「播放位置回跳」守卫会把它记成一次假回跳（控制台反馈 #297 的日志里
                    // 就是这条 `播放位置回跳>从 14798ms 退到 0ms（playerError=false 本地=false）`），
                    // 弹幕也还在按片尾对轴。
                    markSeekTarget(0L)
                    ijkPlayer!!.seekTo(0)
                    if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(0L)
                    ijkPlayer!!.start()
                    syncKeepScreenOn()
                    ensureProgressLoopRunning()
                    return@setOnCompletionListener
                }
                // 倒序/随机和顺序一样受「自动连播」开关管：用户关掉自动前进时，不该被队列偷跑
                if (auto_next_enabled && queue.mode != PlayQueueMode.SEQUENTIAL) {
                    val step = queue.advance(auto = true)
                    if (step != null && !step.replayCurrent && step.index != currentPageIndex) {
                        switchToPage(step.index)
                        return@setOnCompletionListener
                    }
                }
            }

            if (loop_enabled) {
                // 单曲循环＝又从头播起来了，不再是"看完了"：不清这个标志的话，
                // 本地视频的周期落盘会一直按"看完"写 0，第二轮看了半天也续不上
                finishWatching = false
                // 同 REPEAT_ONE：不更新 video_now 会把这条重播记成一次假「位置回跳」。
                markSeekTarget(0L)
                ijkPlayer!!.seekTo(0)
                if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(0L)
                ijkPlayer!!.start()
                syncKeepScreenOn()
                ensureProgressLoopRunning()
            } else if (auto_next_enabled && hasMultiplePages() && currentPageIndex < pagenames!!.size - 1) {
                switchToPage(currentPageIndex + 1)
            } else if (auto_next_enabled && localPlaylist != null && localLayerIndex >= 0) {
                // 本地文件夹连播：某一项的分P 全放完了 → 弹回根层接着放下一条。
                // 和在线「合集放完弹回收藏夹」是同一件事，所以同样受自动连播开关管。
                returnToLocalRoot(advance = true)
            } else if (auto_next_enabled && returnPlaylist != null) {
                // 合集放完了 → 弹回收藏夹接着放。跟"自动下一P"一样属于自动前进，所以同样受
                // auto_next_enabled 管；关掉自动播放的用户不该被这里偷偷换掉播放列表。
                returnToCallerPlaylist(advance = true)
            } else if (auto_next_enabled && canLookupOwnCollection()) {
                // 反馈 #399：这条属于某个真合集（ugc_season）时接着放下一集。
                // 收藏夹、多P、已在合集里这三层走上面的分支，这里只管「一条独立视频但它在合集里」。
                followOwnCollectionOnComplete()
            } else {
                stopAfterCompletion()
            }
        }

        ijkPlayer!!.setOnErrorListener { failedPlayer, what, extra ->
            if (destroyed || failedPlayer !== ijkPlayer) return@setOnErrorListener true
            // 返回 false 会被 IjkMediaPlayer 改判成 onCompletion（IjkMediaPlayer.java:1013-1017），
            // 用户看到的是"这集看完了"并自动跳下一 P，而实际是解码/加载失败。
            // 必须返回 true 阻断该改判；错误态与后续处置都在 handlePlayerError 里。
        if (pairPlayer === failedPlayer && debugPair != null && !isFinishing) {
            Logu.w("播放", "DASH>播放失败 what=$what extra=$extra 轨道=${debugPair?.label} 已切回合流")
            returnToMuxed("DASH $what/$extra 回退合流")
            } else handlePlayerError(what, extra)
            true
        }

        ijkPlayer!!.setOnBufferingUpdateListener { _, percent ->
            seekbar_progress.secondaryProgress = percent * video_all / 100
        }

        ijkPlayer!!.setOnInfoListener { infoPlayer, what, _ ->
            if (destroyed || infoPlayer !== ijkPlayer) return@setOnInfoListener false
            when (what) {
                IMediaPlayer.MEDIA_INFO_VIDEO_SEEK_RENDERING_START,
                IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                    runOnUiThread {
                        if (destroyed || infoPlayer !== ijkPlayer) return@runOnUiThread
                        val elapsed = if (pausedSurfaceRepaintStartMs > 0L) {
                            android.os.SystemClock.elapsedRealtime() - pausedSurfaceRepaintStartMs
                        } else -1L
                        Logu.d(
                            "surface",
                            "info what=$what repainting=$pausedSurfaceRepainting buffering=$isBuffering elapsed=${elapsed}ms"
                        )
                        if (pausedSurfaceRepainting) {
                            // 帧已送达渲染队列，留极短缓冲时间确保 SurfaceFlinger 消费后再暂停
                            schedulePausedRepaintFallback(
                                pausedSurfaceRepaintGeneration,
                                PlayerSurfaceRebindPolicy.PAUSED_REPAINT_AFTER_RENDER_DELAY_MS
                            )
                        }
                        if (isBuffering) {
                            hideBufferingOverlay(resumeDanmaku = true)
                        }
                        // 回前台续播后的出帧看门狗靠这个标记判断「画面已经出来了」
                        firstFrameSeen = true
                        firstFrameRetryUsed = false
                        vodResumeFrameRendered = true
                        if (firstFrameCostMs < 0L && firstFrameStartMs > 0L) {
                            firstFrameCostMs = android.os.SystemClock.elapsedRealtime() - firstFrameStartMs
                            Logu.i("播放", "首帧耗时 ${firstFrameCostMs}ms（从开始播放到首帧渲染）")
                        }
                    }
                }
                IMediaPlayer.MEDIA_INFO_MEDIA_ACCURATE_SEEK_COMPLETE -> {
                    runOnUiThread {
                        if (destroyed || infoPlayer !== ijkPlayer) return@runOnUiThread
                        val elapsed = if (pausedSurfaceRepaintStartMs > 0L) {
                            android.os.SystemClock.elapsedRealtime() - pausedSurfaceRepaintStartMs
                        } else -1L
                        Logu.d("surface", "accurateSeekComplete repainting=$pausedSurfaceRepainting elapsed=${elapsed}ms")
                        if (pausedSurfaceRepainting) {
                            schedulePausedRepaintFallback(
                                pausedSurfaceRepaintGeneration,
                                PlayerSurfaceRebindPolicy.PAUSED_REPAINT_POST_SEEK_DELAY_MS
                            )
                        }
                        // 拖动/另跳完成后收起载入浮层（origin 侧原本在这里收 UI）
                        if (isBuffering) {
                            hideBufferingOverlay(resumeDanmaku = true)
                        }
                    }
                }
                IMediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                    if (isOnlineVideo || isLiveMode) {
                        runOnUiThread {
                            if (destroyed || infoPlayer !== ijkPlayer) return@runOnUiThread
                            // 暂停态或重绘出帧窗口不弹「正在缓冲」，避免退后台回来卡在假缓冲 UI
                            if (!pausedSurfaceRepainting && isPlaying) {
                                showBufferingOverlay()
                            }
                        }
                    }
                }
                IMediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                    if (isOnlineVideo || isLiveMode) {
                        runOnUiThread {
                            if (destroyed || infoPlayer !== ijkPlayer) return@runOnUiThread
                            if (pausedSurfaceRepainting) {
                                // 网络缓冲结束后才真正开始出帧，顺延重绘超时防止提前按停
                                schedulePausedRepaintFallback(
                                    pausedSurfaceRepaintGeneration,
                                    PlayerSurfaceRebindPolicy.PAUSED_REPAINT_HARD_TIMEOUT_MS
                                )
                            }
                            hideBufferingOverlay(resumeDanmaku = true)
                        }
                    }
                }
            }
            false
        }

        ijkPlayer!!.setOnSeekCompleteListener { seekPlayer ->
            if (destroyed || seekPlayer !== ijkPlayer) return@setOnSeekCompleteListener
            runOnUiThread {
                if (destroyed || seekPlayer !== ijkPlayer) return@runOnUiThread
                // FFP_MSG_SEEK_COMPLETE 在 avformat_seek_file 后 ~10-30ms 即触发，远早于解码出帧；
                // 绝不在此缩减 pausedSurfaceRepaint 的等待时间，只记录日志供排查。
                if (pausedSurfaceRepainting) {
                    val elapsed = if (pausedSurfaceRepaintStartMs > 0L) {
                        android.os.SystemClock.elapsedRealtime() - pausedSurfaceRepaintStartMs
                    } else -1L
                    Logu.d("surface", "onSeekComplete repainting=true pos=${video_now}ms elapsed=${elapsed}ms")
                }
            }
        }

        // 统一由窗口 FLAG_KEEP_SCREEN_ON + PlayerKeepScreenOnPolicy 控制亮屏，
        // 避免 SurfaceView 路径下暂停/纯音频/播完时仍被 IJK 强行锁住亮屏。
        ijkPlayer!!.setScreenOnWhilePlaying(false)
        ijkPlayer!!.prepareAsync()
        if (isLiveMode) {
            armLivePrepareWatchdog()
        } else {
            // 真正开始 prepare 后重新计时。
            armVodPrepareWatchdog()
        }
        Logu.v("开始准备")
    }

    private fun showLoadingSpeed() {
        // 主线程自循环，重复调用时先移除上一个，避免多个轮询叠加
        loadingRunnable?.let { mainHandler?.removeCallbacks(it) }
        loadingRunnable = object : Runnable {
            override fun run() {
                val player = ijkPlayer ?: return
                val text = String.format(Locale.CHINA, "%.1f", player.tcpSpeed / 1024f) + "KB/s"
                loading_text1.text = text
                if (!destroyed) mainHandler?.postDelayed(this, 500)
            }
        }
        mainHandler?.post(loadingRunnable!!)
    }

    /**
     * 新设置项 [SettingsKeys.PLAYER_DEFAULT_ORIENTATION] 还没被写过时，用它算默认方向。
     *
     * 迁移两个旧开关（反馈 #117「内测版无法横屏播放」的成因）：
     * - `player_autolandscape`：旧「默认横屏」，本来就是为它准备的；
     * - `ui_landscape`（设置页「横屏模式」）：**旧实现里它会把播放器一起强制横屏**，26.11.x 把
     *   播放器方向改成自己的一套之后这条被丢掉了 —— 开了「横屏模式」的用户升级后发现播放页
     *   一律竖屏，于是报「无法横屏播放」。这里在**没有显式选择过**播放方向时把它承接回来
     *   （显式选择过就以用户的选择为准，不再受全局横屏牵制）。
     */
    private fun defaultOrientationMode(): String =
        if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_AUTOLANDSCAPE, false) ||
            SharedPreferencesUtil.getBoolean(SettingsKeys.UI_LANDSCAPE, false)
        ) SettingsKeys.PLAYER_DEFAULT_ORIENTATION_LANDSCAPE
        else SettingsKeys.PLAYER_DEFAULT_ORIENTATION_PORTRAIT

    /**
     * 「按视频分辨率选择」：等拿到真实视频宽高后判一次方向。
     *
     * 只判一次（[autoOrientationApplied]）——本方法会被 `onConfigurationChanged` 再次调到，
     * 转屏后重新判定会来回抖；用户手动旋转也不该被拽回来。
     */
    private fun applyAutoOrientationIfNeeded(videoWidth: Int, videoHeight: Int) {
        if (autoOrientationApplied || playerOrientationMode != SettingsKeys.PLAYER_DEFAULT_ORIENTATION_AUTO) return
        autoOrientationApplied = true

        val wantLandscape = PlayerDefaults.resolveLandscape(playerOrientationMode, videoWidth, videoHeight)
        if (wantLandscape == screen_landscape) return

        if (SharedPreferencesUtil.getBoolean("dev_player_rotate_software", false)) {
            // 软件旋屏设备：与 onCreate 一致，不自动转（那里的提示是"不支持默认横屏"），
            // 交给用户用旋转按钮，否则会走进一条转不动的死路。
            Logu.d("screen", "按视频分辨率选择：本机走软件旋屏，跳过自动转屏")
            return
        }
        screen_landscape = wantLandscape
        // 本方法可能在 IJK 线程上被调用（见 onPrepared 注释），转屏必须回主线程
        runOnUiThread {
            requestedOrientation = if (wantLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    /**
     * 「播放默认值 → 倍速」：把解析出的倍速设到滑条上，再同步给播放器与弹幕。
     *
     * 用 `seekbar_speed.progress =` 而不是模拟拖动：这样 `onProgressChanged` 的 `fromUser` 为 false，
     * 不会把"默认值"误写成「沿用上次」的记录位。
     */
    private fun applyDefaultSpeed() {
        val speed = PlayerDefaults.resolveSpeed(
            SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DEFAULT_SPEED, "1.0"),
            SharedPreferencesUtil.getFloat(SettingsKeys.PLAYER_LAST_SPEED, 1.0f),
            SharedPreferencesUtil.getFloat(SettingsKeys.PLAYER_DEFAULT_SPEED_CUSTOM, PlayerSpeedPolicy.DEFAULT_SPEED)
        )
        // 反馈 #287：自定义值（如 1.37）在滑条上没有档位，吸附到最近的一档，文字仍显示真值。
        seekbar_speed.progress = PlayerSpeedPolicy.nearestIndex(speed, speed_values)
        applySpeed(speed)
    }

    /**
     * 倍速的唯一出口：钳制 → 记进 [currentSpeed] → 文字、播放器、弹幕三处一起改。
     *
     * 为什么需要它（反馈 #287）：改造前倍速只能从滑条下标反查 [speed_values]，自定义数值根本
     * 表达不出来。一旦「真值」与「档位」是两件事，就必须有一个地方统一钳制与显示，否则用户
     * 填 1.375 会看到「x 1.38」却按 1.375 播——显示与听到的不一致。
     *
     * @param persist 只有用户自己动过才写「沿用上次」的记录位；默认值、解锁还原都不该改写它。
     */
    private fun applySpeed(raw: Float, persist: Boolean = false) {
        val speed = PlayerSpeedPolicy.clamp(raw)
        currentSpeed = speed
        val label = PlayerSpeedPolicy.label(speed)
        text_speed.text = label
        text_newspeed.text = label
        ijkPlayer?.setSpeed(speed)
        danmakuManager?.setSpeed(speed)
        if (persist) SharedPreferencesUtil.putFloat(SettingsKeys.PLAYER_LAST_SPEED, speed)
    }

    /**
     * 按滑条当前档位重新应用到播放器与弹幕。
     *
     * 重建播放器（切清晰度 / 切听视频 / 重试）后会再次走 `onPrepared`，此时必须沿用本次会话里
     * 用户选的倍速，否则会掉回 1x —— 原实现就是这样（滑条还显示着别的值，属于隐性不一致）。
     */
    private fun applySpeedFromSeekbar() {
        val index = seekbar_speed.progress.coerceIn(0, speed_values.size - 1)
        applySpeed(speed_values[index])
    }

    /**
     * 反馈 #287：输入自定义倍速（0.25 ~ 4.0，最多两位小数）。
     *
     * 入口两个：长按顶栏的倍速文字；点新 UI 里那个独立的小字（[text_newspeed]）。
     * 输入框必须 `digitsOnly = false`——过滤模式下小数点会被吃掉，1.5 根本打不出来。
     *
     * 解析失败重开一次并把用户原话带回去，省得重敲；超出范围不拒绝，钳制后提示一声再生效。
     *
     * @param initialText 预填值。
     */
    private fun showSpeedInputDialog(initialText: String = PlayerSpeedPolicy.inputText(currentSpeed)) {
        // 直播没有倍速概念；音轨分离的缓存只能 1x（反馈 #231），别让用户白填一遍。
        if (isLiveMode) return
        if (externalAudioSpeedLocked) {
            MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_external_audio_speed_rejected)))
            return
        }
        TerminalDialog.input(
            this,
            title = getString(R.string.player_speed_custom_title),
            hint = getString(R.string.player_speed_custom_hint),
            initialText = initialText,
            digitsOnly = false,
            confirmText = getString(R.string.player_speed_custom_confirm),
            // 解析失败不关窗、不丢已输入的文本：只把错误写进输入框下面那行（界面一致性审查 D10）
            validate = { text ->
                if (PlayerSpeedPolicy.parse(text) == null) getString(R.string.player_speed_custom_invalid) else null
            }
        ) { text ->
            val parsed = PlayerSpeedPolicy.parse(text) ?: return@input
            val speed = PlayerSpeedPolicy.clamp(parsed)
            if (abs(speed - parsed) > 0.001f) {
                MsgUtil.showMsg(getString(R.string.player_speed_custom_clamped, PlayerSpeedPolicy.label(speed)))
            }
            seekbar_speed.progress = PlayerSpeedPolicy.nearestIndex(speed, speed_values)
            applySpeed(speed, persist = true)
            layout_speed.visibility = View.GONE
        }.show()
    }

    /**
     * #61：读「长按倍速」档位。
     *
     * 每次长按都重读存档（项目约定「改完即生效」），不在 Activity 启动时缓存；
     * 存档缺失/脏值由 [PlayerLongPressPolicy.fromStored] 退回默认 3.0（与改造前写死的 3.0F 一致）。
     */
    private fun longPressSpeed(): Float =
        PlayerLongPressPolicy.fromStored(
            SharedPreferencesUtil.getString(PlayerLongPressPolicy.KEY, PlayerLongPressPolicy.DEFAULT_STORED)
        )

    private fun changeVideoSize() {
        if (!isPrepared || ijkPlayer == null) return
        Logu.v("screen", screen_width.toString() + "x" + screen_height)
        // #31：重建窗口期 videoWidth/videoHeight 可能读到 0（载入中切后台再回来就是这种场景）。
        // 旧实现此时直接 early-return，等于把"歪掉的旧布局"留在屏幕上——画面比例就是这么坏的。
        // 现在优先用实时值，读不到就退回上一次已知的有效值；两者都没有才真的跳过。
        val source = PlayerScreenMetricsPolicy.resolveSourceSize(
            ijkPlayer!!.videoWidth,
            ijkPlayer!!.videoHeight,
            srcVideoWidth,
            srcVideoHeight
        )
        if (source == null) {
            Logu.v("视频尺寸", "视频宽高为0且没有缓存值，跳过尺寸调整（可能处于听视频模式）")
            return
        }
        val width = source.width
        val height = source.height
        srcVideoWidth = width
        srcVideoHeight = height
        Logu.v("video", width.toString() + "x" + height)

        applyAutoOrientationIfNeeded(width, height)

        if (SharedPreferencesUtil.getBoolean("player_ui_round", false)) {
            val videoMul = height.toFloat() / width.toFloat()
            val sqrt = Math.sqrt((screen_width * screen_width / ((height.toDouble() * height / (width * width)) + 1)).toDouble())
            video_height = (sqrt * videoMul + 0.5).toInt()
            video_width = (sqrt + 0.5).toInt()
        } else {
            val widthCase1 = width * screen_height / height
            val heightCase2 = height * screen_width / width

            if (widthCase1 <= screen_width) {
                video_width = widthCase1
                video_height = screen_height
            } else {
                video_width = screen_width
                video_height = heightCase2
            }
        }

        runOnUiThread {
            val cur = layout_video.layoutParams
            if (cur == null || cur.width != video_width || cur.height != video_height) {
                layout_video.layoutParams = RelativeLayout.LayoutParams(video_width, video_height)
                Logu.v("改变视频区域大小", video_width.toString() + "x" + video_height)
            }
            video_origX = (screen_width - video_width) / 2f
            video_origY = (screen_height - video_height) / 2f

            resizePostRunnable?.let { layout_video.removeCallbacks(it) }
            resizePostRunnable = Runnable {
                layout_video.x = video_origX
                layout_video.y = video_origY
                Logu.v("改变视频位置", ((screen_width - video_width) / 2).toString() + "," + ((screen_height - video_height) / 2))
            }
            layout_video.postDelayed(resizePostRunnable!!, 60)
        }
    }

    private fun progressChange() {
        // 主线程自循环，替代原 Timer + runOnUiThread 的两层跨线程投递
        progressRunnable?.let { mainHandler?.removeCallbacks(it) }
        progressRunnable = object : Runnable {
            @SuppressLint("SetTextI18n")
            override fun run() {
                if (isPrepared && isPlaying && !isSeeking && !destroyed) {
                    // 取不到播放器时保持上次位置，避免进度条突然跳回 0
                    val previousVideoNow = video_now
                    val nowElapsed = android.os.SystemClock.elapsedRealtime()
                    // 反馈 #383：IJK 的 seek 是异步的，跳转发起后的头几百毫秒（本地缓存在低端机上
                    // 可能到几秒）`currentPosition` 读到的还是**旧位置**。原实现无条件写回，于是进度条
                    // 「松手弹回拖动前、等落地再跳过去」——用户看到的就是拖动后乱跳。
                    // 读数还在起点那一侧就继续钉在 markSeekTarget 写入的目标上（判据见 SeekSettleHoldPolicy）。
                    val rawPosition = ijkPlayer?.currentPosition?.toInt() ?: video_now
                    val holdingSeekTarget = SeekSettleHoldPolicy.shouldHold(
                        rawPosition, intendedSeekTargetMs, seekHoldFromMs,
                        seekHoldUntilMs, nowElapsed, SEEK_SETTLE_TOLERANCE_MS
                    )
                    if (!holdingSeekTarget) {
                        video_now = rawPosition
                        // 跳转已经落地（贴住目标）、越过目标，或者等超了时限：保持期结束。
                        if (intendedSeekTargetMs >= 0 &&
                            Math.abs(rawPosition - intendedSeekTargetMs) > SEEK_SETTLE_TOLERANCE_MS
                        ) {
                            // 读数离目标还很远：要么 seek 超时没落地，要么落点本身偏了
                            // （关键帧对齐）。留一条证据进崩溃报告的内存日志缓冲。
                            Logu.w(
                                "进度条 seek 未落地",
                                "目标 " + intendedSeekTargetMs + "ms，" + SEEK_HOLD_MAX_MS + "ms 后读数 "
                                    + rawPosition + "ms（本地=" + !isOnlineVideo + " 时长=" + video_all + "）"
                            )
                        }
                        if (intendedSeekTargetMs >= 0) {
                            intendedSeekTargetMs = -1
                            seekHoldFromMs = -1
                            seekHoldUntilMs = 0L
                        }
                    }
                    // 反馈 #215：缓存视频拖完进度条后"画面自己跳回"。用户拖动走 seekToVideo，会把
                    // video_now 同步到目标；所以播放器报出来的位置**倒退**只能是播放器自己往回跳
                    // （解码器重定位、缓存文件索引异常、停下看门狗重建后的续播点）。这条日志会进
                    // 崩溃报告带的内存日志缓冲，用户下次带日志反馈就能直接定案。
                    if (video_now < previousVideoNow - POSITION_BACKJUMP_ALERT_MS && !isSeekSettlingInto(video_now)) {
                        val backjumpNow = android.os.SystemClock.elapsedRealtime()
                        if (backjumpNow - positionBackjumpLogMs >= POSITION_BACKJUMP_LOG_INTERVAL_MS) {
                            positionBackjumpLogMs = backjumpNow
                            Logu.w(
                                "播放位置回跳",
                                "从 " + previousVideoNow + "ms 退到 " + video_now + "ms"
                                    + "（playerError=" + playerError + " 本地=" + !isOnlineVideo + "）"
                            )
                        }
                    }
                    // #41：每轮都校正一次外挂音轨的播放/暂停状态（静音即暂停）。
                    // 幂等且只在状态不一致时动手，250ms 一次的开销可以忽略。
                    syncExternalAudioPlayback()
                    // 外部音频轨道（DASH分离文件fallback）同步校正：偏差过大时重新对齐，避免音画漂移。
                    // seek 的冷却期内不校正：MediaPlayer.seekTo 异步，seek 未完成时 currentPosition
                    // 还停在旧位置，这时再校正等于同一位置 seek 两遍（用户听到的就是停顿两次）。
                    // 音轨被静音策略暂停时也不校正：暂停态的位置本来就不会前进，
                    // 每轮都 seek 一次等于给 AudioService 刷 binder 请求（而且毫无意义）。
                    audioPlayer?.let { ap ->
                        if (externalAudioRunning && nowElapsed >= audioResyncSuppressMs) {
                            try {
                                val audioPos = ap.currentPosition
                                if (audioPos >= 0 && Math.abs(audioPos - video_now) > 800) {
                                    ap.seekTo(video_now)
                                    Logu.d("AudioTrack", "音频轨道重新同步: $audioPos -> $video_now")
                                }
                            } catch (_: Exception) {}
                        }
                    }
                    // 弹幕时钟**不再做周期性纠偏**：自 26.10.22 起弹幕时间轴由
                    // `DanmakuManager.bindMediaClock` 直接以 `video_now` 为时间源（见
                    // DanmakuFlameMaster 的 `MediaClockSync` / `DrawHandler.syncTimer`），
                    // 播放器跑到多少弹幕就跟到多少，不再存在"速率性发散"，也就不需要吸附。
                    //
                    // 历史坑：以前这里的判据是"偏差 >1.5s 且距上次 >1.5s 就 seekTo"，看起来限了频，
                    // 但 `seekTo` 会走 `DrawTask.seek() → reset()` 把屏上弹幕清空、再靠
                    // `prepareCaches(true)` 重建，于是漂移持续时等于每隔十来秒清一次屏
                    // （用户看到的「弹幕闪一下又没了」）。而漂移的根因是 DFM 用墙钟计时：
                    // 实测视频只跑 0.9x 墙钟时，弹幕按 1.0x 走，每 4 秒必然多跑约 490ms。
                    // **不要再把周期性 seekTo 加回来**，用户拖动/快进的对齐走 seekToVideo()。
                    //
                    // 体检：媒体时钟生效时偏差只应来自「250ms 采样 + 40ms/帧蠕动」，即 ±300ms 量级；
                    // 持续超过 500ms 就说明媒体时钟没接上（比如位置一直是负数走了墙钟回退分支）。
                    //
                    // 只在**异常**时打，且每 [DANMAKU_DRIFT_LOG_INTERVAL_MS] 最多一条：
                    // 健康状态下每条日志都要拼字符串、写文件，纯属白烧；而"一超标就立刻打"
                    // 在媒体时钟真没接上时会变成每 250ms 一条（一个采样周期一条），比不打更糟。
                    if (hasDanmaku && mDanmakuView != null) {
                        val drift = video_now - mDanmakuView!!.currentTime
                        if (Math.abs(drift) > DANMAKU_DRIFT_ALERT_MS &&
                            nowElapsed - danmakuDriftLogMs >= DANMAKU_DRIFT_LOG_INTERVAL_MS
                        ) {
                            danmakuDriftLogMs = nowElapsed
                            Logu.d("弹幕时钟", "视频=$video_now 弹幕=${mDanmakuView!!.currentTime} 偏差=$drift")
                        }
                    }
                    if (video_now_last != video_now) {
                        video_now_last = video_now
                        // 横划浮层开着时，条上那道播放位置竖线要跟着一起走（不跟着变就成了死线）
                        refreshSwipeSeekPlayheadIfVisible()
                        if (isBuffering) {
                            bufferingAdvanceTicks++
                            if (PlayerSurfaceRebindPolicy.shouldClearStaleBuffering(
                                    isBuffering = isBuffering,
                                    currentPosMs = video_now,
                                    bufferingStartPosMs = bufferingStartPosMs,
                                    advanceTicks = bufferingAdvanceTicks
                                )
                            ) {
                                hideBufferingOverlay(resumeDanmaku = true)
                            }
                        }
                        val currSec = video_now / 1000f
                        if (isInForeground) {
                            if (isLiveMode) {
                                text_progress.text = StringUtil.toTime(currSec.toInt())
                                text_online.text = online_number
                            } else {
                                seekbar_progress.progress = video_now
                                newPlayerUi?.syncProgress()
                            }
                            if (subtitles == null) text_subtitle.visibility = View.GONE

                            if (viewPointAdapter != null && viewPoints != null && viewPoints!!.isNotEmpty()) {
                                viewPointAdapter!!.updateCurrentPosition(currSec.toInt())
                            }
                            if (subtitles != null) showSubtitle(currSec + subtitle_delta)
                        }
                        // 复用同一个主线程定时器做片头/片尾判定，不另起 Timer
                        maybeAutoSkipOpEd(currSec.toDouble())
                        // 附加标注同理（另一个数据源，判定与片头片尾完全分开）
                        maybeAutoSkipSegment(currSec.toDouble())

                        // 只在整秒变化时上报，避免每 250ms 一次 MediaSession Binder IPC
                        if (video_now / 1000 != lastMediaSessionSecond) {
                            lastMediaSessionSecond = video_now / 1000
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
                                updateMediaSessionPlaybackState()
                            }
                        }

                        // 复用这个已有的主线程定时器做周期上报，不再另起 Timer/Handler：
                        // 位置没变化时进不来（暂停/缓冲/播完都停在上一个位置），天然不会空转上报
                        maybeReportProgress()
                        // 本地视频没有服务端心跳，靠这条周期落盘（15 秒节流）防止被系统杀进程后丢位置
                        maybeSaveLocalProgress()
                        // 直播观看时长：借同一个定时器按墙钟累计，满 5 秒才写进「继续播放」
                        accumulateLiveWatching()
                        // 播放会话哨兵（点播）：同样借这个定时器，墙钟 15 秒节流
                        maybeSavePlaySession()
                        // 弹幕窗口：位置变化就核对一次"前后 2 段是否都在内存里"，
                        // 缺段才排后台补拉（DanmakuStreamLoader 内部串行去重，重复调用无副作用）
                        danmakuStreamLoader?.ensureWindow(video_now.toLong())
                    }
                }
                // 停滞判定放在 if 之外：暂停/seek/未准备好时也需要复位计数器
                syncKeepScreenOn()
                checkStall()
                val nextInterval = PlayerBackgroundAudioPolicy.progressPollIntervalMs(
                    inForeground = isInForeground,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering
                )
                if (!destroyed && nextInterval > 0L) {
                    mainHandler?.postDelayed(this, nextInterval)
                } else {
                    // 暂停/完播态停掉循环（零唤醒）；恢复播放或开始缓冲时由 ensureProgressLoopRunning() 拉起
                    if (progressRunnable === this) progressRunnable = null
                }
            }
        }
        mainHandler?.post(progressRunnable!!)
    }

    /** 若当前正在播放或缓冲且进度循环已休眠，则幂等重启（暂停恢复/回前台共用）。 */
    private fun ensureProgressLoopRunning() {
        if (destroyed || !isPrepared) return
        if (!isPlaying && !isBuffering) return
        if (progressRunnable == null) {
            progressChange()
        }
    }

    /** 按 [PlayerKeepScreenOnPolicy] 同步窗口亮屏标志，仅在状态变化时调用 Window API。 */
    private fun syncKeepScreenOn() {
        val want = PlayerKeepScreenOnPolicy.shouldKeepScreenOn(
            inForeground = isInForeground,
            playerError = playerError,
            isAudioOnly = isAudioOnlyMode,
            isLocalAudioFile = isLocalAudioFile,
            finishWatching = finishWatching
        )
        if (want == ((window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)) return
        if (want) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /**
     * 位置停滞看门狗：由 [progressChange] 的 250ms 主线程定时器驱动。
     *
     * 判据只有一条——**位置长时间不前进**（而不是"有没有收到 onInfo/onError"）：
     * 弱网下最常见的坏形态是 TCP 连接还在、数据一个字节都不来，IJK 不会报错也不会结束，
     * 界面就永远停在转圈上。直播 20 秒、点播 30 秒不动就自动恢复：
     * - 直播：按候选表换下一条 CDN（换完一轮还有 HLS 兜底），地址来自 LiveInfoActivity 传给播放器的候选表；
     * - 点播：原地重建播放器并从当前位置续播。
     * 最多连续恢复 [MAX_STALL_RETRY] 次，之后只提示一次，交回给用户手动重试。
     */
    private fun checkStall() {
        if (destroyed) return
        // 未准备/暂停/拖拽/已知错误态都不算停滞：这些都是"用户意图"或"已有处理路径"
        if (!isPrepared || !isPlaying || isSeeking || playerError) {
            firstFrameStartPosition = null
            resetStallTracking()
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()

        // #646 部分设备只有音频推进，普通停滞检测无法发现。每次连续缺帧只重建一次。
        if (isInForeground && !isLiveMode && !isAudioOnlyMode && !isLocalAudioFile &&
            !surfaceDetached && !isBuffering && !firstFrameSeen && !firstFrameRetryUsed &&
            !finishWatching && (ijkPlayer?.videoWidth ?: 0) > 0
        ) {
            val start = firstFrameStartPosition
            if (start == null || video_now < start) firstFrameStartPosition = video_now
            else if (video_now - start >= 8000) {
                firstFrameRetryUsed = true
                Logu.d("surface", "起播进度推进但未收到首帧，重建一次")
                retryAfterPlayerError()
                return
            }
        } else firstFrameStartPosition = null

        if (video_now != stallLastPosition) {
            stallLastPosition = video_now
            stallLastAdvanceMs = now
            // 恢复之后真的又播了一段（而不是刚重建完又卡），把恢复预算还回去
            if (stallRetryCount > 0 && video_now - stallRetryPosition >= STALL_RECOVERED_MS) {
                stallRetryCount = 0
                stallGaveUp = false
                liveUrlRefreshedInCycle = false
            }
            // -10000 的自动重试同理：重试之后能连续播一段，说明这条线路是好的，
            // 后面再遇到坏节点还应该能静默重试（否则一集里遇上两次坏节点就直接甩引导了）。
            if (autoRetryUsed > 0 && video_now - autoRetryBaselineMs >= STALL_RECOVERED_MS) {
                autoRetryUsed = 0
                retryGuideShown = false
            }
            return
        }

        if (stallLastAdvanceMs == 0L) {
            // 刚开始播放/刚恢复：以第一次观测为起点，不立刻判定
            stallLastAdvanceMs = now
            return
        }
        if (now - stallLastAdvanceMs < stallTimeoutMs) return

        if (stallRetryCount >= MAX_STALL_RETRY) {
            if (!stallGaveUp) {
                stallGaveUp = true
                Logu.d("停滞看门狗", "已连续自动恢复 $stallRetryCount 次，放弃自动恢复")
                MsgUtil.showMsg(UiText.of("网络似乎已断开，可稍后手动重试"))
            }
            // 继续刷新基准时间，避免每 250ms 都来一次提示
            stallLastAdvanceMs = now
            return
        }
        if (now - stallRetryMs < STALL_RETRY_COOLDOWN_MS) return

        stallRetryCount++
        stallRetryMs = now
        stallRetryPosition = video_now
        stallLastAdvanceMs = now
        Logu.d("停滞看门狗", "位置停在 ${video_now}ms 超过 ${stallTimeoutMs}ms，第 $stallRetryCount 次自动恢复（直播=$isLiveMode）")
        if (isLiveMode) switchLiveCandidate() else retryAfterPlayerError()
    }

    /** 暂停/拖拽/错误态下复位，避免"暂停十分钟后一恢复播放就被判停滞" */
    private fun resetStallTracking() {
        stallLastPosition = video_now
        stallLastAdvanceMs = 0L
    }

    /**
     * 直播换线路：按候选表顺序切到下一个地址后重建播放器；
     * 若单线路或已轮完一圈仍不可用且尚未刷新过本轮流地址，先后台拉一次最新播放地址再重试，
     * 防止旧流鉴权过期或全部节点假死时原地用过期 URL 死磕。
     */
    private fun switchLiveCandidate() {
        val nextIndex = if (liveUrlCandidates.size < 2) 0 else (liveCandidateIndex + 1) % liveUrlCandidates.size
        val wrappedOrSingle = liveUrlCandidates.size < 2 || nextIndex == 0
        if (wrappedOrSingle && !liveUrlRefreshedInCycle && aid > 0L) {
            liveUrlRefreshedInCycle = true
            val gen = ++liveReconnectGeneration
            Logu.d("直播恢复", "候选已轮完或单线路，刷新直播房间流地址 aid=$aid")
            MsgUtil.showMsg(getString(R.string.msg_player_live_refreshing))
            CenterThreadPool.run {
                val refreshed = try {
                    val playInfo = LiveApi.getRoomPlayInfo(aid, 10000)
                    LiveStreamSelector.orderedForFailover(playInfo, 0).map { it.url }
                } catch (e: Exception) {
                    Logu.w("直播恢复", "刷新直播流失败：${e.message}")
                    emptyList()
                }
                runOnUiThread {
                    if (destroyed || isFinishing || gen != liveReconnectGeneration) return@runOnUiThread
                    if (refreshed.isNotEmpty()) {
                        liveUrlCandidates = ArrayList(refreshed)
                        liveCandidateIndex = 0
                        video_url = liveUrlCandidates[0]
                        Logu.d("直播恢复", "已刷新 ${liveUrlCandidates.size} 条直播线路，切到第 0 条")
                        retryAfterPlayerError(0L)
                    } else {
                        advanceLiveCandidateOrFallback()
                    }
                }
            }
            return
        }
        advanceLiveCandidateOrFallback()
    }

    private fun advanceLiveCandidateOrFallback() {
        if (liveUrlCandidates.size < 2) {
            // 只有一条地址（或调用点没传候选表）：退化成原地重连
            Logu.d("停滞看门狗", "无备用直播线路，原地重连")
            retryAfterPlayerError(0L)
            return
        }
        liveCandidateIndex = (liveCandidateIndex + 1) % liveUrlCandidates.size
        val next = liveUrlCandidates[liveCandidateIndex]
        video_url = next
        Logu.d("停滞看门狗", "切换直播线路 → $liveCandidateIndex : $next")
        MsgUtil.showMsg(UiText.of("网络不佳，正在切换线路"))
        // 直播不续播位置：从最新的流位置重新开始
        retryAfterPlayerError(0L)
    }

    /**
     * 直播间「刷新」键（控制台反馈）：手动重取播放地址，再从最新流位置重建播放器。
     *
     * 为什么需要它：直播从后台切回时会从**切出那一帧**继续播，不是最新帧；[reconnectLiveAfterBackground]
     * 虽然会重连最新流，但它只在「退过后台 / Surface 掉了 / 缓冲中」等条件成立时才动手，
     * 用户看到的仍是旧画面时就少一条自救的路。这颗键不判条件，点了就重新拉地址重连。
     *
     * 与 [switchLiveCandidate] 的区别：那条是「按候选表轮线路、轮完一圈才刷新地址」的自动容错，
     * 这里是无条件刷新——用户点了就认，不再看他手里是不是还有别的线路可切。
     * 拿不到房间号（[aid] 为 0）或接口失败时退化成原地重建，至少能把卡住的那一帧甩掉。
     */
    private fun refreshLiveStream() {
        if (!isLiveMode) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!LiveRefreshPolicy.shouldAcceptTap(now, liveRefreshTapMs)) return
        liveRefreshTapMs = now
        Logu.d("直播恢复", "用户手动刷新直播流 aid=$aid")
        MsgUtil.showMsg(getString(R.string.msg_player_live_refreshing_manual))
        if (aid <= 0L) {
            Logu.w("直播恢复", "没有房间号，手动刷新退化为原地重连")
            retryAfterPlayerError(0L)
            return
        }
        // 与 switchLiveCandidate 共用代际守卫：这期间若已经由别处触发过重建，这次的结果就作废
        val gen = ++liveReconnectGeneration
        CenterThreadPool.run {
            val refreshed = try {
                val playInfo = LiveApi.getRoomPlayInfo(aid, 10000)
                LiveStreamSelector.orderedForFailover(playInfo, 0).map { it.url }
            } catch (e: Exception) {
                Logu.w("直播恢复", "手动刷新直播流失败：${e.message}")
                emptyList()
            }
            runOnUiThread {
                if (destroyed || isFinishing || gen != liveReconnectGeneration) return@runOnUiThread
                val usable = LiveRefreshPolicy.usableCandidates(refreshed)
                if (usable.isNotEmpty()) {
                    liveUrlCandidates = ArrayList(usable)
                    liveCandidateIndex = 0
                    video_url = liveUrlCandidates[0]
                    // 候选表整个换了新的：新一轮从「本周期还没刷新过」开始，
                    // 这样它要是也起不来，自动容错还能再拉一次地址，而不是干耗旧表。
                    liveUrlRefreshedInCycle = false
                    Logu.d("直播恢复", "手动刷新拿到 ${liveUrlCandidates.size} 条线路，切到第 0 条")
                } else {
                    MsgUtil.showMsg(getString(R.string.msg_player_live_refresh_failed))
                }
                // 无论有没有新地址都重建一次：没有新地址时这是「甩掉卡住的那一帧」的兜底
                retryAfterPlayerError(0L)
            }
        }
    }

    /**
     * 周期上报当前进度（番剧每 5 秒一次，投稿视频每 15 秒一次，见 [progressReportIntervalMs]）。
     *
     * 只由 [progressChange] 的 250ms 定时器在主线程调用；节流用"与上次上报位置的毫秒差值"而不是墙钟时间，
     * 所以暂停、缓冲、seek 中都不会补报，也就不会有积压的请求在恢复播放后一起炸出来。
     */
    private fun maybeReportProgress() {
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
    private fun maybeSaveLocalProgress() {
        if (isOnlineVideo || isLiveMode || destroyed || !isPrepared) return
        val now = System.currentTimeMillis()
        if (now - lastLocalProgressSaveAt < LOCAL_PROGRESS_SAVE_INTERVAL_MS) return
        lastLocalProgressSaveAt = now
        saveLocalProgressNow("周期落盘")
    }

    /**
     * 这个目录是不是落在**别的分支的缓存根**里（缓存页的「外部」来源，见 LocalVideo.externalRoot）。
     *
     * 条目级只读标记（[externalReadOnly]）挡不住混合来源的合集：反馈 #217 里同一部番剧一半集在
     * 本机根、一半在改存储位置之前的旧根，条目本身不再整体算「外部」，于是每 15 秒就往别人数据里
     * 写一次续播位置。这里按**这一页实际落在哪**判断：在本机根下就允许写，否则看它是不是某个
     * 外部候选根。
     */
    private fun isUnderExternalCacheRoot(dir: File): Boolean {
        val ownRoot = FileUtil.getVideoDownloadPath().absolutePath
        val path = dir.absolutePath
        // 本机根优先：候选根是「Android/media/任意包名下的子目录」，本机根嵌套在其中很常见，
        // 不先判本机根会把能写的页也判成只读
        if (CachePathResolver.isUnderRoot(ownRoot, path)) return false
        val roots = externalCacheRootPaths ?: ExternalCacheRoots
            .candidateRoots(File(ownRoot))
            .map { it.absolutePath }
            .also { externalCacheRootPaths = it }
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
    private fun saveLocalProgressNow(reason: String) {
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
    private fun reportProgressNow(force: Boolean, reason: String, rememberLocal: Boolean = true): Boolean {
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
    private fun isMultiPageSubmission(): Boolean {
        if (!isOnlineVideo || isLiveMode) return false
        if (isVirtualCollectionMode || epid != 0L) return false
        if (aid == 0L || cid == 0L) return false
        val pageCids = cids ?: return false
        return pageCids.size > 1 && pageCids.contains(cid)
    }

    /**
     * 进度上报连续失败的次数。
     *
     * 只用来给日志降噪：弱网下每 20 秒失败一次，前几次按 warn 记，之后降到 debug。
     * 上报失败不影响观看，所以不再弹窗（26.11.21 反馈）。
     */
    @Volatile
    private var progressReportFailCount = 0

    /** 上报的前置检查：aid/cid 有没有、以及当前到底登没登录。 */
    private fun canReportProgress(): Boolean {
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
    private fun sendProgressReport(progressSec: Long, reason: String) {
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
    private fun recordLocalWatchNow(progressSec: Long, flush: Boolean) {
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

    private fun onlineChange() {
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

    private fun pauseOnlineTimer() {
        onlineTimer?.cancel()
        onlineTimer = null
    }

    private fun resumeOnlineTimerIfNeeded() {
        if (destroyed || !isInForeground || !isPrepared || !isPlaying) return
        if (onlineTimer == null) {
            onlineChange()
        }
    }

    private fun getSubtitle(subtitleUrl: String) {
        if (subtitleUrl.isEmpty()) return
        val token = subtitleLoadToken.incrementAndGet()
        try {
            val loaded = if (isOnlineVideo) PlayerApi.getSubtitle(subtitleUrl)
            else PlayerApi.getSubtitle(File(subtitleUrl))

            // 拉取期间用户可能已经选了「不显示字幕」或换了别的轨：这时的结果必须丢掉，
            // 否则晚回来的旧请求会把刚关掉的字幕又打开（反馈 #202）
            if (token != subtitleLoadToken.get()) return

            subtitles = loaded
            if (subtitles == null) return

            subtitle_count = subtitles!!.size
            subtitle_curr_index = 0
            // 换了字幕轨必须复位展示去重标记：否则新轨道的第 0 条与旧轨道当时展示的下标相同
            // 时会被 showSubtitle 的 `subtitle_shown_index != subtitle_curr_index` 判定为"无需刷新"
            subtitle_shown_index = -2
            runOnUiThread { btn_subtitle.setImageResource(R.mipmap.subtitle_on) }
        } catch (e: Exception) {
            MsgUtil.err(e)
        }
    }

    private fun showSubtitle(currSec: Float) {
        val subs = subtitles
        if (subs == null || subtitle_count == 0) {
            if (subtitle_shown_index != -1) {
                subtitle_shown_index = -1
                text_subtitle.visibility = View.GONE
            }
            return
        }

        var subtitleCurr = subs[subtitle_curr_index]

        var needAdjust = true
        var needShow = true

        while (needAdjust) {
            if (currSec < subtitleCurr.from) {
                if (subtitle_curr_index != 0 && currSec < subs[subtitle_curr_index - 1].to) {
                    subtitle_curr_index--
                } else {
                    needAdjust = false
                    needShow = false
                }
            } else if (currSec > subtitleCurr.to) {
                if (subtitle_curr_index + 1 < subtitle_count && currSec > subs[subtitle_curr_index + 1].from) {
                    subtitle_curr_index++
                } else {
                    needAdjust = false
                    needShow = false
                }
            } else needAdjust = false
            subtitleCurr = subs[subtitle_curr_index]
        }

        if (needShow) {
            // 内容没变就不刷 UI，避免每 250ms 重复 setText/setVisibility
            if (subtitle_shown_index != subtitle_curr_index) {
                subtitle_shown_index = subtitle_curr_index
                text_subtitle.text = subs[subtitle_curr_index].content
                text_subtitle.visibility = View.VISIBLE
            }
        } else if (subtitle_shown_index != -1) {
            subtitle_shown_index = -1
            text_subtitle.visibility = View.GONE
        }
    }

    /**
     * 按设置刷新字幕字号。
     *
     * 钳制放在读取侧：设置页的 `input_int` 只校验「能解析成整数」，0、负数、999 都会原样落盘，
     * 直接交给 `setTextSize` 会让字幕消失或把布局撑爆。未设置时读 [SettingsKeys.PLAYER_SUBTITLE_SIZE_DEFAULT]，
     * 与 `activity_player.xml` 里的 11sp 一致。
     */
    private fun applySubtitleTextSize() {
        val size = PlayerDefaults.clampSubtitleSize(
            SharedPreferencesUtil.getInt(
                SettingsKeys.PLAYER_SUBTITLE_SIZE,
                SettingsKeys.PLAYER_SUBTITLE_SIZE_DEFAULT
            )
        )
        text_subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat())
    }

    /**
     * 「播放默认值 → 字幕」的入口：决定开播时怎么处理字幕。
     *
     * - 关闭：不加载字幕、不弹框，按钮摆成已关闭（反馈 #268）；
     * - 中文：自动选中文字幕（优先人工，其次 AI），**不弹**选择框；
     * - 自行选择：沿用既有「自动弹出字幕选择」开关（开才弹选择框）。
     *
     * 三个调用点原本都跑在 `CenterThreadPool` 后台线程里，这里不做线程切换
     * （视图那一小段由 [applySubtitleOff] 自己切 UI 线程）。
     */
    private fun maybeAutoSubtitle() {
        // 用户在这一P里已经选了「不显示字幕」：换画质/换线路会再走一遍这里，不能再自动打开（反馈 #202）
        if (subtitleUserOff) return
        val mode = SharedPreferencesUtil.getString(
            SettingsKeys.PLAYER_DEFAULT_SUBTITLE, SettingsKeys.PLAYER_DEFAULT_SUBTITLE_MANUAL
        )
        val autoshow = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SUBTITLE_AUTOSHOW, true)
        when (PlayerDefaults.subtitleStartAction(mode, autoshow)) {
            PlayerDefaults.SubtitleStartAction.OFF -> applySubtitleOff()
            PlayerDefaults.SubtitleStartAction.CHINESE -> downSubtitle(false, autoChinese = true)
            PlayerDefaults.SubtitleStartAction.PICK -> downSubtitle(false)
            PlayerDefaults.SubtitleStartAction.NONE -> Unit
        }
    }

    /**
     * 「这一P不显示字幕」的落地动作：清数据、抹掉屏幕上那行、记住是用户自己关的、作废在途请求。
     *
     * 字幕列表点「不显示字幕」与「播放默认值 → 字幕 = 关闭」共用这一处。
     * 视图操作切到 UI 线程——[maybeAutoSubtitle] 的调用点在后台线程。
     */
    private fun applySubtitleOff() {
        // 「不显示字幕」：除了清数据，还要把已经在屏幕上的那行立刻抹掉。
        // 250ms 定时器只在播放进度变化时才跑（暂停时 video_now 不变），
        // 所以以前暂停着选「不显示」会一直挂着最后一句字幕（反馈 #202）
        subtitles = null
        subtitle_count = 0
        subtitle_shown_index = -1
        // 记住「用户自己关的」，换画质/换线路不要再自动开回来；
        // 同时作废还在路上的字幕请求，避免它回来把字幕塞回去
        subtitleUserOff = true
        subtitleLoadToken.incrementAndGet()
        runOnUiThread {
            text_subtitle.visibility = View.GONE
            btn_subtitle.setImageResource(R.mipmap.subtitle_off)
        }
    }

    /**
     * 拉取字幕列表并按需展示选择框。
     *
     * @param fromBtn 用户点了字幕按钮（true 时无字幕要提示；且忽略「允许仅AI字幕」限制）
     * @param autoChinese 「播放默认值 → 字幕 = 中文」：自动选中文字幕（优先人工，其次 AI），
     *   **不弹选择框**。此时不走下面那段选择框逻辑。
     */
    private fun downSubtitle(fromBtn: Boolean, autoChinese: Boolean = false) {
        // 第三方源直链播放（没有 aid/cid）在 B 站没有对应视频，字幕接口只会返回没有 data 的响应，
        // 进而抛 JSONException 弹「数据解析错误」——这种场景直接跳过，本地文件字幕仍走下面的 File 分支。
        if (isOnlineVideo && (aid <= 0L || cid <= 0L)) {
            // 按钮已按 [canUseSubtitle] 藏起来，这里只兜底：新版界面被用户摆到槽位、或状态切换瞬间点到的，要有反馈
            if (fromBtn) MsgUtil.showMsg(UiText.of("本视频无字幕"))
            return
        }
        try {
            if (subtitleLinks == null) {
                subtitleLinks = if (isOnlineVideo) PlayerApi.getSubtitleLinks(aid, cid)
                else PlayerApi.getSubtitleLinks(File(danmakuFile!!.parentFile, "subtitles"))
            }

            if (subtitleLinks!!.size == 1) {
                if (fromBtn) MsgUtil.showMsg(UiText.of("本视频无字幕"))
                return
            }

            subtitle_delta = SharedPreferencesUtil.getFloat("player_subtitle_delta", 0.3f)

            if (autoChinese) {
                val index = PlayerDefaults.pickChineseSubtitleIndex(
                    subtitleLinks!!.map { PlayerDefaults.SubtitleCandidate(it.lang, it.isAI) }
                )
                Logu.d("subtitle", "默认中文字幕自动选择：index=$index")
                if (index < 0) return
                subtitle_selected = index
                CenterThreadPool.run { getSubtitle(subtitleLinks!![index].url) }
                return
            }

            val aiNotOnly = (subtitleLinks!!.size > 2 || (subtitleLinks!!.size == 2 && !subtitleLinks!![0].isAI))
            val aiAllowed = (fromBtn || SharedPreferencesUtil.getBoolean("player_subtitle_ai_allowed", false))

            if (aiNotOnly || aiAllowed) {
                if (subtitle_selected == -1) subtitle_selected = subtitleLinks!!.size

                runOnUiThread {
                    val subtitleRecycler = findViewById<RecyclerView>(R.id.subtitle_list)
                    val adapter = SubtitleAdapter()
                    adapter.setData(subtitleLinks!!)
                    adapter.selectedItemIndex = subtitle_selected
                    adapter.setOnItemClickListener { index ->
                        layout_card_bg.visibility = View.GONE
                        card_subtitle.visibility = View.GONE
                        // 26.11.16 崩溃 #352（ArrayIndexOutOfBoundsException: length=2, index=2）：
                        // 选择框是异步弹出来的，弹窗还挂着的时候切 P / 换视频，subtitleLinks 会被换成
                        // 更短的数组、或直接置 null（见本文件置 null 的两处），此时回调里再解引用就崩。
                        // 用弹窗那一刻的列表快照，并对 index 再核一次边界；不匹配就当这次点击作废。
                        val links = subtitleLinks
                        if (links == null || index < 0 || index >= links.size) {
                            return@setOnItemClickListener
                        }
                        subtitle_selected = index

                        if (links[index].id == -1L) {
                            applySubtitleOff()
                        } else {
                            subtitleUserOff = false
                            CenterThreadPool.run { getSubtitle(links[index].url) }
                        }
                    }
                    subtitleRecycler.layoutManager = CustomLinearManager(this, LinearLayoutManager.HORIZONTAL, false)
                    subtitleRecycler.setHasFixedSize(true)
                    subtitleRecycler.adapter = adapter
                    layout_card_bg.visibility = View.VISIBLE
                    card_subtitle.visibility = View.VISIBLE
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            MsgUtil.err(e)
        }
    }

    private fun downdanmu() {
        if (danmaku_url.isEmpty()) return

        val useNewApi = SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.NEW_DANMAKU_API, true)

        if (useNewApi) downdanmuNew()
        else downdanmuOld()
    }

    /** 弹幕重试已经失败的次数与它对应的 cid（换视频就重新计数）。 */
    private var danmakuRetryCount = 0
    private var danmakuRetryCid = 0L

    private val danmakuRetryRunnable = Runnable {
        if (destroyed) return@Runnable
        // 换了分P/换了视频，这次重试已经没有意义（新的一轮会自己拉）
        if (danmakuRetryCid != cid) return@Runnable
        Logu.d("弹幕", "第 " + danmakuRetryCount + " 次重试拉取弹幕")
        CenterThreadPool.run { loadDanmakuWithGuard() }
    }

    /**
     * 弹幕整条链路都失败后按固定间隔再试几次。
     *
     * 26.11.21 反馈：弱网时弹幕会一直失败并反复弹「网络错误」，但网络一恢复其实就没问题了。
     * 这里把「失败」从弹窗改成静默重试；重试上限见 [DANMAKU_RETRY_LIMIT]。
     */
    private fun scheduleDanmakuRetry() {
        if (danmakuRetryCid != cid) {
            danmakuRetryCid = cid
            danmakuRetryCount = 0
        }
        if (!hasDanmaku) return
        if (danmakuRetryCount >= DANMAKU_RETRY_LIMIT) {
            Logu.w("弹幕", "重试 " + DANMAKU_RETRY_LIMIT + " 次仍失败，不再自动重试")
            return
        }
        danmakuRetryCount++
        mainHandler?.let {
            it.removeCallbacks(danmakuRetryRunnable)
            it.postDelayed(danmakuRetryRunnable, DANMAKU_RETRY_DELAY_MS)
        }
    }

    private fun downdanmuOld() {
        try {
            // 统一走 DanmakuFileFetcher：非 2xx（B 站 CDN 的 404/412 错误页）直接抛 IOException，
            // 不再把错误页当弹幕正文写进 danmaku.xml（调研清单第 1 条，原实现漏判状态码）
            DanmakuFileFetcher.fetchToFile(danmaku_url, danmakuFile!!, NetWorkUtil.webHeaders)
            // 旧接口没有「先查总数」的轻量查询，只能对刚落盘的 XML 做流式计数：
            // 超阈值立即停（DanmakuXmlCounter），命中保护就不再把整份 XML 交给 DFM。
            if (applyXmlDanmakuGuard()) return
            prepareDanmaku { it.loadFromXmlFile(danmakuFile!!.toString()) }
        } catch (e: Exception) {
            // 不再弹窗（26.11.21 反馈）：弹幕拿不到不影响看视频，弹窗只会盖住画面。
            // 记日志 + 后台重试，真拿不到时画面上就是没有弹幕，比反复弹窗清楚。
            Logu.w("弹幕", "旧版弹幕获取失败：" + e.message)
            scheduleDanmakuRetry()
        }
    }

    private fun downdanmuNew() {
        try {
            var estimatedDuration = 3600

            if (ijkPlayer != null) {
                val duration = ijkPlayer!!.duration
                if (duration > 0) estimatedDuration = (duration / 1000).toInt()
            }

            Logu.d("新版弹幕", "开始获取新版弹幕，aid=" + aid + ", cid=" + cid)

            // 窗口链路：只保证起始位置前后各 2 段（最多 5 段 ≈ 30 分钟）在内存里，
            // 后续由 progressChange / seekToVideo 调 ensureWindow 补拉。
            // 本方法本来就在 CenterThreadPool 的后台线程里跑，prepare 会同步发请求。
            danmakuStreamLoader?.attach(this, aid, cid, estimatedDuration)
            prepareDanmaku { manager ->
                if (danmakuStreamLoader?.prepare(manager) == true) {
                    Logu.d("新版弹幕", "窗口加载完成，已加载分段=" + danmakuStreamLoader?.loadedSegments())
                    return@prepareDanmaku
                }
                // 首窗口一段都没拿到（网络全失败/被数量保护抑制）：回退整段链路，再不行回退旧版 XML。
                // 这条兜底与改造前「segments.isEmpty() 就回退」的语义一致。
                Logu.w("新版弹幕", "窗口加载失败，回退整段接口")
                val segments = DanmakuApi.getAllVideoDanmaku(aid, cid, estimatedDuration)
                if (segments.isEmpty()) {
                    Logu.w("新版弹幕", "未获取到弹幕，尝试使用旧版接口")
                    CenterThreadPool.run { downdanmuOld() }
                    return@prepareDanmaku
                }
                Logu.d("新版弹幕", "成功获取 " + segments.size + " 个弹幕分段")
                manager.loadFromProtobufSegments(segments)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            // 回退是自动的，不必再弹 toast 打扰（26.11.21 反馈）；旧版接口若也失败会自己排重试。
            Logu.e("新版弹幕", "获取失败: " + e.message + "，回退到旧版接口")
            CenterThreadPool.run { downdanmuOld() }
        }
    }

    /**
     * 按当前片源装载弹幕：首播、切分P（[doSwitchPage]）、换源/换清晰度重建三条路径共用一个入口。
     *
     * 26.11.28（反馈 #314）：切分P 那条路径原本只写了「在线视频」一支，本地缓存的番剧切完 P 之后
     * 弹幕永远是空的——`releaseDanmaku()` 已经把旧弹幕释放了，却没人重新装填；等用户再点弹幕按钮，
     * onClick 只做 show/hide（见 onPrepared 里那段），于是一直没有弹幕。三处各写一份正是漏改的来源，
     * 这里收成一份，后续再改动也不会只改到其中一处。
     *
     * **必须在后台线程调用**（三个调用点都在 CenterThreadPool.run 里）。
     */
    private fun loadDanmakuForCurrentSource() {
        if (thirdPartyDanmaku) {
            // 弹弹play 弹幕：没有「发送弹幕」入口，也不碰 B 站弹幕接口；
            // 真正的装填由私有侧异步回灌（见 attachThirdPartyDanmaku）
            Logu.d("弹幕", "按当前片源装填：第三方弹幕，等私有侧回灌")
            runOnUiThread { btn_danmaku_send.visibility = View.GONE }
            return
        }
        if (isOnlineVideo) {
            // hasDanmaku 跟着「这一支」的弹幕地址走：首播在 onCreate 里算过一次（见 hasDanmaku = danmaku_url.isNotEmpty()），
            // 切分P / 换源之后地址变了就得重算，否则从「没有弹幕的上一P」切过来会被 loadDanmakuWithGuard 的入口判定直接挡掉。
            hasDanmaku = danmaku_url.isNotEmpty()
            danmakuFile = File(cacheDir, "danmaku.xml")
            // 上一支视频留下的缓存弹幕直接清掉：旧接口每次都是整份覆盖下载（DanmakuFileFetcher.fetchToFile），
            // 留着的旧文件既不会被复用，还会被数量保护的流式计数读到。
            if (danmakuFile!!.exists()) danmakuFile!!.delete()
            Logu.d("弹幕", "按当前片源装填：在线，弹幕地址=" + danmaku_url)
            loadDanmakuWithGuard()
            return
        }
        // 本地/缓存视频：弹幕是视频目录里现成的 xml（多P 时每 P 一份），有就直接读，没有就当没有弹幕。
        // hasDanmaku 必须跟着这一 P 的实际情况走：它决定 onPrepared 里要不要 start、暂停/seek 要不要跟。
        runOnUiThread { btn_danmaku_send.visibility = View.GONE }
        danmakuFile = File(danmaku_url)
        val exists = danmakuFile!!.exists()
        hasDanmaku = exists
        // 成功装填 DFM 不留日志（DanmakuManager.loadFromXmlFile 只在抑制与异常时说话），
        // 切P 之后到底有没有装填只能靠这一行读出来，别删。
        Logu.d("弹幕", "按当前片源装填：本地，文件=" + danmaku_url + " 存在=" + exists)
        if (exists) {
            prepareDanmaku { it.loadFromXmlFile(danmakuFile!!.toString()) }
        }
    }

    /**
     * 带「弹幕数量保护」的弹幕加载入口（任务 3）。
     *
     * 流程：先查总数 → 超过阈值就不加载并提示（可手动强制）→ 否则走原有 [downdanmu]。
     * **必须在后台线程调用**（三个调用点都在 CenterThreadPool.run 里）。
     */
    private fun loadDanmakuWithGuard() {
        val policy = danmakuLoadPolicy
        if (!hasDanmaku || isLiveMode || policy == null) {
            runDanmakuLoad()
            return
        }
        // 切分P/切互动分支后 cid 变了：上一段视频的数量结论不能沿用到新视频
        if (danmakuPolicyCid != cid) {
            policy.resetCount()
            danmakuPolicyCid = cid
        }
        if (policy.needsCount()) {
            val count = if (aid > 0) DanmakuApi.getVideoDanmakuCount(aid)
            else DanmakuLoadPolicy.COUNT_UNKNOWN
            knownDanmakuCount = count
            if (count >= 0) policy.setCount(count) else policy.setCountUnavailable()
        }
        if (!policy.shouldLoad()) {
            if (policy.isSuppressed()) showDanmakuGuardHintOnce()
            return
        }
        runDanmakuLoad()
    }

    /** 真正拉弹幕（带重复调用保护）；[downdanmu] 内部还会走新版分段/旧版 XML 两条路。 */
    private fun runDanmakuLoad() {
        if (danmakuLoading) return
        danmakuLoading = true
        try {
            downdanmu()
        } finally {
            danmakuLoading = false
        }
    }

    /**
     * 老接口/本地 XML 的兜底计数：下载完 XML 后流式数一遍（超阈值立即停）。
     *
     * @return true = 已因数量保护跳过加载（调用方直接 return）
     */
    private fun applyXmlDanmakuGuard(): Boolean {
        val policy = danmakuLoadPolicy ?: return false
        if (!policy.shouldLoad()) return true
        val file = danmakuFile ?: return false
        val count = DanmakuXmlCounter.count(file, DanmakuLoadPolicy.AUTO_LOAD_LIMIT + 1)
        if (count < 0) {
            // 读不出数量就放行（失败开放）：宁可多花内存，也别让用户以为视频没弹幕
            policy.setCountUnavailable()
            return false
        }
        knownDanmakuCount = count
        policy.setCount(count)
        if (policy.isSuppressed()) {
            showDanmakuGuardHintOnce()
            return true
        }
        return false
    }

    /**
     * 「弹幕过多已跳过」的一次性提示，同时把弹幕视图与按钮同步成「关」。
     *
     * 任意线程可调（内部回主线程）。
     */
    private fun showDanmakuGuardHintOnce() {
        runOnUiThread {
            if (destroyed || isFinishing) return@runOnUiThread
            isDanmakuVisible = false
            mDanmakuView?.hide()
            if (::btn_danmaku.isInitialized) btn_danmaku.setImageResource(R.mipmap.danmakuoff)
            if (danmakuGuardHintShown) return@runOnUiThread
            danmakuGuardHintShown = true
            // 用实际查到的条数提示（查不到时（理论上不会走到这里）退回阈值文案）
            val shownCount = if (knownDanmakuCount > 0) knownDanmakuCount else DanmakuLoadPolicy.AUTO_LOAD_LIMIT
            MsgUtil.showMsg(getString(R.string.player_port_danmaku_guard_hint, shownCount))
        }
    }

    /**
     * 用户手动强制加载被数量保护跳过的弹幕（播放器弹幕按钮进入）。
     *
     * 手动选择优先：同一视频后续不再抑制；[DanmakuLoadPolicy.resetCount] 也不清这个选择。
     */
    private fun forceLoadDanmaku() {
        val policy = danmakuLoadPolicy ?: return
        policy.forceLoad()
        danmakuGuardHintShown = true
        isDanmakuVisible = true
        mDanmakuView?.show()
        if (::btn_danmaku.isInitialized) btn_danmaku.setImageResource(R.mipmap.danmakuon)
        SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, true)
        MsgUtil.showMsg(getString(R.string.player_port_danmaku_force_loading))
        CenterThreadPool.run {
            if (!destroyed) runDanmakuLoad()
        }
    }

    /**
     * 让私有侧准备第三方弹幕：私有侧按 bgm 条目 / 标题去弹弹play 拉取、转换、写 B 站格式 XML，
     * 就绪后回调 [applyThirdPartyDanmaku]。
     *
     * 凭据缺失、功能关闭或私有功能不存在时门户返回 false：静默无弹幕，不影响播放。
     */
    private fun attachThirdPartyDanmaku() {
        if (destroyed) return
        val ok = OptionalFeatures.attachThirdPartyDanmaku(
            this,
            thirdPartyDanmakuTitle,
            thirdPartyDanmakuAltTitle,
            thirdPartyDanmakuBgmId,
            thirdPartyDanmakuEpisode
        )
        if (!ok) {
            hasDanmaku = false
            Logu.d("弹幕", "第三方弹幕不可用（私有侧未提供）")
        }
    }

    /** 私有侧写好弹幕 XML 后的回灌入口：在本页自己的弹幕管理器上加载。 */
    fun applyThirdPartyDanmaku(file: File) {
        if (destroyed) return
        runOnUiThread {
            if (!file.exists() || file.length() <= 0L) {
                hasDanmaku = false
                Logu.w("弹幕", "第三方弹幕文件无效：" + file.absolutePath)
                return@runOnUiThread
            }
            danmakuFile = file
            prepareDanmaku { it.loadFromXmlFile(file.absolutePath) }
            hasDanmaku = true
            Logu.d("弹幕", "第三方弹幕已载入：" + file.absolutePath)
        }
    }

    /**
     * 弹幕链路已统一到 [DanmakuManager]（方案 B：两个播放器共用一套弹幕栈）。
     * 保留同名公开方法只是为了不改动 `PlayerDanmuClientListener` 等既有调用方。
     */
    fun addDanmaku(text: String?, color: Int) = addDanmaku(text, color, 25, 1, 0)

    fun addDanmaku(text: String?, color: Int, textSize: Int, type: Int, backgroundColor: Int) {
        if (text == null) return
        danmakuManager?.addDanmaku(text, color, textSize, type, backgroundColor)
    }

    /** 重新绑定弹幕视图与弹幕管理器（弹幕视图在切分页/切互动分支后会重新取一次引用）。 */
    /**
     * 把弹幕视口收进视频画面（仅新版播放器）。弹幕按容器尺寸分配轨道，
     * 缩到画面大小后它就不会滚过顶栏与底栏了。
     *
     * 收的是 [R.id.danmaku_container] 而不是 DanmakuView 本身：DanmakuView 是普通 View，
     * 根布局又是 clipChildren=false，滚出画布的弹幕会被画到自身 bounds 之外（画面左右黑边上
     * 能看到半条弹幕）。给容器设画面尺寸 + clipChildren=true，裁剪就落在容器上。
     */
    private fun applyNewUiDanmakuViewport() {
        if (newPlayerUi == null) return
        if (!::layout_video.isInitialized) return
        val container = findViewById<View>(R.id.danmaku_container) ?: return
        val width = layout_video.width
        val height = layout_video.height
        if (width <= 0 || height <= 0) return
        val params = container.layoutParams
        if (params != null && params.width == width && params.height == height) return
        container.layoutParams = RelativeLayout.LayoutParams(width, height).apply {
            addRule(RelativeLayout.CENTER_IN_PARENT, RelativeLayout.TRUE)
        }
    }

    private fun bindDanmakuView() {
        mDanmakuView = findViewById(R.id.sv_danmaku)
        danmakuManager = DanmakuManager(mDanmakuView!!, isLiveMode).also { manager ->
            // 数量保护：同一个状态机注入管理器，作为「到底要不要真加载」的最后一道守卫。
            // 第三方弹幕（私有侧回灌的 XML）不归数量保护管，避免换源播放时被误抑制。
            manager.setLoadPolicy(if (thirdPartyDanmaku) null else danmakuLoadPolicy)
            // 弹幕时间轴跟随播放器位置（而不是墙钟）。**直播没有有意义的播放位置**，不绑。
            //
            // 两个 provider 都在 DFM 渲染线程上被每帧调用，只能读主线程采样好的内存值：
            // video_now 就是 progressChange 每 250ms 从 ijkPlayer 读一次的那个 @Volatile 字段。
            if (!isLiveMode) {
                manager.bindMediaClock(
                    { if (isPrepared && !destroyed) video_now.toLong() else -1L },
                    { isPrepared && isPlaying && !destroyed }
                )
            }
        }
        // 弹幕窗口加载器：与 manager 同生命周期。切 P 会重建 manager，所以这里一并重建；
        // 数量保护注入给它，保证「大视频不自动加载」在拉段这一层就生效（不是在拿到数据后才拦）。
        danmakuStreamLoader = DanmakuStreamLoader().also {
            it.setLoadPolicy(if (thirdPartyDanmaku) null else danmakuLoadPolicy)
        }
        // 弹幕关闭再打开会重建视图，视口要重新收进画面（onCreate 时布局还没算完）
        if (::layout_video.isInitialized) layout_video.post { applyNewUiDanmakuViewport() }
    }

    /** 释放弹幕视图与管理器。 */
    private fun releaseDanmaku() {
        // 先停窗口加载，避免 release 后还有 worker 把分段追加到已释放的 manager 上
        danmakuStreamLoader?.release()
        danmakuStreamLoader = null
        danmakuManager?.release()
        danmakuManager = null
        mDanmakuView = null
    }

    /**
     * 加载弹幕前的统一入口：先重新读一遍弹幕设置，再执行具体的加载。
     * 与原实现"每次 streamDanmaku 都重建 DanmakuContext"的语义一致（设置改动即时生效）。
     */
    private fun prepareDanmaku(block: (DanmakuManager) -> Unit) {
        val manager = danmakuManager
        if (manager == null) {
            // 静默失败会让"弹幕不显示"完全无从排查，这里必须留下痕迹
            Logu.e("弹幕", "danmakuManager 为空，弹幕未加载")
            return
        }
        manager.init()
        block(manager)
    }

    fun controlVideo() {
        // 上一次播放器报错后，用户按播放键的真实意图是"再试一次"，而不是"从暂停处继续"。
        // 不加这个分支的话，playerError 状态下只会对一个已经停住的播放器调 resume，界面毫无反应。
        if (playerError) {
            // 用户主动点的重试：预算是新的，否则点一下播放键就立刻又弹引导
            autoRetryUsed = 0
            retryGuideShown = false
            retryAfterPlayerError()
            autohideReset()
            return
        }
        if (isPlaying) {
            playerPause()
        } else if (isLiveMode) {
            reconnectLiveAfterBackground("手动恢复直播")
        } else {
            if (PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(isLiveMode, video_now, video_all)) {
                if (interactionData != null && interactionData!!.edges != null &&
                    interactionData!!.edges!!.questions != null && !questionShown) {
                    if (!questionShown) {
                        markSeekTarget(0L)
                        ijkPlayer!!.seekTo(0)
                        if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(0L)
                        Logu.v("播完重播")
                    }
                } else {
                    markSeekTarget(0L)
                    ijkPlayer!!.seekTo(0)
                    if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(0L)
                    Logu.v("播完重播")
                }
            }
            playerResume()
        }
        autohideReset()
    }

    /** 显示「正在缓冲」浮层并记录缓冲起点位置（供假缓冲兜底清理）。 */
    private fun showBufferingOverlay() {
        isBuffering = true
        bufferingStartPosMs = video_now
        bufferingAdvanceTicks = 0
        // 缓冲态也算「在放」：亮屏标志要跟着重算，进度轮询若在后台被停掉也要拉起来
        // （两者都由 origin 侧的功耗优化引入，缓冲浮层统一到本函数后在这里补上）
        syncKeepScreenOn()
        ensureProgressLoopRunning()
        loading_info.visibility = View.VISIBLE
        anim_loading?.start()
        loading_text0.text = UiText.of("正在缓冲")
        showLoadingSpeed()
        if (hasDanmaku && mDanmakuView != null && isPlaying) mDanmakuView!!.pause()
    }

    /** 统一收起缓冲浮层与 tcpSpeed 轮询，并清零假缓冲追踪计数。 */
    private fun hideBufferingOverlay(resumeDanmaku: Boolean) {
        isBuffering = false
        bufferingAdvanceTicks = 0
        syncKeepScreenOn()
        loadingRunnable?.let { mainHandler?.removeCallbacks(it) }
        loadingRunnable = null
        loading_info.visibility = View.GONE
        anim_loading?.stop()
        // 只有「前台 + 在放 + 不是听视频」才恢复弹幕：退后台/纯音频时恢复会白跑一轮渲染
        if (resumeDanmaku && hasDanmaku && mDanmakuView != null && isPlaying && isInForeground && !isAudioOnlyMode) {
            mDanmakuView!!.resume()
        }
    }

    /**
     * 暂停态 Surface 重建后强制出一帧：
     * 上游 IJK 内核在 `is->paused == 1` 时会跳过 `video_refresh()` 的渲染分支，只调 `seekTo`
     * 不会把新帧刷到刚重建的 Surface 上。这里临时静音 `seekTo` + `start()`，拿到首个渲染帧
     * （或兜底延时）后立即 `pause()` 并还原增益，整个过程 `isPlaying` 保持 `false`。
     */
    private fun repaintPausedSurfaceFrame(player: IjkMediaPlayer, reason: String = "Surface重建") {
        // 外放提醒弹窗挂起期间（反馈 #501）：别为了补一帧把视频放起来。
        if (awaitingSpeakerConfirm) return
        cancelPausedSurfaceRepaint(restoreVolume = false)
        val gen = ++pausedSurfaceRepaintGeneration
        pausedSurfaceRepainting = true
        pausedSurfaceRepaintStartMs = android.os.SystemClock.elapsedRealtime()
        val targetPos = PlayerSurfaceRebindPolicy.clampPausedRepaintPositionMs(
            video_now.toLong(),
            video_all.toLong()
        )
        Logu.d(
            "surface",
            "开始暂停态重绘($reason) target=${targetPos}ms hw=${hardwareDecodeEnabled()} texture=${usesTextureView()}"
        )
        runCatching { player.setVolume(0f, 0f) }
        try {
            player.seekTo(targetPos)
            player.start()
        } catch (e: Exception) {
            Logu.e("surface", "暂停态重挂出帧启动失败：${e.message}")
            finishPausedSurfaceRepaint(gen, pausePlayer = false, reason = "启动异常")
            return
        }
        schedulePausedRepaintFallback(gen, PlayerSurfaceRebindPolicy.PAUSED_REPAINT_HARD_TIMEOUT_MS)
    }

    private fun schedulePausedRepaintFallback(gen: Int, delayMs: Long) {
        if (!pausedSurfaceRepainting || gen != pausedSurfaceRepaintGeneration) return
        pausedSurfaceRepaintTimeout?.let { mainHandler?.removeCallbacks(it) }
        val timeout = Runnable {
            val tagReason = if (delayMs >= PlayerSurfaceRebindPolicy.PAUSED_REPAINT_HARD_TIMEOUT_MS) {
                "超时${delayMs}ms"
            } else {
                "延时${delayMs}ms"
            }
            finishPausedSurfaceRepaint(gen, pausePlayer = true, reason = tagReason)
        }
        pausedSurfaceRepaintTimeout = timeout
        mainHandler?.postDelayed(timeout, delayMs)
    }

    private fun finishPausedSurfaceRepaint(gen: Int, pausePlayer: Boolean, reason: String = "完成") {
        if (!pausedSurfaceRepainting || gen != pausedSurfaceRepaintGeneration) return
        pausedSurfaceRepaintTimeout?.let { mainHandler?.removeCallbacks(it) }
        pausedSurfaceRepaintTimeout = null
        pausedSurfaceRepainting = false
        cancelLivePrepareWatchdog()
        val elapsed = if (pausedSurfaceRepaintStartMs > 0L) {
            android.os.SystemClock.elapsedRealtime() - pausedSurfaceRepaintStartMs
        } else -1L
        pausedSurfaceRepaintStartMs = 0L
        Logu.d("surface", "结束暂停态重绘($reason) pause=$pausePlayer elapsed=${elapsed}ms")
        if (pausePlayer && !destroyed && !isPlaying) {
            runCatching { ijkPlayer?.pause() }
        }
        if (!destroyed) applyVolumeGain()
        if (isBuffering) hideBufferingOverlay(resumeDanmaku = false)
    }

    private fun cancelPausedSurfaceRepaint(restoreVolume: Boolean) {
        pausedSurfaceRepaintTimeout?.let { mainHandler?.removeCallbacks(it) }
        pausedSurfaceRepaintTimeout = null
        if (!pausedSurfaceRepainting) return
        pausedSurfaceRepaintGeneration++
        pausedSurfaceRepainting = false
        pausedSurfaceRepaintStartMs = 0L
        if (restoreVolume && !destroyed) applyVolumeGain()
    }

    // ---- 点播回前台续播后的出帧看门狗（反馈 #524）----

    /**
     * 回前台续播后挂一次性看门狗：[PlayerSurfaceRebindPolicy.VOD_RESUME_NO_FRAME_TIMEOUT_MS] 内
     * 既没出帧也没位置推进（或 Surface 一直没挂回来），就按既有手段 [retryAfterPlayerError] 重建播放器，
     * 重建后由 onPrepared 从当前位置续播——不另起一套平行恢复机制。
     *
     * 缓冲中（弱网正常等数据）不重建：最多再等 [PlayerSurfaceRebindPolicy.VOD_RESUME_MAX_BUFFERING_WAITS]
     * 轮，之后收手交给既有停滞看门狗（30 秒、带重试预算与冷却），别因为一次正常缓冲就丢掉已缓冲的数据。
     *
     * 判据在 [PlayerSurfaceRebindPolicy.decideVodResumeWatchdog]（纯函数、有单测），
     * 这里只负责记录状态与接线。
     */
    private fun armVodResumeWatchdog() {
        cancelVodResumeWatchdog()
        if (destroyed || isLiveMode || isAudioOnlyMode || isLocalAudioFile) return
        val gen = ++vodResumeWatchdogGeneration
        vodResumeFrameRendered = false
        vodResumeStartPosMs = video_now
        var bufferingWaits = 0
        val watchdog = object : Runnable {
            override fun run() {
                vodResumeWatchdog = null
                if (gen != vodResumeWatchdogGeneration) return
                if (destroyed || isFinishing()) return
                if (isLiveMode || isAudioOnlyMode || isLocalAudioFile) return
                // 期间用户已暂停 / 换片 / 出错 / 播完：各有各的收尾，不该由这条看门狗再重建一次
                if (!isPrepared || !isPlaying || playerError || finishWatching) return
                val positionAdvanced = video_now != vodResumeStartPosMs
                when (PlayerSurfaceRebindPolicy.decideVodResumeWatchdog(
                    surfaceDetached = surfaceDetached,
                    frameRendered = vodResumeFrameRendered,
                    positionAdvanced = positionAdvanced,
                    isBuffering = isBuffering
                )) {
                    VodResumeWatchdogAction.KEEP_PLAYER -> {
                        Logu.d(
                            "surface",
                            "回前台续播已出帧或位置在推进，无需重建 rendered=$vodResumeFrameRendered advanced=$positionAdvanced"
                        )
                    }
                    VodResumeWatchdogAction.WAIT_BUFFERING -> {
                        if (bufferingWaits < PlayerSurfaceRebindPolicy.VOD_RESUME_MAX_BUFFERING_WAITS) {
                            bufferingWaits++
                            vodResumeWatchdog = this
                            mainHandler?.postDelayed(this, PlayerSurfaceRebindPolicy.VOD_RESUME_NO_FRAME_TIMEOUT_MS)
                            Logu.d("surface", "回前台续播仍在缓冲，不重建，再等一轮（第 $bufferingWaits 轮）")
                        } else {
                            Logu.d("surface", "回前台续播仍在缓冲，收手交给既有停滞看门狗（30 秒、带重试预算）")
                        }
                    }
                    VodResumeWatchdogAction.REBUILD -> {
                        Logu.w(
                            "surface",
                            "回前台续播" + PlayerSurfaceRebindPolicy.VOD_RESUME_NO_FRAME_TIMEOUT_MS +
                                "ms仍无画面，重建播放器 detached=$surfaceDetached rendered=$vodResumeFrameRendered pos=$video_now"
                        )
                        retryAfterPlayerError()
                    }
                }
            }
        }
        vodResumeWatchdog = watchdog
        mainHandler?.postDelayed(watchdog, PlayerSurfaceRebindPolicy.VOD_RESUME_NO_FRAME_TIMEOUT_MS)
    }

    private fun cancelVodResumeWatchdog() {
        vodResumeWatchdogGeneration++
        vodResumeWatchdog?.let { mainHandler?.removeCallbacks(it) }
        vodResumeWatchdog = null
    }

    /** 直播 prepareAsync 卡住看门狗：避免重连时长期停留在「载入直播中」无响应。 */
    private fun armLivePrepareWatchdog() {
        cancelLivePrepareWatchdog()
        if (!isLiveMode || destroyed) return
        val gen = liveReconnectGeneration
        val watchdog = Runnable {
            livePrepareWatchdog = null
            if (destroyed || isFinishing || isPrepared || !isLiveMode || !isInForeground) return@Runnable
            if (gen != liveReconnectGeneration) return@Runnable
            Logu.w("直播恢复", "直播 prepare 超过 ${PlayerSurfaceRebindPolicy.LIVE_PREPARE_TIMEOUT_MS}ms 未就绪，尝试换线或刷新地址")
            switchLiveCandidate()
        }
        livePrepareWatchdog = watchdog
        mainHandler?.postDelayed(watchdog, PlayerSurfaceRebindPolicy.LIVE_PREPARE_TIMEOUT_MS)
    }

    private fun cancelLivePrepareWatchdog() {
        livePrepareWatchdog?.let { mainHandler?.removeCallbacks(it) }
        livePrepareWatchdog = null
    }

    /**
     * 点播起播 / 重试后重新起播的准备超时看门狗（反馈 #511）。
     *
     * 既有的停滞看门狗（checkStall）在 `!isPrepared` 时直接返回，所以 prepareAsync() 既不回调
     * onPrepared 也不回调 onError、或者等 surface 一直等不到时，界面会永远停在转圈。
     * 这里给「等 surface + prepareAsync」这一轮准备兜一个上限：超时就走与播放器错误一致的
     * 引导（重试 / 换清晰度 / 退出）。判据在 [VodPrepareTimeoutPolicy]，这里只管计时与接线。
     */
    private fun armVodPrepareWatchdog() {
        // setDisplay 有可能从后台线程进来（onCreate 里的 CenterThreadPool），状态只在主线程碰
        if (Looper.myLooper() === Looper.getMainLooper()) armVodPrepareWatchdogOnMain()
        else CenterThreadPool.runOnUiThread { armVodPrepareWatchdogOnMain() }
    }

    private fun armVodPrepareWatchdogOnMain() {
        dismissPrepareTimeout()
        cancelVodPrepareWatchdogOnMain()
        if (!VodPrepareTimeoutPolicy.shouldArm(
                isLiveMode = isLiveMode,
                hasUrl = !PlayerErrorPolicy.isBlankUrl(video_url),
                waitingThirdPartySource = waitingThirdPartySource
            )
        ) return
        vodPreparePending = true
        val gen = vodPrepareWatchdogGeneration
        var rechecksUsed = 0
        var hintShown = false
        val watchdog = object : Runnable {
            override fun run() {
                if (gen != vodPrepareWatchdogGeneration) return
                vodPrepareWatchdog = null
                when (VodPrepareTimeoutPolicy.decide(
                    destroyed = destroyed,
                    finishing = isFinishing(),
                    isLiveMode = isLiveMode,
                    isPrepared = isPrepared,
                    playerError = playerError,
                    isInForeground = isInForeground,
                    isSeeking = isSeeking,
                    waitingThirdPartySource = waitingThirdPartySource,
                    rechecksUsed = rechecksUsed,
                    hintShown = hintShown
                )) {
                    VodPrepareTimeoutPolicy.Action.NONE -> Unit
                    VodPrepareTimeoutPolicy.Action.SHOW_LOADING_HINT -> {
                        hintShown = true
                        loading_text0.setText(R.string.player_prepare_wait)
                        vodPrepareWatchdog = this
                        mainHandler?.postDelayed(this,
                            VodPrepareTimeoutPolicy.VOD_PREPARE_TIMEOUT_MS - VodPrepareTimeoutPolicy.LOADING_HINT_MS)
                    }
                    VodPrepareTimeoutPolicy.Action.RECHECK -> {
                        rechecksUsed++
                        vodPrepareWatchdog = this
                        mainHandler?.postDelayed(this, VodPrepareTimeoutPolicy.RECHECK_DELAY_MS)
                    }
                    VodPrepareTimeoutPolicy.Action.SHOW_ERROR_GUIDE -> {
                        vodPreparePending = false
                        // 底层仍在准备，用户收起重试框后继续显示加载状态。
                        Logu.w(
                            "起播超时",
                            "点播准备超过 ${VodPrepareTimeoutPolicy.VOD_PREPARE_TIMEOUT_MS}ms 仍无结果，弹错误引导" +
                                "（prepared=$isPrepared error=$playerError foreground=$isInForeground seeking=$isSeeking）"
                        )
                        showErrorGuide(PlayerErrorPolicy.Kind.UNKNOWN, 0, 0, prepareTimeout = true)
                    }
                }
            }
        }
        vodPrepareWatchdog = watchdog
        mainHandler?.postDelayed(watchdog, VodPrepareTimeoutPolicy.LOADING_HINT_MS)
    }

    /** 撤掉看门狗（换代 + 从 Handler 上摘掉）。不影响 [vodPreparePending]：回前台时还要靠它重新挂。 */
    private fun cancelVodPrepareWatchdog() {
        if (Looper.myLooper() === Looper.getMainLooper()) cancelVodPrepareWatchdogOnMain()
        else CenterThreadPool.runOnUiThread { cancelVodPrepareWatchdogOnMain() }
    }

    private fun cancelVodPrepareWatchdogOnMain() {
        vodPrepareWatchdogGeneration++
        vodPrepareWatchdog?.let { mainHandler?.removeCallbacks(it) }
        vodPrepareWatchdog = null
    }

    /**
     * 直播从后台回前台 / Surface 重建后重建播放器并拉取最新流：
     * 先在主线程解绑 Surface 并摘走旧播放器，交给独立释放线程异步释放，
     * 调度线程最多等待 [PlayerSurfaceRebindPolicy.LIVE_RELEASE_WAIT_TIMEOUT_MS] 即回主线程建新播放器，
     * 避免被系统冻断/半开的旧 FLV 连接拖死在 native `stop()/release()` 里。
     */
    private fun reconnectLiveAfterBackground(reason: String) {
        if (destroyed || isFinishing || !isLiveMode) return
        val gen = ++liveReconnectGeneration
        liveWentBackground = false
        pausedByBackground = false
        liveReconnectDeferred = false
        liveUrlRefreshedInCycle = false
        playerError = false
        isPrepared = false
        isPlaying = false
        cancelPausedSurfaceRepaint(restoreVolume = false)
        cancelLivePrepareWatchdog()
        resetStallTracking()
        loadingRunnable?.let { mainHandler?.removeCallbacks(it) }
        loadingRunnable = null
        isBuffering = false
        bufferingAdvanceTicks = 0

        detachSurface()
        val oldPlayer = ijkPlayer
        ijkPlayer = null
        releaseAudioTrack()

        loading_info.visibility = View.VISIBLE
        anim_loading?.start()
        loading_text0.text = getString(R.string.uitext_playeractivity_031)
        loading_text1.text = "(≧∇≦)"
        Logu.d("直播恢复", "重建直播播放器（原因=$reason）")

        val releaseDone = CountDownLatch(1)
        if (oldPlayer != null) {
            Thread({
                try {
                    oldPlayer.stop()
                } catch (_: Throwable) {
                }
                try {
                    oldPlayer.release()
                } catch (_: Throwable) {
                } finally {
                    releaseDone.countDown()
                }
            }, "ijk-player-release").start()
        } else {
            releaseDone.countDown()
        }

        Thread({
            val releasedInTime = try {
                releaseDone.await(PlayerSurfaceRebindPolicy.LIVE_RELEASE_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                false
            }
            Logu.d("直播恢复", "旧播放器释放等待结束 released=$releasedInTime")
            runOnUiThread {
                if (destroyed || isFinishing || gen != liveReconnectGeneration) return@runOnUiThread
                if (!isInForeground) {
                    // 释放期间又退回后台：推迟到下一次 onResume 补齐，避免后台起解码器
                    liveReconnectDeferred = true
                    anim_loading?.stop()
                    return@runOnUiThread
                }
                val player = createIjkPlayerOrBail()
                if (player == null) {
                    loading_info.visibility = View.GONE
                    anim_loading?.stop()
                    return@runOnUiThread
                }
                ijkPlayer = player
                progress_history = 0L
                setDisplay()
            }
        }, "ijk-live-reconnect").start()
    }

    /**
     * 播放器报错后重新载入当前视频。
     * 之所以重建整个 IjkMediaPlayer 实例，而不是简单地 seekTo(0) + start()：IJK 出错后
     * （解码失败 / 加载失败）自身状态机已不可信，对同一实例重试往往立刻再次进入 onError。
     *
     * @param resumePositionMs 重建后从哪继续；默认取主线程维护的 [video_now]（点播续播）。
     *   直播换线路时传 0——直播要的是"最新的流位置"，不是换线路前的那个位置。
     */
    private fun retryAfterPlayerError(resumePositionMs: Long = video_now.toLong()) {
        playerError = false
        // 反馈 #511：重建要等一小段才出新实例，这段里旧的准备超时看门狗不能再判一次
        cancelVodPrepareWatchdog()
        liveReconnectGeneration++
        liveReconnectDeferred = false
        cancelPausedSurfaceRepaint(restoreVolume = false)
        cancelLivePrepareWatchdog()
        // 重建期间这条看门狗没有意义：它自己触发的重建更要撤掉，免得对着新实例再判一次
        cancelVodResumeWatchdog()
        CenterThreadPool.run {
            // 与 toggleAudioOnlyMode 一致：重建用的续播位置由调用方给定（点播默认取主线程维护的 video_now），
            // 不在这里调 ijkPlayer.currentPosition（后台线程碰 jni 且此刻播放器正要被释放）。
            val resumePosition = resumePositionMs
            runOnUiThread {
                if (destroyed || isFinishing()) return@runOnUiThread
                // 顺序：先摘状态标志，再 release，最后置空引用（理由同 toggleAudioOnlyMode）
                isPrepared = false
                isPlaying = false
                loadingRunnable?.let { mainHandler?.removeCallbacks(it) }
                loadingRunnable = null
                isBuffering = false
                bufferingAdvanceTicks = 0
                syncKeepScreenOn()
                releaseAudioTrack()
                if (ijkPlayer != null) {
                    ijkPlayer!!.stop()
                    ijkPlayer!!.release()
                    ijkPlayer = null
                }
                loading_info.visibility = View.VISIBLE
                anim_loading!!.start()
                loading_text0.text = UiText.of("重新载入")
            }
            try {
                Thread.sleep(100)
                runOnUiThread {
                    // 这 100ms 里用户可能已经退出页面：onDestroy 会 release 并置空 ijkPlayer，
                    // 此处若无守卫就会重建出一个永不释放的 native 播放器。
                    if (destroyed || isFinishing()) return@runOnUiThread
                    // 重试同样可能撞上原生库不可用（例如加载过一次成功、之后库文件被系统回收），
                    // 因此和 onCreate 一样走 helper：失败时它已提示并 finish，这里只收掉加载动画。
                    val player = createIjkPlayerOrBail()
                    if (player == null) {
                        loading_info.visibility = View.GONE
                        anim_loading!!.stop()
                        return@runOnUiThread
                    }
                    ijkPlayer = player
                    pendingInternalResumeMs = resumePosition
                    progress_history = resumePosition
                    setDisplay()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    MsgUtil.showMsg(UiText.of("重新载入失败，请重试"))
                    loading_info.visibility = View.GONE
                    anim_loading!!.stop()
                }
            }
        }
    }

    /**
     * 开播入口：地址有效才交给播放器（26.11.30，反馈 #335）。
     *
     * 以前这里是 video_url?.let { MPPrepare(it) }。地址为空串时 isOnlineVideo 判不出来，
     * 会被当成本地路径 setDataSource("")，直接吃一个 -10000 —— 用户看到的就是那句无解的
     * 「错误码：-10000」。空地址在这里就拦下，改成能看懂的引导。
     */
    private fun startPrepare(url: String?) {
        markPlayStart()
        if (!PlayerErrorPolicy.isBlankUrl(url)) {
            val u = url!!
            // 自动选流（26.12.16）：1080P 及以上先取 DASH 音视频轨道再开播；这条地址已经选过就直接开。
            if (autoDashWanted() && debugPair?.original != u && dashRouteUrl != u) {
                if (dashFetchingUrl != u) startDashRoute(u)
                return
            }
            MPPrepare(u)
            return
        }
        Logu.e(
            "ijk-err",
            PlayerErrorPolicy.describeContext(
                url, isOnlineVideo, isLiveMode, currentQuality, mid != 0L,
                PlayerErrorPolicy.WHAT_UNKNOWN, 0
            )
        )
        showErrorGuide(PlayerErrorPolicy.Kind.NO_URL, 0, 0)
    }

    /** 这条播放该不该自动走 DASH：在线点播 + 开关开着 + 清晰度不低于阈值（默认 1080P）。 */
    private fun autoDashWanted(): Boolean =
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
    private fun startDashRoute(url: String) {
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
    private fun buildDashRoute(original: String, qn: Int): DebugPair? {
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
    private fun routeFromDash(playerData: PlayerData, original: String, qn: Int): DebugPair? {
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
    private fun recordDashSupport(streams: List<com.RobinNotBad.BiliClient.model.DashVideoStream>?): List<Int> {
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
    private fun resetDashState() {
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
    private fun resolveSupportedQuality(target: Int): Int {
        val known = dashSupportedQn
        if (known != null && known.isNotEmpty()) return DashRoutingPolicy.resolveQn(target, known)
        val values = qnValueList
        if (values != null && values.isNotEmpty()) return DashRoutingPolicy.resolveQn(target, values.toList())
        return target
    }

    /**
     * 播放器 onError 的统一入口（26.11.30，反馈 #335 的 -10000）。
     *
     * 旧实现只弹一句「错误码：-10000」，用户能做的只有退出；而反馈里那句「有时可以通过多次尝试
     * 播放解决」说明这类错误多半只是分配到的线路没给数据，重新取流换个节点就恢复了。所以这里：
     * 记错误态（controlVideo 见到它会把「点播放」当重试）→ 有预算就静默重试 → 预算用完才弹引导。
     */
    private fun handlePlayerError(what: Int, extra: Int) {
        runOnUiThread { dismissPrepareTimeout() }
        // IJK 出错后可能连续回调：UI 停止每次都做，但「重试 / 引导」的决策只做第一次
        val firstError = !playerError
        playerError = true
        // 反馈 #511：出错就是这一轮准备有结论了，准备超时看门狗不用再判
        cancelVodPrepareWatchdog()
        vodPreparePending = false

        val kind = PlayerErrorPolicy.classify(
            what = what,
            extra = extra,
            isOnline = isOnlineVideo,
            hasUrl = !PlayerErrorPolicy.isBlankUrl(video_url)
        )
        // 两条日志：一条留原始错误码（与历史日志对得上），一条留现场。现场只含地址轮廓
        // （scheme/host/是否 PCDN/清晰度/登录态），不含签名与 Cookie —— 反馈里往往只有一句
        // 「错误码 -10000」，这条日志是唯一能判断"取流失败还是节点失败"的信息。
        Logu.e("ijk-err", UiText.of("播放器可能遇到错误！\n错误码：") + what + UiText.of("\n附加：") + extra)
        Logu.e(
            "ijk-err",
            PlayerErrorPolicy.describeContext(
                url = video_url,
                isOnline = isOnlineVideo,
                isLive = isLiveMode,
                quality = currentQuality,
                loggedIn = mid != 0L,
                what = what,
                extra = extra
            )
        )

        if (!destroyed) {
            runOnUiThread {
                cancelPausedSurfaceRepaint(restoreVolume = false)
                cancelLivePrepareWatchdog()
                cancelVodResumeWatchdog()
                if (isBuffering) hideBufferingOverlay(resumeDanmaku = false)
                isPlaying = false
                isBuffering = false
                syncKeepScreenOn()
                pauseOnlineTimer()
                releaseAudioTrack()
                if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
                btn_control.setImageResource(R.drawable.btn_player_play)
                // 报错后不会继续出声：焦点要还回去，否则别的应用起播会被系统判成两个应用同时出声
                abandonAudioFocus()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
                    updateMediaSessionPlaybackState()
                }
            }
        }

        if (!firstError || destroyed) return

        val canAutoRetry = PlayerErrorPolicy.isRetryableKind(kind) &&
            PlayerErrorPolicy.shouldAutoRetry(isOnlineVideo, autoRetryUsed)
        if (canAutoRetry) {
            autoRetryUsed++
            autoRetryBaselineMs = video_now.toLong()
            Logu.d("ijk-err", "自动重试 " + autoRetryUsed + "/" + PlayerErrorPolicy.MAX_AUTO_RETRY + "（" + kind + "）")
            MsgUtil.showMsg(
                getString(R.string.player_port_err_retrying, autoRetryUsed, PlayerErrorPolicy.MAX_AUTO_RETRY)
            )
            autoRetryAfterPlayerError(autoRetryUsed, kind)
        } else {
            showErrorGuide(kind, what, extra)
        }
    }

    /**
     * 静默重试：**换线路 / 重新取流**，不是拿同一条地址重建播放器。
     *
     * 为什么不能原地重建：-10000（SOURCE_REJECTED）是"这条线路不给数据"，同一串地址重建多少次
     * 都还是同一个坏节点。playurl 对同一个 cid 会给主线路 + 若干 backup_url，换一条通常就能放。
     * 所以自动重试分两档：
     *  - 第 1 次：有候选就换线，换之前先探测（1 字节 Range GET），别把重试浪费在另一个坏节点上；
     *  - 第 2 次：候选试尽，重新调 playurl 拿新分配，并按"避开已判死的 host"挑一条。
     * 直播没有"重新取流"这回事（地址来自直播接口排好的候选表），换下一条线路即等价动作。
     */
    private fun autoRetryAfterPlayerError(attempt: Int, kind: PlayerErrorPolicy.Kind = PlayerErrorPolicy.Kind.UNKNOWN) {
        if (isLiveMode) {
            switchLiveCandidate()
            return
        }

        // 记下这条线路的失败：本次播放内不再优先选它。
        // 只有 SOURCE_REJECTED 才判 host 死——那是"这台机器不吐数据"；NETWORK 类可能只是顺手断个网，
        // 把好 CDN 一起记死会让后面几次重试白白降级。
        val failedUrl = video_url.orEmpty()
        val failedHost = PlayerLineFailoverPolicy.hostOf(failedUrl)
        if (failedUrl.isNotEmpty()) videoLineTried.add(failedUrl)
        if (kind == PlayerErrorPolicy.Kind.SOURCE_REJECTED && failedHost.isNotEmpty()) videoDeadHosts.add(failedHost)

        val canSwap = PlayerLineFailoverPolicy.shouldSwitchLine(attempt, videoUrlCandidates, videoLineTried, videoDeadHosts)
        CenterThreadPool.run {
            try {
                if (canSwap && swapToWorkingLine()) return@run
                refetchAndPlay(attempt)
            } catch (e: Exception) {
                Logu.e("ijk-err", "自动重试取流失败：" + e.message)
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    showErrorGuide(PlayerErrorPolicy.Kind.UNKNOWN, 0, 0)
                }
            }
        }
    }

    /**
     * 换到另一条候选线路：挑一条探测通过的再切过去。
     *
     * 探测失败**不**判 host 死（可能只是这一条慢），只把这条 URL 记进已试表；
     * 最多探 [PlayerLineFailoverPolicy.MAX_PROBE_COUNT] 条，都探不通就交给调用方重新取流。
     *
     * @return true 表示已经切过去了，调用方不要再重新取流
     */
    private fun swapToWorkingLine(): Boolean {
        var index = PlayerLineFailoverPolicy.pickNext(videoUrlCandidates, videoLineTried, videoDeadHosts)
        var probed = 0
        while (index in videoUrlCandidates.indices && probed < PlayerLineFailoverPolicy.MAX_PROBE_COUNT) {
            val url = videoUrlCandidates[index]
            videoLineTried.add(url)
            probed++
            if (probeLine(url)) {
                Logu.d("线路换线", "第 " + probed + " 条候选探测通过，换到 " + PlayerLineFailoverPolicy.hostOf(url))
                runOnUiThread {
                    if (destroyed || isFinishing()) return@runOnUiThread
                    MsgUtil.showMsg(UiText.of(getString(R.string.player_port_line_switching)))
                    playUrlOnUi(url, null, "换线")
                }
                return true
            }
            Logu.w("线路换线", "候选线路探测失败：" + PlayerLineFailoverPolicy.hostOf(url))
            index = PlayerLineFailoverPolicy.pickNext(videoUrlCandidates, videoLineTried, videoDeadHosts)
        }
        return false
    }

    /**
     * 探测一条线路是否真的给数据：Range GET 前 1 字节，超时内拿到 200/206 才算可用。
     *
     * 为什么不能只连 TCP：-10000 时 CDN 常常"连得上但不吐数据"，必须真读一点内容。
     * 请求头与真正播放时完全一致（同一个 [headersFor]），否则 CDN 的鉴权判断会不一样。
     */
    private fun probeLine(url: String): Boolean {
        var call: Call? = null
        var response: Response? = null
        return try {
            val builder = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-0")
            headersFor(url).forEach { (key, value) -> builder.header(key, value) }
            val client = NetWorkUtil.getOkHttpInstance().newBuilder()
                .connectTimeout(PlayerLineFailoverPolicy.PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(PlayerLineFailoverPolicy.PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(PlayerLineFailoverPolicy.PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
            call = client.newCall(builder.build())
            response = call!!.execute()
            val code = response!!.code()
            val usable = code == 200 || code == 206
            Logu.d("线路换线", "探测 " + PlayerLineFailoverPolicy.hostOf(url) + " → HTTP " + code)
            usable
        } catch (e: Exception) {
            Logu.w("线路换线", "探测 " + PlayerLineFailoverPolicy.hostOf(url) + " 失败：" + e.message)
            false
        } finally {
            try { response?.close() } catch (_: Exception) { }
            try { call?.cancel() } catch (_: Exception) { }
        }
    }

    /**
     * 重新取流：再调一次 playurl 换一批地址（同一 cid 的 CDN 分配会变），
     * 然后按"避开已判死的 host"挑一条开播。
     */
    private fun refetchAndPlay(attempt: Int) {
        // 退避：立刻重连常常撞上同一个坏节点，等一会儿让调度换个分配
        Thread.sleep(PlayerErrorPolicy.retryDelayMs(attempt))
        val playerData = PlayerData()
        playerData.aid = aid
        playerData.cid = cid
        playerData.title = playerTitleRaw
        playerData.mid = mid
        playerData.uploaderMid = uploaderMid
        playerData.qn = currentQuality
        playerData.pagenames = pagenames
        playerData.cids = cids
        playerData.currentPageIndex = currentPageIndex
        if (isPgcPlayback()) {
            // 番剧/影视必须走 pgc playurl，x/player 对番剧 aid/cid 只会回 -404。
            playerData.type = PlayerData.TYPE_BANGUMI
            playerData.epid = epid
            playerData.seasonId = seasonId
            playerData.seasonType = seasonType
            PlayerApi.getBangumi(playerData)
        } else {
            PlayerApi.getVideo(playerData, false)
        }

        // 新一批地址：候选表整批换新，"已试"记录作废；死 host 表保留（换批不代表死 host 活了）
        val fresh = playerData.videoUrlCandidates
        val freshCandidates = if (fresh != null) ArrayList(fresh) else ArrayList<String>()
        val pickedIndex = PlayerLineFailoverPolicy.pickAfterRefetch(freshCandidates, videoDeadHosts)
        val nextUrl = (if (pickedIndex in freshCandidates.indices) freshCandidates[pickedIndex] else playerData.videoUrl).orEmpty()
        if (PlayerErrorPolicy.isBlankUrl(nextUrl)) {
            // 重试也拿不到地址：再重试一次是白等，直接把引导交给用户
            Logu.e("ijk-err", "自动重试拿到空地址，放弃")
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                showErrorGuide(PlayerErrorPolicy.Kind.NO_URL, 0, 0)
            }
            return
        }

        runOnUiThread {
            if (destroyed || isFinishing()) return@runOnUiThread
            if (freshCandidates.isNotEmpty()) {
                videoUrlCandidates = freshCandidates
                videoLineTried.clear()
                videoLineTried.add(nextUrl)
            }
            playUrlOnUi(nextUrl, playerData, "重新取流")
        }
    }

    /**
     * 用一条地址重建播放器并开播：换线与重新取流两条重试路径共用（必须在主线程调用）。
     */
    private fun playUrlOnUi(url: String, playerData: PlayerData?, note: String, resume: Long = video_now.toLong()) {
        if (note != "DASH") debugPair = null
        playerError = false
        // 换线/重新取流会把播放器整个换掉，回前台续播的出帧看门狗对着新实例没有意义
        cancelVodResumeWatchdog()
        // 续播位置取主线程维护的 video_now（理由同 retryAfterPlayerError）
        val currentPosition = resume

        releaseAudioTrack()
        audioTrackUrl = null // 在线取流已改变媒体来源，不复用本地旧音轨。
        val oldPlayer = ijkPlayer
        ijkPlayer = null
        dashProxy?.close()
        dashProxy = null
        // 同反馈 #117：release() 的 native 收尾（关 TLS 连接等）可能很慢，
        // 留在主线程会把「点轨道切流」卡成 ANR。stop 后交后台线程释放。
        oldPlayer?.stop()
        releaseIjkPlayerAsync(oldPlayer)

        video_url = url
        if (playerData != null && playerData.qnStrList != null && playerData.qnValueList != null) {
            qnStrList = playerData.qnStrList
            qnValueList = playerData.qnValueList
        }

        loading_info.visibility = View.VISIBLE
        anim_loading!!.start()
        loading_text0.text = UiText.of(getString(R.string.player_port_reload))
        isPrepared = false
        isPlaying = false

        ijkPlayer = createIjkPlayerOrBail() ?: return
        progress_history = currentPosition
        Logu.d("线路换线", "重试开播（" + note + "）：" + PlayerLineFailoverPolicy.hostOf(url))
        setDisplay()
    }

    /**
     * 重试用尽后的引导：一句人话 + 至多三个动作（重试 / 换清晰度 / 退出）。
     *
     * 之前这里只有一句「错误码：-10000」，等于把排查丢给用户。现在至少说清"是什么问题、还能做什么"；
     * 入口集合交给 PlayerErrorPolicy 决定（直播与本地没有换清晰度，单档视频也不给这种假选项）。
     */
    private fun showErrorGuide(kind: PlayerErrorPolicy.Kind, what: Int, extra: Int, prepareTimeout: Boolean = false) {
        if (destroyed || isFinishing()) return
        // 反馈 #511：引导已经给出，这一轮准备不再等结果
        vodPreparePending = false
        cancelVodPrepareWatchdog()
        runOnUiThread {
            if (destroyed || isFinishing() || retryGuideShown) return@runOnUiThread
            if (prepareTimeout && (isPrepared || playerError || !isInForeground)) return@runOnUiThread
            retryGuideShown = true

            val head = if (prepareTimeout) getString(R.string.player_prepare_retry) else when (kind) {
                PlayerErrorPolicy.Kind.NO_URL -> getString(R.string.player_port_err_msg_no_url)
                PlayerErrorPolicy.Kind.NO_FILE -> getString(R.string.player_port_err_msg_no_file)
                PlayerErrorPolicy.Kind.SOURCE_REJECTED -> getString(R.string.player_port_err_msg_source)
                PlayerErrorPolicy.Kind.NETWORK -> getString(R.string.player_port_err_msg_network)
                PlayerErrorPolicy.Kind.DECODE -> getString(R.string.player_port_err_msg_decode)
                PlayerErrorPolicy.Kind.UNKNOWN -> getString(R.string.player_port_err_msg_unknown)
            }
            val lines = mutableListOf(head)
            // what 才是用户与日志里看到的「错误码」（-10000 就在这一位），extra 是附加码
            val code = if (what != 0) what else extra
            if (code != 0) lines.add(getString(R.string.player_port_err_code, code))
            if (autoRetryUsed > 0) lines.add(getString(R.string.player_port_err_retried, autoRetryUsed))
            if (!prepareTimeout && isOnlineVideo && mid == 0L) lines.add(getString(R.string.player_port_err_login_hint))

            val actions = PlayerErrorPolicy.guideActions(isOnlineVideo, isLiveMode, qnValueList?.size ?: 0)
            val items = actions.map {
                when (it) {
                    PlayerErrorPolicy.Action.RETRY -> getString(R.string.player_port_err_action_retry)
                    PlayerErrorPolicy.Action.SWITCH_QUALITY -> getString(R.string.player_port_err_action_quality)
                    PlayerErrorPolicy.Action.EXIT -> getString(R.string.player_port_err_action_exit)
                }
            }

            val guide = TerminalDialog.actionList(
                this,
                getString(if (prepareTimeout) R.string.player_prepare_wait else R.string.player_port_err_title),
                lines.joinToString("\n"),
                items
            ) { index ->
                when (actions[index]) {
                    PlayerErrorPolicy.Action.RETRY -> {
                        // 用户主动重试：预算是新的，否则点一下又立刻弹回这个弹窗
                        autoRetryUsed = 0
                        retryGuideShown = false
                        retryAfterPlayerError()
                    }
                    PlayerErrorPolicy.Action.SWITCH_QUALITY -> {
                        autoRetryUsed = 0
                        retryGuideShown = false
                        showQualitySelectorCard()
                    }
                    PlayerErrorPolicy.Action.EXIT -> finish()
                }
            }
            if (prepareTimeout) {
                prepareTimeoutDialog = guide
                guide.setOnDismissListener {
                    if (prepareTimeoutDialog === guide) {
                        prepareTimeoutDialog = null
                        retryGuideShown = false
                    }
                }
            }
            guide.show()
        }
    }

    /** 只收起慢加载提示，避免误关真正的播放错误。 */
    private fun dismissPrepareTimeout() {
        val guide = prepareTimeoutDialog ?: return
        prepareTimeoutDialog = null
        retryGuideShown = false
        guide.dismiss()
    }

    @SuppressLint("SetTextI18n")
    fun changeVolume(addOrCut: Boolean) {
        // 短按音量键仍按老行为调系统媒体音量 ±1 档：手表上单手握持时短按最顺手，
        // 改成 1% 步进会出现「按十下才动一格」的体感倒退；细调走长按弹出的无极调音滑条。
        // 唯一要兜的坑：增益被拉到 0% 时系统音量再大也没声，用户会以为播放器坏了 ——
        // 所以短按「音量+」顺手把软件增益救回默认 100%（与手机上「音量+ 解除静音」的直觉一致）。
        // 用户自己按了音量键：静音播放置零的系统音量先还回去（否则按「音量+」也听不见），
        // 同时放弃「退出时还原」——音量从此归用户自己管
        restoreMutedSystemVolume(dropOnFailure = true)
        volumeTouchedByUser = true
        if (addOrCut && PlayerVolumePolicy.isMuted(volumeGainPercent)) {
            volumeGainPercent = PlayerVolumePolicy.DEFAULT_PERCENT
            persistVolumeGain()
            applyVolumeGain()
            syncVolumePanel()
        }
        var volumeNow = audioManager!!.getStreamVolume(AudioManager.STREAM_MUSIC)
        val volumeMax = audioManager!!.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val volumeNew = volumeNow + (if (addOrCut) 1 else -1)
        if (volumeNew in 0..volumeMax) {
            audioManager!!.setStreamVolume(AudioManager.STREAM_MUSIC, volumeNew, 0)
            volumeNow = volumeNew
        }
        val show = (volumeNow.toFloat() / volumeMax.toFloat() * 100).toInt()

        text_volume.visibility = View.VISIBLE
        text_volume.text = UiText.fmt(UiText.of("音量：%1\$s%%"), show)
        // 听视频模式下提示要让开卡片（反馈 #426）
        applyVolumeHintOffset()

        text_volume.removeCallbacks(hideVolume)
        text_volume.postDelayed(hideVolume, 3000)
        autohideReset()
        // #41：短按音量键可能正好把系统媒体音量从 0 调上来（或调到 0）。
        // 外挂音轨的播放/暂停要当场跟上，别等 250ms 定时器那一轮——用户能听出这个延迟。
        syncExternalAudioPlayback()
    }

    private val hideVolume = Runnable { text_volume.visibility = View.GONE }

    // ==================== 无极调音（软件增益 0~100%） ====================

    /**
     * 读存档、接线滑条，只在 onCreate 调一次。
     *
     * 存档值来自 SharedPreferences，旧版本/被手改过都可能是脏值，统一走
     * [PlayerVolumePolicy.sanitize] 钳到 0~100 再用于播放。
     */
    private fun initVolumePanel() {
        // 走 PlayerVolumeStore：旧线性曲线下的存档会在这里按响度不变迁移到分贝曲线
        volumeGainPercent = PlayerVolumeStore.loadPercent()
        // 静音起播只影响这一次：增益压到 0（或系统音量归零），存档一个字都不动
        if (silentStart) volumeGainPercent = beginSilentStart()
        // 数值微调开着时才可点百分比数字，标题里点明这件事——手表上没有别的入口能提示
        text_volume_title.text = if (volumeKeyAdjustEnabled())
            UiText.of("无极调音（点数字可直接输入）") else UiText.of("无极调音")
        seekbar_volume.max = PlayerVolumePolicy.MAX_PERCENT
        syncVolumePanel()

        seekbar_volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                // 用户亲手拖了滑条：静音播放置零的系统音量先还回去（否则拉到顶也没声），音量从此归他管
                restoreMutedSystemVolume(dropOnFailure = true)
                volumeTouchedByUser = true
                volumeGainPercent = PlayerVolumePolicy.clampPercent(progress)
                text_newvolume.text = volumePercentText(volumeGainPercent)
                applyVolumeGain()
                // 拖动过程中不落盘（1% 一档会连写几十次存储），只把自动收起往后推
                layout_volume.removeCallbacks(hideVolumePanel)
                layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_AUTO_HIDE_MS)
                // 同步把控制栏的自动隐藏计时推后：否则控制栏 4s 一到 hidecon 会连面板一起收掉，
                // 正拖着滑条时面板突然消失。
                autohideReset()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                layout_volume.removeCallbacks(hideVolumePanel)
                autohideReset()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                persistVolumeGain()
                layout_volume.removeCallbacks(hideVolumePanel)
                layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_HIDE_AFTER_TRACK_MS)
            }
        })

        // 点面板空白处关闭（与 layout_speed 同款交互），关闭时把当前百分比落盘。
        layout_volume.setOnClickListener { hideVolumePanel.run() }
        // 点百分比数字直接打数值（0~100）：滑条一格 1%、方向键要按几十下，输入最快
        text_newvolume.setOnClickListener {
            if (volumeKeyAdjustEnabled()) showVolumeInputDialog()
        }

        // 「仅蓝牙」档（反馈 #460）：耳机插上/拔掉要当场重算。不重算的话，拔掉耳机那一刻
        // 「该不该出声」的判断还停在旧状态上——正是这个档位想避免的外放。
        audioDeviceCallback = BluetoothOutput.watch(this) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) applyVolumeGain()
            }
        }
        applyVolumeGain()
    }

    /** 面板上的百分比文案。先内联，等文案统一进 strings.xml 后再换资源。 */
    private fun volumePercentText(percent: Int): CharSequence =
        UiText.fmt(UiText.of("%1\$s%%"), percent)

    /** 把 [volumeGainPercent] 同步到滑条/文字（打开面板、静音救回、初始化都走这里）。 */
    private fun syncVolumePanel() {
        if (!::seekbar_volume.isInitialized) return
        seekbar_volume.progress = volumeGainPercent
        text_newvolume.text = volumePercentText(volumeGainPercent)
    }

    /**
     * 把百分比增益同时打到两路音频上。
     *
     * ijk 的 `setVolume` 是解码后的采样级线性乘算（0.0~1.0），与系统媒体音量是两层：
     * 系统音量决定整机声音大小，这里决定播放器自己的输出电平，最终是两者相乘。它只对**当前播放器实例**
     * 生效：换清晰度/切 P/出错重试都会重建 IjkMediaPlayer（见 [retryAfterPlayerError]），所以
     * onPrepared 里必须再调一次（见 [onPrepared] 末尾）。
     * 本地 DASH 视频还会额外起一条 `android.media.MediaPlayer` 外部音轨（见 [initAudioTrack]），
     * 那条也要一起调，否则会出现「视频有声、音轨没声」的一半静音。
     */
    private fun applyVolumeGain() {
        // 声音输出档（反馈 #460）：静音 / 仅蓝牙未连接时下发 0，但 volumeGainPercent 这个
        // 「用户意图」不动——切回正常档要能原样恢复。
        val percent = PlaybackVolumeMode.effectivePercent(this, volumeGainPercent)
        val gain = PlayerVolumePolicy.percentToGain(percent)
        try {
            ijkPlayer?.setVolume(gain, gain)
        } catch (e: Exception) {
            Logu.e("无极调音", "设置播放器增益失败：${e.message}")
        }
        try {
            audioPlayer?.setVolume(gain, gain)
        } catch (e: Exception) {
            Logu.e("无极调音", "设置外部音轨增益失败：${e.message}")
        }
        // 增益变了，外挂音轨该起还是该停也跟着变（静音 → 暂停；解静音 → 对齐后起播）
        syncExternalAudioPlayback()
    }

    /**
     * 此刻用户是否听不见：软件增益 0% **或** 系统媒体音量为 0。
     *
     * 判据在 [AudioSeekVolumePolicy.isSilent]，这里只负责取数。取不到系统音量
     * （`audioManager` 还没初始化/异常）时按"不静音"处理（传 [Int.MAX_VALUE]），
     * 免得因为一次读失败把外挂音轨永久停掉。
     */
    private fun isAudiblySilent(): Boolean {
        val systemVolume = try {
            audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: Int.MAX_VALUE
        } catch (e: Exception) {
            Int.MAX_VALUE
        }
        // 同样要看声音输出档：静音档下软件增益可能还是 60%，但此刻一个字都听不见
        return AudioSeekVolumePolicy.isSilent(PlaybackVolumeMode.effectivePercent(this, volumeGainPercent), systemVolume)
    }

    /**
     * #41：把外挂音轨的**播放/暂停状态**校正到"该不该出声"上。
     *
     * 不变式：外挂音轨只在「真的能听见」且「视频在播」时运行；静音时直接暂停。
     * 这样在静音状态下拖进度条，`audioPlayer.seekTo` 落在一个暂停的播放器上，
     * 不存在"seek 时重建输出缓冲、音量被重置回 1.0 而漏出一声"的窗口。
     *
     * 幂等，可以在 250ms 定时器里每轮调；状态已经一致时什么都不做。
     */
    private fun syncExternalAudioPlayback() {
        val player = audioPlayer ?: return
        val action = AudioSeekVolumePolicy.actionFor(
            silent = isAudiblySilent(),
            // 外放提醒弹窗挂起期间（反馈 #501）外挂音轨同样不许起播。
            playbackWanted = isPlaying && isPrepared && !awaitingSpeakerConfirm,
            audioRunning = externalAudioRunning
        )
        when (action) {
            AudioSeekVolumePolicy.AudioAction.PAUSE -> {
                try {
                    player.pause()
                    externalAudioRunning = false
                    Logu.d("AudioTrack", "静音，暂停外部音轨")
                } catch (e: Exception) {
                    Logu.e("AudioTrack", "暂停外部音轨失败：${e.message}")
                }
            }
            AudioSeekVolumePolicy.AudioAction.START -> {
                try {
                    // 静音期间音轨停着、视频在走，位置早已落后：先对齐再起播，否则解静音后
                    // 先放出半秒旧声音、再被漂移校正拽回去（听感是"解开静音先乱一下"）。
                    if (AudioSeekVolumePolicy.shouldResyncBeforeStart(player.currentPosition, video_now)) {
                        player.seekTo(video_now)
                        Logu.d("AudioTrack", "起播前对齐音轨到 $video_now")
                    }
                    player.start()
                    externalAudioRunning = true
                    // 刚 seek/起播，压住 800ms 漂移校正窗口（与 seekToVideo 同一个常量）
                    audioResyncSuppressMs = android.os.SystemClock.elapsedRealtime() + AUDIO_RESYNC_COOLDOWN_MS
                    Logu.d("AudioTrack", "恢复外部音轨")
                } catch (e: Exception) {
                    Logu.e("AudioTrack", "恢复外部音轨失败：${e.message}")
                }
            }
            AudioSeekVolumePolicy.AudioAction.NONE -> Unit
        }
    }

    /** 落盘当前百分比。拖动过程中不写，松手/关闭面板时各写一次。 */
    private fun persistVolumeGain() {
        // 静音起播压出来的 0% 不是用户的选择：他没动过调音就不许写存档，
        // 否则「这一次静音」会变成「以后每次播放都静音」
        if (!SilentPlayPolicy.shouldPersistGain(silentStart, volumeTouchedByUser)) {
            audioDiagLog("gain-skipped")
            return
        }
        // 完全静音档下不落盘（反馈 #460）：这时下发的是 0%，把 0 存进去等于把用户原来的
        // 增益抹掉，切回「正常」就再也没声了。静音只是「现在不出声」，不是「音量是 0」。
        if (PlaybackVolumeMode.isSilenced(this)) return
        PlayerVolumeStore.storePercent(volumeGainPercent)
        audioDiagLog("gain-saved")
    }

    /** 静音起播只提示一次：告知用户从长按音量按钮调回声音。 */
    private fun showSilentStartHintIfNeeded() {
        if (!silentStart || silentHintShown || !::text_volume.isInitialized) return
        silentHintShown = true
        text_volume.visibility = View.VISIBLE
        text_volume.text = UiText.of("静音播放中，长按音量按钮可调节")
        applyVolumeHintOffset()
        text_volume.removeCallbacks(hideVolume)
        text_volume.postDelayed(hideVolume, 4000)
    }

    /** 未连耳机外放提醒（反馈 #501）：在首次准备就绪且即将出声前拦截，供用户三选一。 */
    private fun showSpeakerWarnDialog(audioState: AudioOutputDetector.AudioState) {
        if (destroyed || isFinishing) return
        runCatching { speakerWarnDialog?.dismiss() }
        val pct = SpeakerWarnPolicy.volumePercentOrNull(audioState.systemVolume, audioState.systemVolumeMax)
        val message = if (pct != null) {
            getString(R.string.dialog_speaker_warn_message_vol, pct)
        } else {
            getString(R.string.dialog_speaker_warn_message)
        }
        val items = listOf(
            getString(R.string.dialog_speaker_warn_mute),
            getString(R.string.dialog_speaker_warn_continue),
            getString(R.string.dialog_speaker_warn_cancel)
        )
        var picked = false
        val dialog = TerminalDialog.actionList(
            this,
            getString(R.string.dialog_speaker_warn_title),
            message,
            items
        ) { index ->
            picked = true
            awaitingSpeakerConfirm = false
            speakerWarnDialog = null
            if (destroyed || isFinishing) return@actionList
            when (SpeakerWarnPolicy.choiceAt(index)) {
                SpeakerWarnPolicy.Choice.MUTE_PLAY -> {
                    silentStart = true
                    volumeGainPercent = beginSilentStart()
                    syncVolumePanel()
                    applyVolumeGain()
                    showSilentStartHintIfNeeded()
                    if (isLiveMode || hasDanmaku) danmakuManager?.start(video_now.toLong())
                    playerResume()
                }
                SpeakerWarnPolicy.Choice.CONTINUE -> {
                    if (isLiveMode || hasDanmaku) danmakuManager?.start(video_now.toLong())
                    playerResume()
                }
                SpeakerWarnPolicy.Choice.CANCEL -> finish()
            }
        }
        dialog.setOnCancelListener {
            if (!picked) {
                awaitingSpeakerConfirm = false
                speakerWarnDialog = null
                if (!destroyed && !isFinishing) finish()
            }
        }
        speakerWarnDialog = dialog
        dialog.show()
    }

    /**
     * 长按音量 +/- 打开无极调音滑条。
     *
     * 短按仍调系统音量（见 [changeVolume]）。面板不会常驻：4s 无操作或松手 1.2s 后收起，
     * 手表屏幕小，弹层挡画面。
     */
    private fun showVolumePanel() {
        if (destroyed || !::layout_volume.isInitialized) return
        syncVolumePanel()
        layout_volume.visibility = View.VISIBLE
        layout_volume.removeCallbacks(hideVolumePanel)
        layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_AUTO_HIDE_MS)
        // 「调音时暂停视频」（设置项，默认开）：面板挡着画面、片子还在走，用户在动态的声音里
        // 根本听不准这一档和上一档的差别。恢复统一放在收起面板时（见 hideVolumePanelNow）。
        if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_VOLUME_PAUSE_VIDEO, true) &&
            !pausedByVolumePanel && isPlaying
        ) {
            pausedByVolumePanel = true
            playerPause()
        }
        autohideReset()
    }

    /** 收起面板并落盘。用 `layout_volume` 这个 View 投递，onDestroy 才可以用同一个 View 移除。 */
    private val hideVolumePanel = Runnable { hideVolumePanelNow() }

    private fun hideVolumePanelNow() {
        if (!::layout_volume.isInitialized) return
        layout_volume.removeCallbacks(hideVolumePanel)
        layout_volume.visibility = View.GONE
        persistVolumeGain()
        // 为听准音量而暂停的，收起面板就把播放还回去；页面已销毁时不能再碰播放器
        if (pausedByVolumePanel) {
            pausedByVolumePanel = false
            if (!destroyed) playerResume()
        }
    }

    /** 无操作自动收起时长（毫秒）。 */
    private val VOLUME_PANEL_AUTO_HIDE_MS = 4_000L

    /** 松手后多久收起（毫秒）：留一点时间让用户看到调完的百分比。 */
    private val VOLUME_PANEL_HIDE_AFTER_TRACK_MS = 1_200L

    // ==================== 静音播放 / 音量微调（26.12.08） ====================

    /** 调音面板此刻是否开着：按键微调只在这时接管音量键。 */
    private fun isVolumePanelVisible(): Boolean =
        ::layout_volume.isInitialized && layout_volume.visibility == View.VISIBLE

    /** 设置项「调音支持按键/数值微调」是否打开（默认开）。 */
    private fun volumeKeyAdjustEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_VOLUME_KEY_ADJUST, true)

    /**
     * 静音起播：按设置里的「静音播放方式」决定这一次怎么静音，返回本次该用的软件增益。
     *
     * - 无极调音置零（默认）：增益压到 0%，系统音量不动 —— 只静本应用，退出播放页无需还原。
     * - 系统音量置零：把整机媒体音量压到 0 —— 连外挂音轨、系统提示音一起静。原值记在
     *   [MediaVolumeRestorer]，离开本页还原，进程被杀由启动兜底。
     * - 置零失败（部分机型/专注模式会拒绝写音量）退回软件增益，不让「静音播放」变成没反应。
     */
    private fun beginSilentStart(): Int {
        val mode = SilentPlayPolicy.normalizeMode(
            SharedPreferencesUtil.getString(SettingsKeys.PLAYER_MUTE_MODE, SilentPlayPolicy.DEFAULT_MODE)
        )
        if (mode == SilentPlayPolicy.MODE_SYSTEM && muteSystemVolumeForStart()) {
            // 系统音量已经归零，增益就保持存档值：退出时还原音量即为「原样还回去」
            return PlayerVolumeStore.loadPercent()
        }
        return SilentPlayPolicy.SILENT_PERCENT
    }

    /** 把整机媒体音量置零；成功时记下原值待还原，失败由调用方退回软件增益。 */
    private fun muteSystemVolumeForStart(): Boolean {
        val manager = audioManager ?: return false
        return try {
            val saved = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            mutedSystemVolume = saved
            // 置零成功之后才记：反过来的顺序（参考实现）会让一次失败的置零留下「该还原」
            // 的记录，退出时反而去改用户的音量
            MediaVolumeRestorer.remember(saved)
            Logu.d("静音播放", "系统媒体音量置零，原值 $saved")
            true
        } catch (t: Throwable) {
            Logu.e("静音播放", "系统媒体音量置零失败，退回软件增益：${t.message}")
            mutedSystemVolume = -1
            false
        }
    }

    /**
     * 还原被「静音播放」置零的系统媒体音量。
     *
     * 调用点三个：离开播放页（onDestroy）、用户自己动了音量（放弃接管）、启动兜底
     * （见 [MediaVolumeRestorer.restoreIfPending]）。
     *
     * @param dropOnFailure 写失败时是否也把落盘记录丢掉：用户已接手音量时丢（否则下次启动
     *   会突然改他的音量），正常退出时留（下次启动还能再试一次）。
     */
    private fun restoreMutedSystemVolume(dropOnFailure: Boolean = false) {
        val target = mutedSystemVolume
        if (target < 0) return
        mutedSystemVolume = -1
        val restored = try {
            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            true
        } catch (t: Throwable) {
            Logu.e("静音播放", "系统媒体音量还原失败：${t.message}")
            false
        }
        if (restored) {
            MediaVolumeRestorer.clear()
            Logu.d("静音播放", "系统媒体音量还原到 $target")
        } else if (dropOnFailure) {
            MediaVolumeRestorer.clear()
        }
    }

    /**
     * 音量键微调软件增益（±1%）。返回 true = 按键已被消费，不再交给系统去改系统音量。
     *
     * 只在「调音面板开着 + 设置项打开」时接管：面板没开时音量键保持老行为（短按调系统音量、
     * 长按弹面板），手表上盲按音量键的肌肉记忆不能破。
     */
    private fun adjustGainByKey(keyCode: Int): Boolean {
        if (!isVolumePanelVisible() || !volumeKeyAdjustEnabled()) return false
        val step = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> PlayerVolumePolicy.FINE_STEP_PERCENT
            KeyEvent.KEYCODE_VOLUME_DOWN -> -PlayerVolumePolicy.FINE_STEP_PERCENT
            else -> return false
        }
        // 静音播放置零的系统音量先还回去，否则按「音量+」也听不见
        restoreMutedSystemVolume(dropOnFailure = true)
        volumeTouchedByUser = true
        volumeGainPercent = PlayerVolumePolicy.clampPercent(volumeGainPercent + step)
        applyVolumeGain()
        persistVolumeGain()
        syncVolumePanel()
        layout_volume.removeCallbacks(hideVolumePanel)
        layout_volume.postDelayed(hideVolumePanel, VOLUME_PANEL_AUTO_HIDE_MS)
        autohideReset()
        return true
    }

    /**
     * 点面板上的百分比直接输入 0~100。
     *
     * 复用 [TerminalDialog.input]：主题色、数字键盘、按钮位置这些它已经统一处理过，
     * 不必在这里再写一个一次性的输入弹窗。
     */
    private fun showVolumeInputDialog() {
        if (destroyed) return
        TerminalDialog.input(
            this,
            title = UiText.of("无极调音"),
            hint = getString(R.string.text_player_volume_input_hint),
            initialText = volumeGainPercent.toString(),
            maxLength = 3,
            digitsOnly = true,
            confirmText = UiText.of("确定"),
            cancelText = UiText.of("取消"),
            // 解析失败不关窗、不丢已输入的文本（界面一致性审查 D10）
            validate = { text ->
                if (text.toIntOrNull() == null) UiText.of("请输入 0~100 的数值") else null
            }
        ) { text ->
            val percent = text.toIntOrNull() ?: return@input
            // 用户亲手写的数：静音起播的 0% 从此作废，按他的意思落盘
            restoreMutedSystemVolume(dropOnFailure = true)
            volumeTouchedByUser = true
            volumeGainPercent = PlayerVolumePolicy.clampPercent(percent)
            applyVolumeGain()
            persistVolumeGain()
            syncVolumePanel()
        }.show()
    }

    /**
     * 手动旋转（「旋转按钮」+ `dev_player_rotate_software` 打开时走这条）。
     *
     * 软件旋屏不改窗口方向，只把 `root_layout` 转 90° 并互换逻辑宽高，
     * 所以尺寸计算必须走 [PlayerScreenMetricsPolicy.screenSize]（真旋转时**不能**再互换，
     * 那种情况 `DisplayMetrics` 本身已经是横屏值）。
     */
    /**
     * 「显示方式」设置现在是否要求用 TextureView。
     *
     * 存档是**字符串**（设置页「显示方式」按字符串写 `"TextureView"` / `"SurfaceView"`），
     * 以前这里按布尔读，`SharedPreferencesUtil` 把类型转换异常吞成默认值，于是这个开关从来没生效过。
     * 取值口径统一在 [PlayerDisplayModePolicy] 里（纯函数、有单测）。
     */
    private fun usesTextureView(): Boolean =
        PlayerDisplayModePolicy.useTextureView(
            SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DISPLAY, ""),
            Build.VERSION.SDK_INT
        )

    /**
     * 给 TextureView 的画面加一个万分之一缩放的偏置（4.x 最近邻采样对策，见 [TextureFilterPolicy]）。
     *
     * 开关在设置页「播放器兼容 → 纹理线性过滤」，回播放页 onResume 重放一次即生效；
     * 关掉时把变换清回空，避免残留裁边。
     *
     * 可以整体覆盖纹理变换：软件旋屏转的是根布局（applySoftwareRotationLayout 里对纹理只 postRotate(0f)），
     * 纹理这一层本来就没有别的变换要保留。调用顺序也必须排在本类几何重排之后
     * （onResume 里排在 reapplyVideoGeometry 后面），否则会被那一轮重排里的空旋转冲掉。
     */
    private fun applyTextureFilterBias() {
        val view = textureView ?: return
        val scale = TextureFilterPolicy.scaleFactor(
            SharedPreferencesUtil.getBoolean(
                SettingsKeys.PLAYER_TEXTURE_LINEAR_FILTER,
                TextureFilterPolicy.defaultEnabled(Build.VERSION.SDK_INT)
            ),
            Build.VERSION.SDK_INT,
            true
        )
        if (scale == 1f) {
            // setTransform(null) = 不做任何变换
            view.setTransform(null)
            return
        }
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val matrix = Matrix()
        if (w > 0f && h > 0f) matrix.setScale(scale, scale, w / 2f, h / 2f)
        else matrix.setScale(scale, scale)
        view.setTransform(matrix)
        Logu.v("texturefilter", "4.x 纹理过滤偏置: scale=" + scale + ", 画面 " + w + "x" + h)
    }

    private fun softwareRotate() {
        refreshScreenMetrics(swapIfSoftwareLandscape = true)

        if (isPrepared && !destroyed)
            runOnUiThread {
                applySoftwareRotationLayout()
                // 软件旋屏转的是根布局，只有纹理视图会跟着转（判据在 PlayerSoftwareRotatePolicy）；
                // 用的还是表面视图时，这里直接把「显示方式」写成纹理视图，用户下次进播放器就真的能横过来。
                // 刻意不在播放中重建视频控件——换一次 surface 要黑屏/闪断，代价比「等一次重进」大。
                // enabled 传 true：softwareRotate() 只从旋转按钮进，那条分支已经确认兼容方案是开着的。
                if (PlayerSoftwareRotatePolicy.needsTextureViewSwitch(true, usesTextureView())) {
                    SharedPreferencesUtil.putString(
                        SettingsKeys.PLAYER_DISPLAY,
                        PlayerDisplayModePolicy.valueOf(true)
                    )
                    MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_rotate_switch_texture)))
                }
            }
        changeVideoSize()
    }

    /**
     * 点旋转后把「为什么转了 / 为什么没转」一次写全，对着日志就能判断是不是系统锁了自动旋转。
     *
     * 只查系统特性（[PackageManager.FEATURE_SENSOR_ACCELEROMETER]），不注册传感器、也不监听方向变化。
     */
    private fun logRotateDecision(softwareRotateEnabled: Boolean) {
        Logu.d(
            "screen",
            "rotate target=" + (if (screen_landscape) "landscape" else "portrait") +
                " software=" + softwareRotateEnabled +
                " textureView=" + usesTextureView() +
                " requestedOrientation=" + requestedOrientation +
                " config=" + resources.configuration.orientation +
                " rotation=" + windowManager.defaultDisplay.rotation +
                " accelerometer=" + packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER)
        )
    }

    /**
     * 把当前屏幕尺寸重新读一遍。
     *
     * @param swapIfSoftwareLandscape 只有软件旋屏横屏态才互换宽高（见 [softwareRotate]）；
     *   其它调用点（回前台、Surface 重建）传 false——真旋转后 `DisplayMetrics` 已经是横屏值。
     */
    private fun refreshScreenMetrics(swapIfSoftwareLandscape: Boolean) {
        val displayMetrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(displayMetrics)
        val softwareLandscape = swapIfSoftwareLandscape &&
                screen_landscape &&
                SharedPreferencesUtil.getBoolean("dev_player_rotate_software", false)
        val size = PlayerScreenMetricsPolicy.screenSize(
            displayMetrics.widthPixels,
            displayMetrics.heightPixels,
            softwareLandscape
        )
        if (PlayerScreenMetricsPolicy.changed(screen_width, screen_height, size)) {
            Logu.d("screen", "屏幕尺寸更新 ${screen_width}x${screen_height} -> ${size.width}x${size.height}")
        }
        screen_width = size.width
        screen_height = size.height
    }

    /**
     * 按当前 [screen_landscape] 与 [screen_width]/[screen_height] 摆放软件旋屏的根布局。
     *
     * 只做布局，不提示、不重算画面尺寸：回前台时也要重放一次（Surface 重建后根布局可能被
     * 系统重置），但那时候弹「请切换为 TextureView」纯属骚扰。
     */
    private fun applySoftwareRotationLayout() {
        val rootLayout = findViewById<ViewGroup>(R.id.root_layout)
        val params = rootLayout.layoutParams
        params.width = screen_width
        params.height = screen_height
        rootLayout.layoutParams = params
        rootLayout.pivotX = 0f
        rootLayout.pivotY = 0f
        rootLayout.x = if (screen_landscape) screen_height.toFloat() else 0f
        rootLayout.rotation = if (screen_landscape) 90f else 0f
        if (textureView != null) {
            val matrix = Matrix()
            textureView!!.getTransform(matrix)
            matrix.postRotate(0f)
            textureView!!.setTransform(matrix)
        }
    }

    /**
     * #31：回前台/画面重建时重新应用画面几何（屏幕尺寸 → 旋转布局 → 画面宽高比与居中）。
     *
     * 现象：点开视频、**载入中**退到后台（不杀进程）再回来，画面比例变怪。
     * 根因：画面区域不是 layout 自适应，而是 `onPrepared`/`onConfigurationChanged` 时用
     * `videoWidth/videoHeight` + `screen_width/height` 手算一次 `layout_video` 的宽高；
     * `onResume` 从来不算，回来后 Surface 重建、窗口几何也可能已经不是当时那份，
     * 布局却仍停在旧计算上（见 [PlayerScreenMetricsPolicy] 的类注释）。
     *
     * 幂等：尺寸没变时 `changeVideoSize` 只是重写一次相同的 LayoutParams，
     * 不会引起可见跳动；也不碰播放状态（后台播放、MediaSession、切清晰度都不受影响）。
     */
    private fun reapplyVideoGeometry() {
        if (destroyed) return
        // findview() 在异步 inflate 回调里才跑，onResume 可能先到：布局还没就绪就先别动
        if (!::layout_video.isInitialized || !::layout_control.isInitialized) return
        refreshScreenMetrics(swapIfSoftwareLandscape = true)
        if (screen_landscape && SharedPreferencesUtil.getBoolean("dev_player_rotate_software", false)) {
            applySoftwareRotationLayout()
        }
        changeVideoSize()
    }

    /** 画面当前是否处于缩放状态。判据在 [PlayerZoomPolicy]，不要改读手势标志。 */
    private fun isVideoZoomed(): Boolean =
        PlayerZoomPolicy.isZoomed(layout_video.scaleX, layout_video.scaleY)

    /**
     * 放大按钮：未放大时放大到 [PlayerZoomPolicy.BUTTON_SCALE]（2 倍），已放大时复原。
     *
     * 判据用 [isVideoZoomed]（画面真实比例），所以用户先用手势捏到 3 倍再点按钮，点的语义仍是
     * 「复原」——按钮图标也是按这个状态画的，两处不会各说各话。
     *
     * 设置里关掉「手势缩放」时整页缩放都不可用（手势链路根本没建），这里给一句提示后什么都不做：
     * 不给按钮单独开一条「关掉设置也能放大」的后门。
     */
    private fun toggleVideoZoom() {
        if (!::layout_video.isInitialized) return
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true)) {
            MsgUtil.showMsg(getString(R.string.msg_player_zoom_disabled))
            return
        }
        if (isVideoZoomed()) {
            layout_video.scaleX = PlayerZoomPolicy.MIN_SCALE
            layout_video.scaleY = PlayerZoomPolicy.MIN_SCALE
            layout_video.x = video_origX
            layout_video.y = video_origY
        } else {
            val scale = PlayerZoomPolicy.clampScale(PlayerZoomPolicy.toggleTarget(false))
            layout_video.scaleX = scale
            layout_video.scaleY = scale
            // 放大后边界半径不再为 0，先把位移夹一次，免得「拖到边上的 1 倍画面」直接放大后露黑边
            clampVideoOffset()
        }
        refreshZoomIcon()
    }

    /**
     * 按当前缩放状态换放大按钮的图标：未放大是「放大镜 + 加号」，已放大是「放大镜 - 减号」。
     *
     * 只改图标、不改显隐：按钮显不显示由用户布局决定（见 PlayerButtons.Button.overflowHidden）。
     * 状态没变就直接返回，见 [zoomIconZoomed]。
     */
    private fun refreshZoomIcon() {
        if (!::btn_zoom.isInitialized || !::layout_video.isInitialized) return
        val zoomed = isVideoZoomed()
        if (zoomIconZoomed == zoomed) return
        zoomIconZoomed = zoomed
        btn_zoom.setImageResource(if (zoomed) R.drawable.ic_player_zoom_on else R.drawable.ic_player_zoom)
    }

    // ==================== 缩放诊断（反馈 #128 / #102） ====================
    // 观测代码只在这里和触摸链的几个 if 里，判读与拼装全在 PlayerZoomDiagnostics（纯函数、有单测）。
    // 开关没开时这些函数连字符串都不拼，只有一次 SharedPreferences 读取。

    /** 诊断开关：沿用「互动视频调试」，不新造开关。 */
    private fun zoomDiagOn(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_INTERACTION_DEBUG, false)

    private fun zoomDiagVisibility(view: View): String = when (view.visibility) {
        View.VISIBLE -> "VISIBLE"
        View.GONE -> "GONE"
        View.INVISIBLE -> "INVISIBLE"
        else -> "UNKNOWN(${view.visibility})"
    }

    /** 设置里的存档值。显示方式取**原始字符串**：播放器读它用的是布尔，两者对不上时要看得见。 */
    private fun zoomDiagSaved(): PlayerZoomDiagnostics.Saved =
        PlayerZoomDiagnostics.Saved(
            scaleEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true),
            displayValue = SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DISPLAY, ""),
            doubleMoveEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DOUBLEMOVE, true),
        )

    private fun zoomDiagSnapshot(): PlayerZoomDiagnostics.Snapshot =
        PlayerZoomDiagnostics.Snapshot(
            detectorCreated = scaleGestureDetector != null,
            audioOnly = isAudioOnlyMode,
            locked = PlayerLockPolicy.isLocked(lockPhase),
            videoVisibility = zoomDiagVisibility(layout_video),
            controlVisibility = zoomDiagVisibility(layout_control),
            zoomed = isVideoZoomed(),
            scaleX = layout_video.scaleX,
            scaleY = layout_video.scaleY,
            scaleBeginCount = scaleGestureListener?.diagBeginCount ?: 0,
            scaleCount = scaleGestureListener?.diagScaleCount ?: 0,
            scaleEndCount = scaleGestureListener?.diagEndCount ?: 0,
            scaleIgnoredCount = scaleGestureListener?.diagIgnoredByGoneCount ?: 0,
            branch = zoomDiagBranch,
            swallowedBy = zoomDiagSwallowedBy,
        )

    /** 每轮手势开始：清上一轮的分支与计数器，留一份快照给设置页的「复制诊断信息」。 */
    private fun zoomDiagOnGestureDown() {
        zoomDiagBranch = PlayerTouchBranch.NONE
        zoomDiagSwallowedBy = null
        zoomDiagLastMoveLogAt = 0L
        scaleGestureListener?.resetDiagCounters()
        val snapshot = zoomDiagSnapshot()
        PlayerZoomLastSnapshot.last = snapshot
        Logu.i("zoom_diag", PlayerZoomDiagnostics.downLine(zoomDiagSaved(), snapshot))
    }

    /** MOVE 按 800ms 节流：一次拖动只留几条，不刷屏。 */
    private fun zoomDiagLogMove() {
        if (!zoomDiagOn()) return
        val now = System.currentTimeMillis()
        if (zoomDiagLastMoveLogAt != 0L && now - zoomDiagLastMoveLogAt < zoomDiagMoveLogIntervalMs) return
        zoomDiagLastMoveLogAt = now
        Logu.i("zoom_diag", PlayerZoomDiagnostics.moveLine(zoomDiagSnapshot()))
    }

    /** 每轮手势结束只打一条摘要，并刷新给设置页读的快照。 */
    private fun zoomDiagOnGestureEnd() {
        val snapshot = zoomDiagSnapshot()
        PlayerZoomLastSnapshot.last = snapshot
        Logu.i("zoom_diag", PlayerZoomDiagnostics.summaryLine(zoomDiagSaved(), snapshot))
        zoomDiagBranch = PlayerTouchBranch.NONE
        zoomDiagSwallowedBy = null
    }

    /**
     * 状态变化（切听视频、锁屏、控件显隐）留痕：只在关键字段真的变了时打一条，
     * 免得每个事件都刷一行。
     */
    private fun zoomDiagTraceState(reason: String) {
        if (!zoomDiagOn()) return
        val snapshot = zoomDiagSnapshot()
        val key = "${snapshot.audioOnly}|${snapshot.locked}|${snapshot.videoVisibility}|" +
            "${snapshot.controlVisibility}|${snapshot.detectorCreated}"
        if (key == zoomDiagLastStateKey) return
        zoomDiagLastStateKey = key
        PlayerZoomLastSnapshot.last = snapshot
        Logu.i(
            "zoom_diag",
            "[zoom] STATE $reason ${PlayerZoomDiagnostics.fieldLine(snapshot)} | " +
                PlayerZoomDiagnostics.savedLine(zoomDiagSaved())
        )
    }

    // ==================== 音频输出诊断（反馈 #182） ====================
    // 「仅音频模式连蓝牙，音量只有别家一半」在代码里找不到成因：软件增益默认 100%
    // （PlayerVolumePolicy.DEFAULT_PERCENT），音量键走的是系统 STREAM_MUSIC，外挂音轨用的同一增益。
    // 剩下的只可能在系统音量档位、蓝牙绝对音量、音频焦点这几层，都只能现场读。
    // 开关沿用「互动视频调试」，与缩放诊断同一把，关掉时连快照都不读（见 audioDiagLog）。

    private fun audioDiagOn(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_INTERACTION_DEBUG, false)

    /** 读输出设备类型；API 23 以下没有 getDevices，给空表（诊断行里显示成 —）。 */
    private fun audioDiagOutputTypes(): List<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return emptyList()
        return try {
            val manager = audioManager ?: return emptyList()
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        } catch (e: Exception) {
            // 个别 ROM 的 AudioManager 会抛异常，读不到就记一条，不能影响播放
            Logu.w("audio_diag", "读取输出设备失败：${e.message}")
            emptyList()
        }
    }

    private fun audioDiagSnapshot(): PlayerAudioDiagnostics.Snapshot {
        val systemVolume = try {
            audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        } catch (e: Exception) {
            -1
        }
        val systemVolumeMax = try {
            audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
        } catch (e: Exception) {
            -1
        }
        return PlayerAudioDiagnostics.Snapshot(
            gainPercent = volumeGainPercent,
            systemVolume = systemVolume,
            systemVolumeMax = systemVolumeMax,
            audioFocus = hasAudioFocus,
            audioOnly = isAudioOnlyMode,
            externalTrack = audioPlayer != null,
            outputTypes = audioDiagOutputTypes(),
        )
    }

    /** 打一条音频现场。开关没开时一次 SharedPreferences 读取就返回。 */
    private fun audioDiagLog(reason: String) {
        if (!audioDiagOn()) return
        try {
            Logu.i("audio_diag", PlayerAudioDiagnostics.line(reason, audioDiagSnapshot()))
        } catch (e: Exception) {
            Logu.w("audio_diag", "音频诊断记录失败：${e.message}")
        }
    }

    /**
     * 把画面按 [dx]/[dy] 移动，并夹回「放大后多出来的那部分」以内（边界算法见
     * [PlayerZoomPolicy.offsetLimit]）。
     *
     * [trackGesture] 传 false 时只夹取、不置 [gesture_moved]：缩放过程中边界会跟着变，
     * 需要重新夹一次，但那不是用户在拖画面。
     */
    private fun videoMoveBy(dx: Float, dy: Float, trackGesture: Boolean = true) {
        val xLimit = PlayerZoomPolicy.offsetLimit(video_width, layout_video.scaleX)
        val yLimit = PlayerZoomPolicy.offsetLimit(video_height, layout_video.scaleY)
        val x = PlayerZoomPolicy.clampOffset(dx + layout_video.x, video_origX, xLimit)
        val y = PlayerZoomPolicy.clampOffset(dy + layout_video.y, video_origY, yLimit)

        if (layout_video.x != x || layout_video.y != y) {
            layout_video.x = x
            layout_video.y = y
            if (trackGesture && !gesture_moved &&
                (abs(video_origX - x) > 5f || abs(video_origY - y) > 5f)
            ) {
                gesture_moved = true
            }
        }
    }

    /**
     * 缩放比例变化后重新夹一次位移。
     *
     * 缩回 1 倍时边界半径是 0，画面会被拉回正中——这正是 26.11.21 反馈里「能把画面缩到屏幕外/
     * 缩得很小」的那条：原边界算法只在拖动时算一次，缩小之后没人再夹。
     */
    private fun clampVideoOffset() {
        videoMoveBy(0f, 0f, trackGesture = false)
        // 手势捏合到 1 倍或又放大，都会从这里过一遍，放大按钮的图标跟着换（反馈 #293）
        refreshZoomIcon()
    }

    /**
     * 暂停播放。
     *
     * [abandonFocus] 传 false 时**保留音频焦点请求**：`LOSS_TRANSIENT`（来电、导航播报、
     * 输入法语音输入）只是「短暂借用」，一旦放弃焦点，listener 就被注销，对方的 `GAIN`
     * 再也送不到本应用——表现就是暂停后永远不会自己恢复（反馈 #411）。
     * 用户主动暂停、长期占用 `LOSS`、切后台暂停仍然会放弃焦点。
     *
     * [byBackgroundPolicy] 只有 onPause 的后台策略暂停传 true（那条路回前台要自动续播）；
     * 其余入口（通知栏/手表媒体卡片、播放键与双击、睡眠定时、音量面板、音频焦点丢失、退出收尾）
     * 一律否决「回前台自动续播」——那是用户或别的应用的主动意图（反馈 #524 返工）。
     */
    private fun playerPause(abandonFocus: Boolean = true, byBackgroundPolicy: Boolean = false) {
        cancelPausedSurfaceRepaint(restoreVolume = true)
        // 已经暂停，回前台续播的出帧看门狗没有意义（重挂 Surface 时会另走暂停态重绘）
        cancelVodResumeWatchdog()
        if (!byBackgroundPolicy) autoResumeVetoed = true
        if (isBuffering) hideBufferingOverlay(resumeDanmaku = false)
        isPlaying = false
        isBuffering = false
        syncKeepScreenOn()
        pauseOnlineTimer()
        if (ijkPlayer != null && isPrepared) {
            ijkPlayer!!.pause()
            if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
        }
        try {
            audioPlayer?.pause()
        } catch (_: Exception) {
        }
        externalAudioRunning = false
        btn_control.setImageResource(R.drawable.btn_player_play)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
            updateMediaSessionPlaybackState()
        }
        // 主动暂停（用户点暂停 / 长期被占 / 切后台暂停）后不再占着焦点，
        // 否则别的应用起播时会被系统判成「两个应用同时出声」。
        // 短暂让路（abandonFocus = false）例外：listener 必须留着才收得到 GAIN。
        if (abandonFocus) {
            resumeOnFocusGain = false
            abandonAudioFocus()
        }
    }

    private fun playerResume() {
        // 外放提醒弹窗挂起期间（反馈 #501）：用户还没选，焦点恢复 / 回前台 / 媒体卡片按播放
        // 都不能把视频偷偷放起来。弹窗三选一里会先清掉标记再调本函数。
        if (awaitingSpeakerConfirm) {
            Logu.d("外放提醒", "弹窗待确认，忽略续播")
            return
        }
        cancelPausedSurfaceRepaint(restoreVolume = true)
        // 恢复播放前重新申请焦点（暂停时已放弃）；被拒绝也照常播，
        // 焦点只决定「别人出声时我们让不让路」，不该成为播放的前置条件。
        requestAudioFocusForPlayback()
        // 已经在播了（用户自己点的播放，或焦点恢复触发的续播），不再需要「回来续播」标记
        resumeOnFocusGain = false
        // 已经在播了，「用户/别的应用主动暂停过」也就翻篇了：下一次退后台/回前台按正常判据走
        autoResumeVetoed = false
        isPlaying = true
        syncKeepScreenOn()
        ensureProgressLoopRunning()
        resumeOnlineTimerIfNeeded()
        if (ijkPlayer != null && isPrepared) {
            ijkPlayer!!.start()
            if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.resume()
        }
        // #41：外挂音轨的起播走统一策略——暂停态不该被这里直接 start()，
        // 静音态也不该；对齐与起播都由 syncExternalAudioPlayback() 负责。
        syncExternalAudioPlayback()
        btn_control.setImageResource(R.drawable.btn_player_pause)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
            updateMediaSessionPlaybackState()
        }
    }

    //======= 音频焦点 =======
    // 目标：来电/导航/别的音乐应用出声时主动暂停，不让两个应用同时响。
    // 判据在 player/AudioFocusPolicy（纯函数、有单测），这里只做 request/abandon 与生命周期接线。

    /**
     * 申请音频焦点（幂等：播放器重建会重复走到这里）。
     *
     * 复用 [audioManager]（findview 里已取好的系统服务），走 API 8 就有的
     * `requestAudioFocus(listener, stream, gain)`；minSdk 19 不用 API 26 的 AudioFocusRequest。
     *
     * @return 此刻是否持有焦点（页面已销毁 / 没有 AudioManager / 被拒 / 抛异常都是 false）。
     *   播放路径不看返回值（被拒也照常播），只有 [probeAudioFocusForAutoResume] 拿它当续播门槛。
     */
    private fun requestAudioFocusForPlayback(): Boolean {
        if (destroyed) return false
        if (hasAudioFocus) return true
        val manager = audioManager ?: return false
        try {
            val listener = audioFocusListener ?: AudioManager.OnAudioFocusChangeListener { change ->
                handleAudioFocusChange(change)
            }.also { audioFocusListener = it }
            val result = manager.requestAudioFocus(
                listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN
            )
            hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!hasAudioFocus) Logu.w("音频焦点", "申请被拒绝：$result")
            return hasAudioFocus
        } catch (e: Exception) {
            // 个别 ROM 的 AudioManager 会抛 SecurityException / IllegalStateException。
            // 焦点失败只影响「别的应用出声时是否自动暂停」，绝不能因此不播。
            Logu.w("音频焦点", "申请异常：${e.message}")
            return false
        }
    }

    /**
     * 回前台自动续播前真探一次音频焦点（反馈 #524 返工）。
     *
     * onPause 走的是「放弃焦点」的路，listener 早被注销，退后台期间别的应用抢焦点本应用收不到回调；
     * 所以不能只靠回调标记判断「此刻能不能播」，必须在续播前实测（判据见
     * [AudioFocusPolicy.shouldAutoResumeAfterFocusProbe]）：
     * 1. 别的应用正在出声（`AudioManager.isMusicActive`；此刻本应用是暂停态，有声音就不是自己的）
     *    → 不续播，也不去申请焦点；
     * 2. 真申请一次焦点，被拒（通话中、别的应用长期占用）→ 不续播，保持暂停。
     *
     * 返回 true 时焦点已经到手，[playerResume] 里的重复申请会直接短路。
     */
    @Suppress("DEPRECATION")
    private fun probeAudioFocusForAutoResume(): Boolean {
        if (destroyed) return false
        val manager = audioManager ?: return false
        val otherAudioActive = try {
            manager.isMusicActive
        } catch (e: Exception) {
            Logu.w("音频焦点", "读取 isMusicActive 异常：${e.message}")
            false
        }
        if (otherAudioActive) {
            Logu.d("音频焦点", "别的应用正在出声，回前台不自动续播")
            return false
        }
        val granted = requestAudioFocusForPlayback()
        if (!granted) Logu.d("音频焦点", "焦点申请被拒（通话中或被别的应用占用），回前台不自动续播")
        return AudioFocusPolicy.shouldAutoResumeAfterFocusProbe(otherAudioActive, granted)
    }

    /**
     * 焦点变化。
     *
     * - `LOSS`：长期被占（例如用户切去别的音乐 App），暂停并放弃焦点，不自动续播；
     * - `LOSS_TRANSIENT`：短暂让路（来电、导航播报、**输入法语音输入**），暂停但保留焦点，
     *   收到 `GAIN` 后自动续播；这期间用户自己点过播放/暂停的，标记会被清掉，不会硬续播；
     * - `GAIN`：拿回焦点，按 [resumeOnFocusGain] 决定续不续；
     * - `LOSS_TRANSIENT_CAN_DUCK`：不处理（见 [AudioFocusPolicy] 注释）。
     *
     * 回调在主线程（request 也是在主线程发起的）。
     */
    private fun handleAudioFocusChange(change: Int) {
        if (change == AudioFocusPolicy.GAIN) {
            // 短暂让路结束：系统把焦点还回来了
            hasAudioFocus = true
            val resume = resumeOnFocusGain
            resumeOnFocusGain = false
            audioDiagLog("focus-gain")
            if (!resume) return
            runOnUiThread {
                if (destroyed || isFinishing) return@runOnUiThread
                if (!isPlaying) playerResume()
            }
            return
        }
        if (!AudioFocusPolicy.shouldPause(change)) return
        // 记下「被焦点打断过」：回前台时不能因为 pausedByBackground 就硬续播——那是别的应用/来电
        // 主动打断（反馈 #524）。与通知栏暂停共用 autoResumeVetoed 这一套标记，不另留第二份；
        // 这里不依赖 isPlaying，暂停态收到 LOSS 同样否决（下面 playerPause() 里还会再置一次）。
        autoResumeVetoed = true
        val transient = AudioFocusPolicy.shouldResumeOnGain(change)
        audioDiagLog(if (transient) "focus-loss-transient" else "focus-loss")
        if (transient) {
            // 短暂让路：**不放弃焦点**（放弃就收不到 GAIN 了），记下「回来要续播」
            resumeOnFocusGain = isPlaying
            runOnUiThread {
                if (destroyed || isFinishing) return@runOnUiThread
                if (isPlaying) playerPause(abandonFocus = false)
            }
            return
        }
        hasAudioFocus = false
        resumeOnFocusGain = false
        runOnUiThread {
            if (destroyed || isFinishing) return@runOnUiThread
            if (isPlaying) playerPause()
        }
    }

    /** 放弃音频焦点（幂等）。注销后把 listener 置空，下次播放重新建。 */
    private fun abandonAudioFocus() {
        val listener = audioFocusListener ?: return
        audioFocusListener = null
        hasAudioFocus = false
        try {
            audioManager?.abandonAudioFocus(listener)
        } catch (e: Exception) {
            Logu.w("音频焦点", "放弃异常：${e.message}")
        }
    }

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

    override fun onSaveInstanceState(outState: Bundle) {
        // 只存原始类型。存的是"播放到哪了"这个瞬时状态——官方 saving-states 指南里
        // 瞬时状态就该走 onSaveInstanceState（大对象才需要 ViewModel/持久化）。
        super.onSaveInstanceState(outState)
        if (!isLiveMode && isPrepared) outState.putInt(STATE_POSITION, video_now)
    }

    /**
     * 起「影子对齐 / 空组格刷新」定时器；没有影子也没有组格就什么都不挂。
     *
     * 从前是 onResume 无条件挂 400ms 轮询：只摆了一份按钮的机器上影子集合是空的，
     * 每次唤醒都在空转。现在只在真有影子或组格（空组格要动态显隐）时才有定时器，
     * 布局变了（[applyPlayerButtonLayout]）也会重新判断一次。
     */
    private fun startMirrorSync() {
        mirrorSyncTimer?.let { mainHandler?.removeCallbacks(it) }
        mirrorSyncTimer = null
        if (newPlayerUi == null && buttonSlots?.hasMirrors() != true && buttonSlots?.hasGroups() != true) return
        mirrorSyncTimer = object : Runnable {
            override fun run() {
                buttonSlots?.syncMirrors()
                newPlayerUi?.sync()
                mainHandler?.postDelayed(this, MIRROR_SYNC_INTERVAL_MS)
            }
        }.also { mainHandler?.postDelayed(it, MIRROR_SYNC_INTERVAL_MS) }
    }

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
     * 表冠缩放的实际处理体，返回 true 表示这一格已被消费。
     *
     * 只认「旋转表冠」这一种来源（[RotaryEventPolicy.isRotaryEvent]）：滚轮鼠标、手写笔悬停、
     * 摇杆都不算，一律不消费。倍率落在 `layout_video`（R.id.videoArea）的 `scaleX/scaleY` 上
     * ——与双指捏合、放大按钮同一条落地路径，所以位移夹取与按钮图标直接复用 [clampVideoOffset] /
     * [refreshZoomIcon]，不另开一套。
     *
     * 比捏合拦得更严的三条（都不消费，交回上层）：「手势缩放」总开关关着（与放大按钮同一口径，
     * 不给表冠开后门）、锁定态（捏合在锁定时被挡，表冠同样不该能缩放）、卡片遮罩开着
     * （与 [dispatchTouchEvent] 的补喂一致，免得缩放穿透到视频上）。
     *
     * 到顶/到底时算出的倍率与当前**字面相同**（两边都来自同一个 [PlayerZoomPolicy] 区间），
     * 这时不消费，避免把「已经没得放大了」的那一格算成我们的。
     */
    private fun rotaryZoom(event: MotionEvent): Boolean {
        // 开关关着：完全不改变现状（一次判断之外什么都不做，等价于没有这段代码）
        if (!com.RobinNotBad.BiliClient.util.OptionalFeatures.inputZoomEnabled(
                com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_VIDEO
            )
        ) {
            return false
        }
        if (!::layout_video.isInitialized) return false
        if (!RotaryEventPolicy.isRotaryEvent(event.actionMasked, event.source)) {
            return false
        }
        // 画面被藏起来时（纯音频页等）没有可缩的对象
        if (layout_video.visibility != View.VISIBLE) return false
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true)) {
            return false
        }
        if (!PlayerLockPolicy.scaleAllowed(lockPhase)) return false
        if (::layout_card_bg.isInitialized && layout_card_bg.visibility == View.VISIBLE) {
            return false
        }
        val axis = RotaryEventPolicy.rawScrollRatio(
            event.getAxisValue(MotionEvent.AXIS_SCROLL),
            event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        )
        // 这一格没有滚动量（表冠转到头时有的机型报 0）：不消费
        if (axis == 0f) return false
        val step = com.RobinNotBad.BiliClient.util.OptionalFeatures.inputZoomStep(
            com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_VIDEO
        )
        // clampScale 先把「别的路径写进来的 NaN/越界值」收回区间，再按格步进
        val current = PlayerZoomPolicy.clampScale(layout_video.scaleX)
        val target = PlayerZoomPolicy.clampScale(
            RotaryZoomPolicy.nextScale(
                current,
                axis,
                step,
                PlayerZoomPolicy.MIN_SCALE,
                PlayerZoomPolicy.MAX_SCALE
            )
        )
        return applyVideoScale(current, target)
    }

    private fun applyVideoScale(current: Float, target: Float): Boolean {
        if (target == current) return false
        layout_video.scaleX = target
        layout_video.scaleY = target
        // 边界半径随倍率变，先夹一次位移（内含 refreshZoomIcon），顺序与 toggleVideoZoom 一致
        clampVideoOffset()
        refreshZoomIcon()
        // 表冠也算「用户还在操作」，把控件自动隐藏的计时推后（同其它操作入口）
        if (::layout_control.isInitialized) autohideReset()
        return true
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

    override fun onPause() {
        super.onPause()
        cancelPendingDoubleTap()
        Logu.v("onPause")
        // 又离开前台了：回前台续播的出帧看门狗撤掉，别在后台/保活态里重建播放器
        cancelVodResumeWatchdog()
        // 反馈 #511：同理，准备超时看门狗也撤掉（回前台时若这一轮还没结果再重新挂）
        cancelVodPrepareWatchdog()
        // 界面不可见了，影子对齐没必要再跑（onResume 会重新起）
        mirrorSyncTimer?.let { mainHandler?.removeCallbacks(it) }
        mirrorSyncTimer = null
        // 退到后台/被别的页面盖住时补报一次：正常退出走 finish() 已经报过同一秒，这里会被去重拦掉
        reportProgressNow(false, UiText.of("切后台"))
        // 本地视频的续播位置只存在磁盘上，切后台是"可能回不来"的第一个时点，先落一次
        saveLocalProgressNow("切后台")
        savePlaySessionNow("切后台")
        // 退后台怎么处理交给 PlaybackNotificationPolicy：后台播放开关关着、或者通知开关关着都按暂停；
        // 只有「继续播放」且已就绪、正在播、不在收尾时才起前台服务保活。
        val wasPlayingBeforePause = isPlaying
        when (PlaybackNotificationPolicy.decideOnPause(
            backgroundPlaybackEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_BACKGROUND, false),
            notificationEnabled = playbackNotificationEnabled(),
            canKeepAlive = !isFinishing && isPrepared && !finishWatching && isPlaying
        )) {
            PlaybackNotificationPolicy.BackgroundAction.PAUSE -> {
                pausedByBackground = wasPlayingBeforePause
                // 后台策略暂停：回前台要自动续播，不能被 playerPause 里的否决标记拦掉
                playerPause(byBackgroundPolicy = true)
            }
            PlaybackNotificationPolicy.BackgroundAction.KEEP_ALIVE -> {
                pausedByBackground = false
                // 开了"后台/熄屏继续播放"：交给前台服务保活，同时挂出通知栏遥控。
                // 起前台服务放在 onPause 是刻意的——此时应用还有可见界面，落在 Android 12
                // 后台启动限制的豁免范围内；退到完全后台后再起会被平台直接拒绝。
                // 暂停态不必起服务：没有声音要保活，通知也无事可报；若起了，onResume 会立刻
                // PlaybackService.stop 掉，等于白起白停一次（还闪一下通知）。
                PlaybackService.start(this, this)
                // 可选「切后台自动转听视频」：停掉视频解码，节省后台熄屏解码功耗，回前台再恢复画面
                if (PlayerBackgroundAudioPolicy.shouldSwitchToAudioOnBackground(
                        autoAudioEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_BG_AUTO_AUDIO, false),
                        keepAliveAction = true,
                        isAudioOnly = isAudioOnlyMode,
                        isLocalAudioFile = isLocalAudioFile,
                        isLiveMode = isLiveMode,
                        isPrepared = isPrepared,
                        isPlaying = isPlaying
                    )
                ) {
                    autoAudioOnlyForBackground = true
                    switchAudioOnlyModeInternal(targetAudioOnly = true, persistLastPref = false, silent = true)
                }
            }
            // 本来就没在播、或正在收尾：不额外多停一次，交给原来的时序收尾
            PlaybackNotificationPolicy.BackgroundAction.KEEP -> {
                pausedByBackground = false
            }
        }
        // 开关关着时把播放页的媒体控件通知一并撤掉：从设置页关掉再直接按 Home 的话，
        // onResume 那条补撤路径不会经过，通知会留下来指着已暂停的会话
        if (!playbackNotificationEnabled()) cancelMediaControlNotification()
    }

    override fun onResume() {
        super.onResume()
        Logu.v("onResume")
        // 沉浸式全屏：从设置页 /「关于」等页面回来时系统栏可能已经重新出现，这里按开关状态再压一次；
        // 开关刚被关掉时这一步也负责把导航栏放回来。
        ImmersiveMode.apply(this)
        // 后台播放中断提示（控制台反馈 #476）：活命标记残留且此刻并没有在后台播，就提示一次。
        // **必须排在下面 PlaybackService.stop() 之前**——stop() 会清掉服务持有的播放页弱引用，
        // 之后 isBackgroundPlaying() 恒为 false，正常退后台再回来也会被误报成「被中断」。
        PlaybackKeepAliveGuide.reportInterruptionIfNeeded(this)
        // 回到前台后通知栏遥控没有存在意义，服务持有的弱引用也不再需要
        PlaybackService.stop(this)
        // 「后台播放通知」开关可能刚在设置页里被改过：改了才补挂/撤掉媒体控件通知
        syncPlaybackNotificationSetting()
        // 伪装期间被压住的媒体控件通知：从伪装页回来时补挂（只在自己压过、且已不在伪装里时补）
        if (notificationSuppressedByDisguise) {
            notificationSuppressedByDisguise = false
            if (!DisguiseSilencer.isActive()) postMediaControlNotification()
        }
        // 设置页里改完「字幕字号大小」返回播放页立即生效。
        // findview() 在异步 inflate 回调里才跑，onResume 可能先到，必须判初始化。
        if (::text_subtitle.isInitialized) applySubtitleTextSize()
        // 设置页里改完按钮布局返回播放页立即生效（不这样就得重启播放页）
        if (::button_pool.isInitialized) applyPlayerButtonLayout()
        // 设置页里改完「电量显示百分比」返回播放页立即生效。排在按钮布局之后：
        // 新版 UI 的 render() 会重排顶栏（removeAllViews 后重新 addView），先刷新再排也不影响，
        // 但排在后面能保证百分比控件已经在树上、拿到的是最终状态。
        applyBatteryDisplay()
        // 设置页里改完「快退/快进步长」返回播放页立即生效：按钮上的文字就是步长
        if (::seek_back_btn.isInitialized) refreshSeekButtons()
        // 设置页里改完跳过策略 / 进度条标记开关返回播放页（含暂停态）立即生效
        syncSegmentSettingsOnResume()
        // 同一个按钮放多份时，影子要跟真身的状态走；回到前台就开始定时对齐（没有影子就不挂）
        startMirrorSync()
        // #31：回前台重新应用画面尺寸/比例/旋转。载入中切后台再回来时，Surface 重建、
        // 窗口几何也可能已经变了，而画面区域是手算出来的（不随布局自适应），不重算就会歪。
        // 只重排布局，不动播放状态——后台播放、MediaSession、切清晰度都不受影响。
        reapplyVideoGeometry()
        // 设置页里改完「纹理线性过滤」返回播放页立即生效（4.x 的最近邻偏置）
        applyTextureFilterBias()
        // 直播或 TextureView 暂停态从后台回到前台：由 PlayerSurfaceRebindPolicy 统一决策
        val decideResume = { audioFocusAvailable: Boolean ->
            PlayerSurfaceRebindPolicy.decideOnResume(
                isPrepared = isPrepared,
                isLiveMode = isLiveMode,
                isAudioOnly = isAudioOnlyMode || isLocalAudioFile,
                playerError = playerError,
                liveWentBackground = liveWentBackground,
                surfaceDetached = surfaceDetached,
                pausedByBackground = pausedByBackground,
                isBuffering = isBuffering,
                liveReconnectDeferred = liveReconnectDeferred,
                isPlaying = isPlaying,
                finishWatching = finishWatching,
                usesTextureView = usesTextureView(),
                vodWentBackgroundWhilePaused = vodWentBackgroundWhilePaused,
                autoResumeVetoed = autoResumeVetoed,
                audioFocusAvailable = audioFocusAvailable
            )
        }
        var resumeAction = decideResume(true)
        if (resumeAction == ForegroundResumeAction.RESUME_VOD && !probeAudioFocusForAutoResume()) {
            // 此刻别的应用正在出声、或通话中拿不到焦点：不硬续播、保持暂停，
            // 退回去走「用户暂停」那套（TextureView 补绘一帧，SurfaceView 等 Surface 回调）（反馈 #524 返工）
            resumeAction = decideResume(false)
        }
        liveWentBackground = false
        pausedByBackground = false
        liveReconnectDeferred = false
        vodWentBackgroundWhilePaused = false
        autoResumeVetoed = false
        Logu.d(
            "surface",
            "onResume action=$resumeAction live=$isLiveMode prepared=$isPrepared playing=$isPlaying detached=$surfaceDetached buffering=$isBuffering"
        )
        when (resumeAction) {
            ForegroundResumeAction.RECONNECT_LIVE -> {
                reconnectLiveAfterBackground("回前台重连")
            }
            ForegroundResumeAction.REPAINT_PAUSED -> {
                mainHandler?.post {
                    if (!destroyed && !isPlaying && isPrepared && !isLiveMode && ijkPlayer != null) {
                        repaintPausedSurfaceFrame(ijkPlayer!!, "TextureView回前台")
                    }
                }
            }
            ForegroundResumeAction.RESUME_VOD -> {
                // 反馈 #524：只是被退后台/被别的页面盖住而暂停 → 回前台自动续播，
                // 并挂一个「迟迟没画面就重建」的看门狗，别停在黑屏。
                playerResume()
                armVodResumeWatchdog()
            }
            ForegroundResumeAction.NONE -> Unit
        }
        if (PlayerBackgroundAudioPolicy.shouldRestoreVideoOnForeground(
                switchedByBackground = autoAudioOnlyForBackground,
                isAudioOnly = isAudioOnlyMode,
                isLocalAudioFile = isLocalAudioFile,
                isLiveMode = isLiveMode
            )
        ) {
            autoAudioOnlyForBackground = false
            switchAudioOnlyModeInternal(targetAudioOnly = false, persistLastPref = false, silent = true)
        }
        syncKeepScreenOn()
    }

    override fun onStop() {
        super.onStop()
        Logu.v("onStop")
        isInForeground = false
        if (isLiveMode && (isPrepared || ijkPlayer != null)) {
            liveWentBackground = true
        } else if (!isLiveMode && isPrepared && !isPlaying) {
            vodWentBackgroundWhilePaused = true
        }
        unregisterBatteryAudioReceiver()
        syncKeepScreenOn()
        pauseOnlineTimer()
        if (hasDanmaku && mDanmakuView != null && isPlaying && !isAudioOnlyMode) {
            mDanmakuView!!.pause()
            danmakuPausedForBackground = true
        }
        // onPause 之后位置不会再走，这里基本都会被去重拦掉；留一路是防 onPause 那条路径没走成
        reportProgressNow(false, "onStop")
        saveLocalProgressNow("onStop")
        savePlaySessionNow("onStop")
        // 离开页面要放弃焦点——**除非**开了后台播放且确实在播：此时放弃焦点会让
        // 别的应用起播、本应用退化成非焦点音频（真实表现是两个应用同时出声）。
        // 判据在 AudioFocusPolicy.shouldAbandonOnStop（纯函数、有单测）。
        if (AudioFocusPolicy.shouldAbandonOnStop(
                backgroundPlaybackEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_BACKGROUND, false),
                isPlaying = isPlaying,
                isFinishing = isFinishing
            )
        ) {
            abandonAudioFocus()
        }
    }

    override fun onDestroy() {
        board = null
        pairPlayer = null
        debugPair = null
        dashProxy?.close()
        dashProxy = null
        dismissPrepareTimeout()
        // 无条件清理：系统因内存压力/"不保留活动"销毁本页时 isFinishing == false，
        // 旧代码在此提前 return 会跳过 ijkPlayer/Timer/WebSocket/EventBus 的全部释放，
        // 泄漏的回调还会继续操作已销毁的 Activity。用 destroyed 标志防止重复释放。
        if (destroyed) {
            super.onDestroy()
            return
        }

        Logu.v("结束")
        // 附加画面的缓存跟着进程活下去不值当；退出播放页就放掉
        OptionalFeatures.clearSeekThumbCache()
        if (eventBusInit) {
            EventBus.getDefault().unregister(this)
            eventBusInit = false
        }
        // 销毁前的兜底上报：必须在 destroyed = true 与 release 播放器之前做，
        // 且只依赖内存里的 video_now（不碰 ijkPlayer 的 JNI 调用）。正常退出时会被去重拦掉。
        reportProgressNow(true, UiText.of("销毁兜底"))
        saveLocalProgressNow("销毁兜底")
        savePlaySessionNow("销毁兜底")
        destroyed = true
        runCatching { speakerWarnDialog?.dismiss() }
        speakerWarnDialog = null
        awaitingSpeakerConfirm = false
        // 蓝牙插拔回调跟着页面走，别留在 AudioManager 里操作已销毁的播放器
        BluetoothOutput.unwatch(this, audioDeviceCallback)
        audioDeviceCallback = null
        // 封面色取色用的是 `Glide.with(applicationContext)`：它的 RequestManager 挂在**进程级**，
        // 不会随 Activity 销毁自动清理，所以那个匿名 CustomTarget 必须自己 clear。
        // 不清的话，页面销毁后请求仍在跑、资源回来时 target 已无人引用却仍处于 acquired 状态，
        // Glide 的 ResourceRecycler 下一次回收就抛
        // `IllegalStateException: Cannot recycle a resource while it is still acquired`
        // （控制台崩溃 #402/#403/#409/#411，跨 4 个版本号复现）。
        runCatching { coverTintTarget?.let { Glide.with(applicationContext).clear(it) } }
        coverTintTarget = null
        // 锁定按钮自动隐去的延时任务要撤掉，别在 Activity 销毁后再去动 View
        mainHandler?.removeCallbacks(hideLockIcon)
        // 弹幕重试同理：销毁后再拉一次只会在已释放的弹幕视图上落地
        mainHandler?.removeCallbacks(danmakuRetryRunnable)
        // 睡眠定时的任务同理：留着会在页面销毁后调 playerPause() 去碰已释放的播放器
        cancelSleepTimer()
        mainHandler?.removeCallbacks(hideBatteryBannerRunnable)
        unregisterBatteryAudioReceiver()
        // 双击副作用（暂停 / 快进 / 恢复缩放）也推迟了一个双击超时才执行，而 ijkPlayer 就在下面
        // 置 null（反馈 #479）：不撤掉的话，双击完立刻退出页面就可能在 300ms 后操作空播放器
        cancelPendingDoubleTap()

        // 无论哪种退出原因（用户返回、被系统回收、后台通知里点"关闭"），
        // 后台播放服务与它的常驻通知都不能留存。
        PlaybackService.stop(this)
        // 本页销毁后不可能再有声音，焦点一定要还回去（后台播放靠服务保活时本页也不会走到这里）。
        abandonAudioFocus()
        // 静音播放若把系统媒体音量压成 0，离开本页必须还原：否则用户会以为设备突然没声音了。
        // 崩溃/被系统杀掉时本方法不执行，那条路由启动时的 MediaVolumeRestorer 兜底
        restoreMutedSystemVolume()

        cancelAllTimers()

        // 先解绑 surface 回调，避免解绑前 surface 回调又反过来操作已 release 的播放器
        surfaceBinder?.release()
        surfaceBinder = null

        releaseDanmaku()
        // 反馈 #117：ijkPlayer.release() 会等在 native 层收尾（部分片源/机型上很慢），留在主线程
        // 就是把 ANR 风险挂在销毁链上——用户点退出后画面卡住、最后被系统判 ANR。搬到短命后台线程，
        // 主线程不等它：页面已经销毁，释放结果没人要；线程只持有播放器实例本身，跑完即退，
        // 不引用 Activity，所以不会把已销毁的页面吊在内存里（无新泄漏）。
        val playerToRelease = ijkPlayer
        ijkPlayer = null
        releaseIjkPlayerAsync(playerToRelease)
        releaseAudioTrack()
        // 页面没了就不再「正在播放」：缓存页可以照常重封装这个目录了（见 CacheAudioRepair）
        CacheAudioRepair.setPlayingDir(null)
        if (isOnlineVideo && danmakuFile != null && danmakuFile!!.exists())
            danmakuFile!!.delete()

        liveWebSocket?.close(1000, "")
        liveWebSocket = null

        // API19 上 mediaSession 恒为 null；类型只在 SDK 分支里出现，避免类加载/校验解析
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val session = mediaSessionOrNull() as? MediaSession
            if (session != null) {
                // 先撤媒体控件通知再释放会话：通知是按会话令牌配对的，会话没了通知必须跟着走，
                // 否则会留下一张点不动的「僵尸」媒体卡片，还可能被系统按渠道再次误归类
                (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                    ?.cancel(NOTIFY_ID_MEDIA_CONTROL)
                session.release()
            }
        }
        mediaSession = null

        // onDestroy 阶段改方向是「非全屏 activity 请求方向」/窗口已销毁的经典崩点
        // （崩溃类 6：IllegalStateException / "Unable to destroy activity"）。
        // 这里只要求还原屏幕方向、失败无所谓，绝不能让它把 onDestroy 剩下的清理全跳过。
        try {
            requestedOrientation = if (SharedPreferencesUtil.getBoolean("ui_landscape", false))
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } catch (e: Exception) {
            Logu.e("PlayerActivity", "还原屏幕方向失败：${e.message}")
        }

        super.onDestroy()
    }

    /**
     * 在后台线程释放播放器，主线程不等（反馈 #117）。
     *
     * 用独立 Thread 而不是 `CenterThreadPool`：退出时线程池里可能排着一串网络请求，
     * 播放器的 native 资源会迟迟不释放；这里要的是「立刻开始释放」。
     * 线程体内只捕获 `player` 本身，不捕获 `this`，跑完即退。
     */
    private fun releaseIjkPlayerAsync(player: IjkMediaPlayer?) {
        if (player == null) return
        Thread({
            try {
                player.release()
                Logu.v("播放器", "后台释放播放器完成")
            } catch (t: Throwable) {
                // 已销毁的播放器在 native 层抛异常不奇怪，别让线程带着异常死掉、也别外传
                Logu.e("播放器", "后台释放播放器失败：${t.message}")
            }
        }, "ijk-player-release").start()
    }

    private fun cancelAllTimers() {
        speedTimer?.cancel()
        speedTimer = null
        onlineTimer?.cancel()
        onlineTimer = null
        progressRunnable?.let { mainHandler?.removeCallbacks(it) }
        progressRunnable = null
        loadingRunnable?.let { mainHandler?.removeCallbacks(it) }
        loadingRunnable = null
        pausedSurfaceRepaintTimeout?.let { mainHandler?.removeCallbacks(it) }
        pausedSurfaceRepaintTimeout = null
        pausedSurfaceRepainting = false
        cancelLivePrepareWatchdog()
        cancelVodResumeWatchdog()
        cancelVodPrepareWatchdog()
        vodPreparePending = false
        // 用同一个 View 移除：runnable 是 layout_video.postDelayed 投递的，
        // 若当时未 attach 会进 per-view RunQueue，用别的 View 移除会失效
        resizePostRunnable?.let { layout_video.removeCallbacks(it) }
        resizePostRunnable = null
        mainHandler?.removeCallbacksAndMessages(null)
        layout_control.removeCallbacks(hidecon)
        text_volume.removeCallbacks(hideVolume)
        // 无极调音面板的自动收起：runnable 是 layout_volume.postDelayed 投递的，必须用同一个 View 移除
        if (::layout_volume.isInitialized) layout_volume.removeCallbacks(hideVolumePanel)
        seekbar_progress.removeCallbacks(progressbarEnable)
    }

    private fun danmuSocketConnect() {
        CenterThreadPool.run {
            try {
                var url = "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo?type=0&id=" + aid
                val mHeaders = ArrayList<String>().apply {
                    add("Cookie")
                    add(SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""))
                    add("Referer")
                    add("https://live.bilibili.com/" + aid)
                    add("Origin")
                    add("https://live.bilibili.com")
                    add("User-Agent")
                    add(NetWorkUtil.USER_AGENT_WEB)
                }
                val response = NetWorkUtil.get(ConfInfoApi.signWBI(url), mHeaders)
                val data = JSONObject(response.body()!!.string()).getJSONObject("data")
                val hostInfo = data.getJSONArray("host_list").getJSONObject(0)

                // 审计 P2-6：host_list 由服务端下发，不校验就等于把「携带 Cookie 的握手」送去
                // 任意域名（接口响应被劫持/中间人改包即可实现）。只接受 bilibili.com 及其子域，
                // 端口也做一次范围检查；不通过就提示失败并放弃，不建立连接。
                val wssHost = hostInfo.optString("host", "")
                val wssPort = hostInfo.optInt("wss_port", 0)
                if (!CookieDomainPolicy.isBilibiliDomain(wssHost) || wssPort !in 1..65535) {
                    Logu.e("danmuSocket", "弹幕服务器地址非法，已放弃连接：$wssHost:$wssPort")
                    MsgUtil.showMsg(UiText.of("直播弹幕连接失败"))
                    return@run
                }

                url = "wss://" + wssHost + ":" + wssPort + "/sub"
                Logu.v("连接WebSocket", url)

                okHttpClient = OkHttpClient()
                val requestBuilder = Request.Builder()
                    .url(url)
                    .header("Origin", "https://live.bilibili.com")
                    .header("User-Agent", NetWorkUtil.USER_AGENT_WEB)
                // 审计 P2-6：握手只需要「我是谁」，不需要写权限。原来把整串 Cookie（含 bili_jct）
                // 发给弹幕服务器，对方若是伪造域就等于交出 csrf；这里只带弹幕必需的 SESSDATA，
                // 取不到就不带 Cookie 头（游客态也能收弹幕，发弹幕本来另有接口）。
                val sessdata = NetWorkUtil.getInfoFromCookie(
                    "SESSDATA",
                    SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, "")
                )
                if (sessdata.isNotEmpty()) requestBuilder.header("Cookie", "SESSDATA=$sessdata")
                val request = requestBuilder.build()

                val listener = PlayerDanmuClientListener()
                listener.mid = mid
                listener.roomid = aid
                listener.key = data.getString("token")
                listener.playerActivity = this

                if (destroyed) return@run
                liveWebSocket?.close(1000, "")
                liveWebSocket = null
                liveWebSocket = okHttpClient!!.newWebSocket(request, listener)
            } catch (e: Exception) {
                MsgUtil.showMsg(UiText.of("直播弹幕连接失败"))
                e.printStackTrace()
            }
        }
    }

    @SuppressLint("WrongConstant")
    private fun initMediaSession() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        // 媒体控件通知的渠道在这里建好（幂等）；通知本身等 onPrepared 元数据齐了再挂，
        // 见 postMediaControlNotification。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notifyManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_MEDIA_CONTROL,
                getString(R.string.channel_media_control),
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = getString(R.string.channel_media_control_desc)
            channel.setShowBadge(false)
            channel.setSound(null, null)
            channel.enableVibration(false)
            notifyManager.createNotificationChannel(channel)
        }
        mediaSession = MediaSession(this, "BiliClientPlayer")
        // 字段是 Any?（见声明处注释），这里起所有会话操作都走局部变量，避免每处 `!!` 强转
        val session = mediaSessionOrNull() as? MediaSession ?: return
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                super.onPlay()
                runOnUiThread {
                    if (!isPlaying) {
                        playerResume()
                        updateMediaSessionPlaybackState()
                    }
                }
            }

            override fun onPause() {
                super.onPause()
                runOnUiThread {
                    // 通知栏 / 手表媒体卡片按暂停：即使此刻已经被后台策略暂停，也是一次明确的「别播」，
                    // 回前台不许自动续播——所以否决标记必须放在 if (isPlaying) 之外（反馈 #524 返工）
                    autoResumeVetoed = true
                    if (isPlaying) {
                        playerPause()
                        updateMediaSessionPlaybackState()
                    }
                }
            }

            override fun onSkipToNext() {
                super.onSkipToNext()
                runOnUiThread {
                    if (!playNextFromQueue()) {
                        if (hasMultiplePages() && currentPageIndex < pagenames!!.size - 1) {
                            switchToPage(currentPageIndex + 1)
                        }
                    }
                }
            }

            override fun onSkipToPrevious() {
                super.onSkipToPrevious()
                runOnUiThread {
                    if (!playPreviousFromQueue()) {
                        if (hasMultiplePages() && currentPageIndex > 0) {
                            switchToPage(currentPageIndex - 1)
                        }
                    }
                }
            }

            override fun onSeekTo(pos: Long) {
                super.onSeekTo(pos)
                runOnUiThread {
                    seekToPosition(pos)
                    updateMediaSessionPlaybackState()
                }
            }
        })
        session.isActive = true
    }

    private fun updateMediaSessionMetadata() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val session = mediaSessionOrNull() as? MediaSession ?: return
        val metadataBuilder = MediaMetadata.Builder()
        if (videoTitle != null) metadataBuilder.putString(MediaMetadata.METADATA_KEY_TITLE, videoTitle)
        if (video_all > 0) metadataBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, video_all.toLong())
        session.setMetadata(metadataBuilder.build())
        // 元数据齐了才挂媒体控件通知：它按会话令牌配对，是手表系统给媒体控件归类的依据
        postMediaControlNotification()
    }

    private fun updateMediaSessionPlaybackState() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val session = mediaSessionOrNull() as? MediaSession ?: return
        val state = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        // 位置取 video_now（progressChange 每 250ms 刷新）。本方法在播放中每秒都会被调用一次，
        // 用 ijkPlayer.currentPosition 等于每秒在主线程上摸一次 native 锁
        val position = if (isPrepared) video_now.toLong() else 0L
        var actions = (PlaybackState.ACTION_PLAY.toLong()
                or PlaybackState.ACTION_PAUSE.toLong()
                or PlaybackState.ACTION_SEEK_TO.toLong()
                or PlaybackState.ACTION_SKIP_TO_NEXT.toLong()
                or PlaybackState.ACTION_SKIP_TO_PREVIOUS.toLong())
        // 媒体键算的是"用户手动能不能切"，所以 canNext 传 auto=false（REPEAT_ONE 下仍允许手动切）
        val queueCanNext = playQueue?.canNext(false) == true
        val queueCanPrev = playQueue?.canPrevious() == true
        if (!queueCanNext && (!hasMultiplePages() || currentPageIndex >= pagenames!!.size - 1)) {
            actions = actions and PlaybackState.ACTION_SKIP_TO_NEXT.inv()
        }
        if (!queueCanPrev && (!hasMultiplePages() || currentPageIndex <= 0)) {
            actions = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS.inv()
        }
        val stateBuilder = PlaybackState.Builder()
            .setState(state, position, 1.0f)
            .setActions(actions)
        session.setPlaybackState(stateBuilder.build())
    }

    /**
     * 挂上带 [Notification.MediaStyle] 的媒体控件通知。
     *
     * <h3>为什么要补这条通知</h3>
     * 本页的 [MediaSession] 此前从未绑定过任何通知。手表系统给媒体控件归类时，
     * 找不到会话专属的媒体通知，就按应用当时挂着的那条通知取渠道——正在下载的机器上
     * 挂着的是「下载」渠道，控件于是被识别成「下载」而不是播放。补一条 MediaStyle +
     * 会话令牌的常驻通知后，系统有了明确的配对对象（Android 11+ 的媒体卡片也要求
     * 这条通知才会显示会话）。渠道名取「音乐播放」、分类取 CATEGORY_TRANSPORT，
     * 双保险对齐系统的媒体归类。
     *
     * <p>只在元数据变化时重发（onPrepared、切 P、换清晰度、出错重建）；
     * 播放中每秒一次的 [updateMediaSessionPlaybackState] 不碰通知，避免 Binder 风暴。
     * 进度由 PlaybackState 提供，通知上不放进度条。
     */
    private fun postMediaControlNotification() {
        if (!playbackNotificationEnabled()) {
            // 开关关掉了（反馈 #241）：连在播的旧通知一起撤掉，别让用户关完还看到一条
            cancelMediaControlNotification()
            return
        }
        if (DisguiseSilencer.isActive()) {
            // 伪装页在前台（26.12.13）：这条通知的标题就是正在看的视频名，必须撤掉；
            // 记一笔，回到前台时由 onResume 补挂，免得退出伪装后媒体控件一直不回来
            notificationSuppressedByDisguise = true
            cancelMediaControlNotification()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val session = mediaSessionOrNull() as? MediaSession ?: return
        val notifyManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_MEDIA_CONTROL)
        else
            Notification.Builder(this)
        // 与 PlaybackService 的通知同款：REORDER_TO_FRONT 复用已有播放页实例
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            (packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, PlayerActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.setContentTitle(videoTitle?.takeIf { it.isNotBlank() } ?: getString(R.string.uitext_playbackservice_004))
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            builder.setPriority(Notification.PRIORITY_LOW)
        builder.setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
        try {
            notifyManager.notify(NOTIFY_ID_MEDIA_CONTROL, builder.build())
        } catch (e: Exception) {
            // 通知只是媒体控件的载体，挂不上不该影响播放
            Logu.e("媒体通知", e.message ?: "挂媒体控件通知失败")
        }
    }

    /** 撤掉播放页的媒体控件通知（开关关掉时用，页面销毁那条走 onDestroy 自己的分支）。 */
    private fun cancelMediaControlNotification() {
        (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
            ?.cancel(NOTIFY_ID_MEDIA_CONTROL)
    }

    /** 本页上一次应用到的「后台播放通知」开关值；null 表示还没处理过。 */
    private var appliedNotificationEnabled: Boolean? = null

    /** 伪装期间把媒体控件通知压住了（见 [postMediaControlNotification]），回到前台要补挂一次。 */
    private var notificationSuppressedByDisguise = false

    /**
     * 设置页里可能刚改过「后台播放通知」开关，回到前台时按新值补挂或撤掉媒体控件通知。
     * 只在与上次应用值不同时才动手：元数据没变时 [updateMediaSessionMetadata] 不会再发通知，
     * 但也别每次 onResume 都重发一遍。
     */
    private fun syncPlaybackNotificationSetting() {
        val enabled = playbackNotificationEnabled()
        if (appliedNotificationEnabled == enabled) return
        appliedNotificationEnabled = enabled
        if (enabled) {
            if (videoTitle != null) postMediaControlNotification()
        } else {
            cancelMediaControlNotification()
        }
    }

    /**
     * 「后台播放通知」开关（控制台反馈 #241），默认开。
     *
     * 关掉后：退后台不再起前台服务保活（也就没有那条「后台播放」通知），播放页的媒体控件
     * 通知也不挂，退到后台即暂停。判定规则与默认值在 [PlaybackNotificationPolicy]。
     */
    private fun playbackNotificationEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(
            SettingsKeys.PLAYBACK_NOTIFICATION,
            PlaybackNotificationPolicy.DEFAULT_ENABLED
        )

    /**
     * 拖动预览的附加画面由 `PlayerNewUiController` 持有（它要按当前位置换内容）。
     * 这里只记「已经为哪个 cid 取过」，切集换了 cid 才重新取。
     */
    private var seekThumbCid = 0L

    /**
     * 拉当前 cid 的拖动预览数据（可选私有功能，实现不在开源仓）。
     *
     * 失败不打扰用户：拿不到就把数据留空，预览退化成「只有三行文字」。
     */
    private fun loadSeekThumbIfNeeded() {
        // 新版播放器界面没开时这块根本不可达（拖动预览的 UI 在 PlayerNewUiController 里），
        // 别让每一位旧播放器用户白发一次请求。
        if (newPlayerUi == null) return
        val targetAid = aid
        val targetCid = cid
        if (targetAid <= 0 || targetCid <= 0) return
        if (seekThumbCid == targetCid) return
        seekThumbCid = targetCid
        newPlayerUi?.seekPreviewData = null
        CenterThreadPool.run {
            val data = OptionalFeatures.fetchSeekThumbData(targetAid, targetCid)
            if (isFinishing || isDestroyed) return@run
            // 期间切了集：这份结果已经过期，别覆盖新集的
            if (cid != targetCid) return@run
            // newPlayerUi 在 initUI 里建好后不再换实例，后台线程直接设即可（字段本身 @Volatile）
            newPlayerUi?.seekPreviewData = data
        }
    }

    private fun initUI() {
        val displayMetrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(displayMetrics)
        screen_width = displayMetrics.widthPixels
        screen_height = displayMetrics.heightPixels

        // 26.11.06 起按钮显不显示由用户布局决定（放没放进槽位），不再有「显示××按钮」开关
        btn_rotate.visibility = View.VISIBLE

        screen_round = SharedPreferencesUtil.getBoolean("player_ui_round", false)
        if (screen_round && !PlayerUiSwitch.isNewUiEnabled()) {
            val padding = (screen_width * 0.03).toInt()

            val progressParams = seekbar_progress.layoutParams as LinearLayout.LayoutParams
            progressParams.leftMargin = padding * 4
            progressParams.rightMargin = padding * 4
            seekbar_progress.layoutParams = progressParams

            text_online.setPadding(0, 0, padding * 3, 0)
            text_progress.setPadding(padding * 3, 0, 0, 0)

            bottom_buttons.setPadding(padding, 0, padding, padding)

            right_control.setPadding(0, 0, padding, 0)

            // 新版把 DanmakuView 包进了 danmaku_container（FrameLayout），这里只能用 MarginLayoutParams：
            // 强转 RelativeLayout.LayoutParams 会在手机/旧版共存路径上抛 ClassCastException（26.11.19 真机崩溃）。
            val danmakuParams = mDanmakuView!!.layoutParams as? ViewGroup.MarginLayoutParams
            if (danmakuParams != null) {
                danmakuParams.setMargins(0, padding * 3, 0, padding * 3)
                mDanmakuView!!.layoutParams = danmakuParams
            }

            text_subtitle.maxWidth = (screen_width * 0.65).toInt()

            layout_top.setPadding(padding * 7, padding, padding * 7, 0)

            val clockLayout = findViewById<LinearLayout>(R.id.clock_layout)
            clockLayout.orientation = LinearLayout.HORIZONTAL
            val clockLayoutParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            clockLayoutParams.addRule(RelativeLayout.CENTER_HORIZONTAL)
            clockLayout.layoutParams = clockLayoutParams

            val titleParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            titleParams.addRule(RelativeLayout.BELOW, R.id.clock_layout)
            titleParams.topMargin = padding / 2
            text_title!!.layoutParams = titleParams
            text_title!!.gravity = Gravity.CENTER

            val textClock = findViewById<TextView>(R.id.clock)
            val textClockParams = textClock.layoutParams as LinearLayout.LayoutParams
            textClockParams.leftMargin = padding / 2
            textClockParams.topMargin = padding / 4
            textClock.layoutParams = textClockParams
        }

        // 顶部标题栏三件套开关（26.11.08 接线）：这三个键 26.11.06 就加进设置页了，
        // 但一直没有读取方——拨上拨下都只是往存档里写了个布尔值，顶栏照旧全显示。
        // 默认 true，与「补开关之前恒显示」的行为一致；这里只管用户不想看的那一半，
        // 「取不到电量」导致的 GONE 在上面初始化时已经处理过，不在这里翻回 VISIBLE。
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_TITLE, true))
            text_title!!.visibility = View.GONE
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_CLOCK, true))
            findViewById<View>(R.id.clock_layout).visibility = View.GONE
        // 电量这一件（电池图标 / 百分比数字二选一）交给 applyBatteryDisplay()，它自己读开关
        applyBatteryDisplay()

        if (!SharedPreferencesUtil.getBoolean("player_show_online", false) || aid == 0L || cid == 0L)
            text_online.visibility = View.GONE

        layout_top.setOnClickListener { finish() }

        val params = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val binder = PlayerSurfaceBinder(
            onReadyForPrepare = { target ->
                // surface 就绪且正在等开播：挂载后立即 prepare
                surfaceDetached = false
                attachSurface(target)
                startPrepare(video_url)
            },
            onSurfaceReattached = { target ->
                // surface 重建（例如退到后台再回来）：播放器已经 prepare 过，只重新挂上，
                // 绝不能重复 prepare。
                surfaceDetached = false
                attachSurface(target)
                // #31：先于暂停重绘完成几何尺寸重排，避免先 start 出帧后被 layoutParams 重设触发多余的 surfaceChanged。
                reapplyVideoGeometry()
                val reattachAction = PlayerSurfaceRebindPolicy.decideOnSurfaceReattached(
                    isPrepared = isPrepared,
                    isLiveMode = isLiveMode,
                    isAudioOnly = isAudioOnlyMode || isLocalAudioFile,
                    isPlaying = isPlaying,
                    playerError = playerError,
                    finishWatching = finishWatching
                )
                Logu.d(
                    "surface",
                    "onSurfaceReattached action=$reattachAction prepared=$isPrepared playing=$isPlaying live=$isLiveMode texture=${usesTextureView()}"
                )
                when (reattachAction) {
                    SurfaceReattachAction.ATTACH_ONLY -> Unit
                    SurfaceReattachAction.SEEK_CURRENT -> {
                        ijkPlayer?.seekTo(video_now.toLong())
                    }
                    SurfaceReattachAction.REPAINT_PAUSED -> {
                        mainHandler?.post {
                            if (!destroyed && !isPlaying && isPrepared && !isLiveMode && ijkPlayer != null) {
                                repaintPausedSurfaceFrame(ijkPlayer!!, "Surface重建")
                            }
                        }
                    }
                    SurfaceReattachAction.RECONNECT_LIVE -> {
                        reconnectLiveAfterBackground("Surface重建重连")
                    }
                }
            },
            onSurfaceLost = {
                surfaceDetached = true
                if (pausedSurfaceRepainting) {
                    finishPausedSurfaceRepaint(pausedSurfaceRepaintGeneration, pausePlayer = true)
                }
                detachSurface()
            }
        )
        surfaceBinder = binder
        if (usesTextureView()) {
            textureView = TextureView(this)
            binder.bindTextureView(textureView!!)
            layout_video.addView(textureView, params)
            // 4.x 的纹理最近邻偏置（见 TextureFilterPolicy）：此刻还没量出宽高，
            // 先按左上角放大，onResume 里会按真实尺寸再绕中心重放一次。
            applyTextureFilterBias()
        } else {
            surfaceView = SurfaceView(this)
            binder.bindSurfaceView(surfaceView!!)
            layout_video.addView(surfaceView, params)
        }

        btn_rotate.setOnClickListener {
            screen_landscape = !screen_landscape
            // 兼容方案开着时走软件旋屏（转根布局，不依赖系统自动旋转）；否则请系统帮忙转屏幕。
            // 系统「自动旋转」被用户锁掉时后一条会被无视，所以点完一定把现场写进日志（logRotateDecision）。
            val softwareRotateEnabled =
                SharedPreferencesUtil.getBoolean("dev_player_rotate_software", false)
            if (softwareRotateEnabled) softwareRotate()
            else requestedOrientation = if (screen_landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            logRotateDecision(softwareRotateEnabled)
        }

        findViewById<View>(R.id.button_sound_add).setOnClickListener { changeVolume(true) }
        findViewById<View>(R.id.button_sound_cut).setOnClickListener { changeVolume(false) }
        // 长按任一个音量键 → 打开「无极调音」滑条（0~100% 软件增益，1% 一档，松手落盘）。
        // 短按保留系统音量 ±1 档的老手感，长按才进细调；两个键都能开，不用记方向。
        findViewById<View>(R.id.button_sound_add).setOnLongClickListener {
            showVolumePanel()
            true
        }
        findViewById<View>(R.id.button_sound_cut).setOnLongClickListener {
            showVolumePanel()
            true
        }

        layout_card_bg.setOnClickListener { hideAllCards() }
        btn_danmaku_send.setOnClickListener {
            // 两张输出型卡片（发弹幕 / 跳转时间）互斥：同时可见会叠在屏幕正中
            hideBatteryAudioBanner()
            card_jump_time.visibility = View.GONE
            refreshDanmakuPhraseBar()
            // 可选私有功能：颜色条跟着卡片一起出现；没有私有注入时槽位保持隐藏
            val colorScroll = findViewById<View>(R.id.danmaku_color_scroll)
            val colorShown = OptionalFeatures.attachDanmakuSendColorBar(
                this, colorScroll, findViewById(R.id.danmaku_color_row), isLiveMode, aid
            )
            if (!colorShown) colorScroll?.visibility = View.GONE
            layout_card_bg.visibility = View.VISIBLE
            card_danmaku_send.visibility = View.VISIBLE
        }
        findViewById<View>(R.id.danmaku_send).setOnClickListener {
            val editText = findViewById<EditText>(R.id.danmaku_send_edit)
            submitDanmakuText(editText, editText.text.toString())
        }
    }

    /** 刷新发弹幕卡片里的常用短语横条：点击插入，长按直发，为空时隐藏整行。 */
    private fun refreshDanmakuPhraseBar() {
        val scroll = findViewById<HorizontalScrollView>(R.id.danmaku_phrase_scroll) ?: return
        val row = findViewById<LinearLayout>(R.id.danmaku_phrase_row) ?: return
        val editText = findViewById<EditText>(R.id.danmaku_send_edit) ?: return
        val phrases = QuickPhraseStore.load()
        row.removeAllViews()
        if (phrases.isEmpty()) {
            scroll.visibility = View.GONE
            return
        }
        val bgRes = ThemeAttrs.drawableRes(this, R.attr.playerActionBackground)
        val padH = ToolsUtil.dp2px(8f)
        val padV = ToolsUtil.dp2px(4f)
        val gap = ToolsUtil.dp2px(4f)
        for (phrase in phrases) {
            val displayPhrase = if (isLiveMode) {
                QuickPhrasePolicy.fitForLimit(phrase, LiveDanmakuApi.MAX_TEXT_LENGTH)
            } else {
                phrase
            }
            if (displayPhrase.isEmpty()) continue
            val chip = TextView(this).apply {
                text = displayPhrase
                textSize = 12f
                setTextColor(Color.WHITE)
                setPadding(padH, padV, padH, padV)
                maxLines = 1
                if (bgRes != 0) setBackgroundResource(bgRes)
                setOnClickListener { TextInsertion.insertAtCursor(editText, displayPhrase) }
                setOnLongClickListener {
                    submitDanmakuText(editText, displayPhrase)
                    true
                }
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = gap
            }
            row.addView(chip, lp)
        }
        scroll.visibility = if (row.childCount > 0) View.VISIBLE else View.GONE
    }


    /** 发送弹幕（点击「发送」与长按短语胶囊共用）。 */
    private fun submitDanmakuText(editText: EditText, rawText: String) {
        if (rawText.trim().isEmpty()) {
            MsgUtil.showMsg(getString(R.string.msg_player_danmaku_empty))
            return
        }
        layout_card_bg.visibility = View.GONE
        card_danmaku_send.visibility = View.GONE

        // 直播与录播是两个完全不同的接口：#156 之前直播页只有 WebSocket 收弹幕、
        // 没有任何发送路径，点这里会走去视频弹幕接口（拿 aid/cid 当直播房间号用，必失败）
        if (isLiveMode) {
            sendLiveDanmaku(editText, rawText)
            return
        }

        CenterThreadPool.run {
            try {
                MsgUtil.showMsg(UiText.of("正在发送~"))

                // 可选私有功能：带了配色设置时由它整条代发；不在场就走普通发送（白色）
                val result = OptionalFeatures.sendVideoDanmakuExt(
                    cid, rawText, aid, video_now.toLong(), 1
                ) ?: DanmakuApi.sendVideoDanmakuByAid(
                    cid, rawText, aid, video_now.toLong(),
                    ToolsUtil.getRgb888(OptionalFeatures.danmakuSendColor()), 1
                )

                if (result == 0) {
                    MsgUtil.showMsg(UiText.of("发送成功喵~"))
                    runOnUiThread {
                        // 本地回显按选中的颜色画（渐变档回显白色，真实渐变要客户端渲染）
                        addDanmaku(
                            rawText,
                            OptionalFeatures.danmakuSendEchoColor()
                        )
                        if (editText.text.toString() == rawText) editText.setText("")
                    }
                } else {
                    MsgUtil.showMsg(UiText.fmt(UiText.of("发送失败：%1\$s"), result))
                }
            } catch (e: Exception) {
                e.printStackTrace()
                MsgUtil.err(e)
            }
        }
    }

    /**
     * 发送直播文本弹幕（反馈 #156）。
     *
     * 与录播弹幕的三点不同：
     * 1. 接口不同：走 [LiveDanmakuApi] 的 `api.live.bilibili.com/msg/send`，参数是 roomid / msg /
     *    csrf 那一套，没有 progress；录播是 `api.bilibili.com/x/v2/dm/post`。
     * 2. 字数上限不同：直播间是 20 字（录播是 100 字），本地先挡一道，服务端 1003212 再兜底。
     * 3. **不做本地回显**：直播间会用 WebSocket 把刚发的弹幕以 DANMU_MSG 推回来，这里再
     *    `addDanmaku` 一次屏幕上就会出现两条一模一样的。录播没有这个回推，所以才要手动补。
     *
     * 文案全部来自 strings.xml。**成功后清空输入框并给一句轻提示**（对齐 PiliPlus 的 toast 口径）：
     * 直播间虽然会用自己的 DANMU_MSG 把弹幕推回来，但网络差时那条可能延迟甚至丢，静默成功会让
     * 用户完全不知道到底发出去没有；这里是一行 toast，不弹窗、不挡画面。
     */
    private fun sendLiveDanmaku(editText: EditText, text: String) {
        when (LiveDanmakuApi.checkText(text)) {
            LiveDanmakuApi.TextCheck.EMPTY -> {
                MsgUtil.showMsg(getString(R.string.msg_player_danmaku_empty))
                return
            }

            LiveDanmakuApi.TextCheck.TOO_LONG -> {
                MsgUtil.showMsg(getString(R.string.msg_live_danmaku_too_long, LiveDanmakuApi.MAX_TEXT_LENGTH))
                return
            }

            else -> {}
        }

        CenterThreadPool.run {
            // 可选私有功能：直播的颜色由私有侧保证落在该直播间允许的配色表里
            val result = LiveDanmakuApi.send(
                aid, text, ToolsUtil.getRgb888(OptionalFeatures.danmakuSendColor())
            )
            when (result.kind) {
                LiveDanmakuApi.Kind.SUCCESS -> runOnUiThread {
                    if (!destroyed) editText.setText("")
                    MsgUtil.showMsg(getString(R.string.msg_live_danmaku_sent))
                }

                LiveDanmakuApi.Kind.LOCAL_THROTTLED -> {
                    val remainMs = LiveDanmakuApi.remainingThrottleMs(System.currentTimeMillis())
                    val seconds = ((remainMs + 999) / 1000).coerceAtLeast(1L)
                    MsgUtil.showMsg(getString(R.string.msg_live_danmaku_throttled, seconds))
                }

                LiveDanmakuApi.Kind.TOO_LONG -> MsgUtil.showMsg(
                    getString(R.string.msg_live_danmaku_too_long, LiveDanmakuApi.MAX_TEXT_LENGTH)
                )

                LiveDanmakuApi.Kind.NOT_LOGGED_IN -> MsgUtil.showMsg(
                    getString(R.string.msg_live_danmaku_not_logged_in)
                )

                LiveDanmakuApi.Kind.CSRF_INVALID -> MsgUtil.showMsg(
                    getString(R.string.msg_live_danmaku_csrf_invalid)
                )

                LiveDanmakuApi.Kind.RATE_LIMITED -> MsgUtil.showMsg(
                    getString(R.string.msg_live_danmaku_rate_limited)
                )

                LiveDanmakuApi.Kind.RISK_CONTROL -> MsgUtil.showMsg(
                    getString(R.string.msg_live_danmaku_risk_control)
                )

                else -> {
                    // 服务端原话优先（多数是中文），没有就退回错误码
                    val detail = if (result.message.isEmpty()) result.code.toString() else result.message
                    MsgUtil.showMsg(getString(R.string.msg_live_danmaku_failed, detail))
                }
            }
        }
    }

    private fun initSeekbars() {
        seekbar_progress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            @SuppressLint("SetTextI18n")
            override fun onProgressChanged(seekBar: SeekBar, position: Int, fromUser: Boolean) {
                // SeekBar 回调本身就在主线程，无需再 runOnUiThread
                // 有可跳片段时格式是 `00:31 / 01:43 (1:34)`，见 formatProgressText
                if (!isLiveMode) updateProgressText(position)
                // 新版拖动预览（设计稿 seek 态）：弧形拖动同样经过这里（它改的是同一个 SeekBar）。
                if (isSeeking) newPlayerUi?.setSeekPreview(true, position.toLong(), video_now.toLong(), video_all.toLong())
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                isSeeking = true
                newPlayerUi?.setSeekPreview(true, seekBar.progress.toLong(), video_now.toLong(), video_all.toLong())
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                isSeeking = false
                newPlayerUi?.setSeekPreview(false, 0L, 0L, 0L)
                if (isPrepared && !destroyed) {
                    // 统一走 seekToVideo：它同时 seek 视频、弹幕、外部音频轨，并压住
                    // progressChange 的偏差校正。原来这里只 seek 了视频（和弹幕），DASH 双文件
                    // 播放时 audioPlayer 仍停在旧位置，随后被 800ms 偏差校正再 seek 一次 ——
                    // 用户听到的就是"松手后声音停半秒到一秒"。
                    seekToVideo(seekbar_progress.progress.toLong())
                    autohideReset()
                }
            }
        })

        // 反馈 #449：进度条阻尼（默认开、可关）。关掉时不装触摸监听，保持 SeekBar 原生的绝对映射。
        if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SEEK_DAMPING, true)) attachDampedSeek(seekbar_progress)

        seekbar_speed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, position: Int, fromUser: Boolean) {
                if (fromUser && externalAudioSpeedLocked) {
                    // 反馈 #231：音轨分离的缓存加速只会让声音掉队，直接拒绝并弹回 1x。
                    // 改 progress 会再触发一次 fromUser=false 的回调，那一支负责把提示文字与
                    // 播放器速度一起按回去。
                    seekBar.progress = speedNormalIndex
                    MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_external_audio_speed_rejected)))
                    return
                }
                if (fromUser) {
                    // 反馈 #287：滑条只决定「最近档位」，真值统一交给 applySpeed（它同步文字、弹幕并落存档）。
                    applySpeed(speed_values[position.coerceIn(0, speed_values.size - 1)], persist = true)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                speedTimer?.cancel()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                speedTimer = Timer()
                val timerTask = object : TimerTask() {
                    override fun run() {
                        runOnUiThread { layout_speed.visibility = View.GONE }
                    }
                }
                speedTimer!!.schedule(timerTask, 200)
                // #143：倍速一变，DFM 的绘制/缓存窗口还按旧速率推进，新速率下弹幕会「稀」得
                // 很明显（用户报的「倍速后弹幕变少」）。松手时按当前播放位置重建一次时间轴。
                // 放在 onStopTrackingTouch 而不是 onProgressChanged：拖动过程中会连续回调，
                // 每次都重建等于反复清屏。
                rebuildDanmakuTimeline(video_now.toLong())
            }
        })
    }

    /**
     * 给进度条装「平方阻尼」拖动（控制台反馈 #449，算法见 [PlayerSeekDamping]）。
     *
     * 为什么用 OnTouchListener：SeekBar 自己的拖动是「手指绝对位置 → 进度」，改不掉。装一层
     * 触摸监听并返回 true 就把它接管过来——进度全部按位移算出来再写回 `progress`，写回仍会走
     * OnSeekBarChangeListener 的 onProgressChanged，时间文案与拖动预览照旧跟着刷新。
     *
     * 点一下（位移不到 [PlayerSeekDamping.TAP_SLOP_DP]）保持原语义：跳到按下的位置。
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachDampedSeek(bar: SeekBar) {
        val slopPx = ToolsUtil.dp2px(PlayerSeekDamping.TAP_SLOP_DP).toFloat()
        var downX = 0f
        var anchorFraction = 0f
        var tapFraction = 0f
        var dragged = false
        bar.setOnTouchListener { view, event ->
            if (!view.isEnabled || bar.max <= 0) return@setOnTouchListener false
            // 轨道宽度去掉左右内边距：进度只铺在轨道上，按在 padding 里不该算出负数
            val trackPx = (bar.width - bar.paddingLeft - bar.paddingRight).toFloat()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (trackPx <= 0f) return@setOnTouchListener true
                    downX = event.x
                    anchorFraction = bar.progress.toFloat() / bar.max
                    tapFraction = ((event.x - bar.paddingLeft) / trackPx).coerceIn(0f, 1f)
                    dragged = false
                    // 按下就把自动隐藏压住：那个 4 秒定时器从这一刻起不再收控制栏
                    startSeekDrag()
                    Logu.d("seek", "damp down anchor=" + anchorFraction + " track=" + trackPx)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (trackPx <= 0f) return@setOnTouchListener true
                    val dx = event.x - downX
                    if (!dragged && abs(dx) >= slopPx) dragged = true
                    if (dragged) {
                        // 位移以「半个轨道」为单位：推满半条轨道就走满整条，再远由 fraction 钳位
                        val ratio = dx / (trackPx / 2f)
                        val fraction = PlayerSeekDamping.fraction(anchorFraction, ratio)
                        bar.progress = (fraction * bar.max).toInt()
                        Logu.d("seek", "damp move ratio=" + ratio + " fraction=" + fraction + " progress=" + bar.progress)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val target = if (dragged) bar.progress.toLong()
                    else (tapFraction * bar.max).toInt().toLong()
                    Logu.d("seek", "damp up target=" + target + " dragged=" + dragged)
                    stopSeekDrag(bar, target, dragged)
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    // 触摸被父容器/系统收走：不跳转，只把拖动状态与预览收回来
                    isSeeking = false
                    newPlayerUi?.setSeekPreview(false, 0L, 0L, 0L)
                    autohideReset()
                    Logu.d("seek", "damp cancel")
                    true
                }
                else -> false
            }
        }
    }

    /** 进度条拖动开始：压住自动隐藏，并打开新版的拖动预览（反馈 #449）。 */
    private fun startSeekDrag() {
        isSeeking = true
        layout_control.removeCallbacks(hidecon)
        newPlayerUi?.setSeekPreview(true, seekbar_progress.progress.toLong(), video_now.toLong(), video_all.toLong())
    }

    /**
     * 进度条拖动结束（反馈 #449）。
     *
     * @param fromDrag 这次是拖动（true）还是点一下（false）。**拖完立刻收起控件**是这条反馈的定案：
     *   松手后画面马上回到全屏，用户不用再等那 4 秒（原来拖动中途控件被收走，进度条的触摸跟着断）。
     *   点一下仍走原来的「4 秒后自动隐藏」——轻点一下进度条就整屏变空，看起来像点坏了。
     */
    private fun stopSeekDrag(bar: SeekBar, target: Long, fromDrag: Boolean) {
        isSeeking = false
        newPlayerUi?.setSeekPreview(false, 0L, 0L, 0L)
        if (bar.progress.toLong() != target) bar.progress = target.toInt()
        if (isPrepared && !destroyed) seekToVideo(target)
        if (fromDrag) {
            newPlayerUi?.requestManualHide()
            hidecon.run()
        } else {
            autohideReset()
        }
    }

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
     * 跳转入口。
     *
     * @param userInitiated 是否由**用户手势/按键**发起。必须由调用点如实声明：自动跳过自己
     *   调这个方法时传 `false`，否则它会被当成「用户想留在这段里」而把片段误标成已处理，
     *   真正该跳的片段就被吃掉了（26.10.22「乱跳」的成因之一，见 [SkipCancelPolicy]）。
     */
    private fun seekToPosition(position: Long, userInitiated: Boolean = true) {
        if (ijkPlayer != null && isPrepared) {
            seekToVideo(position, userInitiated)
        }
    }

    /**
     * 用户主动跳转（拖进度条 / 快进快退）的**唯一入口**。
     *
     * 为什么不能各处各写一遍「ijkPlayer.seekTo + mDanmakuView.seekTo」：
     * ① 跳转后必须立刻把 `video_now` 改成新位置——它就是弹幕时钟的时间源
     * （见 [bindDanmakuView] 里绑的媒体时钟），不改的话弹幕会继续按旧位置推进。
     * 同时清 `video_now_last`，让进度条/字幕下一帧立即按新位置刷新。
     *
     * ② DASH 双文件（video.mp4 + audio.m4a）是视频、音频两个播放器，**只 seek 视频会让音轨留在旧位置**；
     * 而 `progressChange` 的 800ms 偏差校正随后会再 seek 一次音频，用户听到的是"停顿两次"。
     * 所以这里一并 seek 音频，并压住校正冷却（[AUDIO_RESYNC_COOLDOWN_MS]）。
     *
     * @param userInitiated 见 [seekToPosition]：默认 true。自动跳过自身调用时必须传 false。
     */
    private fun seekToVideo(position: Long, userInitiated: Boolean = true) {
        if (pausedSurfaceRepainting) {
            finishPausedSurfaceRepaint(pausedSurfaceRepaintGeneration, pausePlayer = true)
        }
        // #143：跳转前后要比较「是否跨了分段」，所以必须在 markSeekTarget 改掉 video_now 之前取。
        val previousPosition = video_now.toLong()
        // 用户手动拖进片头/片尾就算「已处理」，否则下一轮定时器会立刻把他弹走。
        // 自动跳过自己调用时不标记（userInitiated=false），两路不互相污染。
        onUserSeekTo(position, userInitiated)
        // markSeekTarget 依据它决定要不要起片头/片尾判定的静默期
        pendingSeekIsAutoSkip = !userInitiated
        markSeekTarget(position)
        pendingSeekIsAutoSkip = false

        ijkPlayer?.seekTo(position)
        // 反馈 #215：IJK 的 seek 是异步的，落点有没有生效只能过一会儿再看。1.5 秒后实测一次，
        // 偏离目标就留一条 W 日志（进崩溃报告带的内存缓冲），把"松手后跳到别的点"这类投诉变成证据。
        mainHandler?.postDelayed({
            if (!destroyed) {
                val actual = try {
                    ijkPlayer?.currentPosition ?: -1L
                } catch (_: Exception) {
                    -1L
                }
                if (actual >= 0 && Math.abs(actual - position) > POSITION_BACKJUMP_ALERT_MS) {
                    Logu.w(
                        "进度条 seek 落点",
                        "目标 " + position + "ms，1.5s 后实际 " + actual + "ms"
                            + "（userInitiated=" + userInitiated + " 本地=" + !isOnlineVideo + "）"
                    )
                }
            }
        }, SEEK_LANDING_CHECK_MS)
        if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(position)
        // #143：跳转之后弹幕必须按新位置重新对轴。
        // - 跨段（片头 → 片尾这种）：只「补缺段」不够，DFM 的绘制子集与缓存窗口还钉在旧位置，
        //   补进来的段进不了当前窗口，用户看到的就是「跳过去之后弹幕明显变少」——整体重建；
        // - 同段内的小幅拖动（双击快进 10 秒）：旧窗口的段还有效，增量补即可（重建会闪一下白）。
        // 两个分支都必须在 mDanmakuView.seekTo 之后：否则新灌的段会被 DFM 的 seek 清掉。
        val rebuilt = DanmakuWindow.needsTimelineRebuild(previousPosition, position) &&
            rebuildDanmakuTimeline(position)
        if (!rebuilt) danmakuStreamLoader?.ensureWindow(position)
        // #41：先按静音策略校正外挂音轨的播放/暂停状态，再做 seek。
        // 静音状态下这条音轨此时已经暂停，`MediaPlayer.seekTo` 落在一个停止的播放器上，
        // 不存在"seek 重建输出缓冲、音量回到默认 1.0 而漏出一声"的窗口——
        // 这正是用户报的"静音时拖进度条，拖完会出声一小会"。
        syncExternalAudioPlayback()
        // 同步外部音频轨道：DASH 双文件时只 seek 视频会让音轨留在旧位置
        if (audioPlayer != null) {
            try {
                audioPlayer!!.seekTo(position.toInt())
            } catch (_: Exception) {}
            // seek 的冷却期内 progressChange 不再校正音频：MediaPlayer.seekTo 异步，
            // seek 未完成时 currentPosition 还停在旧位置，这时再校正等于同一位置 seek 两遍。
            audioResyncSuppressMs = android.os.SystemClock.elapsedRealtime() + AUDIO_RESYNC_COOLDOWN_MS
        }
    }

    /**
     * #143：按新时间窗重建弹幕时间轴（远跳 / 改倍速后调）。
     *
     * 只「补缺段」不够：DFM 的绘制子集与缓存窗口都还钉在旧位置，补进来的段进不了当前窗口，
     * 用户看到的就是「跳转或改倍速之后弹幕明显变少」。这里先清掉视图里属于旧窗口的弹幕
     * （`clearDanmakusOnScreen` 摘掉正在滚的，`removeAllDanmakus` 清内部列表），
     * 再让窗口加载器按新位置重灌一遍——命中磁盘缓存的段是同步读，不额外发请求。
     *
     * 必须在主线程调用（seek 链路与倍速滑条本来就在主线程）。
     *
     * @return true = 已重建；false = 窗口加载器接管不了（首窗口未交付 / 已回退整段接口），**没有清屏**
     */
    private fun rebuildDanmakuTimeline(position: Long): Boolean {
        val view = mDanmakuView
        if (!hasDanmaku || view == null) return false
        // 清屏前必须先确认有人能补：否则这一清就是把弹幕全清没了。
        if (danmakuStreamLoader?.canRebuildWindow() != true) return false
        try { view.clearDanmakusOnScreen() } catch (_: Exception) {}
        try { view.removeAllDanmakus(true) } catch (_: Exception) {}
        return danmakuStreamLoader?.rebuildWindow(position) == true
    }

    /**
     * 视频位置被动跳变（重播、切页、恢复现场）时同步 `video_now`。
     *
     * 不更新 `video_now` 的后果见 [seekToVideo]：弹幕时钟（媒体时钟）会继续按旧位置推进。
     */
    private fun markSeekTarget(position: Long) {
        // 反馈 #383：先记下「从哪儿跳的」，progressChange 靠它判断读数是不是还停在起点那一侧。
        // 注意必须取改 video_now 之前的旧值——改完就只剩目标位置了。
        seekHoldFromMs = video_now
        seekHoldUntilMs = android.os.SystemClock.elapsedRealtime() + SEEK_HOLD_MAX_MS
        video_now = position.toInt()
        video_now_last = -1 // 让 progressChange 下一帧立刻按新位置刷新进度条/字幕
        // 记下目标与静默窗口：IJK 的 seek 是异步的，落地前 progressChange 读到的还是旧位置，
        // 没有这两项就会把一个正在落地的有意跳转记成「播放位置回跳」。
        intendedSeekTargetMs = position.toInt()
        seekSettleUntilMs = android.os.SystemClock.elapsedRealtime() + SEEK_SETTLE_SUPPRESS_MS
        // 片头/片尾判定同样要等 seek 落地，否则 progressChange 把 video_now 拉回旧位置后
        // 会被立刻再判一次（「跳完又跳回去」）。只由自动跳过自己起静默期：用户主动拖动的落点
        // 已经被 onUserSeekTo 正式记为「已处理」，不需要时间兜底，也不该因为拖一下
        // 就压掉 600ms 的自动跳过。
        //
        // 合并说明：这里原本还写 `danmakuSnapCount = 0` / `danmakuResyncMs = now`，弹幕时钟改成
        // 媒体时钟（见 bindDanmakuView）后这两个字段已删除，静默期直接按当前时刻算，语义不变。
        if (pendingSeekIsAutoSkip) {
            skipQuietUntilMs = android.os.SystemClock.elapsedRealtime() + SKIP_QUIET_AFTER_SEEK_MS
        }
    }

    /**
     * 这次读数是不是「一次有意跳转正在落地」——回跳守卫据此让路。
     *
     * 两条必须同时成立：
     * - 还在 [seekSettleUntilMs] 静默窗口内（seek 还没落地的窗口）；
     * - 读数已经贴住 [intendedSeekTargetMs]（容差见 [SEEK_SETTLE_TOLERANCE_MS]）。
     *
     * 第二条是关键：用户拖到 10 分钟后播放器真的自己往回跳到 0，读数离目标很远，
     * 照样会报警；而「重播回 0」的读数正好贴住目标 0，被这条挡下。
     */
    private fun isSeekSettlingInto(position: Int): Boolean {
        if (intendedSeekTargetMs < 0) return false
        if (android.os.SystemClock.elapsedRealtime() > seekSettleUntilMs) return false
        return Math.abs(position - intendedSeekTargetMs) <= SEEK_SETTLE_TOLERANCE_MS
    }

    /**
     * 本次播放是否为**番剧/影视（PGC）**——自动跳过片头片尾只对 PGC 生效（反馈 #99 的首道闸）。
     *
     * 为什么必须有这道闸：`x/player/wbi/v2` 的 `view_points` 在 **UGC 稿件上是分段章节**，
     * 不是片头片尾——普通投稿（反馈 #99 里的 `BV1U74w6XEbB`）每个章节的 `type` 都恒为 2，
     * 而 2 恰好是番剧的「片尾」类型，于是每个分段都被当片尾跳，「一直跳过片尾」。
     * 只能靠「这条稿件本来就不该有片头片尾」来挡，不能指望 `type` 字段自己会区分。
     *
     * 判据以 Intent 里的 PGC 标记（[pgcPlaybackFlag]）为准，** epid 兜底**：
     * 标记由 `PlayerApi.buildTerminalPlayerIntent` 从 `PlayerData.isBangumi` 写入（所有入口自动带上），
     * 缺标记时退回看 epid——它只有番剧才非 0。两个都不看 seasonId（缺季信息时番剧也可能只有 epid）。
     * 「两个都没有按 UGC」是 fail-closed——判错方向宁可不跳，也不能把普通投稿跳飞。
     *
     * 直播与本地文件同样恒为非 PGC（它们的 [PlayerData.type] 是 TYPE_LIVE / TYPE_LOCAL）。
     */
    private fun isPgcPlayback(): Boolean = pgcPlaybackFlag

    /**
     * 是否需要 `view_points` 数据：「显示视频分段」与「自动跳过片头片尾」都用得到。
     *
     * 26.10.10 撤回期间这里只有分段显示一项（撤回后没人消费片段表，白拉接口）；
     * 26.10.22 恢复后把 `PLAYER_SKIP_OP_ED` 加回来——**按存档原文判断，不要包一层
     * [SkipOpEdPrefs.isEnabled]**：那会把总开关状态也算进来，将来一旦再撤回，
     * 老用户存档里的 `true` 仍会让接口白拉一次。
     */
    private fun needViewPoints(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SHOW_VIEWPOINTS, true) ||
                SkipOpEdPrefs.storedMode() != SkipOpEdPolicy.MODE_OFF

    /**
     * 当前五档档位（0=关 / 1=仅头 / 2=仅尾 / 3=都跳 / 4=询问）。
     *
     * 每次判定都重读：设置页改完档位回到播放器就该生效，不缓存。
     * 总开关（[SkipOpEdPrefs.FEATURE_ENABLED]）为假时 [SkipOpEdPrefs.currentMode] 直接返回「关」。
     */
    private fun skipOpEdMode(): Int = SkipOpEdPrefs.currentMode()

    /**
     * 自动跳过片头片尾当前是否生效。
     *
     * 是否生效 = [SkipOpEdPrefs.FEATURE_ENABLED]（与存档无关的总否决位）**且** 用户档位不是「关」。
     * 档位与迁移判据统一走 [SkipOpEdPrefs]/[SkipOpEdPolicy]，别在调用点写死字面量。
     */
    private fun skipOpEdEnabled(): Boolean = SkipOpEdPolicy.isEnabled(skipOpEdMode())

    /**
     * 自动跳过片头/片尾（五档）。
     *
     * 触发条件：当前位置落在一段**还没处理过**的片头/片尾里，且当前档位允许该类型。
     * 「该不该跳、跳完记哪个片段」全部由 [SkipDecider] 决定（每个片段只跳一次、
     * 换P 后旧片段不参与判定），这里只负责档位分支、时间兜底的静默期与真正的跳转。
     *
     * 「询问」档**绝不自动 seek**：只弹一次 Snack，由用户点「跳过」才动。
     */
    private fun maybeAutoSkipOpEd(positionSec: Double) {
        if (skipDecider.segments.isEmpty()) return
        val mode = skipOpEdMode()
        if (!SkipOpEdPolicy.isEnabled(mode)) return
        // 刚跳过一次：等 IJK 的异步 seek 落地再判，否则 video_now 回弹到旧位置会再判一次
        if (android.os.SystemClock.elapsedRealtime() < skipQuietUntilMs) return
        val segment = ViewPointSkip.segmentAt(positionSec, skipDecider.segments) ?: return
        // 两道护栏（与参考实现同口径，自动跳与询问两档都受约束）：
        // ① 离片段结束不足 15 秒：跳了几乎没收益，却会打断缓冲让画面抖一下——续播落在片头中段时
        //    最常触发（例如从 84s 继续播 0–89s 的片头，只剩 5 秒）。
        // ② 片段终点超出视频总时长（上游脏数据）：照它跳会直接落到播放器末尾，等于「一开播就播完」。
        //    总时长取 video_all（毫秒）优先，它没就绪时退回播放器自己的 duration。
        val totalDurationSec = if (video_all > 0) video_all / 1000.0 else (ijkPlayer?.duration ?: 0L) / 1000.0
        if (!ViewPointSkip.hasEnoughRemaining(positionSec, segment)) return
        if (ViewPointSkip.isBeyondDuration(segment, totalDurationSec)) {
            Logu.w("跳过片头片尾", "片段终点超出总时长，忽略：" + segment.fromSec + "s -> " + segment.toSec + "s / 总时长 " + totalDurationSec + "s")
            return
        }
        if (SkipOpEdPolicy.shouldAutoSkip(mode, segment.type)) {
            val decided = skipDecider.decide(positionSec) ?: return
            Logu.d("跳过片头片尾", "跳过 type=" + decided.type + " " + decided.fromSec + "s -> " + decided.toSec + "s")
            // 落点是区间的右端点（右开区间之外），所以不会被自己再次判定
            seekToPosition((decided.toSec * 1000.0).toLong(), userInitiated = false)
            showSkipUndoSnack(decided)
            return
        }
        if (SkipOpEdPolicy.shouldAsk(mode, segment.type)) {
            // 每集（每次 reset）同一片段只问一次：不点就继续播，别 250ms 弹一条
            if (askedSkipKeys.add(ViewPointSkip.keyOf(segment))) showSkipAskSnack(segment)
        }
    }

    /**
     * 「询问」档的提示：检测到片头/片尾，问用户跳不跳。
     *
     * 这里刻意不调 [SkipDecider.decide]（那会把片段记成已处理），只在用户点「跳过」时才决定并跳转；
     * 不操作则本轮不再问（[askedSkipKeys] 已记）。
     */
    private fun showSkipAskSnack(segment: ViewPointSkip.Segment) {
        val isOpening = segment.type == ViewPointSkip.TYPE_OP
        val action = MsgUtil.Action(UiText.of(getString(R.string.player_s_skip_action)), View.OnClickListener {
            val decided = skipDecider.decide(segment.fromSec) ?: return@OnClickListener
            seekToPosition((decided.toSec * 1000.0).toLong(), userInitiated = false)
            showSkipUndoSnack(decided)
        })
        val anchor = findViewById<View>(android.R.id.content) ?: return
        MsgUtil.createSnack(
            anchor,
            UiText.of(
                getString(if (isOpening) R.string.player_s_skip_ask_op else R.string.player_s_skip_ask_ed)
            ),
            Snackbar.LENGTH_LONG,
            action
        ).show()
    }

    /** 跳过后给一次反悔机会：屏幕下方留一个「撤回」按钮，点一下回到被跳过的地方。 */
    private fun showSkipUndoSnack(segment: ViewPointSkip.Segment) {
        val isOpening = segment.type == ViewPointSkip.TYPE_OP
        val action = MsgUtil.Action(UiText.of("撤回"), View.OnClickListener {
            // 期间又跳过别的片段、或用户自己拖过进度，这条「撤回」就过期了，别把人拽回去
            if (!skipDecider.isUndoValid(segment)) return@OnClickListener
            skipDecider.clearUndo()
            // 跳回片段起点；此时该片段已在已处理集合里，不会再被自动跳过
            seekToPosition((segment.fromSec * 1000.0).toLong())
            MsgUtil.showMsg(if (isOpening) UiText.of("已回到片头") else UiText.of("已回到片尾"))
        })
        val anchor = findViewById<View>(android.R.id.content) ?: return
        MsgUtil.createSnack(anchor, if (isOpening) UiText.of("已跳过片头") else UiText.of("已跳过片尾"), Snackbar.LENGTH_LONG, action).show()
    }

    /**
     * 每次进度回调时把当前进度交给附加标注覆盖层（片头片尾之外的另一路数据源）。
     *
     * 与 [maybeAutoSkipOpEd] 完全平行、互不干扰；覆盖层不在场时什么都不做，
     * 等价于「没有这一路标注」。
     */
    private fun maybeAutoSkipSegment(positionSec: Double) {
        ensureSegmentOverlay()?.onTick(positionSec)
    }

    /**
     * 从设置页返回播放页时（包括暂停态）立即把最新的标注设置同步到界面上。
     */
    private fun syncSegmentSettingsOnResume() {
        if (isLiveMode || !::seekbar_progress.isInitialized) return
        segmentOverlay?.refresh()
        refreshViewPointButton()
    }

    /**
     * 读取本地缓存目录中的 `segments.json`（附加标注载荷 + B站官方分段 `view_points`）。
     *
     * 严格只读本地文件、不主动联网；加载完成后直接套用用户当前的跳过 / 询问 / 标记渲染设置。
     * 必须在后台线程或由调用方切后台执行（内部已包 [CenterThreadPool.run]）。
     */
    private fun loadLocalSegments() {
        val targetDir = localMediaDir ?: return
        CenterThreadPool.run {
            val cached = CacheSegmentStore.read(targetDir) ?: return@run
            val meta = VideoMetaManager.readMeta(targetDir)
            val effectiveCid = if (cached.cid > 0L) cached.cid else meta.cid
            val effectiveIsPgc = cached.isPgc ||
                meta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC ||
                meta.mediaId > 0L ||
                meta.epid > 0L

            val loadedViewPoints = ArrayList(cached.viewPoints)
            val opEdSegments = if (SkipOpEdPrefs.FEATURE_ENABLED && loadedViewPoints.isNotEmpty()) {
                ViewPointSkip.buildSegments(
                    loadedViewPoints.map {
                        ViewPointSkip.Segment(it.type, it.from.toDouble(), it.to.toDouble(), it.content)
                    },
                    allowAutoSkip = effectiveIsPgc
                )
            } else {
                emptyList()
            }

            runOnUiThread {
                if (destroyed || isOnlineVideo || isLiveMode || localMediaDir != targetDir) {
                    return@runOnUiThread
                }
                localSegmentCid = effectiveCid
                localSegmentIsPgc = effectiveIsPgc
                localSegmentsLoadedDir = targetDir

                if (loadedViewPoints.isNotEmpty()) {
                    viewPoints = loadedViewPoints
                    skipDecider.applyLoaded(opEdSegments)
                    if (effectiveIsPgc) maybeShowSkipGuide()
                }

                if (!effectiveIsPgc) {
                    // 载荷本身可空（这一路从没拉到过 / 拉过但为空），空就不必交给覆盖层
                    val payload = cached.extPayload
                    if (payload != null) {
                        segmentOverlay?.onOfflinePayload(payload, effectiveCid, false)
                    }
                }

                refreshViewPointButton()
                Logu.d(
                    "本地片段标记",
                    "加载完成 dir=${targetDir.name} cid=$effectiveCid pgc=$effectiveIsPgc " +
                        "ext=${cached.extPayload?.length ?: 0} viewPoints=${loadedViewPoints.size}"
                )
            }
        }
    }


    /**
     * 把覆盖层给出的区间 / 点画到进度条上（含圆屏的弧形进度条）。
     */
    private fun refreshSegmentMarks() {
        if (!::seekbar_progress.isInitialized) return
        val marks = segmentOverlay?.marks().orEmpty()
        val points = segmentOverlay?.points().orEmpty()
        if (marks.isEmpty()) {
            seekbar_progress.clearMarks()
        } else {
            seekbar_progress.setMarks(marks.map { HighEnergyProgressBar.Mark(it.fromMs, it.toMs, it.color) })
        }
        if (points.isEmpty()) {
            seekbar_progress.clearPointMarks()
        } else {
            seekbar_progress.setPointMarks(points.map { HighEnergyProgressBar.PointMark(it.posMs, it.color) })
        }
        newPlayerUi?.arcProgress()?.let { arcView ->
            arcView.setMarks(seekbar_progress.segmentMarks)
            arcView.setPointMarks(seekbar_progress.jumpPointMarks)
        }
    }

    /**
     * 进度条时间文案：`00:31 / 01:43`，有可跳片段时补一个括号 `00:31 / 01:43 (1:34)`。
     *
     * 括号里是**扣掉可跳片段之后的时长**（[OptionalFeatures.SegmentOverlay.savedMs]），不是"还剩多久"：用户在进度条
     * 上看的是"这片刻完广告实际多长"，跳完之后自己看到的片子就是括号里那个数。
     */
    private fun formatProgressText(positionMs: Int): String {
        val current = StringUtil.toTime(positionMs / 1000)
        val saved = segmentOverlay?.savedMs() ?: 0L
        val totalMs = video_all.toLong()
        if (saved <= 0L || totalMs <= saved) return current + "/" + progress_str
        return getString(
            R.string.player_progress_saved,
            current,
            progress_str,
            StringUtil.toTime(((totalMs - saved) / 1000L).toInt()),
        )
    }

    /**
     * 写一次进度时间。新版圆屏按设计稿排成一行 `03:12 / 08:41`（后半段 60% 不透明），
     * 其余情况沿用原格式（`03:12/08:41`，有可跳片段时带括号）。
     */
    private fun updateProgressText(positionMs: Int) {
        val sec = positionMs / 1000
        val saved = segmentOverlay?.savedMs() ?: 0L
        val totalMs = video_all.toLong()
        val controller = newPlayerUi
        val useRound = controller != null && screen_round
        if (!isSeeking &&
            sec == lastProgressTextSec &&
            saved == lastProgressTextSaved &&
            totalMs == lastProgressTextTotalMs &&
            useRound == lastProgressTextRound
        ) {
            return
        }
        lastProgressTextSec = sec
        lastProgressTextSaved = saved
        lastProgressTextTotalMs = totalMs
        lastProgressTextRound = useRound

        if (useRound && controller != null) {
            val suffix = if (saved > 0L && totalMs > saved)
                " (" + StringUtil.toTime(((totalMs - saved) / 1000L).toInt()) + ")" else ""
            text_progress.text = controller.roundProgressText(
                StringUtil.toTime(sec),
                progress_str,
                suffix,
            )
            return
        }
        text_progress.text = formatProgressText(positionMs)
    }

    /** 片段表变了就重画一次时间文案（暂停时没有 250ms tick，不主动刷会停在旧的括号上）。 */
    private fun refreshProgressText() {
        if (!::text_progress.isInitialized) return
        if (isLiveMode) return
        updateProgressText(seekbar_progress.progress)
    }

    /** 看点卡片里点过某条附加标注后交给覆盖层记住（本次播放不再出现）。 */
    private fun markSegmentHighlightSeen(key: String) {
        segmentOverlay?.markHighlightSeen(key)
        refreshSegmentOverlayUi()
    }

    /** 当前视频的 BVID：Intent 带了就用，没带就按 aid 现查一次（结果缓存到 [bvid]）。 */
    private fun resolveBvid(): String {
        if (bvid.isNotEmpty()) return bvid
        if (aid <= 0) return ""
        return try {
            val info = VideoInfoApi.getVideoInfo(aid)
            val resolved = info?.bvid.orEmpty()
            if (resolved.isNotEmpty()) bvid = resolved
            resolved
        } catch (e: Exception) {
            Logu.w("视频信息", "按 aid 查 bvid 失败: " + e.message)
            ""
        }
    }


    /** 设置顶栏标题（原始文本），胶囊状态由覆盖层决定，见 [renderPlayerTitle]。 */
    private fun setPlayerTitle(raw: String?) {
        playerTitleRaw = raw.orEmpty()
        renderPlayerTitle()
        // 换条时顶栏标题会变，听视频卡片的曲目名得跟着换（反馈 #423）
        refreshAudioOnlyCard()
    }

    /**
     * 把「整片标签胶囊 + 原标题」画进顶栏 [text_title]。
     *
     * 样式直接复用视频详情页标题前那枚胶囊（`VideoInfoFragment.getTitleSpan`）：同样的
     * [RadiusBackgroundSpan]（白字 + 主题色底），只是这里囊的是「广告/自我推广」这类整片标注。
     * 全仓并没有「互动视频/联合投稿」的独立图标，那枚胶囊就是它们的视觉形态。
     *
     * 注意 [text_title] 的 `drawableStartCompat` 是返回箭头，所以胶囊要留一个前导空格，
     * span 从 0 开始才盖得住底色。
     */
    private fun renderPlayerTitle() {
        // text_title 是 @JvmField 可空字段（不是 lateinit），没初始化完就什么都别画
        val view = text_title ?: return
        val title = playerTitleRaw
        val badge = segmentOverlay?.titleBadge().orEmpty()
        if (badge.isEmpty() || title.isEmpty()) {
            view.text = title
            return
        }
        val raw = " $badge $title"
        val span = SpannableString(UiText.of(raw))
        span.setSpan(
            RadiusBackgroundSpan(
                0,
                resources.getDimension(R.dimen.card_round).toInt(),
                Color.WHITE,
                ColorScheme.PRIMARY,
            ),
            0,
            badge.length + 2,
            Spanned.SPAN_INCLUSIVE_EXCLUSIVE,
        )
        view.text = span
    }


    /**
     * 用户主动拖动/按键跳转时，把落点所在的片头/片尾标记成「已处理」。
     *
     * 用户主动拖进片头，说明他就是想看看片头，不能被下一轮定时器又弹走。
     * 自动跳过自己跳到区间右端点（区间之外），所以不会误伤这里。
     *
     * @param userInitiated 只有用户发起时才标记。自动跳过自己、以及自动流程调用 seekToVideo 时
     *   必须传 false——传错了会让片段被误标，真正该跳的片段反而被吃掉
     *   （26.10.22「乱跳」的成因之一，判据收敛在 [SkipCancelPolicy.cancelKeyFor]）。
     */
    private fun onUserSeekTo(positionMs: Long, userInitiated: Boolean) {
        // 判据在 SkipDecider.onUserSeek（内部保留 SkipCancelPolicy.cancelKeyFor 的语义）：
        // 自动跳过自己传 false 进来时一律不算「用户反悔」。
        if (!userInitiated) return
        skipDecider.onUserSeek(positionMs)
        // 广告片段同理：用户主动拖进某段广告里，就当他想看这一段
        segmentOverlay?.onUserSeek(positionMs)
    }

    /**
     * 第一次在「有片头片尾」的视频里播放时提示一次。
     *
     * **判据是「引导过没有」，不是「开关开着没有」**（见 [SkipOpEdPrefs.shouldShowGuide]）：
     * 26.10.22 恢复后默认关闭，所以「首次遇到有片头片尾的视频」正是告诉用户「这功能存在」的时机，
     * 界面上带一个「开启」按钮；若还按「开关开着就不引导」，没主动开过的用户永远不会知道有它。
     * 开关已开时文案改为「已自动跳过、可撤回」，不再劝用户「开启」。
     */
    private fun maybeShowSkipGuide() {
        // 总开关为假（再次紧急撤回）时连引导都不能出现：引导上带「开启」按钮，点了会往存档里写 true，
        // 等于给了用户一条绕过闸门的路（虽然闸门仍然拦得住，但弹一条已经下线的功能提示本身就是骚扰）。
        if (!SkipOpEdPrefs.FEATURE_ENABLED) return
        // Debug 包不弹首次引导（见 BiliTerminal.isAutoPopupSuppressed）。早退放在写
        // PLAYER_SKIP_OP_ED_GUIDED 之前，debug 里不会把「已引导」记账位吃掉。
        if (BiliTerminal.isAutoPopupSuppressed()) return
        val enabled = skipOpEdEnabled()
        if (!SkipOpEdPrefs.shouldShowGuide(
                skipDecider.segments.isNotEmpty(),
                SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SKIP_OP_ED_GUIDED, false)
            )
        ) return
        SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_SKIP_OP_ED_GUIDED, true)
        val action = MsgUtil.Action(SkipOpEdPrefs.guideActionText(enabled), View.OnClickListener {
            if (!enabled) {
                // 引导只负责「一键开启」：写都跳（与升级前布尔开关打开的行为一致）
                SkipOpEdPrefs.storeMode(SkipOpEdPrefs.GUIDE_ENABLE_MODE)
                MsgUtil.showMsg(UiText.of("已开启自动跳过片头片尾"))
            }
        })
        val anchor = findViewById<View>(android.R.id.content) ?: return
        MsgUtil.createSnack(
            anchor, SkipOpEdPrefs.guideText(enabled), Snackbar.LENGTH_LONG, action
        ).show()
    }

    /**
     * 左右滑动控制进度（横向滑动快进/快退）。返回 true 表示事件已被滑动进度消费。
     * 仅在开启设置、未缩放视频、非直播、已准备就绪且**没有按住长按加速**时生效。
     */
    private fun handleSwipeSeekTouch(event: MotionEvent): Boolean {
        // 缩放状态取画面的实际比例，不读 gesture_scaled（那个标志在 ACTION_UP 就复位，
        // 捏合放大松手后会把调进度重新放行——26.10.20 修的正是这个）。
        // 长按加速期间同理：按住时不消费横滑，松手（含 ACTION_CANCEL）后自动恢复。
        val seekAllowed = PlayerSwipeSeekPolicy.isSeekAllowed(
            swipeSeekEnabled, isPrepared, isLiveMode, ijkPlayer != null,
            layout_video.scaleX, layout_video.scaleY, onLongClick
        )
        if (!seekAllowed) {
            // 门闸关闭时顺手收掉可能残留的浮层：横滑激活浮层后再捏合缩放，最终 ACTION_UP 会走到
            // 这里提前返回，ACTIVE 分支的清理永远执行不到；而缩放期间又进不来，浮层就会一直挂着。
            cancelSwipeSeekIfActive()
            return false
        }
        if (event.pointerCount != 1) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeSeekStartX = event.x
                swipeSeekActive = false
                // 反馈 #449：每条手势都从「没取消」开始，胶囊等真正激活横滑时才出现
                swipeSeekCancelled = false
                // 拖动是"相对起点 + 位移"，起点用 video_now 即可，不必为了几十毫秒的精度在主线程上摸 native 锁
                swipeSeekStartPos = video_now.toLong()
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                val deltaX = event.x - swipeSeekStartX
                if (!swipeSeekActive && abs(deltaX) > swipeSeekThreshold) {
                    swipeSeekActive = true
                    swipeSeekStartPos = video_now.toLong()
                    // #94a：灵敏度每次手势重读存档，设置页改完回播放器立即生效，不必重建页面
                    swipeSeekScale = PlayerSwipeSeekScalePolicy.fromStored(
                        SharedPreferencesUtil.getString(
                            SettingsKeys.PLAYER_SWIPE_SEEK_SCALE,
                            PlayerSwipeSeekScalePolicy.DEFAULT_STORED
                        )
                    )
                    gesture_click_disabled = true
                    // 新版：滑动空降开始时收起控件也是用户主动行为，暂停时同样要收。
                    newPlayerUi?.requestManualHide()
                    hidecon.run()
                    swipe_seek_overlay.visibility = View.VISIBLE
                    // 反馈 #449：横滑一开始就把底部中央的「取消」胶囊摆出来
                    swipeSeekCancelled = false
                    seek_cancel_hint.setText(R.string.player_seek_cancel)
                    seek_cancel_hint.visibility = View.VISIBLE
                    Logu.d("seek", "swipe active start=" + swipeSeekStartPos)
                }
                if (swipeSeekActive) {
                    val width = layout_control.width.toFloat().coerceAtLeast(1f)
                    val duration = ijkPlayer!!.duration
                    // 反馈 #449：手指移到「取消」胶囊上就把目标退回起点，松手即放弃这次调整
                    updateSwipeSeekCancelState(event.rawX, event.rawY)
                    // 倍率与 [0, duration] 的钳制都在纯函数里做，播放页只拿结果画浮层
                    val target = if (swipeSeekCancelled) swipeSeekStartPos
                    else PlayerSwipeSeekScalePolicy.targetMs(
                        swipeSeekStartPos, deltaX, width, duration, swipeSeekScale
                    )
                    swipeSeekTarget = target
                    Logu.d("seek", "swipe move deltaX=" + deltaX + " target=" + target + " cancelled=" + swipeSeekCancelled)
                    seekbar_progress.progress = target.toInt()
                    updateSwipeSeekOverlay(target, duration)
                    return true
                }
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swipeSeekActive) {
                    swipeSeekActive = false
                    swipe_seek_overlay.visibility = View.GONE
                    seek_cancel_hint.visibility = View.GONE
                    if (swipeSeekCancelled) {
                        // 划进胶囊再松手：进度条退回起点、不 seek，只提示一次
                        swipeSeekCancelled = false
                        seekbar_progress.progress = swipeSeekStartPos.toInt()
                        MsgUtil.showMsg(UiText.of(getString(R.string.player_seek_cancelled)))
                        Logu.d("seek", "swipe cancel restore=" + swipeSeekStartPos)
                    } else if (isPrepared && ijkPlayer != null) {
                        seekToPosition(swipeSeekTarget)
                        Logu.d("seek", "swipe commit target=" + swipeSeekTarget)
                    }
                    autohideReset()
                    return true
                }
                return false
            }
        }
        return false
    }

    private fun parkSpeedHintForLongPress() {
        if (!::text_speed.isInitialized || !::lock_holder.isInitialized) return
        if (text_speed.parent !== lock_holder) {
            val parent = text_speed.parent as? ViewGroup
            if (parent != null) {
                speedHintOriginalParent = parent
                speedHintOriginalIndex = parent.indexOfChild(text_speed)
                speedHintOriginalLp = text_speed.layoutParams
                parent.removeView(text_speed)
            } else {
                speedHintOriginalParent = null
                speedHintOriginalIndex = -1
                speedHintOriginalLp = null
            }
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL
            )
            lp.leftMargin = ToolsUtil.dp2px(4f)
            text_speed.layoutParams = lp
            lock_holder.addView(text_speed)
        }
        text_speed.visibility = View.VISIBLE
    }

    private fun unparkSpeedHintAfterLongPress() {
        if (!::text_speed.isInitialized || !::lock_holder.isInitialized) return
        if (text_speed.parent !== lock_holder) return
        lock_holder.removeView(text_speed)
        val origParent = speedHintOriginalParent
        val origIndex = speedHintOriginalIndex
        val origLp = speedHintOriginalLp
        speedHintOriginalParent = null
        speedHintOriginalIndex = -1
        speedHintOriginalLp = null
        if (origParent != null && origParent.isAttachedToWindowCompat()) {
            if (origLp != null) text_speed.layoutParams = origLp
            val safeIndex = origIndex.coerceIn(0, origParent.childCount)
            origParent.addView(text_speed, safeIndex)
        } else {
            applyPlayerButtonLayout()
        }
    }

    private fun View.isAttachedToWindowCompat(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) isAttachedToWindow else windowToken != null

    /**
     * 结束长按加速，恢复用户选中的倍速与文案。
     *
     * **ACTION_UP 与 ACTION_CANCEL 都要调用**：长按加速期间横滑不再消费（见 [PlayerSwipeSeekPolicy]
     * 的 longPressBoost 门闸），若触摸被父容器/失焦 CANCEL 后 `onLongClick` 卡在 true，
     * 滑动调进度会被永久拦掉、播放速度也停在长按倍速上。
     */
    private fun endLongPressBoost() {
        if (!onLongClick) return
        onLongClick = false
        // 反馈 #287：还回去的是用户真正选的那个倍速，不一定是滑条档位（可能是 1.37）。
        applySpeed(currentSpeed)
        unparkSpeedHintAfterLongPress()
        text_speed.visibility = if (!isLiveMode && !isAudioOnlyMode) View.VISIBLE else View.GONE
    }

    /**
     * 长按提示（text_speed）按设置里的百分比缩放。
     *
     * 每次长按重读存档（改完即生效），脏值/缺失由 [LongPressSwitchPolicy.hintScale] 回默认 1.0。
     */
    private fun applyLongPressHintScale() {
        val scale = LongPressSwitchPolicy.hintScale(
            SharedPreferencesUtil.getString(
                SettingsKeys.PLAYER_LONGPRESS_HINT_SCALE,
                LongPressSwitchPolicy.HINT_DEFAULT_STORED
            )
        )
        text_speed.scaleX = scale
        text_speed.scaleY = scale
    }

    /**
     * 播放页的两项「附加触摸」：
     * 1. 长按后纵向划切视频（上划=下一条 / 下划=上一条）；
     * 2. 点弹幕里的时间戳空降。
     *
     * 顺序不能反过来：切视频是一次拖动，空降判定只认短促点击，先判拖动可以避免
     * 拖动松手那一帧被当成点击。返回 true 表示这次触摸已被消费，调用方必须直接 return true。
     */
    private fun handlePlayerTouchExtras(event: MotionEvent): Boolean {
        // 缩放诊断（反馈 #128 / #102）：这两个分支跑在缩放判定之前，谁把事件抢走了要留痕，
        // 否则「捏合没反应」在日志里看不出是被前一个分支吞掉的。只是字段赋值，不影响返回值。
        if (handleLongPressSwitchTouch(event)) {
            zoomDiagSwallowedBy = PlayerTouchBranch.LONG_PRESS_SWITCH
            return true
        }
        if (handleDanmakuTimeJumpTap(event)) {
            zoomDiagSwallowedBy = PlayerTouchBranch.DANMAKU_TAP
            return true
        }
        return false
    }

    /**
     * 长按倍速期间，向上/向下划动切换视频。
     *
     * 与长按倍速的关系（回归重点）：**只有**长按已经生效（[onLongClick] 为 true）之后才开始记录起点，
     * 松开/取消仍走原来的 [endLongPressBoost] 复位路径，所以两条手势共享同一次长按但互不抢状态。
     * 开关关掉时直接返回 false，一次字段都不碰，行为与改造前完全一致。
     */
    private fun handleLongPressSwitchTouch(event: MotionEvent): Boolean {
        if (isLiveMode) return false
        if (!SharedPreferencesUtil.getBoolean(
                SettingsKeys.PLAYER_LONGPRESS_SWITCH,
                LongPressSwitchPolicy.DEFAULT_SWITCH_ENABLED
            )
        ) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longPressSwitchTracking = false
                longPressSwitchConsumed = false
                longPressSwitchStartAt = 0L
            }

            MotionEvent.ACTION_MOVE -> {
                if (!onLongClick || longPressSwitchConsumed) return false
                if (!longPressSwitchTracking) {
                    longPressSwitchTracking = true
                    longPressSwitchStartX = event.x
                    longPressSwitchStartY = event.y
                    longPressSwitchStartAt = event.eventTime
                    return false
                }
                val screenHeight =
                    if (layout_control.height > 0) layout_control.height
                    else resources.displayMetrics.heightPixels
                val direction = LongPressSwitchPolicy.direction(
                    dxPx = event.x - longPressSwitchStartX,
                    dyPx = event.y - longPressSwitchStartY,
                    screenHeightPx = screenHeight,
                    durationMs = event.eventTime - longPressSwitchStartAt,
                    touchSlopPx = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
                )
                if (direction == LongPressSwitchPolicy.NONE) return false
                longPressSwitchConsumed = true
                // 先复位倍速，再切页：切页会重建播放器，留着长按态会污染新实例的 speed。
                endLongPressBoost()
                gesture_click_disabled = true
                // 没有连播队列时静默不切（savePlaySessionNow 等逻辑都不用知道这里发生过什么）。
                if (direction == LongPressSwitchPolicy.NEXT) playNextFromQueue()
                else playPreviousFromQueue()
                return true
            }
        }
        return false
    }

    /**
     * 点击弹幕正文里的时间戳（如 `01:23` / `1:23:45`）直接空降。
     *
     * 为什么接在 `layout_control` 而不是 DFM 自己的 [DanmakuView.setOnDanmakuClickListener]：
     * `activity_player.xml` 里 `layout_control` 是后声明的全屏视图、盖在 `sv_danmaku` 上，
     * DFM 的 `DanmakuTouchHelper` 根本收不到触摸（详见 task-14 报告）。
     *
     * 判定用「短促 + 小位移」而不是只认 ACTION_UP：拖动进度条/双击/长按都会经过 UP，
     * 不筛会把它们全误判成空降。命中后返回 true 消费这次触摸，未命中返回 false 让原有点击逻辑照常走。
     */
    private fun handleDanmakuTimeJumpTap(event: MotionEvent): Boolean {
        if (isLiveMode || !isPrepared || !hasDanmaku) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                danmakuTapDownX = event.x
                danmakuTapDownY = event.y
                danmakuTapDownAt = event.eventTime
            }

            MotionEvent.ACTION_UP -> {
                // 控制栏开着时这次点击是「关控制栏」，不参与空降
                if (onLongClick || layout_top.visibility == View.VISIBLE) return false
                // 长按/拖动松手的事件时长会明显更长，不当作点击
                if (event.eventTime - danmakuTapDownAt > DANMAKU_TAP_MAX_MS) return false
                val slop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
                if (abs(event.x - danmakuTapDownX) > slop || abs(event.y - danmakuTapDownY) > slop) return false
                val view = mDanmakuView ?: return false
                if (!view.isPrepared) return false
                val hit = findTappedDanmaku(readVisibleDanmakus(view), event.x, event.y)
                    ?: return false
                val match = DanmakuTimestampPolicy.find(hit.text) ?: return false
                gesture_click_disabled = true
                seekToPosition(match.timeMs)
                MsgUtil.showMsg(
                    UiText.of(getString(R.string.player_s_danmaku_jump_done, match.raw))
                )
                Logu.d("danmaku", "点击时间戳空降：${match.raw} -> ${match.timeMs}ms")
                return true
            }
        }
        return false
    }

    /**
     * 弹幕视图 seek 的唯一入口。
     *
     * 不要直接调 `mDanmakuView.seekTo(...)`：DFM 把 seek 转成渲染线程（HandlerThread）上的
     * SEEK_POS 消息，`DrawTask.seek` 里要取 `Danmakus.last()` 做时间对轴；弹幕还没灌进来时
     * 那次取尾元素抛 `java.util.NoSuchElementException`（线上崩溃：`Danmakus.last` ←
     * `DrawTask.seek` ← `DrawHandler.handleMessage`，26.11.16 及更早版本），而且抛在 DFM
     * 自己的线程上，我们**接不住**。
     *
     * 走 [DanmakuManager.seekTo] 至少有两层好处：它自带 `isPrepared` 守卫（未就绪不发 seek）
     * 与 try/catch；弹幕视图已释放（管理器为 null）时也不会再往死视图上发消息。
     */
    private fun seekDanmakuTo(ms: Long) {
        val manager = danmakuManager
        if (manager != null) {
            manager.seekTo(ms)
            return
        }
        try {
            mDanmakuView?.takeIf { it.isPrepared }?.seekTo(ms)
        } catch (e: Exception) {
            Logu.w("danmaku", "弹幕 seek 失败: ${e.javaClass.simpleName}")
        }
    }

    /**
     * 读「当前可见弹幕集」，读不到就当没有。
     *
     * DFM 的渲染线程（`DrawTask.getVisibleDanmakusOnTime`）会在同一份 `Danmakus` 上增删条目，
     * 而 `Danmakus.subnew` 内部要对底下的 TreeSet 做 size()/toArray()——与渲染线程并发时直接抛
     * ConcurrentModificationException（线上崩溃 #340：`PlayerActivity.handleDanmakuTimeJumpTap`
     * ← `DanmakuView.getCurrentVisibleDanmakus`，DJI RC 2 / 26.11.07）。
     * 这条路径只是判断「这一下点到了哪条弹幕」，读失败就当作没点中，绝不让一次点击把播放器带崩。
     */
    private fun readVisibleDanmakus(view: IDanmakuView): IDanmakus? {
        return try {
            view.currentVisibleDanmakus
        } catch (e: RuntimeException) {
            Logu.w("danmaku", "读取可见弹幕失败，本次点击不参与空降: ${e.javaClass.simpleName}")
            null
        }
    }

    /** 在被点到坐标上找一条可见弹幕；DFM 的命中判定是矩形包围盒，与它自己的 touch helper 一致。 */
    private fun findTappedDanmaku(danmakus: IDanmakus?, x: Float, y: Float): BaseDanmaku? {
        if (danmakus == null || danmakus.isEmpty) return null
        val iterator: IDanmakuIterator = danmakus.iterator()
        while (iterator.hasNext()) {
            val danmaku = iterator.next() ?: continue
            if (!danmaku.isShown) continue
            if (x >= danmaku.left && x <= danmaku.right && y >= danmaku.top && y <= danmaku.bottom) {
                return danmaku
            }
        }
        return null
    }

    /** 收掉可能残留的滑动进度浮层；浮层与标志都不存在时不动 UI。 */
    private fun cancelSwipeSeekIfActive() {
        if (!swipeSeekActive && swipe_seek_overlay.visibility != View.VISIBLE) return
        swipeSeekActive = false
        swipe_seek_overlay.visibility = View.GONE
        // 反馈 #449：作废标志与「取消」胶囊一起收，否则下一次横滑会带着上一轮的取消态进来
        swipeSeekCancelled = false
        seek_cancel_hint.visibility = View.GONE
    }

    /**
     * 横划调进度时底部中央的「取消」胶囊（反馈 #449）。
     *
     * 手指压在胶囊上就作废这次调整：目标退回起点、胶囊文案换成「松开取消」；滑出去再恢复，
     * 也就是「拖错了还能收回来」。只在横划里用，进度条拖动不提供取消。
     *
     * 坐标口径：`getGlobalVisibleRect` 给的是**窗口坐标**，[rawX]/[rawY] 是**屏幕坐标**。
     * 26.12.09 之前直接拿两者比，只在「窗口左上角正好在屏幕 (0,0)」的设备上碰巧正确；
     * 状态栏没被全屏吃掉、挖孔屏窗口下移、悬浮窗/分屏的设备上命中区会整体平移，
     * 表现就是「手指压在胶囊上不触发、离开胶囊反而取消」。现在先把窗口原点减掉再比，
     * 换算与边界判定都在 [PlayerSeekCancelHitPolicy] 里（有单测）。
     */
    private fun updateSwipeSeekCancelState(rawX: Float, rawY: Float) {
        val overHint = seek_cancel_hint.visibility == View.VISIBLE &&
            seek_cancel_hint.getGlobalVisibleRect(swipeSeekCancelRect) &&
            isTouchOnSeekCancelHint(rawX, rawY)
        if (overHint == swipeSeekCancelled) return
        swipeSeekCancelled = overHint
        seek_cancel_hint.setText(if (overHint) R.string.player_seek_cancel_release else R.string.player_seek_cancel)
        Logu.d("seek", "swipe cancel hint over=" + overHint)
    }

    /**
     * 屏幕坐标 ([rawX], [rawY]) 是否压在「取消」胶囊**画出来的那块**上。
     *
     * 胶囊矩形是窗口坐标，触摸点是屏幕坐标，两者之差就是窗口在屏幕上的原点——
     * 用 `decorView` 的位置取它（DecorView 恒在窗口原点，窗口内边距落在内容视图上，不会带偏）。
     * 这样命中区跟着窗口走，与胶囊真正被画出来的位置一致，不受状态栏 / 挖孔 / 悬浮窗影响。
     */
    private fun isTouchOnSeekCancelHint(rawX: Float, rawY: Float): Boolean {
        val decorView = window?.decorView ?: return false
        decorView.getLocationOnScreen(swipeSeekWindowOrigin)
        return PlayerSeekCancelHitPolicy.contains(
            left = swipeSeekCancelRect.left,
            top = swipeSeekCancelRect.top,
            right = swipeSeekCancelRect.right,
            bottom = swipeSeekCancelRect.bottom,
            windowOriginX = swipeSeekWindowOrigin[0],
            windowOriginY = swipeSeekWindowOrigin[1],
            screenX = rawX,
            screenY = rawY
        )
    }

    /**
     * 横划浮层中排进度条的配色：轨道半透明、填充实色，圆角取条高的一半（胶囊条）。
     *
     * 颜色走播放器皮肤属性 ?attr/playerOnSurface（M3 与「经典」两套风格各有一份取值），
     * 不写死白色——「经典」风格在浅色主题下配的是浅底，白条会看不见。
     */
    private fun styleSwipeSeekBar() {
        val base = ThemeAttrs.color(this, R.attr.playerOnSurface, Color.WHITE)
        val radius = swipe_seek_bar.layoutParams.height / 2f
        swipe_seek_bar.background = GradientDrawable().apply {
            cornerRadius = radius
            setColor((base and 0x00FFFFFF) or (0x40 shl 24))
        }
        swipe_seek_bar_fill.background = GradientDrawable().apply {
            cornerRadius = radius
            setColor(base)
        }
    }

    /**
     * 极矮的屏（长条表那类高约 100dp 的）上，居中的卡片仍会压到底部「取消」胶囊上，
     * 所以布局完之后再按两者的实际位置往上顶一顶，留 8dp 间隙。
     *
     * 两者都是 control_layout 的直接子 View，top / bottom 同一坐标系，直接比即可。
     * 每次刷新内容时算一遍（不用 post：post 可能在这次布局之前就跑，量到的是旧坐标），
     * 位移本身不参与布局，所以反复算的结果一致。
     * 往上顶到超出父容器顶边就停（再顶会把上排的加减秒数切掉），此时剩下的重叠
     * 由布局本身已经无法避免——真实表盘上这一档基本到不了。
     */
    private fun keepSwipeSeekOverlayClearOfHint() {
        if (swipe_seek_overlay.visibility != View.VISIBLE) return
        if (seek_cancel_hint.visibility != View.VISIBLE) return
        val gap = (8 * resources.displayMetrics.density).toInt()
        val overlap = swipe_seek_overlay.bottom + gap - seek_cancel_hint.top
        swipe_seek_overlay.translationY =
            if (overlap > 0) -minOf(overlap, swipe_seek_overlay.top).toFloat() else 0f
    }

    /**
     * 刷新横划浮层的三排内容：上排加减秒数、中排进度条、下排「目标 / 总时长 · 百分比」。
     *
     * 浮层从「贴着底栏的一行文字」改成「屏幕正中的三排卡片」后，调到几分几秒不再被底部
     * 「取消」胶囊盖住（矮屏上原来直接压在文字上）。
     */
    private fun updateSwipeSeekOverlay(targetMs: Long, durationMs: Long) {
        val currentStr = StringUtil.toTime((targetMs / 1000).toInt())
        val totalStr = if (durationMs > 0) StringUtil.toTime((durationMs / 1000).toInt()) else "--:--"
        val percent = if (durationMs > 0) (targetMs * 100 / durationMs).toInt() else 0
        swipe_seek_text.text =
            getString(R.string.player_seek_position, currentStr, totalStr, percent)
        // 上排是相对本次横划起点的增量：划进「取消」胶囊时目标退回起点，这里自然回到 +0 秒
        val deltaSec = ((targetMs - swipeSeekStartPos) / 1000).toInt()
        swipe_seek_delta.text = if (deltaSec < 0)
            getString(R.string.player_seek_delta_backward, -deltaSec)
        else getString(R.string.player_seek_delta_forward, deltaSec)
        // 中排填充条按百分比改宽：轨道宽度是定值（@dimen/swipe_seek_bar_width），
        // 不等布局完成也不会随文字长短抖动。
        val fullWidth = resources.getDimensionPixelSize(R.dimen.swipe_seek_bar_width)
        val fillWidth = fullWidth * percent.coerceIn(0, 100) / 100
        val params = swipe_seek_bar_fill.layoutParams
        if (params.width != fillWidth) {
            params.width = fillWidth
            swipe_seek_bar_fill.layoutParams = params
        }
        updateSwipeSeekPlayhead(durationMs)
        keepSwipeSeekOverlayClearOfHint()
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
    /**
     * 浮层开着时才刷新竖线：关着时每 250ms 算一次位置纯属浪费
     * （progressChange 的闭包里拿不到 Activity 的绑定引用，所以这段判断单独成函数）。
     */
    private fun refreshSwipeSeekPlayheadIfVisible() {
        if (!this::swipe_seek_overlay.isInitialized) return
        if (swipe_seek_overlay.visibility != View.VISIBLE) return
        updateSwipeSeekPlayhead(ijkPlayer?.duration ?: 0L)
    }

    private fun updateSwipeSeekPlayhead(durationMs: Long) {
        val trackWidth = resources.getDimensionPixelSize(R.dimen.swipe_seek_bar_width)
        // 宽度取布局参数里的值（3dp 在 xml 里写的），浮层还是 gone 时 width 仍是 0
        val markerWidth = swipe_seek_playhead.layoutParams.width
            .takeIf { it > 0 } ?: (3f * resources.displayMetrics.density).toInt()
        val offset = SwipeSeekPlayheadPolicy.offsetX(
            positionMs = video_now.toLong(),
            durationMs = durationMs,
            trackWidthPx = trackWidth,
            markerWidthPx = markerWidth
        )
        if (offset == null) {
            // 时长未知（边下边播刚开始、直播）没有百分比可算，收掉线比画在起点更诚实
            swipe_seek_playhead.visibility = View.INVISIBLE
            return
        }
        swipe_seek_playhead.visibility = View.VISIBLE
        swipe_seek_playhead.translationX = offset
    }

    /** 先摘引用再释放，防止重载覆盖引用后，旧音频播放器失联且继续出声。 */
    private fun releaseAudioTrack() {
        val previous = audioPlayer
        audioPlayer = null
        externalAudioRunning = false
        try {
            previous?.release()
        } catch (e: Exception) {
            Logu.e("AudioTrack", "释放外部音轨失败：${e.message}")
        }
    }

    /** 1 倍速在 speed_values 里的下标：音轨分离的缓存只能停在这一档。 */
    private val speedNormalIndex: Int
        get() = speed_values.indexOfFirst { abs(it - 1.0F) < 0.001F }.takeIf { it >= 0 } ?: 2

    /**
     * 反馈 #231：音轨分离的缓存把倍速锁在 1x。
     *
     * **必须在外部音轨起播之后调用**：onPrepared 里先套了「默认倍速 / 本次会话的倍速」，
     * 提前锁会被它盖回去。锁的动作只是把滑条按回 1x 档再重新应用——走 [applySpeedFromSeekbar]
     * 而不是直接 setSpeed(1f)，是为了让提示文字、弹幕速度与播放器三者一致（本来就一起改的）。
     */
    private fun lockSpeedForExternalAudio() {
        externalAudioSpeedLocked = true
        // 反馈 #287：判的是真值不是下标——自定义 1.02 之类也要被按回 1x 并记住。
        if (abs(currentSpeed - 1.0f) > 0.001f) {
            if (speedBeforeExternalAudioLock < 0f) speedBeforeExternalAudioLock = currentSpeed
            seekbar_speed.progress = speedNormalIndex
            applySpeedFromSeekbar()
        }
        if (!externalAudioSpeedHintShown) {
            externalAudioSpeedHintShown = true
            MsgUtil.showMsg(UiText.of(getString(R.string.msg_player_external_audio_speed_locked)))
        }
        Logu.d("AudioTrack", "音轨分离的缓存已锁定 1 倍速")
    }

    /**
     * 解除上面的锁定，并把锁之前用户选的倍速还回去。
     *
     * 不把这段并进 [releaseAudioTrack]：那个方法在 onDestroy 里也会走，那时再回头调
     * [applySpeedFromSeekbar] 会去碰正在释放的播放器。调用点都是「下一次要重新判定」的地方。
     */
    private fun unlockExternalAudioSpeed() {
        if (!externalAudioSpeedLocked) return
        externalAudioSpeedLocked = false
        val restore = speedBeforeExternalAudioLock
        speedBeforeExternalAudioLock = -1f
        if (restore > 0f && abs(restore - currentSpeed) > 0.001f) {
            seekbar_speed.progress = PlayerSpeedPolicy.nearestIndex(restore, speed_values)
            applySpeed(restore)
        }
    }

    /**
     * 主播放器已解析媒体后，确认主文件没有音轨才使用外部音频。
     * 直接使用 IJK 的轨道元数据，不再额外打开文件扫描，也不删除任何缓存文件。
     */
    private fun initAudioTrack(mediaPlayer: IMediaPlayer) {
        releaseAudioTrack()
        // 反馈 #231：每次重建都重新判定。这一份可能是单文件（能倍速），也可能换了文件、
        // 内置音轨重新出现——先解锁并把用户原来的倍速还回去，确认真要外挂音轨时再锁。
        unlockExternalAudioSpeed()
        val url = audioTrackUrl?.takeIf { it.isNotBlank() } ?: return
        val audioFile = File(url)
        val fileUsable = audioFile.isFile && audioFile.canRead() && audioFile.length() > 0L
        val tracks = if (!isOnlineVideo && !isLiveMode && fileUsable) {
            try {
                mediaPlayer.trackInfo?.map { track ->
                    when (track.trackType) {
                        ITrackInfo.MEDIA_TRACK_TYPE_AUDIO -> LocalAudioTrackPolicy.TrackKind.AUDIO
                        ITrackInfo.MEDIA_TRACK_TYPE_VIDEO -> LocalAudioTrackPolicy.TrackKind.VIDEO
                        else -> LocalAudioTrackPolicy.TrackKind.OTHER
                    }
                }
            } catch (e: Exception) {
                Logu.e("AudioTrack", "读取主文件音轨失败：${e.message}")
                null
            }
        } else null
        val selection = LocalAudioTrackPolicy.select(
            mainIsLocal = !isOnlineVideo && !isLiveMode,
            externalFileUsable = fileUsable,
            embeddedAudio = LocalAudioTrackPolicy.embeddedAudio(tracks)
        )
        Logu.d("AudioTrack", "主文件轨道=$tracks，外部文件可用=$fileUsable，选择=$selection")
        when (selection) {
            LocalAudioTrackPolicy.Selection.MAIN_ONLY -> {
                Logu.d("AudioTrack", "使用主文件音轨，不启动外部音频")
                return
            }
            LocalAudioTrackPolicy.Selection.UNKNOWN -> {
                Logu.e("AudioTrack", "主文件音轨未知，已阻止启动第二路音频")
                MsgUtil.showMsg(UiText.of("无法确认本地音轨，暂未启用外部音频"))
                return
            }
            LocalAudioTrackPolicy.Selection.EXTERNAL -> Unit
        }
        // 创建后立即保存引用：setDataSource/prepare 抛异常时也能释放新实例。
        try {
            val player = android.media.MediaPlayer()
            audioPlayer = player
            val gain = PlayerVolumePolicy.percentToGain(
                PlaybackVolumeMode.effectivePercent(this, volumeGainPercent)
            )
            // #41：**必须在 prepare/start 之前**把增益打上去。新建的 MediaPlayer 默认音量是 1.0，
            // 旧写法先 start() 再等 onPrepared 末尾的 applyVolumeGain()，这一段窗口里
            // 静音用户会听到一下声音（真实反馈就是"拖完响一小会"的同类窗口）。
            player.setVolume(gain, gain)
            player.setOnErrorListener { failedPlayer, what, extra ->
                if (audioPlayer === failedPlayer) {
                    Logu.e("AudioTrack", "外部音频播放失败：$what/$extra")
                    releaseAudioTrack()
                    // 没有外挂音轨了就不该再锁 1x（反馈 #231）
                    unlockExternalAudioSpeed()
                    if (!destroyed) MsgUtil.showMsg(UiText.of("本地音频播放失败，请重新载入"))
                }
                true
            }
            player.setDataSource(url)
            player.prepare()
            if (isPrepared) player.seekTo(video_now)
            player.isLooping = false
            // #41：静音（软件增益 0% 或系统媒体音量 0）时不要起播——外挂音轨静音期间保持暂停，
            // seek 就没有机会漏出声音；解除静音由 syncExternalAudioPlayback() 对齐位置后起播。
            if (isPlaying && !isAudiblySilent()) {
                player.start()
                externalAudioRunning = true
            }
            Logu.d("AudioTrack", "已启用唯一的外部音频轨道，增益=$gain，静音=${isAudiblySilent()}")
            // 反馈 #231：外挂音轨是第二路 MediaPlayer，主播放器一加速它就掉队，只能锁 1x。
            // 放在这里而不是函数开头：此刻 onPrepared 的默认倍速已经套过，锁住才不会又被盖掉。
            lockSpeedForExternalAudio()
        } catch (e: Exception) {
            Logu.e("AudioTrack", "音频轨道初始化失败: ${e.message}")
            releaseAudioTrack()
        }
        audioDiagLog("audio-track")
    }

    private fun toggleAudioOnlyMode() {
        hideBatteryAudioBanner()
        autoAudioOnlyForBackground = false
        switchAudioOnlyModeInternal(targetAudioOnly = !isAudioOnlyMode, persistLastPref = true, silent = false)
    }

    private fun switchAudioOnlyModeInternal(
        targetAudioOnly: Boolean,
        persistLastPref: Boolean,
        silent: Boolean
    ) {
        if (isAudioOnlyMode == targetAudioOnly) return
        val oldMode = isAudioOnlyMode
        isAudioOnlyMode = targetAudioOnly
        // 「播放默认值 → 听视频模式 = 沿用上次」的记录位；切换失败会在下面 catch 里回滚
        if (persistLastPref) {
            SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_AUDIO_ONLY, isAudioOnlyMode)
        }

        if (isPrepared && ijkPlayer != null) {
            // 重建前的续播位置由 video_now 提供（与 retryAfterPlayerError 同一口径），
            // 不读 ijkPlayer.currentPosition：那是取 native 锁的 JNI 调用，主线程调它有卡死风险
            val currentPosition = video_now.toLong()

            if (!silent) {
                MsgUtil.showMsg(if (isAudioOnlyMode) UiText.of("正在切换到听视频模式...") else UiText.of("正在切换到普通模式..."))
            }

            CenterThreadPool.run {
                try {
                    runOnUiThread {
                        if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
                        danmakuPausedForBackground = false
                        // 顺序要求：先把状态标志摘掉，再 release，最后置空引用。
                        // 若反过来（先 release 再摘 isPrepared），release 与下面 Thread.sleep 之间的窗口里，
                        // 弹幕渲染线程仍会认为播放器可用而 deref 已释放的 native 实例；
                        // 置空引用则是为了任何后续误用立刻暴露成 NPE / null 判断，而不是 use-after-release。
                        isPrepared = false
                        isPlaying = false
                        isBuffering = false
                        syncKeepScreenOn()
                        releaseAudioTrack()
                        if (ijkPlayer != null) {
                            ijkPlayer!!.stop()
                            ijkPlayer!!.release()
                            ijkPlayer = null
                        }

                        loading_info.visibility = View.VISIBLE
                        anim_loading!!.start()
                        loading_text0.text = if (isAudioOnlyMode) UiText.of("切换到听视频模式") else UiText.of("切换到普通模式")

                        updateAudioOnlyButton()
                        updateAudioOnlyUI()
                    }

                    Thread.sleep(100)

                    runOnUiThread {
                        // 本方法前半段在 CenterThreadPool 线程上 sleep(100ms)，期间用户可能已经退出页面：
                        // onDestroy 已置 destroyed=true 并 release/置空 ijkPlayer，此处若无守卫就会重建出一个
                        // 永不释放的 native 播放器（泄漏，且 surface 已销毁时可能直接崩）。
                        if (destroyed || isFinishing()) return@runOnUiThread
                        // 原生库不可用时 helper 自己提示并 finish，这里只需停下重建
                        ijkPlayer = createIjkPlayerOrBail() ?: return@runOnUiThread
                        pendingInternalResumeMs = currentPosition
                        progress_history = currentPosition
                        setDisplay()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (!silent) MsgUtil.showMsg(UiText.of("切换失败，请重试"))
                        isAudioOnlyMode = oldMode
                        // 切换失败就不该污染「沿用上次」的记录
                        if (persistLastPref) {
                            SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_AUDIO_ONLY, oldMode)
                        }
                        updateAudioOnlyButton()
                        updateAudioOnlyUI()
                        loading_info.visibility = View.GONE
                        anim_loading!!.stop()
                    }
                }
            }
        } else {
            updateAudioOnlyButton()
            updateAudioOnlyUI()
            if (!silent) {
                MsgUtil.showMsg(if (isAudioOnlyMode) UiText.of("已切换到听视频模式") else UiText.of("已切换到普通模式"))
            }
            audioDiagLog("audio-only")
        }
    }

    private fun updateAudioOnlyButton() {
        btn_audio_only.setImageResource(if (isAudioOnlyMode) R.drawable.icon_audio_only_on else R.drawable.icon_audio_only_off)
    }

    private fun updateAudioOnlyUI() {
        runOnUiThread {
            if (isAudioOnlyMode) {
                text_speed.visibility = View.GONE
                btn_debug.visibility = View.GONE
                btn_danmaku.visibility = View.GONE
                layout_video.visibility = View.GONE
                layout_audio_only.visibility = View.VISIBLE
                mDanmakuView?.setVisibility(View.GONE)
                refreshAudioOnlyCard()
            } else {
                text_speed.visibility = if (!isLiveMode) View.VISIBLE else View.GONE
                updateDebugButtonVisibility()
                btn_danmaku.visibility = View.VISIBLE
                layout_video.visibility = View.VISIBLE
                layout_audio_only.visibility = View.GONE
                if (mDanmakuView != null && isDanmakuVisible) mDanmakuView!!.setVisibility(View.VISIBLE)
            }
            // 卡片出现/消失都要重算音量提示的位置（反馈 #426）
            applyVolumeHintOffset()
            // 听视频模式会把 layout_video 设成 GONE（此时捏合必然被监听器忽略），状态变化留一条
            zoomDiagTraceState("audio_only")
            syncKeepScreenOn()
        }
    }

    /**
     * 刷新「听视频」卡片的曲目名与出处（控制台反馈 #423）。
     *
     * 卡片原先只画 [playerTitleRaw]：缓存文件夹起播时它是「文件夹（虚拟合集）」，而 [updateAudioOnlyUI]
     * 只在模式切换时调，同模式内换条根本不会重画，于是名字一直停在文件夹名上。合集语境里曲目名在
     * [pagenames]（缓存文件夹与收藏夹虚拟合集都是这个形状），换条前 [currentPageIndex] 已写好。
     *
     * 副标题补出处：缓存文件夹传进来的 [rootTitle] 是**纯文件夹名**（见 LocalListActivity 的
     * `local_playlist_title`），要自己拼「（虚拟合集）」；收藏夹入口的 [rootTitle] 本来就带这个后缀，
     * 直接用，免得画成「xx（虚拟合集）（虚拟合集）」。
     */
    private fun refreshAudioOnlyCard() {
        if (!this::text_audio_title.isInitialized) return
        val inCollection = localPlaylist != null || isVirtualCollectionMode
        val track = if (inCollection) {
            pagenames?.getOrNull(currentPageIndex)?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val title = (track ?: playerTitleRaw).takeIf { it.isNotBlank() }
        text_audio_title.text = if (title == null) UiText.of("听视频模式") else title
        val source = if (inCollection) rootTitle?.takeIf { it.isNotBlank() } else null
        text_audio_subtitle.text = when {
            source == null -> getString(R.string.text_activityplayer_08)
            localPlaylist != null -> getString(R.string.uitext_locallistactivity_035, source)
            else -> source
        }
    }

    /**
     * 纯音频模式下把系统音量提示挪到「听视频」卡片下方（控制台反馈 #426）。
     *
     * 提示 `text_volume` 是 `layout_centerInParent`，正好压在卡片中间那行副标题上，两者叠着读不出来。
     * 用户口径是卡片继续居中、只把提示下移，所以提示跟着卡片底边走：卡片半高 + 8dp 间距 + 提示半高。
     * 卡片刚被设成 VISIBLE 时还没量出高度，等一帧后再算；非纯音频模式归零，视频画面上的提示仍在正中。
     */
    private fun applyVolumeHintOffset() {
        if (!this::text_volume.isInitialized) return
        val hint = text_volume
        if (!isAudioOnlyMode) {
            hint.translationY = 0f
            return
        }
        val card = findViewById<View>(R.id.audio_only_card) ?: return
        val density = resources.displayMetrics.density
        val gap = 8f * density
        val fallbackCardHalf = 36f * density
        val fallbackHintHalf = 10f * density
        val parent = hint.parent as? View
        // 别让提示掉进底部控制条：最远到屏幕半高再收 56dp
        val maxOffset = if (parent != null && parent.height > 0) {
            (parent.height / 2f - 56f * density).coerceAtLeast(0f)
        } else {
            fallbackCardHalf + gap + fallbackHintHalf
        }
        val place = {
            val cardHalf = if (card.height > 0) card.height / 2f else fallbackCardHalf
            val hintHalf = if (hint.height > 0) hint.height / 2f else fallbackHintHalf
            hint.translationY = (cardHalf + gap + hintHalf).coerceAtMost(maxOffset)
        }
        if (card.height > 0) place() else card.post { place() }
    }

    private fun initBatteryAudioBanner() {
        batteryAudioBanner = findViewById(R.id.battery_audio_banner)
        batteryAudioBannerText = findViewById(R.id.battery_audio_banner_text)
        if (screen_round) {
            val lp = batteryAudioBanner.layoutParams as? RelativeLayout.LayoutParams
            if (lp != null) {
                val marginH = ToolsUtil.dp2px(28f)
                lp.marginStart = marginH
                lp.marginEnd = marginH
                batteryAudioBanner.layoutParams = lp
            }
        }
        findViewById<View>(R.id.battery_audio_banner_switch).setOnClickListener {
            hideBatteryAudioBanner()
            if (!isAudioOnlyMode && !isLocalAudioFile && !isLiveMode) {
                toggleAudioOnlyMode()
            }
        }
        findViewById<View>(R.id.battery_audio_banner_dismiss).setOnClickListener {
            hideBatteryAudioBanner()
        }
    }

    private fun registerBatteryAudioReceiver() {
        if (batteryReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        try {
            val sticky = try {
                registerReceiver(batterySaveReceiver, filter)
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) throw e
                registerReceiver(batterySaveReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            }
            batteryReceiverRegistered = true
            if (sticky != null) {
                lastBatteryIntent = sticky
                onBatteryChanged(sticky)
            }
        } catch (e: Exception) {
            Logu.w("battery-save", "注册电量广播失败：${e.message}")
        }
    }

    private fun unregisterBatteryAudioReceiver() {
        if (!batteryReceiverRegistered) return
        batteryReceiverRegistered = false
        runCatching { unregisterReceiver(batterySaveReceiver) }
    }

    private fun onBatteryChanged(intent: Intent) {
        // 电量变了顶栏的百分比数字要跟着变（充电插拔、低电告警都走这条广播）
        applyBatteryDisplay()
        val percent = BatteryLowPolicy.percentOf(
            intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        )
        if (percent < 0) return

        val status = intent.getIntExtra(
            BatteryManager.EXTRA_STATUS,
            BatteryManager.BATTERY_STATUS_UNKNOWN
        )
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val threshold = BatteryLowPolicy.parseThreshold(
            SharedPreferencesUtil.getString(SettingsKeys.BATTERY_LOW_THRESHOLD, null)
        )

        if (BatteryAudioSavePolicy.shouldRearm(percent, charging, threshold)) {
            batteryPromptedThisSession = false
            hideBatteryAudioBanner()
            return
        }

        val cardOpen = ::layout_card_bg.isInitialized && layout_card_bg.visibility == View.VISIBLE
        val enabled = SharedPreferencesUtil.getBoolean(SettingsKeys.BATTERY_LOW_ALERT_ENABLE, true)
        if (!cardOpen && BatteryAudioSavePolicy.shouldPrompt(
                enabled = enabled,
                isAudioOnlyMode = isAudioOnlyMode,
                isLocalAudioFile = isLocalAudioFile,
                isLiveMode = isLiveMode,
                isPrepared = isPrepared,
                isLocked = PlayerLockPolicy.isLocked(lockPhase),
                batteryPercent = percent,
                charging = charging,
                threshold = threshold,
                alreadyPrompted = batteryPromptedThisSession
            )
        ) {
            batteryPromptedThisSession = true
            showBatteryAudioBanner(percent)
        }
    }

    private fun showBatteryAudioBanner(percent: Int) {
        if (destroyed || !::batteryAudioBanner.isInitialized) return
        batteryAudioBannerText.text = getString(R.string.text_player_battery_audio_prompt, percent)
        batteryAudioBanner.visibility = View.VISIBLE
        mainHandler?.removeCallbacks(hideBatteryBannerRunnable)
        mainHandler?.postDelayed(hideBatteryBannerRunnable, BatteryAudioSavePolicy.BANNER_AUTO_HIDE_MS)
    }

    private fun hideBatteryAudioBanner() {
        mainHandler?.removeCallbacks(hideBatteryBannerRunnable)
        if (::batteryAudioBanner.isInitialized) {
            batteryAudioBanner.visibility = View.GONE
        }
    }

    override fun onStart() {
        super.onStart()
        isInForeground = true
        // 反馈 #511：切后台时撤掉的准备超时看门狗，回来时若这一轮还没结果就重新挂上
        if (vodPreparePending) armVodPrepareWatchdog()
        syncKeepScreenOn()
        if (danmakuPausedForBackground) {
            danmakuPausedForBackground = false
            if (isPrepared && isPlaying && !isAudioOnlyMode && isDanmakuVisible && hasDanmaku && mDanmakuView != null) {
                seekDanmakuTo(video_now.toLong())
                mDanmakuView!!.resume()
            }
        }
        resumeOnlineTimerIfNeeded()
        if (isPrepared && (isPlaying || isBuffering)) {
            // 回到前台立即恢复 250ms 刷新并立刻补刷一次 UI 进度
            progressChange()
        }
        if (eventBusEnabled() && !eventBusInit) {
            EventBus.getDefault().register(this)
            Logu.v("event", "register")
            eventBusInit = true
        }
        // 伪装的「双击顶栏」：本页不继承 BaseActivity（那边统一安装），必须自己接一次线。
        // 观看中是最需要一键遮屏的场景，所以播放页不能漏。
        // 关掉开关时要摘掉：install 只在开启时生效，但已装上的触摸层不会自己消失，
        // 不摘的话单击顶栏会一直多等一个双击判定窗口。
        if (::layout_top.isInitialized) {
            if (DisguisePrefs.isEnabled()) DisguiseGesture.install(this, layout_top)
            else DisguiseGesture.detach(layout_top)
        }
        registerBatteryAudioReceiver()
    }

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

    protected fun eventBusEnabled(): Boolean {
        return SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SNACKBAR_ENABLE, true)
    }

    /**
     * G06：封面取色，把视频封面里最有代表性的颜色染到高能曲线 / 进度条上。
     *
     * 封面地址来自 `intent` 的 `cover`（由 `PlayerApi.jumpToPlayer` 塞入），取不到就什么都不做——
     * 直播、本地视频、第三方源都没有这个 extra，此时保持主题主色，行为与以前完全一致。
     *
     * 为什么用 Glide 解一张 48×48 的小图：取色算法对分辨率不敏感，而封面原图常常是 1080p，
     * 为了一个颜色去解全尺寸纯属浪费手表的内存。解析失败（无网 / 图挂了）也只是静默保持原色。
     */
    private fun applyCoverTint() {
        val cover = intent?.getStringExtra("cover")
        if (cover.isNullOrEmpty()) return

        // 先清上一次的：同一页面可能因为换分P/换清晰度重建两次，旧 target 留着同样会积累未回收资源。
        coverTintTarget?.let { runCatching { Glide.with(applicationContext).clear(it) } }

        val target = object : CustomTarget<Bitmap>() {
            override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                if (destroyed) return
                val width = resource.width
                val height = resource.height
                if (width <= 0 || height <= 0) return
                val pixels = IntArray(width * height)
                resource.getPixels(pixels, 0, width, 0, 0, width, height)
                val color = CoverTintPolicy.fromPixels(pixels) ?: return
                seekbar_progress.setAccentColor(color)
                // 新版：方屏进度行被自绘渲染器接管、圆屏走弧形进度，旧 setAccentColor 都画不到，
                // 封面色必须转交给新版控制器（覆盖主题进度色，语义仍是「封面取色优先」）。
                newPlayerUi?.setCoverAccent(color)
            }

            override fun onLoadCleared(placeholder: Drawable?) {
                // onDestroy 主动 clear 时回调到这里。
            }
        }
        coverTintTarget = target

        Glide.with(applicationContext)
            .asBitmap()
            .load(cover)
            .override(COVER_TINT_SAMPLE_PX, COVER_TINT_SAMPLE_PX)
            .centerCrop()
            .into(target)
    }

    private fun loadHighEnergyData() {
        if (!SharedPreferencesUtil.getBoolean("player_high_energy", false)) {
            Logu.d("高能进度条", "功能已禁用")
            return
        }

        CenterThreadPool.run {
            try {
                // bvid 不是每个入口都会传（PlayerData 里就没有这个字段），
                // 拿不到就交给 getHighEnergyData 用 av 号拼 Referer
                val bvid = intent?.getStringExtra("bvid") ?: ""
                Logu.d("高能进度条", "开始加载数据 aid=" + aid + " cid=" + cid + " bvid=" + bvid)
                val data = PlayerApi.getHighEnergyData(cid, aid, bvid)

                if (data != null && data.hasValidData()) {
                    runOnUiThread {
                        if (!destroyed) {
                            applyHighEnergyCurve(data.events, data.stepSec)
                            Logu.d("高能进度条", "数据加载成功并设置到进度条")
                        }
                    }
                } else {
                    Logu.w("高能进度条", "未获取到有效数据")
                    // G07（26.11.13）：官方接口拿不到数据时不再让曲线整片空白，
                    // 改用本地已加载弹幕的密度兜底（见 applyDensityHighEnergyFallback）。
                    applyDensityHighEnergyFallback()
                }
            } catch (e: Exception) {
                Logu.e("高能进度条", "加载失败: " + e.message)
                e.printStackTrace()
                applyDensityHighEnergyFallback()
            }
        }
    }

    /**
     * G07：高能曲线的**本地兜底**（弹幕密度）。
     *
     * 官方 `pbp/data` 对不少视频返回空/失败，旧实现只是打日志，进度条上那条曲线就没了。
     * 这里用已经加载进内存的弹幕时间点自己算一条密度曲线——弹幕密集的段落基本就是高能片段。
     *
     * **时序**：高能数据在 `:1249` 就请求了，而弹幕要等 prepare 之后才陆续装载，
     * 所以这里延迟 [DENSITY_FALLBACK_DELAY_MS] 再取快照（一次性，不轮询、不重试）。
     * 样本不够（弹幕太少 / 时长未知）就直接放弃：画一条噪声曲线比空白更误导。
     */
    private fun applyDensityHighEnergyFallback() {
        mainHandler?.postDelayed({
            if (destroyed) return@postDelayed
            try {
                val times = danmakuManager?.loadedDanmakuTimes() ?: LongArray(0)
                val durationSec = video_all / 1000
                val curve = DanmakuDensityHighEnergy.build(
                    times.toList(), durationSec, DanmakuDensityHighEnergy.STEP_SEC
                )
                if (curve == null) {
                    Logu.d(
                        "高能进度条",
                        "本地兜底跳过：弹幕 " + times.size + " 条 / 时长 " + durationSec + "s 不满足条件"
                    )
                    return@postDelayed
                }
                applyHighEnergyCurve(curve, DanmakuDensityHighEnergy.STEP_SEC)
                Logu.d(
                    "高能进度条",
                    "本地兜底生效：弹幕 " + times.size + " 条，曲线 " + curve.size + " 个桶"
                )
            } catch (e: Exception) {
                Logu.e("高能进度条", "本地兜底失败: " + e.message)
            }
        }, DENSITY_FALLBACK_DELAY_MS)
    }

    /**
     * 高能曲线的统一入口：方屏进度条与圆屏弧共用同一份数据。
     *
     * 圆屏下 [seekbar_progress] 被藏起来、只靠弧形进度显示，不把曲线同步过去的话
     * 弧内侧的热度刻度会一直停在设计稿的示意波形上。
     */
    private fun applyHighEnergyCurve(events: FloatArray, stepSec: Int) {
        seekbar_progress.setHighEnergyData(events, stepSec)
        newPlayerUi?.arcProgress()?.setHeat(events)
    }

    // ------------------------------------------------------------------ 连播队列

    /**
     * 把当前 [pagenames]/[cids] 映射成队列项。
     *
     * 三种列表的语义不同，不能一律按 cids[i] 当 cid：
     * - 虚拟合集（收藏夹/UP 主投稿）：cids 里存的是 **aid**，cid 等切页时再解析首个分P（传 0）；
     * - 本地缓存：cids 里是本地序号，aid 无意义（传原始值）；
     * - 真实多P：aid 是同一个视频，cids 里是真 cid。
     */
    private fun playlistQueueItems(): List<PlayQueueItem> {
        val names = pagenames ?: return emptyList()
        val idList = cids ?: return emptyList()
        if (names.isEmpty() || idList.size != names.size) return emptyList()
        val items = ArrayList<PlayQueueItem>(names.size)
        for (i in names.indices) {
            val id = idList[i]
            val item = when {
                isVirtualCollectionMode || !isOnlineVideo -> PlayQueueItem(id, 0L, names[i])
                else -> PlayQueueItem(aid, id, names[i])
            }
            items.add(item)
        }
        return items
    }

    /** 当前播放列表的来源（只用于会话记录与队列 token 的元信息）。 */
    private fun detectQueueSource(): PlayQueueSource = when {
        isLiveMode -> PlayQueueSource.SINGLE
        !isOnlineVideo -> PlayQueueSource.LOCAL_CACHE
        isVirtualCollectionMode -> PlayQueueSource.FAVORITE
        else -> PlayQueueSource.COLLECTION
    }

    /**
     * 按当前播放列表重建队列；只有一项时队列置空（单条视频没有"下一个"）。
     *
     * 模式从 [KEY_PLAY_QUEUE_MODE] 读，跨视频记忆用户上次选的顺序/倒序/随机/单曲。
     */
    private fun rebuildQueueFromPlaylist(source: PlayQueueSource, index: Int) {
        val items = playlistQueueItems()
        if (items.size <= 1) {
            playQueue = null
            updateQueueModeButton()
            return
        }
        val mode = PlayQueueMode.fromStorage(SharedPreferencesUtil.getString(KEY_PLAY_QUEUE_MODE, null))
        playQueue = PlayQueue.create(
            items = items,
            currentIndex = index.coerceIn(0, items.size - 1),
            mode = mode,
            source = source
        )
        updateQueueModeButton()
        persistQueueToken()
    }

    /**
     * 从 [pendingQueueToken] 恢复队列。
     *
     * 安全阀：token 里的列表必须与**当前 pagenames/cids 逐项对齐**，否则丢弃。
     * 只校验"包含当前视频"是不够的：switchToPage 用的是 pagenames/cids 的下标，
     * 队列顺序一旦和当前列表不同，恢复后点「下一个」就会跳到别的视频上去。
     * 对齐校验还顺带挡掉「拿 A 视频的会话进 B 视频」时把整条队列带过来的问题。
     */
    private fun restoreQueueTokenIfMatches() {
        val token = pendingQueueToken ?: return
        pendingQueueToken = null
        val restored = PlayQueue.decode(token) ?: return
        if (restored.size <= 1) return
        val items = playlistQueueItems()
        val aligned = items.size == restored.size &&
            items.indices.all { items[it].aid == restored.itemAt(it)?.aid }
        if (!aligned) {
            Logu.d("连播队列", "token 与当前播放列表不对齐（${restored.size} vs ${items.size}），忽略")
            return
        }
        restored.select(currentPageIndex.coerceIn(0, restored.size - 1))
        playQueue = restored
        updateQueueModeButton()
        Logu.d("连播队列", "从 token 恢复：${restored.size} 项，模式=${restored.mode}")
    }

    /** 队列 token 只在队列变化/退出时写（可能几十 KB，不能跟 15 秒会话心跳一起写）。 */
    private fun persistQueueToken() {
        val queue = playQueue
        if (queue == null || queue.size <= 1) {
            PlaySessionStore.saveQueueToken(null)
            return
        }
        PlaySessionStore.saveQueueToken(queue.encode())
    }

    /**
     * 连播按钮：有队列时点一下切模式（模式名走 toast），没队列但知道 UP 主时点了懒加载 UP 主投稿。
     *
     * 26.11.06 起按钮从文字改成图标（lucide corner-down-right），所以「当前是哪一档」不再常显，
     * 只在点按的 toast 与 contentDescription 里给出（见 [updateQueueModeButton]）。
     */
    private fun setupQueueButton() {
        updateQueueModeButton()
        queue_mode_btn.setOnClickListener {
            val queue = playQueue
            if (queue != null && queue.size > 1) {
                val mode = queue.cycleMode()
                SharedPreferencesUtil.putString(KEY_PLAY_QUEUE_MODE, mode.storageValue)
                persistQueueToken()
                updateQueueModeButton()
                MsgUtil.showMsg(getString(R.string.player_queue_mode_toast, queueModeLabel(mode)))
                return@setOnClickListener
            }
            // 反馈 #399：先认这条视频所属的真实合集——合集里的第 5 集点连播，应该接着放第 6 集，
            // 而不是拉一堆 UP 主的别的投稿。认不出来（不是合集/只有一集）才退回 UP 主投稿那条老路。
            if (startOwnCollectionQueue()) return@setOnClickListener
            if (canLoadUploaderQueue()) loadUploaderQueue()
            else MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
        }
        // 长按总是尝试拉 UP 主投稿队列（即便手里已有收藏夹/合集队列），给用户一个"换成 UP 主连播"的入口
        queue_mode_btn.setOnLongClickListener {
            if (canLoadUploaderQueue()) {
                loadUploaderQueue()
                true
            } else false
        }
    }

    /**
     * 能不能「按 UP 主投稿」拉队列（判据在 [PlayerQueueAuthorPolicy.canLoadUploader]）。
     *
     * 判据不是「有没有登录」：作者 mid 未知（旧会话 / 只拿到 aid 的入口）时也能点，
     * [loadUploaderQueue] 会按 aid 现查一次真实作者。直播与本地文件没有 UP 主投稿可拉；
     * 番剧（PGC）同理——它连的是剧集列表、不是某个 UP 主的投稿，给这个按钮只会点了报错。
     */
    private fun canLoadUploaderQueue(): Boolean = PlayerQueueAuthorPolicy.canLoadUploader(
        isLive = isLiveMode,
        isPgc = pgcPlaybackFlag,
        isOnline = isOnlineVideo,
        uploaderMid = uploaderMid,
        aid = aid
    )

    private fun updateQueueModeButton() {
        val queue = playQueue
        val hasQueue = queue != null && queue.size > 1
        val canLoadUploader = canLoadUploaderQueue()
        if (isLiveMode || (!hasQueue && !canLoadUploader)) {
            queue_mode_btn.visibility = View.GONE
            return
        }
        queue_mode_btn.visibility = View.VISIBLE
        // 26.11.06 起按钮只画图标，没有文字可写：当前模式改由点按后的 toast（[setupQueueButton]）
        // 与这里写进 contentDescription 的描述传达，读屏/长按提示也能知道现在是哪一档。
        queue_mode_btn.contentDescription = if (hasQueue) {
            getString(R.string.player_queue_mode_toast, queueModeLabel(queue!!.mode))
        } else {
            getString(R.string.player_queue_btn_label)
        }
    }

    private fun queueModeLabel(mode: PlayQueueMode): String = getString(
        when (mode) {
            PlayQueueMode.SEQUENTIAL -> R.string.player_queue_mode_sequential
            PlayQueueMode.REVERSE -> R.string.player_queue_mode_reverse
            PlayQueueMode.SHUFFLE -> R.string.player_queue_mode_shuffle
            PlayQueueMode.REPEAT_ONE -> R.string.player_queue_mode_repeat_one
        }
    )

    /**
     * 手动「下一个」（按键/耳机线控）：队列优先，队列走不动时返回 false 交给调用方回落多P逻辑。
     *
     * 先判 [hasMultiplePages]：切页依赖 pagenames/cids，队列虽然存在但当前列表不可切时不能白移游标。
     */
    private fun playNextFromQueue(): Boolean {
        val queue = playQueue ?: return false
        if (queue.size <= 1 || !hasMultiplePages()) return false
        val step = queue.advance(auto = false) ?: return false
        if (step.replayCurrent || step.index == currentPageIndex) return false
        switchToPage(step.index)
        return true
    }

    private fun playPreviousFromQueue(): Boolean {
        val queue = playQueue ?: return false
        if (queue.size <= 1 || !hasMultiplePages()) return false
        val step = queue.retreat() ?: return false
        if (step.index == currentPageIndex) return false
        switchToPage(step.index)
        return true
    }

    /** 懒加载 UP 主投稿当连播队列（第一页 40 条，手表上够听很久）。 */
    private fun loadUploaderQueue() {
        if (isLiveMode || !isOnlineVideo) {
            MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
            return
        }
        if (uploaderQueueLoading) return
        uploaderQueueLoading = true
        MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_loading)))
        val currentAid = aid
        val knownUploaderMid = uploaderMid
        CenterThreadPool.run {
            // 作者必须是**这条视频的作者**，不能是登录账号（见 uploaderMid 的注释）。
            // 入口没带作者时（旧会话、只拿到 aid 的入口）按 aid 现查一次。
            val authorMid = if (knownUploaderMid > 0) knownUploaderMid else resolveUploaderMid(currentAid)
            val cards = ArrayList<VideoCard>()
            var ok = false
            if (authorMid > 0) {
                try {
                    // 0 = 还有下一页，1 = 没有更多，-1 = 出错；这里只要第一页，非空即成功
                    ok = UserInfoApi.getUserVideos(authorMid, 1, "", cards) >= 0 && cards.isNotEmpty()
                } catch (e: Exception) {
                    Logu.e("连播队列", "UP 主投稿加载失败: " + e.message)
                }
            } else {
                Logu.e("连播队列", "作者 mid 未知（aid=$currentAid），无法拉 UP 主投稿")
            }
            runOnUiThread {
                uploaderQueueLoading = false
                if (destroyed) return@runOnUiThread
                if (!ok) {
                    MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_failed)))
                    return@runOnUiThread
                }
                // 这期间用户可能已经切到别的条目（自动连播/手动下一个）：这份队列与作者只属于
                // 发起时那条视频，套到新条目上就成了"连播里混进别人的投稿"，宁可不装
                if (aid != currentAid) {
                    Logu.d("连播队列", "期间切到了别的视频（$currentAid → $aid），丢弃这次 UP 主投稿队列")
                    return@runOnUiThread
                }
                uploaderMid = authorMid
                applyUploaderQueue(cards)
            }
        }
    }

    /**
     * 按 aid 现查这条视频的作者 mid（`x/web-interface/view` 的 owner / staff[0]）。
     *
     * 只在入口没带 `uploader_mid` 时才走（旧会话哨兵、外部 Intent、只拿得到 aid 的入口）。
     * 查不到返回 0，调用方按「拉不到投稿」处理——**不要**退回去用登录账号的 mid 顶替，
     * 那正是这个 bug 本身。
     *
     * **必须在后台线程调用**（内部有网络请求）：唯一调用点在 [loadUploaderQueue] 的
     * `CenterThreadPool.run {}` 里。从 UI 线程调会撞 `NetworkOnMainThreadException`。
     */
    private fun resolveUploaderMid(aidValue: Long): Long {
        if (aidValue <= 0) return 0
        return try {
            val upMid = VideoInfoApi.getVideoInfo(aidValue)?.uploaderMid() ?: 0L
            Logu.d("连播队列", "按 aid=$aidValue 现查作者 mid=$upMid")
            upMid
        } catch (e: Exception) {
            Logu.e("连播队列", "作者 mid 现查失败（aid=$aidValue）: " + e.message)
            0L
        }
    }

    /**
     * 把 UP 主投稿列表装成虚拟合集层 + 队列。
     *
     * 与 [enterCollectionPlaylist] 一样先压 [returnPlaylist]（这样"返回主合集"仍能回到原来的播放列表），
     * 区别是**不立刻切页**：用户点「连播」时正在看的这条不该被换掉，只是把"下一个是谁"接上。
     */
    private fun applyUploaderQueue(cards: List<VideoCard>) {
        val items = ArrayList<PlayQueueItem>(cards.size + 1)
        for (card in cards) {
            if (card.aid <= 0L) continue
            items.add(PlayQueueItem(card.aid, 0L, card.title ?: ""))
        }
        if (items.isEmpty()) {
            MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_failed)))
            return
        }
        // 当前视频不在投稿第一页（老视频）时插到队首：保证它自己仍是"当前项"，
        // 而"下一个"是投稿列表的最新一条。
        var index = items.indexOfFirst { it.aid == aid }
        if (index < 0) {
            items.add(0, PlayQueueItem(aid, 0L, videoTitle ?: ""))
            index = 0
        }
        if (items.size <= 1) {
            MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
            return
        }

        // 与进入合集同语义：当前层压进返回栈（只压一层），再换成本层列表
        if (pagenames != null && pagenames!!.isNotEmpty()) {
            val back = PlayerData()
            back.title = rootTitle ?: videoTitle ?: ""
            back.pagenames = ArrayList(pagenames!!)
            back.cids = ArrayList(cids ?: emptyList())
            back.currentPageIndex = currentPageIndex
            back.virtualCollection = isVirtualCollectionMode
            returnPlaylist = back
        }
        collectionId = 0L
        collectionTitle = null
        multiPageAid = 0L
        multiPageTitle = null
        enterableCollection = null
        enterableMultiPage = null
        clearLocalPlaylistLayer()
        val uploaderName = cards.firstOrNull { !it.upName.isNullOrEmpty() }?.upName
        if (!uploaderName.isNullOrEmpty()) rootTitle = uploaderName
        pagenames = ArrayList(items.map { it.title })
        cids = ArrayList(items.map { it.aid })
        isVirtualCollectionMode = true
        currentPageIndex = index
        playQueue = PlayQueue.create(
            items = items,
            currentIndex = index,
            mode = PlayQueueMode.fromStorage(SharedPreferencesUtil.getString(KEY_PLAY_QUEUE_MODE, null)),
            source = PlayQueueSource.UPLOADER
        )
        // 用户明确点了「连播」：本次会话自动前进，即使用户全局关了「自动连播」（不改全局设置）
        auto_next_enabled = true
        updateAutoNextButton()
        // 列表换了，选集按钮/自动下一P 按钮要重新可见。规则集中在 refreshPageNavButtons
        // （onPrepared、本函数、本地文件夹连播进出分P 层共用同一套；漏绑监听就是「看得见、点不动」）
        refreshPageNavButtons()
        updateQueueModeButton()
        persistQueueToken()
        MsgUtil.showMsg(getString(R.string.player_queue_loaded, items.size.toString(), queueModeLabel(playQueue!!.mode)))
        Logu.d("连播队列", "UP 主投稿队列已载入：${items.size} 项，当前下标=$index，作者 mid=$uploaderMid")
    }

    // ------------------------------------------------------------------ 真合集连播（反馈 #399）

    /**
     * 当前正在播的那一条的 aid。
     *
     * <p>虚拟合集/投稿队列那一层的 `cids` 里装的是 aid，所以按当前页取；普通单视频就是 [aid]。
     * 播完自动接下一集时要用它复核「查的还是同一条」，避免查询回来时用户已经换片。
     */
    private fun currentQueueAid(): Long {
        if (isVirtualCollectionMode) {
            val list = cids
            if (list != null && currentPageIndex in list.indices) return list[currentPageIndex]
        }
        return aid
    }

    /**
     * 值不值得为当前这条去查一次它所属的合集（判据在 [CollectionAutoPlayPolicy.shouldLookupCollection]）。
     *
     * <p>已经在合集/投稿队列层里时不查：那层的顺序本来就是对的；收藏夹层也不查
     * （26.10.16 的约定：不替用户偷偷把收藏夹换成合集）。
     */
    private fun canLookupOwnCollection(): Boolean =
        CollectionAutoPlayPolicy.shouldLookupCollection(
            isOnline = isOnlineVideo,
            isLive = isLiveMode,
            isPgc = pgcPlaybackFlag,
            inCollection = collectionId != 0L || isVirtualCollectionMode || returnPlaylist != null
        ) && currentQueueAid() > 0L

    /**
     * 点「连播」时的第一选择：查这条视频所属的真合集，查到了就把队列换成合集顺序。
     *
     * @return true = 这次点击已经由这里接手（查到并换了列表），调用方不要再走 UP 主投稿那条路；
     *         false = 这条不是合集视频，调用方按原逻辑继续。
     */
    private fun startOwnCollectionQueue(): Boolean {
        if (!canLookupOwnCollection()) return false
        if (collectionQueueLoading) return true
        val queryAid = currentQueueAid()
        collectionQueueLoading = true
        CenterThreadPool.run {
            val videoInfo = try {
                VideoInfoApi.getVideoInfo(queryAid)
            } catch (e: Exception) {
                Logu.e("连播队列", "合集查询失败（aid=$queryAid）: " + e.message)
                null
            }
            val collection = videoInfo?.collection
            val items: List<Collection.PlaylistItem> =
                if (collection != null) Collection.toPlaylist(collection) else emptyList()
            runOnUiThread {
                collectionQueueLoading = false
                if (destroyed || currentQueueAid() != queryAid) return@runOnUiThread
                if (collection != null && CollectionAutoPlayPolicy.shouldFollowCollection(
                        isOnline = isOnlineVideo,
                        isLive = isLiveMode,
                        isPgc = pgcPlaybackFlag,
                        inCollection = collectionId != 0L || returnPlaylist != null,
                        episodeCount = items.size,
                        currentAid = queryAid
                    )
                ) {
                    if (applyCollectionQueue(collection, items, queryAid, advance = false)) return@runOnUiThread
                }
                // 不是合集 / 只有一集：退回 UP 主投稿那条老路，别让按钮点了没反应
                if (canLoadUploaderQueue()) loadUploaderQueue()
                else MsgUtil.showMsg(UiText.of(getString(R.string.player_queue_empty)))
            }
        }
        return true
    }

    /**
     * 把播放列表换成这条视频所属的真合集（`ugc_season`），从 [startAid] 那一集（或它的下一集）开始。
     *
     * <p>与 [enterCollectionPlaylist] 的区别：这里**不进层压栈**——用户是在某条独立视频上点
     * 「连播」，手里没有「主播放列表」要回去，压一层空栈只会让返回按钮指向不存在的层。
     * 其余数据形状完全一致（`cids` 装 aid、[isVirtualCollectionMode]=true），所以切集逻辑不用改。
     *
     * @param advance false = 从 [startAid] 这一集本身开始（点「连播」）；
     *                true = 播完了，接它的下一集（播完自动连播）。
     * @return false = 列表里定位不到这条 / 已经是最后一集，调用方按「没有下一集」处理。
     */
    private fun applyCollectionQueue(
        collection: Collection,
        items: List<Collection.PlaylistItem>,
        startAid: Long,
        advance: Boolean
    ): Boolean {
        if (items.size <= 1) return false
        val found = CollectionAutoPlayPolicy.episodeIndex(items.map { it.aid }, startAid)
        if (found == CollectionAutoPlayPolicy.NO_INDEX) return false
        val targetIndex = if (advance) found + 1 else found
        if (targetIndex !in items.indices) return false

        collectionId = collection.id.toLong()
        collectionTitle = collection.title
        multiPageAid = 0L
        multiPageTitle = null
        enterableCollection = null
        enterableMultiPage = null
        clearLocalPlaylistLayer()
        pagenames = ArrayList(items.map { it.title })
        cids = ArrayList(items.map { it.aid })
        isVirtualCollectionMode = true
        currentPageIndex = targetIndex
        // 换了一条播放列表：连播队列跟着换成合集条目，否则播完时队列还在按旧顺序算
        rebuildQueueFromPlaylist(PlayQueueSource.COLLECTION, targetIndex)
        // 用户点了「连播」/已经在按合集自动前进：本次会话自动前进，不改全局设置
        auto_next_enabled = true
        updateAutoNextButton()
        refreshPageNavButtons()
        updateQueueModeButton()
        persistQueueToken()
        if (advance) {
            switchToOnlinePage(targetIndex, pagenames!![targetIndex])
        } else {
            MsgUtil.showMsg(
                getString(
                    R.string.player_queue_collection_loaded,
                    collection.title ?: "",
                    items.size.toString()
                )
            )
        }
        Logu.d("连播队列", "已按合集连播：collection=${collection.id}，共 ${items.size} 集，起播下标=$targetIndex，advance=$advance")
        return true
    }

    /**
     * 一集播完了：属于真合集时接着放下一集；否则按原来的「播完即停」收尾。
     *
     * <p>只在 [auto_next_enabled] 且这条**不在**收藏夹/多P/合集层时被调用（见完成回调的分支顺序），
     * 所以这里不必再判「要不要自动前进」，只管查合集、查不到就停。
     */
    private fun followOwnCollectionOnComplete() {
        if (collectionQueueLoading || !canLookupOwnCollection()) {
            stopAfterCompletion()
            return
        }
        val queryAid = currentQueueAid()
        collectionQueueLoading = true
        CenterThreadPool.run {
            val videoInfo = try {
                VideoInfoApi.getVideoInfo(queryAid)
            } catch (e: Exception) {
                Logu.e("连播队列", "播完查合集失败（aid=$queryAid）: " + e.message)
                null
            }
            val collection = videoInfo?.collection
            val items: List<Collection.PlaylistItem> =
                if (collection != null) Collection.toPlaylist(collection) else emptyList()
            runOnUiThread {
                collectionQueueLoading = false
                // 查询期间用户可能已经换了片：只认「还是同一条」的结果
                if (destroyed || currentQueueAid() != queryAid) return@runOnUiThread
                if (collection != null && CollectionAutoPlayPolicy.shouldFollowCollection(
                        isOnline = isOnlineVideo,
                        isLive = isLiveMode,
                        isPgc = pgcPlaybackFlag,
                        inCollection = collectionId != 0L || returnPlaylist != null,
                        episodeCount = items.size,
                        currentAid = queryAid
                    )
                ) {
                    if (applyCollectionQueue(collection, items, queryAid, advance = true)) return@runOnUiThread
                }
                stopAfterCompletion()
            }
        }
    }

    /**
     * 播完就停：把完成回调里原来那段收尾搬出来，供「没有下一集」的两处复用。
     */
    private fun stopAfterCompletion() {
        isPlaying = false
        isBuffering = false
        syncKeepScreenOn()
        pauseOnlineTimer()
        try { audioPlayer?.pause() } catch (_: Exception) {}
        if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
        btn_control.setImageResource(R.drawable.btn_player_play)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
            updateMediaSessionPlaybackState()
        }
        // 正常播完不再出声，把焦点还给别人（单曲循环/自动连播/互动分支各自继续播或已单独处理）
        abandonAudioFocus()
    }

    // ------------------------------------------------------------------ 播放会话哨兵

    /**
     * 把"正在播什么、播到哪"落盘；位置取不到/未起播时不写，避免覆盖掉上一次有效会话。
     */
    private fun buildPlaySession(): PlaySession? {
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
    private fun maybeSavePlaySession() {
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
    private fun accumulateLiveWatching() {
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
    private fun savePlaySessionNow(reason: String) {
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

    // ------------------------------------------------------------------ 起播默认值（清晰度 / 解码）

    /**
     * 起播默认清晰度：只听用户配置（`NetworkPlaybackQuality.defaultQn`）。
     *
     * 26.11.07 这里曾用 `DeviceProfile.playQn` 给低端机封顶 360P，26.11.08 撤掉——除了下面这个
     * 兜底位，主链路根本走不到（详情页 `JumpToPlayerActivity` 先用 `NetworkPlaybackQuality`
     * 定好 qn，经 `currentQuality` extra 传进来），等于「用户设的清晰度被静默改写」，而
     * 低端机真正的卡顿原因不是清晰度，是解码方式（见 [hardwareDecodeEnabled]）。
     */
    private fun startupDefaultQn(): Int = NetworkPlaybackQuality.defaultQn(this)

    /**
     * 硬解默认值：**默认恒为硬解**，用户显式设过 `player_codec` 就听用户的。
     *
     * 不要在这里加任何「按设备性能自动软解」的逻辑：26.11.07 曾让低端档
     * （`DeviceProfile.preferSoftwareDecode`）默认软解，真机诊断实测同一台 1GB 手表软解 720P
     * 只画得出 14~17fps（源 30fps，硬解同机 30fps），成了「有些设备放视频卡顿、上个版本没有」
     * 的根因；而「软解防花屏」在控制台全量反馈里没有任何证据。软解只能由用户在
     * 「渲染与解码 → 解码方式」里显式选择。
     */
    private fun hardwareDecodeEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_CODEC, true)

    private fun hasMultiplePages(): Boolean = pagenames != null && pagenames!!.size > 1

    /**
     * 字幕按钮在这条视频上有没有意义（26.11.21，反馈 #262）。
     *
     * 直播没有字幕轨；第三方直链（在线播放但没有 aid/cid）在 B 站也没有对应稿件，字幕接口只会返回空数据。
     * 这两种情况下 [downSubtitle] 只能静默 return，按钮留在那里就是「点了没反应」——用户报的正是这个：
     * 直播页 CC 按钮就在发送弹幕按钮右边，点下去什么都不发生。
     *
     * 旧版界面按它直接隐藏按钮（[refreshSubtitleButton]），新版界面交给 [slotAvailableFor] 把槽位留空；
     * **不要**改判据去读 `btn_subtitle.visibility`——那个值会随控制栏自动隐藏一起变。
     */
    private fun canUseSubtitle(): Boolean =
        !isLiveMode && (!isOnlineVideo || (aid > 0L && cid > 0L))

    /** 按 [canUseSubtitle] 同步旧版界面的 CC 按钮；新版界面的槽位由 [slotAvailableFor] 自己过滤。 */
    private fun refreshSubtitleButton() {
        if (!::btn_subtitle.isInitialized) return
        btn_subtitle.visibility = if (canUseSubtitle()) View.VISIBLE else View.GONE
    }

    /**
     * 槽位在这条视频上能不能用（新版控制层摆位前过滤不可用槽位时用）。
     *
     * **只读业务状态，绝不读 `view.visibility`**：控制栏自动收起时 `hidecon` 会把
     * lock_btn / text_speed 置 GONE，那是「暂时不显示」；若拿它当「这条视频用不上」的判据，
     * 一次重摆（旋转、回前台）之后按钮就会被永久摘掉——圆屏上看到的就是整列按钮消失。
     *
     * 这里的口径与 [refreshPageNavButtons]、[onPrepared] 里那些显隐分支保持一致：
     * 直播没有清晰度/选集/片头片尾，本地文件没有清晰度。
     */
    private fun slotAvailableFor(key: String): Boolean = when (key) {
        // 直播：没有清晰度与选集，其余（音量/弹幕/倍速/锁定）都在。
        PlayerButtons.QUALITY -> isOnlineVideo && !isLiveMode
        PlayerButtons.SUBTITLE -> canUseSubtitle()
        PlayerButtons.PAGE_SELECTOR -> canOpenPageSelector()
        PlayerButtons.AUTO_NEXT -> hasMultiplePages()
        PlayerButtons.AUDIO_ONLY -> !isLocalAudioFile
        else -> true
    }

    /**
     * 选集按钮要不要露出来：有分页，**或者有能进入/返回的层**（本地文件夹连播）。
     *
     * 只看 [hasMultiplePages] 不够：只装了一个多P 视频的文件夹，根层只有 1 条，
     * 按钮不露出来就永远进不到这个视频的 P2..Pn——正是用户报的"文件夹里的多P只能看P1"那个场景。
     */
    private fun canOpenPageSelector(): Boolean =
        hasMultiplePages() ||
            (localPlaylist != null && (localLayerIndex >= 0 || enterableLocalEntry != null))

    /**
     * 同步「选集 / 自动下一P」两个按钮（onPrepared、UP 主投稿队列、本地文件夹连播进出层共用）。
     *
     * 本地文件夹连播进出分P 层会整份换掉 [pagenames]，按钮显隐必须跟着重算，
     * 否则从"根层只有 1 条视频的文件夹"进入分P 后会看不到选集按钮。
     */
    private fun refreshPageNavButtons() {
        if (canOpenPageSelector()) {
            btn_page_selector.visibility = View.VISIBLE
            btn_page_selector.setOnClickListener { showPageSelectorCard() }
        } else {
            btn_page_selector.visibility = View.GONE
        }
        // 「自动下一P」只在真有分页时才有意义（进入/返回层时它的含义随层变化）
        if (hasMultiplePages()) {
            btn_auto_next.visibility = View.VISIBLE
            updateAutoNextButton()
            btn_auto_next.setOnClickListener { toggleAutoNext() }
        } else {
            btn_auto_next.visibility = View.GONE
        }
    }

    private fun showPageSelectorCard() {
        // 只有 1 条、但那条能进入分P 时也要能打开（见 canOpenPageSelector）
        if (!canOpenPageSelector()) return

        runOnUiThread {
            val pageSelectorRecycler = findViewById<RecyclerView>(R.id.page_selector_list)
            // pagenames 可能真的是 null：本地文件夹根层只有 1 条、但那条能进分P 时，
            // canOpenPageSelector 靠 enterableLocalEntry 放行（见 :7272），这一层根本没有"页"可列，
            // 只能经下面的 nest 入口往里进。早先这里直接 pagenames!! 就是那条 NPE 崩溃
            // （控制台 #350/#349，PlayerActivity.showPageSelectorCard$lambda）。
            val names: ArrayList<String> = pagenames ?: arrayListOf()
            val adapter = PageSelectorAdapter()
            adapter.setData(names, currentPageIndex)
            adapter.setOnItemClickListener { index ->
                layout_card_bg.visibility = View.GONE
                card_page_selector.visibility = View.GONE
                if (index != currentPageIndex) switchToPage(index)
            }
            pageSelectorRecycler.layoutManager = CustomLinearManager(this)
            pageSelectorRecycler.adapter = adapter

            // 标题要说清"现在在哪一层"：同一个"第 3 集"，在收藏夹连播里、在合集里、
            // 在多P视频的分P 里指的是完全不同的东西
            val size = names.size
            // 层级标题 + 位置后缀：「合集 · 名字（3/12）」这类文案不再硬编码，
            // 前缀复用 UiText 里已有的「合集 · %s」，位置后缀是共享模板（三种层级都用）。
            // 没有页可列时（上面的 null 兜底）不写「（1/0）」这种怪文案。
            val pagePosition =
                if (size <= 0) "" else getString(R.string.text_player_page_position, currentPageIndex + 1, size)
            val pageTitle = when {
                collectionId != 0L ->
                    UiText.fmt(UiText.of("合集 · %s"), collectionTitle ?: "") + pagePosition
                multiPageAid != 0L ->
                    getString(R.string.text_player_multi_page_prefix, multiPageTitle ?: "") + pagePosition
                // 本地文件夹连播的两层（与在线收藏夹同构）：
                // 分P 层标题写"这一项的名字"，根层标题写文件夹名
                localPlaylist != null && localLayerIndex >= 0 ->
                    getString(
                        R.string.text_player_multi_page_prefix,
                        localPlaylist!![localLayerIndex].title
                    ) + pagePosition
                localPlaylist != null ->
                    "${rootTitle ?: videoTitle ?: UiText.of("文件夹连播")}" + pagePosition
                isVirtualCollectionMode ->
                    "${rootTitle ?: videoTitle ?: UiText.of("收藏夹连播")}" + pagePosition
                else -> UiText.of("选择分P")
            }

            // 嵌套层的进出入口，两个方向互斥：
            //  · 已经在层里（returnPlaylist != null）→「← 返回主合集」
            //  · 在根目录层、且当前这条是"文件夹"（多P / 属于合集）→「进入分P / 进入合集」
            // **进入必须由用户点这里**，不自动（见 enterableCollection 的注释）。
            val nestEntry = findViewById<TextView>(R.id.page_selector_nest)
            // 本地文件夹连播正在某一项的分P 层里：这一层没有"再往里"的东西，只留返回
            val inLocalLayer = localPlaylist != null && localLayerIndex >= 0
            val enterable = when {
                returnPlaylist != null -> null
                enterableCollection != null -> getString(
                    R.string.text_player_enter_collection,
                    enterableCollection!!.title ?: "",
                    Collection.toPlaylist(enterableCollection!!).size
                )
                enterableMultiPage != null ->
                    getString(R.string.text_player_enter_multi_page, enterableMultiPage!!.cids.size)
                localPlaylist != null && enterableLocalEntry != null ->
                    getString(R.string.text_player_enter_multi_page, enterableLocalEntry!!.pageCount())
                else -> null
            }
            nestEntry.visibility =
                if (returnPlaylist != null || inLocalLayer || enterable != null) View.VISIBLE else View.GONE
            nestEntry.text = when {
                returnPlaylist != null -> getString(R.string.text_player_back_to_root)
                inLocalLayer -> getString(R.string.text_player_back_to_root)
                else -> enterable
            }
            val onNestClick: () -> Unit = {
                layout_card_bg.visibility = View.GONE
                card_page_selector.visibility = View.GONE
                if (returnPlaylist != null) {
                    returnToCallerPlaylist(advance = false)
                } else if (inLocalLayer) {
                    returnToLocalRoot(advance = false)
                } else if (localPlaylist != null && enterableLocalEntry != null) {
                    enterLocalLayer(localPlaylist!!.indexOf(enterableLocalEntry!!))
                } else {
                    enterCurrentNestLayer()
                }
            }
            nestEntry.setOnClickListener { onNestClick() }
            newPlayerUi?.let { ui ->
                val rows = names.toMutableList()
                if (nestEntry.visibility == View.VISIBLE) rows += nestEntry.text.toString()
                ui.showList(pageTitle, rows, currentPageIndex) { index ->
                    if (index < names.size) {
                        if (index != currentPageIndex) switchToPage(index)
                    } else onNestClick()
                }
                return@runOnUiThread
            }

            layout_card_bg.visibility = View.VISIBLE
            card_page_selector.visibility = View.VISIBLE
        }
    }

    private fun switchToPage(pageIndex: Int) {
        if (!hasMultiplePages() || pageIndex < 0 || pageIndex >= pagenames!!.size) return
        if (pageIndex == currentPageIndex) return

        // 队列与切页保持同步：手动选集/自动下一P 都靠这一步把游标挪到同一项。
        // 少了它，随机/倒序模式下"下一次"会从旧位置算起，历史栈也会错位。
        playQueue?.select(pageIndex)

        // 切P之前先把"当前这一P"的进度报出去，否则这一P的尾部进度只有 15 秒周期上报兜底，
        // 切走时的最后十几秒会丢；必须在 currentPageIndex 被改写之前调用（aid/cid 还指向旧P）
        reportProgressNow(true, UiText.of("切P前"), rememberLocal = false)

        currentPageIndex = pageIndex
        val newTitle = pagenames!![pageIndex]

        // 换一P可能换稿件（番剧/合集每集 aid 不同），点赞的缓存状态跟着作废，
        // 下一次点「点赞」会重新查 relation，不会拿上一集的「已赞」去取消这一集。
        liked = null
        refreshLikeIcon()

        // 本地文件夹连播的根层切的是"下一条视频"，说「切换到 P2」会让人以为在切分P
        if (localPlaylist != null && localLayerIndex < 0) {
            MsgUtil.showMsg(newTitle)
        } else {
            MsgUtil.showMsg(UiText.fmt(UiText.of("切换到 P%1\$s"), pageIndex + 1))
        }

        if (isOnlineVideo) {
            switchToOnlinePage(pageIndex, newTitle)
        } else {
            switchToLocalPage(pageIndex, newTitle)
        }
    }

    /**
     * 切换到在线视频的指定分页
     * 支持两种场景：
     * 1. 多P视频：cids中存储的是真实cid，直接使用
     * 2. 虚拟合集（收藏夹）：cids中存储的是aid，需要通过aid获取视频信息
     */
    private fun switchToOnlinePage(pageIndex: Int, newTitle: String) {
        CenterThreadPool.run {
            try {
                val playerData = PlayerData()
                val cidValue = cids!![pageIndex]

                // 这条能不能"进得去"（多P 视频 / 属于某个真实合集）。**只记录，不自动进**——
                // 用户明确要求"点击后主动进入"（26.10.16）：自动进会在你只想顺着收藏夹听的时候
                // 突然被换成一门 105 讲课程的分P 列表，收藏夹里后面的条目全被跳过。
                // 这一次 getVideoInfo 本来就要发（为了拿首个 cid），响应里的 ugc_season 是白拿的。
                var videoInfoForEnter: VideoInfo? = null
                // 这条新条目的作者：null = 没有换视频（真实多P 换P），沿用当前作者；
                // 非 null = 换了一条视频，**原样采用（允许 0）**，不许退回上一条的作者
                var newVideoAuthorMid: Long? = null

                if (isVirtualCollectionMode) {
                    // 虚拟合集模式：cids 里存的是每个视频的 **aid**，要拿它反查该视频的首个 cid
                    playerData.aid = cidValue
                    playerData.cid = 0 // 需要从API获取
                    val videoInfo = com.RobinNotBad.BiliClient.api.VideoInfoApi.getVideoInfo(cidValue)
                    videoInfoForEnter = videoInfo
                    // 换到另一条视频了：作者按新条目重算。staff 为空（UP 已注销等）就是 0 = 未知，
                    // 点连播时按 aid 现查；沿用上一条作者会变成"连播拉到别人的投稿"
                    newVideoAuthorMid = videoInfo?.uploaderMid() ?: 0L
                    if (videoInfo != null && videoInfo.cids.isNotEmpty()) {
                        // 不进去时只播第 1 个分P——想听其它分P 就点选集卡片上的「进入分P」
                        playerData.cid = videoInfo.cids[0]
                    }
                } else {
                    // 真实多P：cids 里就是真 cid，aid 不变
                    playerData.aid = aid
                    playerData.cid = cidValue
                }

                // 合集续看：切到合集里的另一集同样算「看到了这一集」。原先只有详情页按播放
                // 那一刻会写记录，播放器内换集 / 收藏夹连播一路看下去时记录一直停在旧的一集。
                // 真实多P 换的是同一个 aid，不必写。
                videoInfoForEnter?.collection?.let {
                    // 拿不到 ugc_season.id 的合集由 save 内部写降级槽
                    CollectionResumeStore.save(it.id.toLong(), playerData.aid)
                }

                playerData.title = newTitle
                playerData.mid = mid
                // 先按"当前作者"带过去；真正的作者在下面 runOnUiThread 里按新条目定稿
                playerData.uploaderMid = uploaderMid
                playerData.qn = startupDefaultQn()
                playerData.pagenames = pagenames
                playerData.cids = cids
                playerData.currentPageIndex = currentPageIndex

                PlayerApi.getVideo(playerData, false)

                // 反馈 #151/#152：播放器内「下一集」/队列切集**不经过** JumpToPlayerActivity，
                // 所以从播放器一路连看下去时，合集详情页的续看位置会一直停在最初进来那一集。
                // 取流成功就补记一次：真实合集用 collectionId（= ugc_season.id，与
                // VideoInfoFragment / JumpToPlayerActivity 的写入口径一致）；收藏夹虚拟合集与
                // UP 主投稿队列没有合集身份，collectionId 为 0，此时只写「最后一次起播」降级槽。
                // 放在后台线程里（本函数整体在 CenterThreadPool.run 里），写的是同步 SharedPreferences。
                CollectionResumeStore.save(collectionId, playerData.aid)

                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    // 必须把 Activity 的 cid 字段同步到新分P：doSwitchPage 之后拉弹幕/字幕/看点
                    // 都用这个字段，finish() 回传给上一页的也是它。不同步的话切P后弹幕、
                    // 字幕、看点以及观看进度上报全都还挂在切P前的那个 cid 上。
                    if (playerData.cid > 0) cid = playerData.cid
                    // 换集换了 cid，缩略图要重新取（同一 cid 重复调用会被 seekThumbCid 挡住）
                    loadSeekThumbIfNeeded()
                    // aid 同理，而且**虚拟合集下必须同步**：cids 装的是 aid，切到第 N 个视频后
                    // aid 还停在第一个视频上，进度上报就会变成 reportHistory(视频1, 视频N的cid)——
                    // 把 N 的进度写到 1 的记录里（26.10.15 修）
                    if (playerData.aid > 0) aid = playerData.aid
                    // 新条目的作者：换了视频就按新条目定稿（拿不到就是 0 = 未知，点连播时按 aid 现查）；
                    // 只是换P 则沿用。判据在 PlayerQueueAuthorPolicy.authorAfterSwitch（有单测）。
                    val settledUploaderMid = PlayerQueueAuthorPolicy.authorAfterSwitch(newVideoAuthorMid, uploaderMid)
                    if (settledUploaderMid != uploaderMid) {
                        uploaderMid = settledUploaderMid
                        updateQueueModeButton()
                    }
                    // 在 UI 线程落地"这条能不能进得去"，供选集卡片画那一行（见 enterableCollection）。
                    // 真实多P 换P 不会重新取 videoInfo（null），此时列表根本没变，要保留原来的
                    // 「进入合集」判断；虚拟合集换条目则一定会重新取，拿不到时按普通条目清空。
                    if (videoInfoForEnter != null || isVirtualCollectionMode)
                        updateEnterable(videoInfoForEnter)
                    // 在线切 P 没有外挂音轨（26.10.27 架构下在线取流是合一 MP4），传空即可
                    doSwitchPage(newTitle, playerData.videoUrl, playerData.danmakuUrl, "", pageIndex)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    MsgUtil.err(e)
                    MsgUtil.showMsg(UiText.of("切换失败"))
                }
            }
        }
    }

    /**
     * 把播放列表整体换成某个真实合集（`ugc_season`），从 [startAid] 那一集开始播。
     *
     * <p>与"收藏夹虚拟合集"共用同一套数据形状（`cids` 里装 aid、切集时反查 cid），
     * 所以切页逻辑一行都不用改；差别只在于多了 [collectionId] 这个身份，用来防止
     * "正在放合集 C 的第 5 集时又切进 C"把位置重置。
     *
     * <p>切进来时把**收藏夹那条播放列表**压进 [returnPlaylist]（只压一层）：
     * 否则合集动辄上百集，收藏夹里排在后面的条目永远轮不到，等于被吞了。
     *
     * @param triggeringIndex 触发这次切换的条目在**收藏夹那条列表**里的下标
     */
    private fun enterCollectionPlaylist(
        collection: Collection,
        items: List<Collection.PlaylistItem>,
        startAid: Long,
        triggeringIndex: Int
    ) {
        if (collectionId == 0L) {
            val back = PlayerData()
            back.title = videoTitle ?: ""
            back.pagenames = ArrayList(pagenames ?: emptyList())
            back.cids = ArrayList(cids ?: emptyList())
            // 记住触发的那一条：手动"返回主合集"回到它，合集播完自动返回则用它 +1
            back.currentPageIndex = triggeringIndex
            back.virtualCollection = true
            returnPlaylist = back
        }
        collectionId = collection.id.toLong()
        collectionTitle = collection.title
        multiPageAid = 0L
        multiPageTitle = null
        // 已经进层了，选集卡片那一行该换成「← 返回主合集」
        enterableCollection = null
        enterableMultiPage = null
        clearLocalPlaylistLayer()
        pagenames = ArrayList(items.map { it.title })
        cids = ArrayList(items.map { it.aid })
        isVirtualCollectionMode = true
        val target = items.indexOfFirst { it.aid == startAid }.coerceAtLeast(0)
        currentPageIndex = target
        // 进入合集 = 换了一条播放列表：连播队列跟着换成合集条目，
        // 否则「合集播完」时队列还在按收藏夹那层的顺序算。
        rebuildQueueFromPlaylist(PlayQueueSource.COLLECTION, target)
        MsgUtil.showMsg(getString(R.string.msg_player_entered_collection, collection.title ?: ""))
        switchToOnlinePage(target, pagenames!![target])
    }

    /**
     * 用户点了选集卡片上的「进入分P / 进入合集」——把当前这条"文件夹"打开。
     *
     * <p>合集优先于分P（外层"一系列视频" vs 内层"一个视频的段落"），与 [enterableCollection]
     * 的判定顺序保持一致。
     */
    private fun enterCurrentNestLayer() {
        val collection = enterableCollection
        val multiPage = enterableMultiPage
        when {
            collection != null ->
                enterCollectionPlaylist(collection, Collection.toPlaylist(collection), aid, currentPageIndex)
            multiPage != null -> enterMultiPageLayer(multiPage, currentPageIndex)
        }
    }

    /**
     * 进入"分P层"：把播放列表换成某个多P视频的各分P，从第 1 个分P 起播。
     *
     * <p>这是第二类"文件夹"。用户的心智模型是一棵目录树：虚拟合集是根目录，单视频是根目录下的
     * MP4，而**多P视频本身是个可进入的目录**——进去看它的各分P，退出来回根目录。
     *
     * <p>与合集层的差别：这一层的 `cids` 是**真 cid**（同一个 aid 的多个分P），所以
     * [isVirtualCollectionMode] 置 false，切页走普通多P 分支（`aid` 不变、`cid = cids[i]`）。
     * 也正因如此，`aid` 必须在这里换成该视频的 aid——它此前是"收藏夹里的第 N 条"那个概念。
     *
     * @param triggeringIndex 触发这次进入的条目在**收藏夹那条列表**里的下标
     */
    private fun enterMultiPageLayer(videoInfo: VideoInfo, triggeringIndex: Int) {
        if (returnPlaylist == null) {
            val back = PlayerData()
            back.title = videoTitle ?: ""
            back.pagenames = ArrayList(pagenames ?: emptyList())
            back.cids = ArrayList(cids ?: emptyList())
            back.currentPageIndex = triggeringIndex
            back.virtualCollection = true
            returnPlaylist = back
        }
        collectionId = 0L
        collectionTitle = null
        multiPageAid = videoInfo.aid
        multiPageTitle = videoInfo.title
        // 已经进层了，选集卡片那一行该换成「← 返回主合集」
        enterableCollection = null
        enterableMultiPage = null
        clearLocalPlaylistLayer()
        pagenames = ArrayList(videoInfo.pagenames)
        cids = ArrayList(videoInfo.cids)
        isVirtualCollectionMode = false
        aid = videoInfo.aid
        // 进了某个多P视频 = 当前这条换成了它，作者跟着换（**允许 0**：拿不到就是未知，
        // 点连播时按 aid 现查；沿用上一个作者会变成"连播拉到别人的投稿"）
        uploaderMid = PlayerQueueAuthorPolicy.authorAfterSwitch(videoInfo.uploaderMid(), uploaderMid)
        updateQueueModeButton()
        // 从第 1 个分P 起：这是用户主动点「进入分P」进目录，语义是"从这一层的第一集开始看"，
        // 不是"继续上次看的"。真正处理 #83「再次打开续到上次那个P」的是详情页入口
        // （VideoInfoFragment.playClick → MultiPageResumePolicy），那一条走的是直接起播上次的P。
        currentPageIndex = 0
        // 分P层同样是一条新列表：队列换成这一层的分P（顺序模式下等价于原来的"自动下一P"）
        rebuildQueueFromPlaylist(PlayQueueSource.COLLECTION, 0)
        MsgUtil.showMsg(getString(R.string.msg_player_entered_multi_page, videoInfo.title ?: ""))
        switchToOnlinePage(0, pagenames!![0])
    }

    /**
     * 弹出一层返回栈，回到切进合集之前的那条播放列表。
     *
     * @param advance true 用于"合集播完了"（接着放触发条的**下一条**）；
     *                false 用于用户在选集卡片里点「返回主合集」（回到触发的那一条本身）
     */
    private fun returnToCallerPlaylist(advance: Boolean) {
        val back = returnPlaylist ?: return
        val backPages = back.pagenames
        val backCids = back.cids
        if (backPages.isNullOrEmpty() || backCids.isNullOrEmpty()) return

        // 先记下"正要离开的是哪一层"：下面会把两个层字段都清零，之后再判断就只能看到 0 了
        val leavingCollection = collectionId != 0L

        val resume = (back.currentPageIndex + if (advance) 1 else 0)
            .coerceIn(0, backPages.size - 1)

        reportProgressNow(true, UiText.of("返回主合集前"), rememberLocal = false)

        // 返回栈里存的就是根目录层那条列表，它的 title 就是收藏夹名——拿它当根层标题，
        // 否则卡片会退化成"当前条目名"（见 rootTitle 的注释）
        rootTitle = back.title
        pagenames = ArrayList(backPages)
        cids = ArrayList(backCids)
        isVirtualCollectionMode = back.virtualCollection
        collectionId = 0L
        collectionTitle = null
        // 两个嵌套层都要清：返回后我们回到的是根目录（收藏夹虚拟合集），不在任何"文件夹"里
        multiPageAid = 0L
        multiPageTitle = null
        returnPlaylist = null
        currentPageIndex = resume

        // 回到上一层 = 又换了一条播放列表：队列跟着换回这一层（虚拟合集 → FAVORITE，其它 → COLLECTION）
        rebuildQueueFromPlaylist(
            if (back.virtualCollection) PlayQueueSource.FAVORITE else PlayQueueSource.COLLECTION,
            resume
        )

        MsgUtil.showMsg(
            when {
                !advance -> UiText.of("返回主合集")
                leavingCollection -> UiText.of("合集播放完毕，继续收藏夹")
                else -> UiText.of("分P播放完毕，继续收藏夹")
            }
        )
        switchToOnlinePage(resume, backPages[resume])
    }

    /**
     * 切换到本地播放的指定分页。
     *
     * 两种来源共用这里：
     * 1. **本地文件夹连播**（[localPlaylist] 非空）：`pageIndex` 在当前这一层（根层 = 各条，
     *    分P 层 = 某一项的 P1..Pn）的 pagenames 里，文件组由 [LocalPlaylistEntry.mediaAt] 给出；
     * 2. 老入口（单条多P 由 `LocalPageChooseActivity` 起播，或只有三条扁平列表的旧调用）：
     *    仍按 intent 里 `videoFileList` / `danmakuFileList` / `audioFileList` 的同下标取。
     */
    private fun switchToLocalPage(pageIndex: Int, newTitle: String) {
        val media = resolveLocalPageMedia(pageIndex) ?: return
        // 换条/换页都重算一次"这条能不能进入分P"：自动连播切到下一条时若不重算，
        // 选集卡片上会留着上一条的「进入分P」，点进去播的是错的视频
        if (localPlaylist != null) {
            enterableLocalEntry = if (localLayerIndex >= 0) {
                null
            } else {
                localPlaylist!!.getOrNull(pageIndex)?.takeIf { it.pageCount() > 1 }
            }
        }
        runOnUiThread {
            doSwitchPage(newTitle, media.videoFile, media.danmakuFile, media.audioFile, pageIndex)
        }
    }

    /**
     * 按**当前所在的层**算出 [pageIndex] 这一页该读哪几个文件；取不到返回 null（调用方直接不动）。
     *
     * 根层与分P 层的下标语义不同：根层 `pageIndex` 数的是"夹里第几条"，分P 层数的是"这条的第几个P"。
     * 混用会把 P3 播成第 3 条视频——这正是多P 只能看 P1 那类问题的近亲，所以下标语义集中在这里判。
     */
    private fun resolveLocalPageMedia(pageIndex: Int): LocalPageMedia? {
        val playlist = localPlaylist
        if (playlist != null) {
            val entry = if (localLayerIndex >= 0) {
                playlist.getOrNull(localLayerIndex)
            } else {
                playlist.getOrNull(pageIndex)
            } ?: return null
            return entry.mediaAt(if (localLayerIndex >= 0) pageIndex else 0)
        }

        // 老路径：三条扁平列表按同下标取（DASH 双文件页在这一层就是一页一条，见 LocalPageChooseActivity）
        val videoFileList = intent.getStringArrayListExtra("videoFileList") ?: return null
        if (pageIndex < 0 || pageIndex >= videoFileList.size) return null
        val danmakuFileList = intent.getStringArrayListExtra("danmakuFileList")
        // 双文件（合并失败/未合并的 DASH）缓存还会带一份与外挂音轨对齐的列表：
        // 切 P 时必须跟着换，否则新一 P 只剩视频轨、直接没声音（反馈 #51 的另一半）
        val audioFileList = intent.getStringArrayListExtra("audioFileList")
        return LocalPageMedia(
            videoFile = videoFileList[pageIndex],
            audioFile = audioFileList?.getOrElse(pageIndex) { "" } ?: "",
            danmakuFile = danmakuFileList?.getOrElse(pageIndex) { "" } ?: ""
        )
    }

    /**
     * 丢掉"本地文件夹连播"这条会话的全部第二层状态。
     *
     * 一旦换到在线会话（进合集 / 进分P / 按 UP 主连播），[localPlaylist] 那套条目就失效了：
     * 留着的话选集卡片的 nestEntry 会照旧显示「进入分P」，点下去把本地文件塞进在线会话。
     * 今天这几条路对本地播放都进不去（`canLoadUploaderQueue` 对 `!isOnline` 返回 false），
     * 属于防御性清理，代价为零。
     */
    private fun clearLocalPlaylistLayer() {
        localPlaylist = null
        localLayerIndex = -1
        localRootResumeIndex = -1
        enterableLocalEntry = null
    }

    /**
     * 进入本地文件夹连播里某一项的**分P 层**（用户点选集卡片的「进入分P（N）」）。
     *
     * 与在线 [enterMultiPageLayer] 对称：根层位置记进 [localRootResumeIndex]，这一项播完再弹回根层。
     * 进入仍然**必须用户点**，不自动——理由同 [enterableCollection] 的注释。
     */
    private fun enterLocalLayer(entryIndex: Int) {
        val playlist = localPlaylist ?: return
        val entry = playlist.getOrNull(entryIndex) ?: return
        if (!entry.isPlayable()) return

        reportProgressNow(true, UiText.of("进入分P前"))
        localRootResumeIndex = currentPageIndex.coerceIn(0, playlist.size - 1)
        localLayerIndex = entryIndex
        enterableLocalEntry = null
        // 分P 层播的是这一项自己的 P1..Pn；根层标题留在 rootTitle 里给返回后显示
        pagenames = ArrayList(entry.pageNames.subList(0, entry.pageCount()))
        currentPageIndex = 0
        refreshPageNavButtons()
        MsgUtil.showMsg(getString(R.string.msg_player_entered_multi_page, entry.title))
        switchToLocalPage(0, pagenames!![0])
    }

    /**
     * 从分P 层弹回本地文件夹连播的根层。
     *
     * @param advance true = 这一项播完了自动前进到下一条（受自动连播开关管）；
     *                false = 用户点「← 返回主合集」，原地回到进来时那一条
     */
    private fun returnToLocalRoot(advance: Boolean) {
        val playlist = localPlaylist ?: return
        if (localLayerIndex < 0) return

        val resumeIndex = (localRootResumeIndex + if (advance) 1 else 0)
            .coerceIn(0, playlist.size - 1)
        reportProgressNow(true, UiText.of("返回根层前"))
        localLayerIndex = -1
        localRootResumeIndex = -1
        pagenames = playlist.mapTo(ArrayList()) { it.title }
        currentPageIndex = resumeIndex
        enterableLocalEntry = playlist.getOrNull(resumeIndex)?.takeIf { it.pageCount() > 1 }
        refreshPageNavButtons()
        switchToLocalPage(resumeIndex, pagenames!![resumeIndex])
    }

    /**
     * 执行分页切换的通用UI操作
     */
    private fun doSwitchPage(
        newTitle: String,
        newVideoUrl: String,
        newDanmakuUrl: String,
        newAudioTrackUrl: String,
        pageIndex: Int
    ) {
        if (destroyed) return

        resetDashState()
        releaseAudioTrack()
        // 上一页的锁定随音轨一起作废，新一P 由 onPrepared → initAudioTrack 重新判定（反馈 #231）
        unlockExternalAudioSpeed()
        // 换了文件就是新的一次起播，锁 1x 的提示该重新说一遍
        externalAudioSpeedHintShown = false
        // 新分页不能继续复用上一页的外部音轨，但要用**本页**的音轨（没有则置空）
        audioTrackUrl = newAudioTrackUrl.takeIf { it.isNotEmpty() }
        ijkPlayer?.stop()
        ijkPlayer?.release()
        releaseDanmaku()

        video_url = newVideoUrl
        // 换了分P/文件就是另一条流：旧候选表与"已试线路"作废（新页面的地址由调用方重新给进来）；
        // 死 host 的记忆保留——它是"这台机器本次播放内不给数据"，与哪一分P 无关
        videoUrlCandidates = ArrayList()
        videoLineTried.clear()
        danmaku_url = newDanmakuUrl
        // 切P 后本地视频的目录与落盘去重都要跟着换：每个分P 各有自己的 `.video_meta.json`，
        // 沿用上一P 的目录会把这一P 的位置写进别人的文件
        localMediaDir = if (newVideoUrl.contains("http")) null else File(newVideoUrl).absoluteFile.parentFile
        // 正在播放的目录随之换人：缓存页的「双文件机会式重封装」据此跳过它（见 CacheAudioRepair）
        CacheAudioRepair.setPlayingDir(localMediaDir)
        lastSavedLocalProgressMs = -1L
        setPlayerTitle(newTitle)
        videoTitle = newTitle

        // 换条/换页后「这一份文件是不是纯音频」必须重算（控制台反馈 #325）：
        // 缓存文件夹连播时上一条是音乐、下一条可能是视频，模式与按钮都得跟着变。
        // 只有「文件本身只有音轨」才自动进听视频模式；也只有这种自动进入的模式才自动退出——
        // 用户自己点开听视频模式看普通视频的，换页不替他做主。
        val switchedAudioOnly =
            !newVideoUrl.contains("http") && LocalAudioOnlyPolicy.isAudioOnlyFile(newVideoUrl)
        isLocalAudioFile = switchedAudioOnly
        if (switchedAudioOnly) {
            audioOnlyForcedByFile = true
            if (!isAudioOnlyMode) {
                isAudioOnlyMode = true
                updateAudioOnlyButton()
                updateAudioOnlyUI()
            }
        } else if (audioOnlyForcedByFile) {
            audioOnlyForcedByFile = false
            isAudioOnlyMode = false
            updateAudioOnlyButton()
            updateAudioOnlyUI()
        }
        if (::btn_audio_only.isInitialized) {
            // 纯音频文件没有「切回视频」可言，这个按钮整条隐掉（起播时也是这么处理的）
            btn_audio_only.visibility = if (isLocalAudioFile) View.GONE else View.VISIBLE
        }

        loading_info.visibility = View.VISIBLE
        anim_loading!!.start()
        loading_text0.text = UiText.fmt(UiText.of("加载P%1\$s"), pageIndex + 1)
        isPrepared = false
        isPlaying = false
        isBuffering = false
        danmakuPausedForBackground = false
        finishWatching = false
        syncKeepScreenOn()
        pauseOnlineTimer()
        progress_history = 0
        // 新的一P要从头开始计时：不重置的话旧P的位置（比如 300000ms）会一直满足 15 秒差值条件，
        // 新P播到 1 秒就被上报一次，把该P原本的续播进度冲掉
        lastReportedProgressMs = -1L
        lastReportedProgressSec = -1L
        subtitles = null
        subtitleLinks = null
        subtitle_selected = -1
        // 新的一P从头按默认值来：上一P 里「用户关了字幕」的标记不能带过来，
        // 还在路上的字幕请求也要作废（否则它回来会显示在这一P 上）
        subtitleUserOff = false
        subtitleLoadToken.incrementAndGet()
        // 26.11.16 崩溃 #352 的同源问题：字幕选择框要是还开着，它挂着的是上一P 的列表，
        // 点下去会加载上一P 的字幕（回调已加边界保护，不会崩，但行为仍是错的）。换P 统一收起卡片。
        hideAllCards()
        viewPoints = null
        viewPointAdapter = null
        btn_viewpoint.visibility = View.GONE
        // #34：**换P 必须立刻清空自动跳过状态**，不能等新一P 的 view_points 回来再覆盖。
        // 旧实现只清 viewPoints（那是"分段列表"的 UI 数据），`skipSegments` 还是上一P 的，
        // 于是新一P 播到上一P 的片头秒数时会被 250ms 定时器命中 → 在新的一P 里凭空跳一下。
        // reset() 同时让在途的旧请求作废（见 loadViewPoints 的代次令牌）。
        skipDecider.reset()
        skipQuietUntilMs = 0L
        // 「询问」档的已问集合跟着上一次 reset 一起清，保证每集都能重新问一次
        askedSkipKeys.clear()
        // 附加标注按 cid 落，换P 后整张作废；下一次 tick 会按新的一P 重新要
        segmentOverlay?.reset()
        localSegmentCid = 0L
        localSegmentIsPgc = false
        localSegmentsLoadedDir = null
        // 进度条上的片段标记也是按 cid 画的，跟着一起清（含圆屏弧形进度条，否则新一P 会带着上一P 的色块起播）
        refreshSegmentMarks()
        renderPlayerTitle()

        interactionData = null
        currentEdgeId = 0
        currentQuestion = null
        questionShown = false
        interactionChoiceLayout?.visibility = View.GONE
        interactionChoiceLayout?.removeAllViews()

        // 原生库不可用时 helper 自己提示并 finish，这里只需停下重建
        ijkPlayer = createIjkPlayerOrBail() ?: return
        bindDanmakuView()

        setDisplay()

        layout_control.postDelayed({
            CenterThreadPool.run {
                if (destroyed) return@run

                runOnUiThread {
                    loading_text0.text = UiText.of("装填弹幕中")
                    loading_text1.text = "(≧∇≦)"
                }

                loadDanmakuForCurrentSource()

                if (!destroyed) {
                    maybeAutoSubtitle()
                }

                if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                    loadHighEnergyData()
                }

                if (!destroyed && isOnlineVideo && aid > 0 && cid > 0 && needViewPoints()) {
                    loadViewPoints()
                } else if (!destroyed && !isOnlineVideo && !isLiveMode) {
                    loadLocalSegments()
                }

                if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                    loadInteractionVideo()
                }
            }
        }, 60)
    }

    private fun toggleAutoNext() {
        auto_next_enabled = !auto_next_enabled
        updateAutoNextButton()
        // 「播放默认值 → 自动连播 = 沿用上次」的记录位（列表场景记在列表那份，反馈 #417）
        rememberSceneLastUsed(
            SettingsKeys.PLAYER_LAST_AUTONEXT,
            SettingsKeys.PLAYER_LAST_AUTONEXT_LIST,
            auto_next_enabled
        )
        MsgUtil.showMsg(if (auto_next_enabled) UiText.of("已开启自动连播") else UiText.of("已关闭自动连播"))
    }

    private fun updateAutoNextButton() {
        btn_auto_next.setImageResource(if (auto_next_enabled) R.drawable.icon_auto_next_on else R.drawable.icon_auto_next_off)
    }

    private fun showQualitySelectorCard() {
        // 只列这条视频真正支持的分辨率（26.12.16 用户要求）。
        // 26.12.17 修：取流接口 fnval=1 的 accept_quality 只到 720P，以前以它为主列表再按
        // dashSupportedQn 过滤，1080P+ 全被滤掉。现在 DASH 档位非空就直接当主列表（名字用
        // DashRoutingPolicy.qnName，非标准 qn 用记录的高度或回查接口列表）；为空才退回原列表。
        val supported = dashSupportedQn
        val nameList = ArrayList<String>()
        val valueList = ArrayList<Int>()
        if (!supported.isNullOrEmpty()) {
            val heights = dashQnHeights
            val knownNames = qnStrList
            val knownValues = qnValueList
            for (qn in supported.sortedDescending()) {
                var label = DashRoutingPolicy.qnName(qn, heights[qn] ?: 0)
                if (label == "Q$qn" && knownNames != null && knownValues != null) {
                    val k = knownValues.indexOf(qn)
                    if (k >= 0 && k < knownNames.size) label = knownNames[k]
                }
                nameList.add(label)
                valueList.add(qn)
            }
        } else {
            if (qnStrList == null || qnValueList == null || qnStrList!!.isEmpty()) {
                MsgUtil.showMsg(UiText.of("清晰度列表未加载"))
                return
            }
            for (i in qnStrList!!.indices) {
                val qn = qnValueList!!.getOrNull(i) ?: continue
                nameList.add(qnStrList!![i])
                valueList.add(qn)
            }
        }
        if (valueList.isEmpty()) {
            nameList.addAll(qnStrList!!.toList())
            qnValueList!!.forEach { valueList.add(it) }
        }
        val strList = nameList.toTypedArray()
        val valList = valueList.toIntArray()

        runOnUiThread {
            newPlayerUi?.let { ui ->
                // 取流接口的 support_formats / accept_quality 里没有 vip 字段，徽标判据只能落在 qn 上：
                // 复用 QualityAccessPolicy 既有的「已登录非大会员最高 1080P」线（qn > 80），与接口文档的 qn 表一致。
                val vipFlags = valList.map { QualityAccessPolicy.requiresVip(it) }
                ui.showQualityPanel(getString(R.string.setting_player_btn_quality), strList.toList(), valList.indexOf(currentQuality), vipFlags) { index ->
                    if (index in valList.indices && valList[index] != currentQuality) switchQuality(valList[index])
                }
                return@runOnUiThread
            }
            val qualitySelectorRecycler = findViewById<RecyclerView>(R.id.quality_selector_list)
            val adapter = QualitySelectorAdapter()
            adapter.setData(strList, valList, currentQuality)
            // 高于账号权限的档位显示成上锁、点了只弹原因并收起面板：服务端按账号权限发流，
            // 选了也只会拿到降级流，不如在列表里就说清楚（判据见 QualityAccessPolicy）。
            // 账号状态读缓存（AccountStateStore.cached()）：面板是同步弹出的，不该等网络。
            val accountState = AccountStateStore.cached()
            adapter.lockedMaxQuality = QualityAccessPolicy.maxUnlockedQn(accountState.loggedIn, accountState.vip)
            adapter.onLockedItemClickListener = { _ ->
                MsgUtil.showMsg(
                    getString(
                        if (accountState.loggedIn) R.string.uitext_playeractivity_071
                        else R.string.uitext_playeractivity_070
                    )
                )
                // 提示弹完就收起面板，做法与普通点击一致
                layout_card_bg.visibility = View.GONE
                card_quality_selector.visibility = View.GONE
            }
            adapter.setOnItemClickListener { index ->
                layout_card_bg.visibility = View.GONE
                card_quality_selector.visibility = View.GONE
                if (index >= 0 && index < valList.size && valList[index] != currentQuality) {
                    switchQuality(valList[index])
                }
            }
            qualitySelectorRecycler.layoutManager = CustomLinearManager(this, LinearLayoutManager.HORIZONTAL, false)
            qualitySelectorRecycler.adapter = adapter
            layout_card_bg.visibility = View.VISIBLE
            card_quality_selector.visibility = View.VISIBLE
        }
    }

    private fun switchQuality(requestedQuality: Int) {
        if (!isOnlineVideo) return
        // 用户选定的清晰度这条视频没有时，就近回退到支持的一档（以前原样发给服务端 → 空地址 → -10000）
        val newQuality = resolveSupportedQuality(requestedQuality)
        if (newQuality == currentQuality) return
        markPlayStart()

        MsgUtil.showMsg(UiText.of("正在切换清晰度..."))

        CenterThreadPool.run {
            try {
                val playerData = PlayerData()
                playerData.aid = aid
                playerData.cid = cid
                playerData.title = playerTitleRaw
                playerData.mid = mid
                playerData.uploaderMid = uploaderMid
                playerData.qn = newQuality
                playerData.pagenames = pagenames
                playerData.cids = cids
                playerData.currentPageIndex = currentPageIndex

                val pgc = isPgcPlayback()
                if (pgc) {
                    playerData.type = PlayerData.TYPE_BANGUMI
                    playerData.epid = epid
                    playerData.seasonId = seasonId
                    playerData.seasonType = seasonType
                }
                // 选流：1080P 及以上走 DASH（本地回环代理），720P 及以下保持合流 MP4。
                val wantsDash = DashSettings.enabled() &&
                    DashRoutingPolicy.useDash(newQuality, true, DashSettings.thresholdQn())
                var route: DebugPair? = null
                if (pgc) {
                    // 26.12.17：番剧/电影取流走 pgc 接口。要 DASH 时直接拿 fnval=4048 的 dash 轨；
                    // 取不到（或低清晰度）才用 getBangumi 的合流 MP4。
                    if (wantsDash) {
                        route = runCatching {
                            PlayerApi.getVideoDash(playerData, false)
                            routeFromDash(playerData, playerData.videoUrl.orEmpty(), newQuality)
                        }.onFailure {
                            Logu.w("播放", "DASH>番剧切清晰度取流失败 ${it.javaClass.simpleName}: ${it.message}")
                        }.getOrNull()
                    }
                    if (route == null) {
                        PlayerApi.getBangumi(playerData)
                    }
                } else {
                    PlayerApi.getVideo(playerData, false)
                    val muxedUrl = playerData.videoUrl
                    route = if (muxedUrl != null && wantsDash) {
                        runCatching { buildDashRoute(muxedUrl, newQuality) }
                            .onFailure { Logu.w("播放", "DASH>切清晰度取流失败 ${it.javaClass.simpleName}: ${it.message}") }
                            .getOrNull()
                    } else null
                }

                val nextUrl = playerData.videoUrl
                val chosenRoute = route

                runOnUiThread {
                    if (destroyed) return@runOnUiThread

                    // 重建前的续播位置同样用 video_now（见 toggleAudioOnlyMode / retryAfterPlayerError），
                    // 这里虽然已经在 runOnUiThread 里，仍然不该在主线程上摸 native 锁
                    val currentPosition = video_now.toLong()
                    val wasPlaying = isPlaying

                    releaseAudioTrack()
                    audioTrackUrl = null // 在线取流已改变媒体来源，不复用本地旧音轨。
                    ijkPlayer?.stop()
                    val oldPlayer = ijkPlayer
                    ijkPlayer = null
                    releaseIjkPlayerAsync(oldPlayer)

                    video_url = nextUrl
                    debugPair = chosenRoute
                    dashPreload = null
                    dashRouteUrl = nextUrl
                    // 切清晰度=重新取流，新清晰度是另一批地址：候选表整批换新，旧的"已试"记录作废
                    videoUrlCandidates = if (playerData.videoUrlCandidates != null) ArrayList(playerData.videoUrlCandidates) else ArrayList()
                    videoLineTried.clear()
                    nextUrl?.let { videoLineTried.add(it) }
                    currentQuality = if (chosenRoute != null && chosenRoute.servedQn > 0) chosenRoute.servedQn else newQuality

                    if (playerData.qnStrList != null && playerData.qnValueList != null) {
                        qnStrList = playerData.qnStrList
                        qnValueList = playerData.qnValueList
                    }

                    loading_info.visibility = View.VISIBLE
                    anim_loading!!.start()
                    loading_text0.text = UiText.of("切换清晰度中")
                    isPrepared = false
                    isPlaying = false

                    ijkPlayer = createIjkPlayerOrBail() ?: return@runOnUiThread
                    progress_history = currentPosition

                    setDisplay()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    MsgUtil.err(e)
                    MsgUtil.showMsg(UiText.of("清晰度切换失败"))
                }
            }
        }
    }

    private fun loadViewPoints() {
        // #34：发起前先领一个代次令牌，并把发起时的 aid/cid 固定下来。
        // 换 P 之后（`doSwitchPage` → `skipDecider.reset()`）旧代次的响应会被整条丢弃，
        // 不会把上一P 的片头片尾套到新的一P 上——那是"因为视频分段也跳过"的另一条来源。
        val requestAid = aid
        val requestCid = cid
        val token = skipDecider.beginLoad(requestAid, requestCid)
        CenterThreadPool.run {
            try {
                Logu.d("视频分段", "开始加载分段数据 aid=" + requestAid + " cid=" + requestCid)
                viewPoints = PlayerApi.getViewPoints(requestAid, requestCid)
                // 片头/片尾只是 view_points 的子集（type=1/2），这里单独提炼一份给自动跳过用。
                // **第一道闸（反馈 #99）**：`view_points` 在 UGC 上是**分段章节**不是片头片尾——
                // 普通投稿（如 BV1U74w6XEbB）的每一个章节 type 都恒为 2，把它当片尾就会一路
                // 「一直跳过片尾」。所以非 PGC 一律喂空表：自动跳过彻底不参与，分段按钮照旧可用
                // （viewPoints 本身不动，见下方 showViewPointSelectorCard）。
                // 这里**只**有这一道闸：ViewPointSkip 不再拿 content 做白名单（番剧片段的 content
                // 常是空串或「1-1」「正片」，按标题过滤会把真片头也挡掉，反而让功能失效）。
                // 功能总开关 [SkipOpEdPrefs.FEATURE_ENABLED] 为假（即再次紧急撤回）时同样留空，
                // 不白跑 buildSegments：唯一的消费点 maybeAutoSkipOpEd 已被 SkipOpEdPrefs.isEnabled
                // 拦死，算了也没人看。所以「撤一次/恢复一次」都只需改那个常量，这里不用动。
                val segments = if (SkipOpEdPrefs.FEATURE_ENABLED) {
                    ViewPointSkip.buildSegments(
                        (viewPoints ?: emptyList()).map {
                            ViewPointSkip.Segment(it.type, it.from.toDouble(), it.to.toDouble(), it.content)
                        },
                        allowAutoSkip = isPgcPlayback()
                    )
                } else {
                    emptyList()
                }

                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    // #34：迟到的响应直接丢掉 —— 既不能写片段表，也不能清空已处理集合。
                    // 旧实现无条件写入，换P 期间上一P 的响应一到，当前这一P 就会按上一P 的
                    // 片头片尾去跳；代次/ aid / cid 任一不符即过期（判据在 SkipDecider.isStale）。
                    if (skipDecider.isStale(token, aid, cid)) {
                        Logu.d("视频分段", "丢弃过期的分段响应 aid=$requestAid cid=$requestCid")
                        return@runOnUiThread
                    }
                    // 只有**片段内容真的变了**（换集/换P）才清空已处理集合与撤回位。
                    // 原先无条件 clear()：loadViewPoints() 在一次播放里会被调用多次
                    // （启动、投屏恢复等），响应晚到时会把「片头已处理」抹掉 → 下一轮定时器
                    // 重新命中 → 开播十几秒后自己又往前跳一次，每多拉一次多跳一次。
                    // 判据收敛在 SkipCancelPolicy.segmentsChanged（SkipDecider 内部复用它）。
                    skipDecider.applyLoaded(segments)

                    if (viewPoints != null && viewPoints!!.isNotEmpty()) {
                        // 按钮显隐统一由 refreshViewPointButton 决定（内容来源不止 B站分段）
                        refreshViewPointButton()
                        Logu.d("视频分段", "成功加载 " + viewPoints!!.size + " 个分段")
                        // 引导只在 PGC 上弹：UGC 的分段不是片头片尾，在这里引导「自动跳过」
                        // 等于邀请用户去踩反馈 #99 那个坑
                        if (isPgcPlayback()) maybeShowSkipGuide()
                    } else {
                        Logu.d("视频分段", "未获取到分段数据")
                    }
                }
            } catch (e: Exception) {
                Logu.e("视频分段", "加载失败: " + e.message)
                e.printStackTrace()
            }
        }
    }

    private fun showViewPointSelectorCard() {
        val list = buildViewPointDisplayList()
        if (list.isEmpty()) return

        runOnUiThread {
            val viewPointRecycler = findViewById<RecyclerView>(R.id.viewpoint_selector_list)
            if (viewPointAdapter == null) {
                viewPointAdapter = ViewPointAdapter()
                viewPointAdapter!!.setOnItemClickListener { index ->
                    layout_card_bg.visibility = View.GONE
                    card_viewpoint_selector.visibility = View.GONE
                    // 点击回调给的是"当时那一行"，而精彩时刻会在点过之后从列表里消失、
                    // 让后面的行整体前移，所以在回调里重新取一次当前列表再按下标访问
                    val current = buildViewPointDisplayList()
                    if (index >= 0 && index < current.size) {
                        val vp = current[index]
                        seekToPosition(vp.from * 1000L)
                        MsgUtil.showMsg(UiText.of("跳转到: ") + vp.content)
                        if (vp.type == VIEWPOINT_TYPE_EXT) {
                            // 点过的附加标注本次播放不再出现，进度条上那个小三角一起消失
                            segmentHighlightKeys.getOrNull(index - (viewPoints?.size ?: 0))
                                ?.let { markSegmentHighlightSeen(it) }
                        }
                    }
                }
                viewPointRecycler.layoutManager = CustomLinearManager(this, LinearLayoutManager.HORIZONTAL, false)
                viewPointRecycler.adapter = viewPointAdapter
            }
            // 每次打开都重灌一次数据：B站的分段是异步到的、精彩时刻还会随点击减少，
            // 只在首次 setData 会让卡片停在旧列表上（改了 B站分段也看不到）
            viewPointAdapter!!.setData(list)
            if (isPrepared) {
                // 看点列表只需要"当前第几秒"这种整秒粒度，直接用 video_now，不必摸 native 锁
                val currentPos = video_now / 1000
                viewPointAdapter!!.updateCurrentPosition(currentPos)
            }
            layout_card_bg.visibility = View.VISIBLE
            card_viewpoint_selector.visibility = View.VISIBLE
        }
    }


    /**
     * 看点卡片要显示的合并列表 = B站分段（`view_points`）+ 还没点过的附加标注点。
     *
     * 为什么不把附加点直接塞进 [viewPoints]：那批数据同时喂给 [ViewPointSkip.buildSegments]
     * 判断片头片尾，混进"区间为空"的点会让片头片尾判定多出一堆无用片段。
     * 这里只在**展示**时合并，数据源各归各；附加点排在最后，不打乱用户看惯的章节顺序。
     */
    private fun buildViewPointDisplayList(): List<ViewPoint> {
        val base = viewPoints.orEmpty()
        val highlights = segmentOverlay?.highlights().orEmpty()
        segmentHighlightKeys = highlights.map { it.key }
        if (highlights.isEmpty()) return base
        val pois = highlights.map {
            ViewPoint(
                it.text,
                it.posSec.toInt(),
                it.posSec.toInt(),
                VIEWPOINT_TYPE_EXT,
                "",
                "",
            )
        }
        return base + pois
    }


    /**
     * 按「有没有可列的内容」决定看点按钮显隐：B站分段 **或** 附加标注点都算内容。
     */
    private fun refreshViewPointButton() {
        if (!::btn_viewpoint.isInitialized) return
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SHOW_VIEWPOINTS, true)) {
            // 只开了自动跳过的用户不需要这个按钮
            btn_viewpoint.visibility = View.GONE
            return
        }
        val hasContent = !viewPoints.isNullOrEmpty() || !segmentOverlay?.highlights().isNullOrEmpty()
        btn_viewpoint.visibility = if (hasContent) View.VISIBLE else View.GONE
        if (hasContent) btn_viewpoint.setOnClickListener { showViewPointSelectorCard() }
    }

    private fun loadInteractionVideo() {
        CenterThreadPool.run {
            try {
                val graphVersion = PlayerApi.getInteractionGraphVersion(aid, cid)
                if (graphVersion > 0) {
                    interactionGraphVersion = graphVersion
                    Logu.d("互动视频", "检测到互动视频，graph_version: " + interactionGraphVersion + ", cid: " + cid)

                    runOnUiThread {
                        questionShown = false
                        currentQuestion = null
                        interactionChoiceLayout?.visibility = View.GONE
                        interactionChoiceLayout?.removeAllViews()
                    }

                    var edgeId: Long = 0
                    if (initialEdgeId > 0) {
                        edgeId = initialEdgeId
                        initialEdgeId = 0
                    } else if (interactionData != null && currentEdgeId > 0) {
                        edgeId = currentEdgeId
                    }

                    interactionData = InteractionVideoApi.getEdgeInfo(aid, null, interactionGraphVersion, edgeId)
                    if (interactionData != null) {
                        currentEdgeId = interactionData!!.edgeId
                        Logu.d("互动视频", "成功加载互动视频数据，edge_id: " + currentEdgeId)
                        runOnUiThread { updateDebugButtonVisibility() }
                    }
                } else {
                    interactionData = null
                    currentEdgeId = 0
                    runOnUiThread {
                        questionShown = false
                        currentQuestion = null
                        updateDebugButtonVisibility()
                    }
                }
            } catch (e: Exception) {
                Logu.e("互动视频", "加载失败: " + e.message)
                e.printStackTrace()
                interactionData = null
                currentEdgeId = 0
                runOnUiThread {
                    questionShown = false
                    currentQuestion = null
                    updateDebugButtonVisibility()
                }
            }
        }
    }

    private fun updateDebugButtonVisibility() {
        val debugEnabled = SharedPreferencesUtil.getBoolean("player_interaction_debug", false)
        if (debugEnabled && interactionData != null && interactionData!!.hiddenVars != null && !interactionData!!.hiddenVars!!.isEmpty() && !isLiveMode && !isAudioOnlyMode) {
            btn_debug.visibility = layout_top.visibility
            // 刚由 GONE 变 VISIBLE 时还没量过高度，等这一帧布完再贴到左列上方
            if (btn_debug.visibility == View.VISIBLE) {
                btn_debug.post { alignDebugButtonAboveLeftControl() }
            }
        } else {
            btn_debug.visibility = View.GONE
        }
    }

    private fun checkEndInteractionQuestions() {
        if (interactionData == null || interactionData!!.edges == null ||
            interactionData!!.edges!!.questions == null || questionShown) return

        for (question in interactionData!!.edges!!.questions!!) {
            if (question.type == 0) {
                if (question.choices != null && question.choices!!.isNotEmpty()) {
                    for (choice in question.choices!!) {
                        if (choice.isHidden == 1) continue

                        if (choice.condition != null && choice.condition!!.isNotEmpty()) {
                            if (!evaluateCondition(choice.condition!!)) continue
                        }

                        handleChoiceSelection(choice)
                        break
                    }
                }
                continue
            }
            showInteractionQuestion(question)
        }
    }

    private fun showInteractionQuestion(question: InteractionVideoData.InteractionQuestion) {
        if (questionShown || question.choices == null || question.choices!!.isEmpty()) return

        runOnUiThread {
            questionShown = true
            currentQuestion = question

            if (question.pauseVideo == 1 && isPlaying) {
                ijkPlayer!!.pause()
                isPlaying = false
                btn_control.setImageResource(R.drawable.btn_player_play)
            }

            if (interactionChoiceLayout == null) createInteractionChoiceLayout()

            interactionChoiceLayout!!.removeAllViews()

            for (choice in question.choices!!) {
                if (choice.isHidden == 1) continue

                if (choice.condition != null && choice.condition!!.isNotEmpty()) {
                    if (!evaluateCondition(choice.condition!!)) continue
                }

                val choiceView = createChoiceView(choice)
                interactionChoiceLayout!!.addView(choiceView)
            }

            if (interactionChoiceLayout!!.childCount > 0) {
                interactionChoiceLayout!!.visibility = View.VISIBLE
            }
        }
    }

    private fun createChoiceView(choice: InteractionVideoData.InteractionChoice): TextView {
        val choiceView = LayoutInflater.from(this).inflate(R.layout.cell_interaction_choice, null) as TextView
        choiceView.text = choice.option
        // 玻璃质感：互动选项原是写死粉色按下态的 background_interaction_choice，换成玻璃选项（圆角沿用原件 12dp）
        if (GlassStyle.isEnabled()) {
            choiceView.background = GlassStyle.choiceBackground(this, false, 12f * resources.displayMetrics.density)
        }
        val fontSize = SharedPreferencesUtil.getFloat(
            SettingsKeys.PLAYER_INTERACTION_CHOICE_SIZE,
            SettingsKeys.PLAYER_INTERACTION_CHOICE_SIZE_DEFAULT
        )
        choiceView.textSize = fontSize
        choiceView.setOnClickListener { handleChoiceSelection(choice) }
        return choiceView
    }

    private fun createInteractionChoiceLayout() {
        val rootLayout = findViewById<RelativeLayout>(R.id.root_layout)
        interactionChoiceLayout = LinearLayout(this)
        interactionChoiceLayout!!.orientation = LinearLayout.VERTICAL
        interactionChoiceLayout!!.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL

        val params = RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT
        )
        params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
        params.setMargins(0, 0, 0, 100)

        interactionChoiceLayout!!.layoutParams = params
        interactionChoiceLayout!!.visibility = View.GONE
        rootLayout.addView(interactionChoiceLayout)
    }

    private fun evaluateCondition(condition: String): Boolean {
        if (interactionData == null || interactionData!!.hiddenVars == null || condition.isEmpty()) return true

        try {
            var result = condition
            for (v in interactionData!!.hiddenVars!!) {
                if (v.idV2 != null && v.idV2!!.isNotEmpty()) {
                    val pattern = "\\b" + Pattern.quote(v.idV2!!) + "\\b"
                    result = result.replace(pattern.toRegex(), v.value.toString())
                }
                if (v.id != null && v.id!!.isNotEmpty() && v.id != v.idV2) {
                    val pattern = "\\b" + Pattern.quote(v.id!!) + "\\b"
                    result = result.replace(pattern.toRegex(), v.value.toString())
                }
            }

            return evaluateExpression(result)
        } catch (e: Exception) {
            Logu.e("互动视频", "条件判断失败: " + e.message)
            return true
        }
    }

    private fun evaluateExpression(expr: String): Boolean {
        var stripped = expr.trim()
        try {
            stripped = expr.trim()
            if (stripped.contains(">=")) {
                val parts = stripped.split(">=")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left >= right
            } else if (stripped.contains("<=")) {
                val parts = stripped.split("<=")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left <= right
            } else if (stripped.contains(">")) {
                val parts = stripped.split(">")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left > right
            } else if (stripped.contains("<")) {
                val parts = stripped.split("<")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left < right
            } else if (stripped.contains("==")) {
                val parts = stripped.split("==")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left == right
            } else if (stripped.contains("!=")) {
                val parts = stripped.split("!=")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left != right
            }
        } catch (e: Exception) {
            Logu.e("互动视频", "表达式计算失败: " + stripped)
        }
        return true
    }

    private fun handleChoiceSelection(choice: InteractionVideoData.InteractionChoice) {
        hideInteractionChoices()

        if (choice.nativeAction != null && choice.nativeAction!!.isNotEmpty()) {
            executeNativeAction(choice.nativeAction!!)
        }

        CenterThreadPool.run {
            try {
                val targetEdgeId = choice.id
                val newData = InteractionVideoApi.getEdgeInfo(aid, null, interactionGraphVersion, targetEdgeId)

                if (newData == null) {
                    runOnUiThread { MsgUtil.showMsg(UiText.of("获取互动视频数据失败")) }
                    return@run
                }

                interactionData = newData
                currentEdgeId = newData.edgeId

                val targetCid = choice.cid
                if (targetCid > 0 && targetCid != cid) {
                    jumpToInteractionPage(targetCid, newData)
                } else {
                    resumePlaybackIfPaused()
                }
            } catch (e: Exception) {
                Logu.e("互动视频", "处理选择失败: " + e.message)
                runOnUiThread { MsgUtil.showMsg("处理选择失败: " + e.message) }
            }
        }
    }

    private fun hideInteractionChoices() {
        runOnUiThread {
            interactionChoiceLayout?.visibility = View.GONE
            questionShown = false
            currentQuestion = null
        }
    }

    private fun jumpToInteractionPage(targetCid: Long, newData: InteractionVideoData) {
        CenterThreadPool.run {
            try {
                val playerData = PlayerData()
                playerData.aid = aid
                playerData.cid = targetCid
                playerData.title = newData.title
                playerData.mid = mid
                playerData.uploaderMid = uploaderMid
                playerData.qn = getTargetQuality()

                if (pagenames != null && cids != null) {
                    playerData.pagenames = pagenames
                    playerData.cids = cids
                    val newPageIndex = cids!!.indexOf(targetCid)
                    if (newPageIndex >= 0) {
                        playerData.currentPageIndex = newPageIndex
                        currentPageIndex = newPageIndex
                    }
                }

                PlayerApi.getVideo(playerData, false)

                runOnUiThread {
                    if (destroyed) return@runOnUiThread

                    releaseAudioTrack()
                    audioTrackUrl = null
                    ijkPlayer?.stop()
                    ijkPlayer?.release()
                    releaseDanmaku()

                    resetDashState()
                    cid = targetCid
                    video_url = playerData.videoUrl
                    // 互动视频跳转换了 cid：候选表整批换新，"已试"记录作废
                    videoUrlCandidates = if (playerData.videoUrlCandidates != null) ArrayList(playerData.videoUrlCandidates) else ArrayList()
                    videoLineTried.clear()
                    playerData.videoUrl?.let { videoLineTried.add(it) }
                    danmaku_url = playerData.danmakuUrl
                    setPlayerTitle(newData.title)
                    videoTitle = newData.title
                    currentEdgeId = newData.edgeId

                    // 互动视频跳转换了 cid：不重取的话缩略图会一直用上一个分支的时间表
                    // （loadSeekThumbIfNeeded 内部按 cid 去重，同一集重复调用不会多发请求）
                    loadSeekThumbIfNeeded()

                    if (playerData.qnStrList != null && playerData.qnValueList != null) {
                        qnStrList = playerData.qnStrList
                        qnValueList = playerData.qnValueList
                        currentQuality = playerData.qn
                    }

                    loading_info.visibility = View.VISIBLE
                    anim_loading!!.start()
                    loading_text0.text = UiText.of("加载互动分P")
                    isPrepared = false
                    isPlaying = false
                    isBuffering = false
                    danmakuPausedForBackground = false
                    finishWatching = false
                    syncKeepScreenOn()
                    pauseOnlineTimer()
                    progress_history = 0
                    subtitles = null
                    subtitleLinks = null
                    subtitle_selected = -1
                    // 同上：换分P 后重新按默认值来，并作废还在路上的字幕请求
                    subtitleUserOff = false
                    subtitleLoadToken.incrementAndGet()
                    // 同上（#352）：换互动分P 时也把还开着的字幕选择框收起来
                    hideAllCards()
                    viewPoints = null
                    viewPointAdapter = null
                    btn_viewpoint.visibility = View.GONE

                    interactionData = newData
                    currentQuestion = null
                    questionShown = false
                    interactionChoiceLayout?.visibility = View.GONE
                    interactionChoiceLayout?.removeAllViews()

                    ijkPlayer = createIjkPlayerOrBail() ?: return@runOnUiThread
                    bindDanmakuView()

                    setDisplay()

                    layout_control.postDelayed({
                        CenterThreadPool.run {
                            if (destroyed) return@run

                            runOnUiThread {
                                loading_text0.text = UiText.of("装填弹幕中")
                                loading_text1.text = "(≧∇≦)"
                            }

                            loadDanmakuForCurrentSource()

                            if (!destroyed) {
                                maybeAutoSubtitle()
                            }

                            if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                                loadHighEnergyData()
                            }

                            if (!destroyed && isOnlineVideo && aid > 0 && cid > 0 && needViewPoints()) {
                                loadViewPoints()
                            }
                        }
                    }, 60)
                }
            } catch (e: Exception) {
                Logu.e("互动视频", "跳转失败: " + e.message)
                runOnUiThread { MsgUtil.showMsg("跳转失败: " + e.message) }
            }
        }
    }

    private fun resumePlaybackIfPaused() {
        runOnUiThread {
            if (currentQuestion != null && currentQuestion!!.pauseVideo == 1 && !isPlaying && !awaitingSpeakerConfirm) {
                ijkPlayer!!.start()
                isPlaying = true
                btn_control.setImageResource(R.drawable.btn_player_pause)
            }
        }
    }

    private fun getTargetQuality(): Int {
        // 默认清晰度按「当前网络」取：移动数据/Wi-Fi 可各配一档（NetworkPlaybackQuality）。
        // 26.11.08 起不再按设备档位封顶——那一层在主链路本来也不生效（见 startupDefaultQn）。
        val defaultQn = startupDefaultQn()
        if (qnValueList == null || qnValueList!!.isEmpty()) return if (currentQuality > 0) currentQuality else defaultQn

        for (qn in qnValueList!!) {
            if (qn == currentQuality) return currentQuality
        }

        return if (currentQuality > 0) currentQuality else defaultQn
    }

    private fun executeNativeAction(nativeAction: String) {
        if (interactionData == null || interactionData!!.hiddenVars == null || nativeAction.isEmpty()) return

        val actions = nativeAction.split(";")
        for (action in actions) {
            val trimmed = action.trim()
            if (trimmed.isEmpty()) continue

            try {
                if (trimmed.contains("=")) {
                    val parts = trimmed.split("=")
                    if (parts.size == 2) {
                        val varId = parts[0].trim()
                        val valueExpr = parts[1].trim()

                        val value = evaluateValueExpression(valueExpr)

                        for (v in interactionData!!.hiddenVars!!) {
                            if ((v.idV2 != null && v.idV2 == varId) ||
                                (v.id != null && v.id == varId)) {
                                v.value = value
                                break
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Logu.e("互动视频", "执行动作失败: " + trimmed)
            }
        }
    }

    private fun evaluateValueExpression(expr: String): Long {
        var stripped = expr.trim()
        try {
            stripped = expr.trim()
            if (stripped.contains("+")) {
                val parts = stripped.split("\\+".toRegex()).toTypedArray()
                var sum: Long = 0
                for (part in parts) sum += evaluateValueExpression(part.trim())
                return sum
            } else if (stripped.contains("-")) {
                val parts = stripped.split("-")
                var result = evaluateValueExpression(parts[0].trim())
                for (i in 1 until parts.size) result -= evaluateValueExpression(parts[i].trim())
                return result
            } else {
                if (interactionData != null && interactionData!!.hiddenVars != null) {
                    for (v in interactionData!!.hiddenVars!!) {
                        if ((v.idV2 != null && stripped == v.idV2) ||
                            (v.id != null && stripped == v.id)) {
                            return v.value
                        }
                    }
                }
                if (stripped.contains(".")) return stripped.toDouble().toLong()
                else return stripped.toLong()
            }
        } catch (e: Exception) {
            Logu.e("互动视频", "值表达式计算失败: " + stripped + ", 错误: " + e.message)
            return 0
        }
    }

    private fun showInteractionDebugDialog() {
        if (interactionData == null || interactionData!!.hiddenVars == null || interactionData!!.hiddenVars!!.isEmpty()) {
            MsgUtil.showMsg(UiText.of("当前没有互动视频变量"))
            return
        }

        InteractionDebugActivity.setInteractionData(interactionData!!)
        val intent = Intent(this, InteractionDebugActivity::class.java)
        startActivity(intent)
    }

    override fun onPrepared(mediaPlayer: IMediaPlayer) {
        if (!destroyed && mediaPlayer === ijkPlayer && mediaPlayer === pairPlayer) {
            val tracks = runCatching { mediaPlayer.trackInfo }.getOrNull()
            if (tracks == null || tracks.none { it.trackType == 1 } || tracks.none { it.trackType == 2 }) {
                returnToMuxed("DASH 缺轨，回退合流")
                return
            }
        }
        // 丢弃旧实例的迟到回调，不能让它重建外部音轨或启动新的当前播放器。
        if (destroyed || mediaPlayer !== ijkPlayer) return

        cancelLivePrepareWatchdog()
        // 反馈 #511：这一轮准备有结果了，准备超时看门狗撤掉
        cancelVodPrepareWatchdog()
        vodPreparePending = false
        liveUrlRefreshedInCycle = false
        isPrepared = true
        runOnUiThread {
            if (!destroyed && mediaPlayer === ijkPlayer) dismissPrepareTimeout()
        }
        video_all = ijkPlayer!!.duration.toInt()
        lastBatteryIntent?.let(::onBatteryChanged)

        // G03（26.11.13）：真实时长到这一刻才知道，立刻回填给弹幕窗口加载器。
        // downdanmuNew() 是在 prepare 之前跑的，那时 ijkPlayer.duration 还是 0，
        // 只能退回 3600s 的估计值；而总分段数 = ceil(时长/360)，估计值偏小会让
        // 1 小时以上视频的后半段永远落在窗口之外（表现为「后半段一条弹幕都没有」）。
        // 这里只管回填，已加载的分段不会重拉（见 DanmakuStreamLoader.updateDuration）。
        if (video_all > 0) danmakuStreamLoader?.updateDuration(video_all / 1000)

        // 反馈 #501：首次准备完成即将起播前，按开关与当前耳机/音量状态决定是否先弹窗确认
        val audioState = if (!speakerWarnChecked) AudioOutputDetector.inspect(this) else null
        val needSpeakerWarn = audioState != null && SpeakerWarnPolicy.shouldWarn(
            enabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SPEAKER_WARN, false),
            alreadyPrompted = speakerWarnChecked,
            headsetConnected = audioState.headsetConnected,
            systemVolume = audioState.systemVolume,
            effectiveGainPercent = volumeGainPercent,
            silentStart = silentStart
        )
        speakerWarnChecked = true
        // 弹窗还挂着（用户没选）时又走了一遍 prepare（直播回前台重连、后台自动切纯音频等）：
        // 不能因为「已经提醒过」就放行起播，否则弹窗期间照样出声。
        val holdStart = needSpeakerWarn || awaitingSpeakerConfirm
        awaitingSpeakerConfirm = holdStart

        // 起播即申请音频焦点（幂等：切清晰度/重试会重建播放器再走一次本回调）；待外放确认时暂不申请。
        if (!holdStart) requestAudioFocusForPlayback()

        // 静音起播只说一次：否则用户只会以为播放器坏了。
        showSilentStartHintIfNeeded()

        changeVideoSize()

        // 起播弹幕：走 DanmakuManager 并带上当前播放位置。
        // 不能裸调 `mDanmakuView.start()`——DFM 的 START 会把时间轴锚到 0，
        // 续播/直播已经跑了一段时再 start 会让弹幕跳回开头闪一下。
        // 直播不绑媒体时钟，从头开始是正确的。待外放确认时延后到用户点播放再起。
        if (!holdStart && (isLiveMode || hasDanmaku)) danmakuManager?.start(video_now.toLong())
        // 26.11.06 起「弹幕按钮显不显示」由布局决定，这里只负责图标与点击
        // 数量保护抑制了自动加载时，按钮默认是「关」；点它 = 手动强制加载（见 onClick）。
        val danmakuSuppressed = danmakuLoadPolicy?.isSuppressed() == true
        // 「播放默认值 → 弹幕」：开/关直接决定；沿用上次读 pref_switch_danmaku
        // （沿用既有键，默认开 —— 与改造前完全一致）。
        isDanmakuVisible = if (danmakuSuppressed) false else PlayerDefaults.resolveTriState(
            SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DEFAULT_DANMAKU, SettingsKeys.PLAYER_DEFAULT_MODE_LAST),
            SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, true)
        )
        // 直接把视图与图标设成解析结果。旧写法是"先设成反值、再 performClick() 翻一次"，
        // 那种取反技巧叠加三种默认模式后很容易对不上（开/关会互相打架），改成直白设置。
        if (mDanmakuView != null) {
            if (isDanmakuVisible) mDanmakuView!!.show() else mDanmakuView!!.hide()
        }
        btn_danmaku.setImageResource(if (isDanmakuVisible) R.mipmap.danmakuon else R.mipmap.danmakuoff)
        btn_danmaku.setOnClickListener {
            if (mDanmakuView == null) return@setOnClickListener
            // 被数量保护跳过时，这次点击的语义是「强制加载」，而不是「显示一份从未加载的弹幕」
            if (danmakuLoadPolicy?.isSuppressed() == true) {
                forceLoadDanmaku()
                return@setOnClickListener
            }
            if (isDanmakuVisible) mDanmakuView!!.hide()
            else mDanmakuView!!.show()
            btn_danmaku.setImageResource(if (isDanmakuVisible) R.mipmap.danmakuoff else R.mipmap.danmakuon)
            isDanmakuVisible = !isDanmakuVisible
            // 「播放默认值 → 弹幕 = 沿用上次」的记录位
            SharedPreferencesUtil.putBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, isDanmakuVisible)
        }
        btn_danmaku.visibility = View.VISIBLE

        if (!isLiveMode) {
            if (loop_enabled) btn_loop.setImageResource(R.mipmap.loopon)
            else btn_loop.setImageResource(R.mipmap.loopoff)
            btn_loop.setOnClickListener {
                btn_loop.setImageResource(if (loop_enabled) R.mipmap.loopoff else R.mipmap.loopon)
                loop_enabled = !loop_enabled
                // 「播放默认值 → 循环播放 = 沿用上次」的记录位（列表场景记在列表那份，反馈 #417）
                rememberSceneLastUsed(SettingsKeys.PLAYER_LAST_LOOP, SettingsKeys.PLAYER_LAST_LOOP_LIST, loop_enabled)
            }
            btn_loop.visibility = View.VISIBLE

            // 「播放默认值 → 倍速」：首播套用默认值；之后（切清晰度/切听视频/重试/加载期间调整后）
            // 沿用本次会话里选定的真值（含自定义倍速），别掉回 1x。
            if (!speedDefaultApplied) {
                speedDefaultApplied = true
                applyDefaultSpeed()
            } else {
                applySpeed(currentSpeed)
            }

            if (isLocalAudioFile) {
                btn_audio_only.visibility = View.GONE
            } else {
                updateAudioOnlyButton()
                btn_audio_only.setOnClickListener { toggleAudioOnlyMode() }
                btn_audio_only.visibility = View.VISIBLE
            }

            // 有分页才显示「选集 / 自动下一P」（规则与切换分P 层时共用 refreshPageNavButtons）
            refreshPageNavButtons()

            if (isOnlineVideo) {
                btn_quality.visibility = View.VISIBLE
                btn_quality.setOnClickListener { showQualitySelectorCard() }
            } else {
                btn_quality.visibility = View.GONE
            }

            // QQ#9：非直播才有「跳到指定时间」；直播在下面的 else 分支统一隐藏
            jump_time_btn.visibility = View.VISIBLE
            // G02：±N 秒同理——直播没有可跳的时间轴
            seek_back_btn.visibility = View.VISIBLE
            seek_forward_btn.visibility = View.VISIBLE
        } else {
            btn_loop.visibility = View.GONE
            btn_audio_only.visibility = View.GONE
            btn_page_selector.visibility = View.GONE
            btn_auto_next.visibility = View.GONE
            btn_quality.visibility = View.GONE
            jump_time_btn.visibility = View.GONE
            seek_back_btn.visibility = View.GONE
            seek_forward_btn.visibility = View.GONE
        }
        // 连播按钮：有队列时显示当前模式（顺序/倒序/随机/单曲），没有队列但有 UP 主时显示「连播」，
        // 点一下懒加载 UP 主投稿当队列。显隐与文案都在 updateQueueModeButton 里统一算。
        setupQueueButton()

        seekbar_progress.max = video_all
        progress_str = StringUtil.toTime(video_all / 1000)
        // 总时长就绪后（或标注晚到）重画一次标记与括号
        refreshSegmentMarks()
        refreshProgressText()

        if (isAudioOnlyMode) updateAudioOnlyUI()

        if (!isLiveMode) {
            // ⓪ 用户点了某个时间点（AI 总结章节 / 评论区时间戳）：它就是最终位置，
            //    压过下面两种历史进度，也不受"从上次位置播放"开关影响。取用后立刻清零。
            val explicitSeek = pendingExplicitSeekMs
            pendingExplicitSeekMs = 0L
            val internalResume = pendingInternalResumeMs
            pendingInternalResumeMs = -1L
            val resumeTarget = when {
                explicitSeek > 0 -> explicitSeek
                // ① 本次会话内部重建（听视频切换 / 后台自动转纯音频 / 出错重试）必须无缝接回原位
                internalResume >= 0 -> internalResume
                // ② 系统重建本页：必须回到原位，且不受"从上次位置播放"开关影响
                restoredFromSaveState -> progress_history
                // ③ 首次进入且开关开启：按历史进度续播
                SharedPreferencesUtil.getBoolean("player_from_last", true) -> progress_history
                else -> 0L
            }
            // 起播时把弹幕时钟锚到视频位置（0 也要锚）。
            // DFM 的时钟是以 prepare 时刻为基准自走的（DrawHandler.PREPARE 里 mTimeBase = uptimeMillis），
            // 起播前那段缓冲时间里它会一直跑在视频前面；而我们的容差校正只改 timer、不改 mTimeBase，
            // 于是 syncTimer 里的 gapTime 又把它拽回去，"跑快→拽回"反复发生 —— 真机实测 2 秒内校正 84 次、
            // 瞬时偏差最大 1803ms，肉眼就是弹幕一抖一抖。seekTo 会同时重设 mTimeBase（DrawHandler SEEK_POS）。
            //
            // 同时要更新 video_now（markSeekTarget）：它现在是媒体时钟的时间源（bindMediaClock），
            // 不更新的话弹幕会先按旧位置推进一段再被吸附回来，肉眼就是起播闪一下。
            markSeekTarget(resumeTarget)
            // 显式定位不做「>5 秒才算」的过滤：评论区里 0:02 这种短时间戳也是用户明确指的
            if (resumeTarget > 5 || explicitSeek > 0) {
                ijkPlayer!!.seekTo(resumeTarget)
                Logu.d("进度跳转", resumeTarget.toString())
                // 只有"按历史进度续播"才提示；恢复现场 / 内部模式切换不该再提示一次
                if (explicitSeek <= 0 && internalResume < 0 && !restoredFromSaveState) {
                    runOnUiThread { MsgUtil.showMsg(UiText.of("已从上次的位置播放")) }
                }
            }
            if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(resumeTarget)
        }

        hideBufferingOverlay(resumeDanmaku = false)

        isBuffering = false
        isPlaying = !holdStart
        syncKeepScreenOn()

        btn_control.setImageResource(if (isPlaying) R.drawable.btn_player_pause else R.drawable.btn_player_play)

        text_speed.visibility = if (!isLiveMode && !isAudioOnlyMode) View.VISIBLE else View.GONE

        btn_debug.setOnClickListener { showInteractionDebugDialog() }
        updateDebugButtonVisibility()

        progressChange()
        onlineChange()

        // 上报「正在放的本地目录」：缓存页的后台重封装要避开它（替换/删除正在读的文件会出事）。
        // 在线播放 / 直播时 localMediaDir 为 null，等于「没有要避让的目录」。
        CacheAudioRepair.setPlayingDir(localMediaDir)
        // 判断实际轨道，含内嵌音轨时禁止再启动第二路音频；重复 prepared 也不会遗留旧实例。
        initAudioTrack(mediaPlayer)
        // 新建的 IjkMediaPlayer/外部音轨默认增益都是 1.0，必须把用户记忆的「无极调音」重新打上去，
        // 否则换清晰度、切 P、出错重试之后音量会跳回满格。
        applyVolumeGain()
        // 每次 prepare（含切清晰度/切 P/重试）留一份音频现场：反馈 #182 靠这一行才看得出
        // 起播那一刻增益、系统音量档位与输出设备是什么。
        audioDiagLog("prepared")

        if (isPlaying) {
            ijkPlayer!!.start()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
            updateMediaSessionMetadata()
            updateMediaSessionPlaybackState()
        }

        btn_control.setOnClickListener { controlVideo() }
        btn_subtitle.setOnClickListener { CenterThreadPool.run { downSubtitle(true) } }

        if (::btn_video_info.isInitialized) {
            if (isOnlineVideo && !isLiveMode && aid > 0) {
                btn_video_info.visibility = View.VISIBLE
                btn_video_info.setOnClickListener {
                    val intent = Intent(this, VideoInfoActivity::class.java)
                    intent.putExtra("aid", aid)
                    startActivity(intent)
                }
            } else {
                btn_video_info.visibility = View.GONE
            }
        }

        if (needSpeakerWarn && audioState != null && !destroyed && !isFinishing) {
            showSpeakerWarnDialog(audioState)
        }
    }

    override fun finish() {
        // 锁定期间拦下一切 finish：手表右滑返回是在窗口层直接 finish 的（不走 onBackPressed），
        // 只有在这里兜一道，才能真正做到「必须解锁才能离开播放页」。
        // 不丢请求：先记住，解锁时再补执行（见 onLockButtonClick）。
        if (interceptLockedExit()) {
            pendingFinish = true
            return
        }
        if (isPlaying) playerPause()
        // 退出前把最后进度报一次。返回 true 说明请求确实发出去了，就用 progressReported 标记告诉
        // 调用页（JumpToPlayerActivity）别再报一遍——否则同一进度会被写两次
        val progressReported = reportProgressNow(true, UiText.of("退出前"))
        // 本地视频没有服务端历史：在这里落一次盘，等价于在线视频的"退出前上报"
        saveLocalProgressNow("退出前")
        savePlaySessionNow("退出前")
        if (ijkPlayer != null) {
            val result = Intent()
            // 反馈 #117（P0）：这里原来读 ijkPlayer!!.currentPosition，是取原生锁的 JNI 调用，
            // seek/缓冲/解码异常时可能长时间不返回——主线程卡在这儿就是「点了返回没反应、最后 ANR」。
            // 与 reportProgressNow 同一口径：用 progressChange 每 250ms 刷新的 video_now，
            // 差半秒对回传进度无影响，且**完全不碰 ijk**，退出链零等待。
            result.putExtra("progress", video_now)
            // 回传最终观看的 cid：播放器内可以切分P，上一页若沿用"进入时"的旧 cid，
            // 就会拿新P的进度去覆盖旧P的历史记录，把正确的续播位置冲掉
            result.putExtra("cid", cid)
            if (progressReported) result.putExtra("progressReported", true)
            result.putExtra("isPlaying", isPlaying)
            result.putExtra("isDanmakuEnabled", !isDanmakuVisible)
            result.putExtra("quality", currentQuality)
            Logu.d("进度回传", video_now.toString())
            setResult(RESULT_OK, result)
        } else setResult(RESULT_CANCELED)
        super.finish()
    }

    /**
     * 判断直链是否属于 B 站自己的域。
     *
     * <p>现在只用来决定**能不能带 B 站 Cookie**（见 [PlayerRequestPolicy]）：Cookie 是登录态，
     * 第三方片源绝不能收到 SESSDATA。Referer 不按这个方法判——B 站 playurl 会在高峰把直链调度到
     * mcdn/PCDN 节点（`*.edge.mountaintoys.cn` 等），那些 host 不在这里，但同样需要 B 站 Referer。
     *
     * <p>复用已审计的 [NetWorkUtil.isBilibiliHost]（P2-5：必须有点边界，`evilbilibili.com`
     * 不能算 B 站域）。解析不出 host 时按第三方处理（fail-closed）。
     */
    private fun isBilibiliHost(url: String): Boolean {
        val host = try {
            java.net.URI(url).host.orEmpty()
        } catch (e: Throwable) {
            ""
        }
        return host.isNotEmpty() && NetWorkUtil.isBilibiliHost(host)
    }

}
