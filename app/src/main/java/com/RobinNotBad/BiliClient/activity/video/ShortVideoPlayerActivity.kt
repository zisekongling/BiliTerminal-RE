package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.ui.crown.CrownTurn
import com.RobinNotBad.BiliClient.ui.crown.CrownMotion
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.fragment.app.Fragment
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.model.ShortVideoItem
import com.RobinNotBad.BiliClient.ui.widget.SwipePageLayout
import com.RobinNotBad.BiliClient.util.AudioOutputDetector
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import com.RobinNotBad.BiliClient.player.MediaVolumeRestorer
import com.RobinNotBad.BiliClient.player.PlayerDefaults
import com.RobinNotBad.BiliClient.player.SilentPlayPolicy
import com.RobinNotBad.BiliClient.player.SpeakerWarnPolicy

class ShortVideoPlayerActivity : InstanceActivity() {

    /**
     * 本页要自己处理横滑与「短视频页右滑退出」，必须关掉系统窗口层的右滑返回：
     * 那只手势在窗口层直接 finish()，不走 onBackPressed，应用根本收不到。
     */
    override val forceNoSwipeTheme: Boolean
        get() = true

    /**
     * 外壳横向 pager：第 0 页短视频流，第 1~3 页详情/评论/相关推荐（与手机版一致）。
     *
     * 用经典 `ViewPager` 而不是 `ViewPager2`：横向翻页交给它原生处理，滚动走
     * `scrollTo`，不经过「自定义手势 → fakeDrag → RecyclerView」这条链路。
     * 26.10.24 真机上 `ViewPager2 + fakeDrag` 的跟手/吸附始终有一顿一顿的残留，
     * 且 fakeDrag 状态不配对时会直接崩溃，故整体换回与普通视频详情页同款的
     * `ViewPager + ViewPagerFragmentAdapter` 方案（右滑退出由第 0 页根布局单独判）。
     */
    private lateinit var pager: ViewPager
    private lateinit var shellAdapter: ShortVideoShellAdapter
    private var shellMoving = false

    // 只属于这次短视频会话；不能写入应用或普通播放器的方向偏好。
    private var requestedLandscape: Boolean? = null
    private var softwareOrientation = false
    private var softwareTurnApplied = false
    private var orientationFallback: Runnable? = null
    private lateinit var viewport: View
    private val systemLandscape get() =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    internal fun nextOrientationLabel(): Int = if (nextLandscape())
        R.string.short_video_play_landscape else R.string.short_video_play_portrait

    private fun nextLandscape(): Boolean = ShortVideoScreenPolicy.nextLandscape(
        requestedLandscape, viewport.width, viewport.height, systemLandscape
    )

    internal fun togglePlaybackOrientation() = requestPlaybackOrientation(nextLandscape())

    private fun requestPlaybackOrientation(landscape: Boolean) {
        cancelOrientationFallback()
        requestedLandscape = landscape
        softwareOrientation = SharedPreferencesUtil.getBoolean(SettingsKeys.DEV_PLAYER_ROTATE_SOFTWARE, false)
        if (!softwareOrientation) {
            try {
                requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                scheduleOrientationFallback(landscape)
            } catch (e: IllegalStateException) {
                // Android 8 的部分手表窗口拒绝系统转向：仍能转整个播放器，而不是只转视频纹理。
                softwareOrientation = true
                Logu.w("ShortVideo", "窗口不能请求方向，使用软件旋屏：${e.message}")
            }
        }
        syncPagerOrientation()
    }

    /**
     * Android 9+ 的多窗口等场景会静默忽略方向请求，既不旋转也不抛异常。
     * 给系统一次转场时间，到时仍未转成请求的方向就退回软件旋屏，避免按钮看似失效。
     */
    private fun scheduleOrientationFallback(landscape: Boolean) {
        val check = Runnable {
            orientationFallback = null
            if (requestedLandscape != landscape) return@Runnable
            if (!ShortVideoScreenPolicy.needsSoftwareFallback(requestedLandscape, softwareOrientation, systemLandscape)) return@Runnable
            softwareOrientation = true
            Logu.w("ShortVideo", "系统未应用方向请求，改用软件旋屏")
            syncPagerOrientation()
        }
        orientationFallback = check
        viewport.postDelayed(check, ORIENTATION_FALLBACK_DELAY_MS)
    }

