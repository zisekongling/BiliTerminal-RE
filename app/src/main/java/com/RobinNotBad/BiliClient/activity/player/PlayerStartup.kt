package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import android.content.Context
import android.content.Context.AUDIO_SERVICE
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.drawable.AnimationDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.EXTRA_PLAY_QUEUE_TOKEN
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.EXTRA_THIRD_PARTY_DANMAKU
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.EXTRA_THIRD_PARTY_PENDING
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.STATE_POSITION
import com.RobinNotBad.BiliClient.activity.video.MultiPageResumePolicy
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.DanmakuLoadPolicy
import com.RobinNotBad.BiliClient.player.PlaySessionStore
import com.RobinNotBad.BiliClient.player.PlayerDefaults
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.CachePathResolver
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RightSwipeBack
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import com.RobinNotBad.BiliClient.util.live.LiveStreamSelector
import java.io.File

internal fun PlayerActivity.getExtras(): Boolean {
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
    isOnlineVideo = waitingThirdPartySource || video_url!!.contains("http") ||
        video_url == com.RobinNotBad.BiliClient.player.DashRoutingPolicy.DASH_ONLY_SOURCE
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
        if (!externalReadOnly) {
            val dir = localMediaDir
            val ownRoot = FileUtil.getVideoDownloadPath().absolutePath
            if (dir != null && !CachePathResolver.isUnderRoot(ownRoot, dir.absolutePath)) {
                prefetchExternalCacheRoots()
            }
        }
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
    }
    val legacyQuality = intent.getIntExtra("currentQuality", 0)
    val requested = intent.getIntExtra("requestedQuality", legacyQuality).takeIf { it > 0 } ?: startupDefaultQn()
    vodRouting.quality = VodRouteQuality(requested, intent.getIntExtra("muxedQuality", legacyQuality))
    currentQuality = vodRouting.quality.muxedDisplay

    isShortVideoMode = intent.getBooleanExtra("isShortVideoMode", false)

    // 连播队列：优先取"上一层带进来的 token"（进程重建/会话恢复），其次取会话哨兵落盘的那份。
    // 这里只记录待恢复的 token，真正的恢复要等 pagenames/cids 就绪后（restoreQueueTokenIfMatches），
    // 且 token 里必须能找到当前视频，否则宁可丢弃——避免把上一个视频的队列带进新视频。
    queueSession.pendingToken = intent.getStringExtra(EXTRA_PLAY_QUEUE_TOKEN)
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
private fun PlayerActivity.sceneLastUsed(globalKey: String, listKey: String): Boolean {
    val globalLastUsed = SharedPreferencesUtil.getBoolean(globalKey, false)
    if (!isListScene) return globalLastUsed
    val listLastUsed =
        if (SharedPreferencesUtil.contains(listKey)) SharedPreferencesUtil.getBoolean(listKey, false) else null
    return PlayerDefaults.resolveSceneLastUsed(globalLastUsed, listLastUsed)
}

/** 写「上次值」：列表场景写列表那份，其余写全局那份，两套互不影响。 */
internal fun PlayerActivity.rememberSceneLastUsed(globalKey: String, listKey: String, value: Boolean) {
    SharedPreferencesUtil.putBoolean(PlayerDefaults.lastUsedKey(isListScene, globalKey, listKey), value)
}

/**
 * 读「模式」：列表场景看合集专属那两项（反馈 #417），没设过或选了「跟随单视频」就回落全局模式；
 * 其余场景只用全局模式。
 */
private fun PlayerActivity.sceneMode(globalMode: String, listKey: String): String {
    if (!isListScene) return globalMode
    return PlayerDefaults.resolveSceneMode(globalMode, SharedPreferencesUtil.getString(listKey, ""))
}