    private fun cancelOrientationFallback() {
        orientationFallback?.let { viewport.removeCallbacks(it) }
        orientationFallback = null
    }

    private fun syncPagerOrientation() {
        val turn = ShortVideoScreenPolicy.turnViewport(
            requestedLandscape, softwareOrientation, viewport.width, viewport.height, systemLandscape
        )
        if (!turn && !softwareTurnApplied) return // 默认不插手系统布局或触摸坐标
        softwareTurnApplied = turn
        val params = pager.layoutParams
        val width = if (turn) viewport.height else ViewGroup.LayoutParams.MATCH_PARENT
        val height = if (turn) viewport.width else ViewGroup.LayoutParams.MATCH_PARENT
        if (params.width != width || params.height != height) {
            params.width = width
            params.height = height
            pager.layoutParams = params
        }
        // 旋整棵 ViewPager 树；控件、字幕和触摸坐标随同调整，视频纹理的独立旋转仍然可用。
        pager.pivotX = 0f
        pager.pivotY = 0f
        pager.rotation = if (turn) 90f else 0f
        pager.translationX = if (turn) viewport.width.toFloat() else 0f
    }

    var screenWidth = 0
    var screenHeight = 0
    internal var isBottomControlVisible = true

    /**
     * 本次进页面后，是否已经证实「系统媒体音量这条路写了不生效」（见 PageHolder.changeSystemVolume）。
     *
     * 少数手表 ROM 上 `setStreamVolume` 会被静默吞掉：不抛异常、读回来还是旧值，
     * 于是提示里的百分比一直在变、声音却纹丝不动（反馈 #326 的一种可能成因）。
     * 读回校验一旦发现写不进去就把它置为 true，本页剩下的分页也一律改走 App 内增益——
     * 这是设备/ROM 的脾气，不该随翻页而变，否则同一页里两个视频的提示口径会打架。
     */
    @Volatile
    internal var systemVolumeBlocked: Boolean = false

    /**
     * 本页当前是否在前台（start 之后、stop 之前）。
     *
     * 保亮屏判据之一：只有前台才允许挂 [WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON]。
     * 少了这道闸，后台里任意一次 `isPlaying = true`（例如 prepare 完成时页面其实已经不可见）
     * 都会把标志加回已经 stop 的窗口，屏幕上长期「亮着」却没有任何画面。
     */
    private var isForeground = false

    /**
     * 弹幕开关（反馈 #55，原先每个 PageHolder 写死 true，设置里的「播放默认值 → 弹幕」不生效）。
     *
     * 放在 Activity 而不是 PageHolder：刷到下一条时用户刚关掉的弹幕要保持关闭，
     * 每条各存一份就会「关了这条、下一条又开了」。开播值与长视频同一套三态 + 上次记录。
     */
    internal var isDanmakuVisible = PlayerDefaults.resolveTriState(
        SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DEFAULT_DANMAKU, SettingsKeys.PLAYER_DEFAULT_MODE_LAST),
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, true)
    )

    /**
     * 「弹幕过多已跳过自动加载」的提示，本次进页面只弹一次（与长视频同一口径）。
     *
     * 放在 Activity 而不是 PageHolder：短视频是一条接一条地刷，每条都弹一次会变成噪音。
     * 被抑制的那一条仍然会把本页的弹幕视图与按钮同步成「关」，只有提示本身走这里。
     */
    internal var danmakuGuardHintShown = false

    /**
     * 短视频安全区与普通播放器控件都随通用圆屏适配。
     *
     * 本页顶栏在 ViewPager item 里，`BaseActivity.setRound()` 找不到 `R.id.pageName` 会整体跳过，
     * 所以圆屏留白要由 [PageHolder.applyRoundInsets] 自己加。
     * 圆表上没手动开过圆屏适配时也默认启用（反馈 #688）；显式设过则以设置为准。
     */
    internal val roundAdapted: Boolean
        get() = RoundScreenCompat.isRoundModeEnabled(this)

    /** 圆屏适配的基准边距，与 `PlayerActivity.initUI()` 同口径（屏宽 3%）。 */
    internal val roundPadding: Int
        get() = (screenWidth * 0.03f).toInt()

    /**
     * 内容区尺寸（已扣掉 BaseActivity 给 decorView 根布局加的「界面边距 / 圆屏留白」）。
     *
     * 优先取实测的逻辑分页区域（包括软件横屏），首帧测量前退回宿主可用区。
     */
    internal val contentWidth: Int
        get() = if (::pager.isInitialized && pager.width > 0) pager.width
            else window_width.takeIf { it > 0 } ?: screenWidth

    internal val contentHeight: Int
        get() = if (::pager.isInitialized && pager.height > 0) pager.height
            else window_height.takeIf { it > 0 } ?: screenHeight

    /** 右侧详情三页当前对应的 aid；变化时调用 [onFeedAnchorChanged] 重绑。 */
    private var detailAnchorAid = 0L

    /** 当前条出帧后延迟预热详情页与评论区的调度器。 */
    private val detailWarmHandler = Handler(Looper.getMainLooper())
    private var detailWarmTask: Runnable? = null
    private var detailWarmAid = 0L

    /** 未连耳机外放提醒（反馈 #501）：本次进短视频流只查一次，滑到下一条不重复弹。 */
    internal var speakerWarnChecked = false
    internal var speakerWarnPending = false
    internal var sessionMutedByWarn = false
    private var speakerWarnMutedSystemVolume = -1
    /** 只当「可关闭的句柄」用：弹窗本身一律由 [TerminalDialog.actionList] 造，这里存基类即可。 */
    private var speakerWarnDialog: android.app.Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_short_video_player)

        // 外壳根布局在 XML 里铺了纯黑（替视频流页压住窗口底色）。开了全局「背景图 / 弥散光晕」时
        // 这两样都画在窗口(DecorView)这一层（见 ColorScheme.applyWindowTheme），这层黑会把它们整块
        // 盖住——右滑进去的详情页因此只剩纯色、看不到贴图。有窗口背景时退回透明；没开时保持原样。
        // 短视频流第 0 页自己有黑底（fragment_short_video_feed），观感不受影响。
        if (ColorScheme.hasWindowBackdrop()) {
            findViewById<View>(R.id.short_video_root).background = null
        }

        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels

        viewport = findViewById(R.id.short_video_root)
        pager = findViewById(R.id.pager)
        viewport.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) syncPagerOrientation()
        }
        if (savedInstanceState?.containsKey(STATE_PLAYBACK_LANDSCAPE) == true) {
            requestPlaybackOrientation(savedInstanceState.getBoolean(STATE_PLAYBACK_LANDSCAPE))
        }
        shellAdapter = ShortVideoShellAdapter(
            this,
            // 复用「视频详情页相关推荐」的既有开关：关掉的人，短视频第 4 页也不出现
            relatedEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.RELATED_ENABLE, true)
        )
        pager.adapter = shellAdapter
        // 详情/评论/相关推荐三页常驻：滑过去是纯横向动画，不用等它们现建
        pager.offscreenPageLimit = shellAdapter.count
        pager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
            override fun onPageScrollStateChanged(state: Int) {
                shellMoving = state != ViewPager.SCROLL_STATE_IDLE
            }

            override fun onPageSelected(position: Int) {
                if (position == 0) {
                    // 从详情页滑回短视频时，当前条可能已经变了（例如播完自动接下一条）
                    onFeedAnchorChanged()
                    // 横滑去详情页时暂停了信息流播放，滑回第 0 页（含中途取消）恢复
                    shellAdapter.activeFeedFragment?.resumeAfterShellSwipe()
                } else {
                    // 滑去详情页时信息流整页还在屏幕上，视频继续解码会让两页同时出帧，
                    // 真机上明显加重横滑负担；先暂停，滑回来再恢复。
                    shellAdapter.activeFeedFragment?.pauseForShellSwipe()
                    shellAdapter.onDetailPageSelected(position)
                }
            }
        })

        // 教程改由 BaseActivity 按 Tutorials 注册表集中触发
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        refreshWindowBoundsAndUserPadding()
        if (::pager.isInitialized) syncPagerOrientation()
        if (::shellAdapter.isInitialized) shellAdapter.activeFeedFragment?.onHostScreenSizeChanged()
        syncKeepScreenOn()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        requestedLandscape?.let { outState.putBoolean(STATE_PLAYBACK_LANDSCAPE, it) }
    }

    private companion object {
        const val STATE_PLAYBACK_LANDSCAPE = "short_video_playback_landscape"
        const val ORIENTATION_FALLBACK_DELAY_MS = 500L

        /** 出帧后再等这么久才预热详情/评论，避开起播争抢带宽。 */
        const val DETAIL_WARM_DELAY_MS = 600L
    }

    override fun onStart() {
        super.onStart()
        isForeground = true
        // 回到前台重算一次：后台期间可能已经暂停过，别把上一次的亮屏状态带回来
        syncKeepScreenOn()
    }

    override fun onResume() {
        super.onResume()
        // Fragment 的 onResume（→ resumeCurrent）在 super.onResume() 里已经跑完，
        // 此时「回前台自动续播」已经把 isPlaying 置真；onStart 里那次算早一步，
        // 单靠它会出现「回到前台画面已经在播、亮屏标志却没加回来」的窗口。
        syncKeepScreenOn()
        // 设置页里改完「纹理线性过滤」返回本页立即生效：把当前页的画面变换重放一次
        if (::shellAdapter.isInitialized) shellAdapter.activeFeedFragment?.refreshTextureFilter()
    }

    override fun onStop() {
        // 进后台一律交还亮屏权：Fragment 的 onPause 走 pauseCurrent() 也会清，
        // 但那条路依赖「活跃页引用还在」，这里再加一道兜底，避免窗口不可见却挂着标志。
        isForeground = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }

    override fun onBackPressed() {
        if (closeCurrentNewPanel()) return
        // 在右侧详情/评论/相关推荐页时，返回先回到短视频首页，而不是直接退出本页
        if (::pager.isInitialized && pager.currentItem > 0) {
            pager.setCurrentItem(0, true)
            return
        }
        super.onBackPressed()
    }

    /** 外壳当前页号（0 = 信息流，1~3 = 详情/评论/相关推荐）；页面还没建好时按 0。 */
    internal fun currentShellPage(): Int = if (::pager.isInitialized) pager.currentItem else 0

    /** 可选输入模块只应操作最上层的面板。 */
    @androidx.annotation.Keep
    fun currentInputOverlay(): View? {
        if (!::pager.isInitialized || currentShellPage() != 0) return null
        return (pager.adapter as? ShortVideoShellAdapter)?.activeFeedFragment?.activeNewUi()?.inputOverlay
    }

    /** 新版面板优先消费返回键；老版不挂控制器，行为完全不变。 */
    internal fun closeCurrentNewPanel(): Boolean {
        if (currentShellPage() != 0) return false
        return (pager.adapter as? ShortVideoShellAdapter)?.activeFeedFragment?.closeCurrentPanel() == true
    }

    /** 新版表冠换条：仅信息流页生效，复用竖向 pager 的既有翻页链路；边界返回 false。 */
    internal fun switchCurrentVideo(offset: Int): Boolean {
        if (!::pager.isInitialized || currentShellPage() != 0) return false
        return (pager.adapter as? ShortVideoShellAdapter)?.activeFeedFragment?.switchVideo(offset) == true
    }

    /** 「只看 TA」进入：仅信息流页 + 新版 UI（老布局在 Fragment 里被 activeNewUi 闸住）。 */
    internal fun enterAuthorMode(startItem: ShortVideoItem?) {
        if (!::pager.isInitialized || currentShellPage() != 0) return
        (pager.adapter as? ShortVideoShellAdapter)?.activeFeedFragment?.enterAuthorMode(startItem)
    }

    /** 「只看 TA」退出：回推荐流记住位置的下一条。 */
    internal fun exitAuthorMode() {
        if (!::pager.isInitialized || currentShellPage() != 0) return
        (pager.adapter as? ShortVideoShellAdapter)?.activeFeedFragment?.exitAuthorMode()
    }

    /** 当前是否「只看 TA」；新版 UI 据此把 UP 行渲染成 chip。 */
    internal fun isAuthorModeActive(): Boolean {
        if (!::pager.isInitialized) return false
        return (pager.adapter as? ShortVideoShellAdapter)?.activeFeedFragment?.isAuthorMode() == true
    }

    override fun onCrown(turn: CrownTurn): Boolean {
        if (!::pager.isInitialized || !::shellAdapter.isInitialized || shellMoving) return turn.block()
        val page = currentShellPage()
        if (page != 0) {
            val content = shellAdapter.pageView(page) ?: return turn.block()
            val tier = when (page) {
                1 -> com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage.DETAIL
                2 -> com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage.COMMENT
                else -> com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage.GENERAL
            }
            return turn.scroll(content, tier, confined = true)
        }
        if (shellAdapter.activeFeedFragment?.readyForCrown != true) return turn.block()
        return when (val overlay = currentInputOverlay()) {
            null -> turn.step(pager, CrownMotion.Action.PAGE,
                SharedPreferencesUtil.getBoolean(SettingsKeys.CROWN_SHORT_VIDEO, true), ::switchCurrentVideo)
            is android.widget.ScrollView -> turn.scroll(overlay, confined = true)
            else -> turn.block()
        }
    }

    /**
     * 短视频首页根布局判出「右滑越过阈值」后的回调（系统右滑返回已在本页关闭，
     * 由 [SwipePageLayout] 自己跟手预览并触发退出）。
     */
    internal fun handleSwipe(direction: Int) {
        if (isFinishing) return
        // 只有第 0 页会触发；右滑即退出本页
        if (direction > 0) finish()
    }

    /**
     * 短视频页换了当前条：把右侧详情/评论/相关推荐热更新到新视频。
     *
     * 注意不能去 `notifyItemRangeChanged`：那会让 ViewPager2 把已经显示出来的页面
     * 移除再重建，真机上出现过整页空白（详见 [ShortVideoShellAdapter] 注释）。
     */
    internal fun onFeedAnchorChanged() {
        if (!::pager.isInitialized) return
        val item = currentShortVideo()
        val aid = item?.aid ?: 0L
        if (aid == detailAnchorAid) return
        detailAnchorAid = aid
        cancelDetailWarm()
        shellAdapter.refreshDetailPages(aid, item?.bvid)
    }

    /**
     * 当前条首帧已出：稍等片刻再预热它的详情页与评论区，避开起播最吃带宽的那一下。
     * 同一条只预热一次；滑走换条或退出页面会取消未执行的预热；弱网/离线不预热。
     */
    internal fun warmCurrentDetailAndReply() {
        val item = currentShortVideo() ?: return
        val aid = item.aid
        if (aid <= 0 || aid == detailWarmAid) return
        cancelDetailWarm()
        val task = Runnable {
            detailWarmTask = null
            if (isFinishing || isDestroyed || currentShortVideo()?.aid != aid) return@Runnable
            if (WeakNetworkMonitor.isWeakOrOffline(this)) return@Runnable
            detailWarmAid = aid
            ShortVideoDetailWarm.warm(aid, item.bvid)
        }
        detailWarmTask = task
        detailWarmHandler.postDelayed(task, DETAIL_WARM_DELAY_MS)
    }

    private fun cancelDetailWarm() {
        detailWarmTask?.let { detailWarmHandler.removeCallbacks(it) }
        detailWarmTask = null
    }

    /** 当前这条短视频；右侧详情页据此渲染。 */
    fun currentShortVideo(): ShortVideoItem? {
        if (!::pager.isInitialized) return null
        val item = shellAdapter.activeFeedFragment?.currentShortVideo
        return item
    }

    /** 播放完成的回调转交（播放逻辑在短视频页里；外壳只做转发）。 */
    internal fun onVideoCompleted(position: Int) {
        shellAdapter.activeFeedFragment?.handleVideoCompleted(position)
    }

    /**
     * 重算「保持亮屏」。
     *
     * 短视频页原先**没有任何 keep-screen-on**（长视频页靠 `activity_player.xml` 的
     * `android:keepScreenOn="true"`），看短视频到点就熄屏。
     *
     * 走**窗口标志**而不是某个 View 的 `keepScreenOn`：View 级标志挂在
     * RecyclerView 的 item 上并不可靠（26.10.22 实测：暂停后窗口 `fl` 里仍留着
     * `KEEP_SCREEN_ON`）。判据取「当前活跃那一页是否真的在播」，所以暂停、滑走、
     * 进后台都会清掉，不会出现「停在暂停画面上也一直亮」。
     *
     * 每次播放状态变化都**整体重算**而不是增量开关：增量写法在
     * `releasePlayer()` 这类「本来就没在播」的路径上会漏掉，残留一次就是永久亮屏。
     *
     * **必须再叠一道前台判据**：判据链要穿过 `shellAdapter → activeFeedFragment →
     * PageHolder` 四层，任何一层为空都会算成「没在播」；反过来，页面不可见时
     * prepare 完成也会把 `isPlaying` 置真（Fragment 的 onPause 只暂停当前条目，
     * 不保证晚到的 prepare 回调不会重新起播），那时若无条件 `addFlags`，
     * 就会给一个已经 stop 的窗口挂上永久亮屏。
     */
    internal fun syncKeepScreenOn() {
        if (isFinishing || isDestroyed) return
        if (!::shellAdapter.isInitialized) return
        val keep = isForeground && shellAdapter.activeFeedFragment?.isCurrentPlaying() == true
        if (keep) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    internal fun isSystemMutedByWarn(): Boolean = speakerWarnMutedSystemVolume >= 0

    internal fun activateSessionMuteByWarn() {
        sessionMutedByWarn = true
        val mode = SilentPlayPolicy.normalizeMode(
            SharedPreferencesUtil.getString(SettingsKeys.PLAYER_MUTE_MODE, SilentPlayPolicy.DEFAULT_MODE)
        )
        if (mode == SilentPlayPolicy.MODE_SYSTEM) {
            val manager = try {
                getSystemService(AUDIO_SERVICE) as? AudioManager
            } catch (_: Throwable) {
                null
            }
            if (manager != null) {
                try {
                    val saved = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                    speakerWarnMutedSystemVolume = saved
                    MediaVolumeRestorer.remember(saved)
                    Logu.d("静音播放", "短视频外放提醒置零系统音量，原值 $saved")
                    return
                } catch (t: Throwable) {
                    Logu.e("静音播放", "短视频置零系统音量失败，退回软件增益：${t.message}")
                    speakerWarnMutedSystemVolume = -1
                }
            }
        }
        speakerWarnMutedSystemVolume = -1
    }

    internal fun clearSessionMuteByWarn(dropOnFailure: Boolean = true) {
        sessionMutedByWarn = false
        val target = speakerWarnMutedSystemVolume
        if (target < 0) return
        speakerWarnMutedSystemVolume = -1
        val restored = try {
            val manager = getSystemService(AUDIO_SERVICE) as? AudioManager
            manager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            manager != null
        } catch (t: Throwable) {
            Logu.e("静音播放", "短视频还原系统音量失败：${t.message}")
            false
        }
        if (restored) {
            MediaVolumeRestorer.clear()
            Logu.d("静音播放", "短视频还原系统音量到 $target")
        } else if (dropOnFailure) {
            MediaVolumeRestorer.clear()
        }
    }

    internal fun interceptSpeakerWarnIfNeeded(effectiveGainPercent: Int, onProceed: () -> Unit): Boolean {
        if (speakerWarnChecked) return false
        val audioState = AudioOutputDetector.inspect(this)
        val shouldWarn = SpeakerWarnPolicy.shouldWarn(
            enabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SPEAKER_WARN, false),
            alreadyPrompted = false,
            headsetConnected = audioState.headsetConnected,
            systemVolume = audioState.systemVolume,
            effectiveGainPercent = effectiveGainPercent,
            silentStart = sessionMutedByWarn
        )
        speakerWarnChecked = true
        if (!shouldWarn) return false
        if (isFinishing || isDestroyed) return false

        speakerWarnPending = true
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
            speakerWarnPending = false
            speakerWarnDialog = null
            if (isFinishing || isDestroyed) return@actionList
            when (SpeakerWarnPolicy.choiceAt(index)) {
                SpeakerWarnPolicy.Choice.MUTE_PLAY -> {
                    activateSessionMuteByWarn()
                    MsgUtil.showMsg(getString(R.string.msg_speaker_warn_muted_short))
                    onProceed()
                }
                SpeakerWarnPolicy.Choice.CONTINUE -> onProceed()
                SpeakerWarnPolicy.Choice.CANCEL -> finish()
            }
        }
        dialog.setOnCancelListener {
            if (!picked) {
                speakerWarnPending = false
                speakerWarnDialog = null
                if (!isFinishing && !isDestroyed) finish()
            }
        }
        speakerWarnDialog = dialog
        dialog.show()
        return true
    }

    override fun onDestroy() {
        cancelOrientationFallback()
        cancelDetailWarm()
        runCatching { speakerWarnDialog?.dismiss() }
        speakerWarnDialog = null
        speakerWarnPending = false
        clearSessionMuteByWarn(dropOnFailure = false)
        super.onDestroy()
    }
}