internal fun PlayerActivity.onCreateImpl(savedInstanceState: Bundle?, callSuper: () -> Unit) {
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
    swipeSeekEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SWIPE_SEEK, true)
    // 只关窗口手势，不改变返回键本身的既有策略。
    val noSwipe = RightSwipeBack.isBlocked() || swipeSeekEnabled || !backKeyExitEnabled()
    setTheme(ColorScheme.themeResId(theme, noSwipe = noSwipe))
    // 界面风格（Material 3 / 经典）：播放器恒暗色（ColorMode 的 forceDark 取上下文），故 light 固定
    // false，与「颜色模式」无关；覆盖层换的是播放器皮肤属性与卡片/按钮样式，见 UiStyle。
    UiStyle.applyTo(this, light = false)
    callSuper()

    // 账号状态（登录 / 大会员）后台刷新一次：清晰度面板的锁态读 AccountStateStore.cached()，
    // 而缓存此前只有清晰度设置页会刷新，大会员没进过那页就会被误锁 1080P60 / 4K。
    // 面板仍然读缓存、不等网络；这里只是让缓存有机会在用户点开面板前更新（整个生命周期只调一次）。
    CenterThreadPool.run { AccountStateStore.refreshMedia() }
    CenterThreadPool.run { OptionalFeatures.refreshOptionalDashConfig() }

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
    if (com.RobinNotBad.BiliClient.BuildConfig.DEBUG) {
        board = PlayerPerformanceBoard(this).also { it.install() }
    }
    // 沉浸式全屏（26.11.14）：播放页不是 BaseActivity，得在这一页单独接一次。
    // 只压掉状态栏是不够的——手表底部的三键导航栏原来单独占一条黑边，隐藏后画面才铺到屏幕底边。
    // 开关关着时内部会把系统栏放回来，与改造前一致；控制栏单点击唤出 / 长按倍速 / 拖动进度条
    // 都走各自的触摸事件，不受系统栏显隐影响。
    ImmersiveMode.apply(this)
    // 按独立的播放器边距收缩内容容器，并据此重算画面可用尺寸。
    refreshScreenMetrics(swapIfSoftwareLandscape = true)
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
    val startupOwner = createIjkPlayerOrBail() ?: return
    ijkPlayer = startupOwner

    batteryUi.initManager()
    batteryUi.refreshDisplay()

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
    listenVideoDanmakuWork.setSuspended(isAudioOnlyMode)
    danmakuStreamLoader?.suspendForAudioOnly(isAudioOnlyMode)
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
                    if (!destroyed && !isFinishing && ijkPlayer === startupOwner) setDisplay()
                }
                return@run
            }

            runOnUiThread {
                loading_text0.text = UiText.of("装填弹幕中")
                loading_text1.text = "(≧∇≦)"
            }
            loadDanmakuForCurrentSource()

            // 26.11.21（反馈 #262）：第三方直链（在线但没有 aid/cid）同样点不出字幕，按钮按需隐藏
            runOnUiThread { refreshSubtitleButton() }

            if (!destroyed) subtitleController.applyDefault()

            if (!destroyed && isOnlineVideo && aid > 0 && cid > 0) {
                loadHighEnergyData()
            }

            if (!destroyed && isOnlineVideo && aid > 0 && cid > 0 && needViewPoints()) {
                loadViewPoints()
            } else if (!destroyed && !isOnlineVideo && !isLiveMode) {
                loadLocalSegments()
            }

            if (!destroyed && aid > 0 && cid > 0 && (isOnlineVideo || OptionalFeatures.isOfflineInteraction(this))) {
                loadInteractionVideo()
            }

            // 待解析的备用片源没有地址，先让私有侧去解析，解析好再 setDisplay；
            // 其余情况照旧直接进播放准备
            runOnUiThread {
                if (destroyed || isFinishing) return@runOnUiThread
                // 首次装填期间可点「听视频」切源；旧任务不能再次准备已经接手播放的新实例。
                if (waitingThirdPartySource) {
                    if (ijkPlayer === startupOwner) beginPendingThirdPartyResolve()
                } else {
                    if (ijkPlayer === startupOwner) setDisplay()
                    if (thirdPartyDanmaku) attachThirdPartyDanmaku()
                }
            }
        }
    }, 60)
}
