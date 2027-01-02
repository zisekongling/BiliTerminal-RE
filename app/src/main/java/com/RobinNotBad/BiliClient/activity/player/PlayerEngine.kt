package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.adapter.QualitySelectorAdapter
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.event.SnackEvent
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.AudioFocusPolicy
import com.RobinNotBad.BiliClient.player.BangumiProgressStore
import com.RobinNotBad.BiliClient.player.DanmakuManager
import com.RobinNotBad.BiliClient.player.DanmakuStreamLoader
import com.RobinNotBad.BiliClient.player.MuxedRoute
import com.RobinNotBad.BiliClient.player.muxedPlaybackMirrors
import com.RobinNotBad.BiliClient.player.muxedRoute
import com.RobinNotBad.BiliClient.player.canRelayLiveFlv
import com.RobinNotBad.BiliClient.player.secureVodOrigin
import com.RobinNotBad.BiliClient.player.DashAudioFollower
import com.RobinNotBad.BiliClient.player.DashCodecSelector
import com.RobinNotBad.BiliClient.player.DashPlaybackProxy
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRequest
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy
import com.RobinNotBad.BiliClient.player.IjkNativeLibs
import com.RobinNotBad.BiliClient.player.MultiPageProgressStore
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.PlaybackVolumeMode
import com.RobinNotBad.BiliClient.player.PlayerVolumePolicy
import com.RobinNotBad.BiliClient.player.PlayerBufferPolicy
import com.RobinNotBad.BiliClient.player.PlayerDefaults
import com.RobinNotBad.BiliClient.player.PlayerRequestPolicy
import com.RobinNotBad.BiliClient.player.PlayerSurfaceRebindPolicy
import com.RobinNotBad.BiliClient.player.QualityAccessPolicy
import com.RobinNotBad.BiliClient.player.SpeakerWarnPolicy
import com.RobinNotBad.BiliClient.player.SurfaceTarget
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.AudioOutputDetector
import com.RobinNotBad.BiliClient.util.CacheAudioRepair
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.LocalVideoProgress
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.UiText
import java.io.IOException
import java.util.Timer
import org.greenrobot.eventbus.EventBus
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer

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
internal fun PlayerActivity.createIjkPlayerOrBail(): IjkMediaPlayer? {
    listenVideoPreparation.clear()
    firstFrameSeen = false
    firstFrameStartPosition = null
    videoFreezeDetector.onPlayerReplaced()
    if (!IjkNativeLibs.ensureLoaded(this)) {
        bailOnNativeFailure()
        return null
    }
    return try {
        IjkMediaPlayer().also { playerGeneration++ }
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
private fun PlayerActivity.bailOnNativeFailure() {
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
private fun PlayerActivity.buildFallbackPlayerData(): PlayerData {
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

internal fun PlayerActivity.setDisplay() {
    // 首播可从后台装填任务进入；和模式切换、实例交接串行，不能边写 native 选项边释放实例。
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
        val owner = ijkPlayer ?: return
        runOnUiThread {
            if (!destroyed && !isFinishing && ijkPlayer === owner) setDisplay()
        }
        return
    }
    if (destroyed || isFinishing) return
    val owner = ijkPlayer ?: return
    listenVideoPreparation.configured(owner, isAudioOnlyMode)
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
        // 旧解码器可能还在解绑同一 Surface，抢先 configure 会让硬解退回软解。
        val player = ijkPlayer ?: return
        surfaceHandoff.await {
            if (!destroyed && !isFinishing && player === ijkPlayer) surfaceBinder?.await()
        }
    }
}

/** 把 IjkMediaPlayer 挂到当前 surface 上（SurfaceView 与 TextureView 两种模式）。 */
internal fun PlayerActivity.attachSurface(target: SurfaceTarget) {
    val player = ijkPlayer ?: return
    // 记录「这块 Surface 挂给了哪个播放器代际」：真实掉面票据只在代际匹配时才允许消费（反馈 #751）。
    surfaceBinder?.noteAttached(playerGeneration)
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
internal fun PlayerActivity.detachSurface() {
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
internal fun PlayerActivity.beginPendingThirdPartyResolve() {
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
internal fun PlayerActivity.showResolveHintImpl(text: CharSequence?) {
    updateResolveHint(text)
}

private fun PlayerActivity.updateResolveHint(text: CharSequence?) {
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
internal fun PlayerActivity.headersFor(url: String): HashMap<String, String> {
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

private fun PlayerActivity.setDashSource(mp: IjkMediaPlayer, route: DashRoute) {
    val pair = route.tracks
    val windowTarget = if (route.compat && !isAudioOnlyMode) initialPositionMs() else null
    vodRouting.demandHandoff?.openedWindowAt(windowTarget)
    val resume = if (windowTarget != null && vodRouting.demandHandoffPending && pair.durationMs > 0)
        windowTarget.coerceIn(0L, pair.durationMs - 1L) else windowTarget ?: 0L
    val proxy = DashPlaybackProxy(
        pair.videos, pair.audios, pair.durationMs,
        SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""), route.preload,
        resumeMs = resume, cacheDir = cacheDir
    )
    vodRouting.proxy = proxy
    vodRouting.owner = mp
    currentQuality = pair.servedQn
    if (isAudioOnlyMode) {
        mp.setDataSource(proxy.audioUrl())
        return
    }
    val hardware = hardwareDecodeEnabled()
    val options = DashRoutingPolicy.decoderOptions(
        pair.servedQn, pair.videoCodecId, hardware, is32Bit = DashPlaybackProxy.needsCompat()
    )
    if (options != null) {
        mp.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", options.frameDrop)
        mp.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-sync", options.mediaCodecSync)
        mp.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-hevc", if (hardware) 1L else 0L)
        if (hardware) DashCodecSelector.install(mp, pair.width, pair.height)
        Logu.i("播放", "DASH>qn=${pair.servedQn} codec=${pair.videoCodecId} 硬解请求=$hardware " +
            "framedrop=${options.frameDrop} mediacodec-sync=${options.mediaCodecSync}")
    }
    if (!isPgcPlayback()) mp.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "video-preroll-frames", 4L)
    if (options?.followVideo == true) {
        vodRouting.audioFollower = DashAudioFollower()
        // 仅 ARMv7 内核实现了 AVC 送解前筛帧。通用包按进程加载的库目录判断。
        @Suppress("DEPRECATION")
        val armV7 = applicationInfo.nativeLibraryDir?.endsWith("/arm") == true ||
            android.os.Build.CPU_ABI == "armeabi-v7a"
        if (armV7) mp.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "rebili-avc-pace", 1L)
    }
    mp.setDataSource(proxy.url(route.compat))
    Logu.w("播放", "DASH>回环代理 ${pair.label} 兼容=${route.compat} 时长=${pair.durationMs}ms " +
        "候选 V${pair.videos.size} A${pair.audios.size}")
}

private fun PlayerActivity.setOnlineSource(mp: IjkMediaPlayer, url: String) {
    val route = vodRouting.route?.takeIf {
        nativeVod() && it.original == url && it.source == vodRequest(it.source.qn)
    }
    if (route != null) {
        try {
            setDashSource(mp, route)
            return
        } catch (e: Exception) {
            if (!canUseMuxedSource(url) || mustUseDash()) throw e
            Logu.w("播放", "DASH>代理失败 ${e.javaClass.simpleName}")
            vodRouting.detach()
            streamInfo = getString(R.string.player_dash_proxy_failed)
            mp.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "video-preroll-frames", 0L)
            currentQuality = vodRouting.quality.muxedDisplay
        }
    }
    vodRouting.route = null
    if (url == DashRoutingPolicy.DASH_ONLY_SOURCE) throw IOException("没有完整合流")
    setMuxedOrDirectSource(mp, url)
}

private fun PlayerActivity.setMuxedOrDirectSource(mp: IjkMediaPlayer, url: String) {
    if (nativeVod() && !isAudioOnlyMode && !canUseMuxedSource(url)) throw IOException("合流不可用")
    // 反馈 #893/#904：直播不走 nativeVod，旧版 IJK HTTPS 直连因此绕开应用层 TLS。
    // 官方 FLV 通过独立的实时转发模式，不复用点播 Range/长度逻辑；HLS 暂保留原直连。
    if (isLiveMode && canRelayLiveFlv(url)) {
        try {
            val proxy = DashPlaybackProxy(listOf(url), emptyList(), 0,
                SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""), liveFlv = true)
            vodRouting.proxy = proxy
            mp.setDataSource(proxy.url())
            Logu.i("播放", "直播 FLV>回环代理")
            return
        } catch (e: Exception) {
            vodRouting.proxy?.close()
            vodRouting.proxy = null
            Logu.w("播放", "直播 FLV>回环启动失败：${e.javaClass.simpleName}，使用原直连")
        }
    }
    val route = muxedRoute(nativeVod(), isAudioOnlyMode, vodRouting.bypassRelayFor == url)
    if (route != MuxedRoute.DIRECT) {
        try {
            val origin = if (route == MuxedRoute.RELAY_ONLY) secureVodOrigin(url) else url
            val sources = if (route == MuxedRoute.RELAY_WITH_FALLBACK)
                muxedPlaybackMirrors(origin, videoUrlCandidates) else listOf(origin)
            val proxy = DashPlaybackProxy(sources, emptyList(), 0,
                SharedPreferencesUtil.getString(SharedPreferencesUtil.cookies, ""), muxed = true, cacheDir = cacheDir)
            vodRouting.proxy = proxy
            mp.setDataSource(proxy.url())
            return
        } catch (e: Exception) {
            vodRouting.proxy?.close()
            vodRouting.proxy = null
            // 听视频仍由应用请求上游，失败交给既有重试，不能退回不兼容的原生取流。
            if (route == MuxedRoute.RELAY_ONLY) throw e
            vodRouting.bypassRelayFor = url
            Logu.w("播放", "合流回环不可用：${e.javaClass.simpleName}，使用直连")
        }
    }
    mp.setDataSource(url, headersFor(url))
}

/** 代理生成清单与播放器就绪时使用相同的定位优先级。 */
internal fun PlayerActivity.initialPositionMs(): Long = when {
    pendingExplicitSeekMs > 0 -> pendingExplicitSeekMs
    pendingInternalResumeMs >= 0 -> pendingInternalResumeMs
    restoredFromSaveState -> progress_history
    !SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_FROM_LAST, true) -> 0L
    pendingLocalPageResumeMs > 0L -> LocalVideoProgress.resumeTargetMs(pendingLocalPageResumeMs, video_all.toLong())
    else -> progress_history
}

internal fun PlayerActivity.MPPrepare(nowurl: String) {
    if (vodRouting.pendingMuxedStart != null && vodRouting.pendingMuxedStart === vodRouting.proxy) return
    // 新建加载前中止上一次暂停重绘与残留缓冲计数，避免超时回调或进度判定误伤新实例
    videoFreezeDetector.onPrepare(com.RobinNotBad.BiliClient.player.VideoFreezeDetector.Content(
        aid, cid, epid, currentPageIndex, localMediaDir?.path))
    cancelPausedSurfaceRepaint(restoreVolume = false)
    cancelLivePrepareWatchdog()
    cancelVodResumeWatchdog()
    isBuffering = false
    bufferingAdvanceTicks = 0
    // 重载期间不能让上一轮的外部音频继续出声；onPrepared 会按新媒体轨道重新选择。
    releaseAudioTrack()
    vodRouting.detach()
    ijkPlayer!!.setOnPreparedListener(this)
    // #39 部分流在 prepared 后才给出真实宽高。沿用同一套旋转、圆屏与缩放布局。
    ijkPlayer!!.setOnVideoSizeChangedListener { owner, width, height, _, _ ->
        if (!destroyed && !isFinishing && owner === ijkPlayer && !isAudioOnlyMode && !isLocalAudioFile &&
            PlayerScreenMetricsPolicy.shouldResizeOnVideoSize(
                isPrepared, width, height, srcVideoWidth, srcVideoHeight
            )
        ) changeVideoSize()
    }
    // 任何一次新的载入（切P / 切清晰度 / 出错重试）都要清掉上一次的错误态，
    // 否则重试后 controlVideo() 仍会认为处于错误态而再次走重新载入分支。
    playerError = false

    if (isLiveMode) {
        runOnUiThread { loading_text0.text = UiText.of("载入直播中") }
        danmuSocketConnect()
    } else
        runOnUiThread { loading_text0.text = UiText.of("载入视频中") }
    try {
        val mp = ijkPlayer ?: return
        if (isOnlineVideo) setOnlineSource(mp, nowurl) else mp.setDataSource(nowurl)
    } catch (e: Exception) {
        Logu.w("播放", "设置媒体来源失败：${e.javaClass.simpleName}")
        handlePlayerError(android.media.MediaPlayer.MEDIA_ERROR_UNKNOWN, android.media.MediaPlayer.MEDIA_ERROR_IO)
        return // 没有有效 data source 的实例不能再调用 prepareAsync。
    }

    ijkPlayer!!.setOnCompletionListener { completedPlayer ->
        if (destroyed || completedPlayer !== ijkPlayer) return@setOnCompletionListener
        if (pausedSurfaceRepainting) {
            finishPausedSurfaceRepaint(pausedSurfaceRepaintGeneration, pausePlayer = true)
            return@setOnCompletionListener
        }
        // 真实字节缺口在末尾不足一秒、未知时长时同样不是自然完播。拖动中让用户落点先决定。
        if (handleDashDemandGap(play = !isSeeking && if (isPrepared) isPlaying else !vodRouting.pauseOnPrepared))
            return@setOnCompletionListener
        // 旧内核在兼容清单刚打开或定位后会提前报完播。只按播放器自己的位置判断：
        // 待落地 seek 目标会被正常进度采样清掉，不能拿来当完播回退的前提。
        if (completedPlayer === vodRouting.owner && vodRouting.route != null && !isFinishing) {
            val completedPosition = (completedPlayer.currentPosition + dashStartMs)
                .coerceAtLeast(0L)
            if (DashRoutingPolicy.endedPrematurely(completedPosition, video_all)) {
                video_now = completedPosition.coerceAtMost(video_all.toLong().coerceAtLeast(0L)).toInt()
                Logu.w(
                    "播放",
                    "DASH>提前报完播 position=${completedPosition}ms 总时长=${video_all}ms " +
                        "兼容=${vodRouting.route?.compat}，回退重试"
                )
                retryDashOrReturnToMuxed("DASH 定位失败，回退合流")
                return@setOnCompletionListener
            }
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
                if (restartDashWindow(0L, play = true)) return@setOnCompletionListener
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
                    switchToPage(step.index, autoAdvance = true)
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
            if (restartDashWindow(0L, play = true)) return@setOnCompletionListener
            ijkPlayer!!.seekTo(0)
            if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(0L)
            ijkPlayer!!.start()
            syncKeepScreenOn()
            ensureProgressLoopRunning()
        } else if (auto_next_enabled && hasMultiplePages() && currentPageIndex < pagenames!!.size - 1) {
            switchToPage(currentPageIndex + 1, autoAdvance = true)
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
        if (handleDashDemandGap(play = !isSeeking && if (isPrepared) isPlaying else !vodRouting.pauseOnPrepared))
            return@setOnErrorListener true
        OptionalFeatures.interactionMediaEvent(this, failedPlayer, 2)
        // 返回 false 会被 IjkMediaPlayer 改判成 onCompletion（IjkMediaPlayer.java:1013-1017），
        // 用户看到的是"这集看完了"并自动跳下一 P，而实际是解码/加载失败。
        // 必须返回 true 阻断该改判；错误态与后续处置都在 handlePlayerError 里。
        if (vodRouting.owner === failedPlayer && vodRouting.route != null && !isFinishing) {
            Logu.w("播放", "DASH>播放失败 what=$what extra=$extra 轨道=${vodRouting.route?.tracks?.label} 兼容=${vodRouting.route?.compat}")
            retryDashOrReturnToMuxed("DASH $what/$extra 回退合流", what, extra)
        } else if (!isAudioOnlyMode && vodRouting.proxy?.muxed == true && video_url == nowurl && vodRouting.bypassRelayFor != nowurl && !isFinishing) {
            // Non-seekable origin or another proxy failure: try the same real MP4 directly once.
            val allowDirect = vodRouting.proxy?.canFallbackMuxedDirect == true
            if (tryExactDashAfterMuxedFailure(nowurl, allowDirect, what, extra)) return@setOnErrorListener true
            if (!allowDirect) {
                // 回环拒绝了此源的重定向；交给已有恢复流程，不能改走权限更宽的 native 重试。
                Logu.w("ijk-proxy", "MP4 secure relay failure: native direct blocked")
                handlePlayerError(what, extra)
                return@setOnErrorListener true
            }
            vodRouting.bypassRelayFor = nowurl
            playUrlOnUi(nowurl, null, "合流直连", resolved = true)
        } else handlePlayerError(what, extra)
        true
    }

    ijkPlayer!!.setOnBufferingUpdateListener { player, percent ->
        if (destroyed || player !== ijkPlayer) return@setOnBufferingUpdateListener
        val start = dashStartMs
        val buffered = start + (video_all - start).coerceAtLeast(0L) * percent.coerceIn(0, 100) / 100
        seekbar_progress.secondaryProgress = buffered.toInt()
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
    val preparingPlayer = ijkPlayer ?: return
    val proxy = vodRouting.proxy
    if (dashVod() && proxy?.muxed == true) {
        vodRouting.pendingMuxedStart = proxy
        val account = vodRequest()
        val token = vodRouting.prepareToken
        val navigation = vodRouting.navigationToken
        CenterThreadPool.run {
            val result = proxy.prepareMuxedStartup()
            runOnUiThread {
                // Identity-based ownership: detach()/reset() closes the in-flight call. A
                // late probe result must never touch the next player or change its quality.
                if (destroyed || isFinishing || ijkPlayer !== preparingPlayer || video_url != nowurl ||
                    vodRouting.proxy !== proxy || vodRouting.pendingMuxedStart !== proxy ||
                    token != vodRouting.prepareToken || navigation != vodRouting.navigationToken) return@runOnUiThread
                vodRouting.pendingMuxedStart = null
                if (account != vodRequest() || !sameVodAccount(account)) {
                    vodRouting.detach()
                    handlePlayerError(1, -13, allowAutoRecovery = false)
                    return@runOnUiThread
                }
                when (result) {
                    DashPlaybackProxy.MuxedStartupResult.READY -> {
                        Logu.i("ijk-proxy", "MP4 startup probe: ready before IJK")
                        startNativePrepare(preparingPlayer)
                    }
                    DashPlaybackProxy.MuxedStartupResult.CANCELLED -> Unit
                    DashPlaybackProxy.MuxedStartupResult.REJECTED,
                    DashPlaybackProxy.MuxedStartupResult.TLS_FAILED,
                    DashPlaybackProxy.MuxedStartupResult.UNAVAILABLE -> {
                        val allowed = result.allowsDirectFallback
                        // Report the real preflight source refusal or IO failure. TLS must
                        // never be retried by giving the same unverified URL to native.
                        val extra = if (result == DashPlaybackProxy.MuxedStartupResult.REJECTED) -13
                            else android.media.MediaPlayer.MEDIA_ERROR_IO
                        Logu.w("ijk-proxy", when (result) {
                            DashPlaybackProxy.MuxedStartupResult.REJECTED ->
                                "MP4 startup probe: redirect rejected before IJK"
                            DashPlaybackProxy.MuxedStartupResult.TLS_FAILED ->
                                "MP4 startup probe: TLS failed before IJK"
                            else -> "MP4 startup probe: unavailable before IJK"
                        })
                        proxy.close()
                        if (tryExactDashAfterMuxedFailure(nowurl, allowed, 1, extra,
                                sourceRejectedBeforePrepare = !allowed)) return@runOnUiThread
                        if (allowed && canUseMuxedSource(nowurl)) {
                            vodRouting.bypassRelayFor = nowurl
                            playUrlOnUi(nowurl, null, "合流直连", resolved = true)
                        } else handlePlayerError(1, extra, afterSameQualityFailed = true,
                            sourceRejectedBeforePrepare = !allowed)
                    }
                }
            }
        }
        return
    }
    startNativePrepare(preparingPlayer)
}

private fun PlayerActivity.startNativePrepare(preparingPlayer: IjkMediaPlayer) {
    if (destroyed || isFinishing || ijkPlayer !== preparingPlayer) return
    OptionalFeatures.interactionMediaEvent(this, preparingPlayer, 0)
    if (!com.RobinNotBad.BiliClient.player.submitNativePrepare(
            submit = { preparingPlayer.prepareAsync() },
            allocationFailed = {
                // Retire this exact player before release/callbacks. No automatic codec or CDN
                // recovery: creating another native instance under allocation pressure can loop.
                if (ijkPlayer === preparingPlayer) {
                    ijkPlayer = null
                    vodRouting.detach()
                    isPrepared = false
                    cancelVodPrepareWatchdog()
                    cancelLivePrepareWatchdog()
                    cancelVodResumeWatchdog()
                    loading_info.visibility = View.GONE
                    anim_loading?.stop()
                    try {
                        releaseIjkPlayerAsync(preparingPlayer)
                    } catch (_: OutOfMemoryError) {
                        // Even creating the existing release thread can fail under pressure.
                        try { preparingPlayer.release() } catch (_: Exception) {}
                    }
                    handlePlayerError(0, 0, nativeResourceFailure = true)
                }
            }
        )) return
    if (isLiveMode) {
        armLivePrepareWatchdog()
    } else {
        // 真正开始 prepare 后重新计时。
        armVodPrepareWatchdog()
    }
    Logu.v("开始准备")
}

internal fun PlayerActivity.controlVideoImpl() {
    // 上一次播放器报错后，用户按播放键的真实意图是"再试一次"，而不是"从暂停处继续"。
    // 不加这个分支的话，playerError 状态下只会对一个已经停住的播放器调 resume，界面毫无反应。
    if (playerError) {
        // 用户主动点的重试：预算是新的，否则点一下播放键就立刻又弹引导
        autoRetryUsed = 0
        autoQualityFallbackUsed = 0
        retryGuideShown = false
        videoFreezeDetector.onNewSource()
        retryAfterPlayerError()
        autohideReset()
        return
    }
    if (isPlaying) {
        playerPause()
    } else if (isLiveMode) {
        reconnectLiveAfterBackground("手动恢复直播")
    } else {
        playerResume(fromUser = true)
    }
    autohideReset()
}

/** 显示「正在缓冲」浮层并记录缓冲起点位置（供假缓冲兜底清理）。 */
private fun PlayerActivity.showBufferingOverlay() {
    board?.interrupt()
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
internal fun PlayerActivity.hideBufferingOverlay(resumeDanmaku: Boolean) {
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
internal fun PlayerActivity.repaintPausedSurfaceFrame(player: IjkMediaPlayer, reason: String = "Surface重建") {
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
        if (!usesDashWindow) player.seekTo(targetPos)
        player.start()
    } catch (e: Exception) {
        Logu.e("surface", "暂停态重挂出帧启动失败：${e.message}")
        finishPausedSurfaceRepaint(gen, pausePlayer = false, reason = "启动异常")
        return
    }
    schedulePausedRepaintFallback(gen, PlayerSurfaceRebindPolicy.PAUSED_REPAINT_HARD_TIMEOUT_MS)
}

private fun PlayerActivity.schedulePausedRepaintFallback(gen: Int, delayMs: Long) {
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

internal fun PlayerActivity.finishPausedSurfaceRepaint(gen: Int, pausePlayer: Boolean, reason: String = "完成") {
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

internal fun PlayerActivity.cancelPausedSurfaceRepaint(restoreVolume: Boolean) {
    pausedSurfaceRepaintTimeout?.let { mainHandler?.removeCallbacks(it) }
    pausedSurfaceRepaintTimeout = null
    if (!pausedSurfaceRepainting) return
    pausedSurfaceRepaintGeneration++
    pausedSurfaceRepainting = false
    pausedSurfaceRepaintStartMs = 0L
    if (restoreVolume && !destroyed) applyVolumeGain()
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
internal fun PlayerActivity.playerPause(abandonFocus: Boolean = true, byBackgroundPolicy: Boolean = false) {
    board?.interrupt()
    cancelPausedSurfaceRepaint(restoreVolume = true)
    // 已经暂停，回前台续播的出帧看门狗没有意义（重挂 Surface 时会另走暂停态重绘）
    cancelVodResumeWatchdog()
    if (vodRouting.demandHandoffPending) vodRouting.pauseOnPrepared = true
    if (!byBackgroundPolicy) {
        autoResumeVetoed = true
        surfaceLossTicket = null
    }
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
    if (mediaControls.hasSession) {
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

internal fun PlayerActivity.playerResume(fromUser: Boolean = false) {
    // 外放提醒弹窗挂起期间（反馈 #501）：用户还没选，焦点恢复 / 回前台 / 媒体卡片按播放
    // 都不能把视频偷偷放起来。弹窗三选一里会先清掉标记再调本函数。
    if (awaitingSpeakerConfirm) {
        Logu.d("外放提醒", "弹窗待确认，忽略续播")
        return
    }
    cancelPausedSurfaceRepaint(restoreVolume = true)
    if (handleDashDemandGap(play = true)) return
    if (vodRouting.demandHandoffPending) {
        vodRouting.pauseOnPrepared = false
        return
    }
    if (fromUser && isPrepared && PlayerSurfaceRebindPolicy.shouldReplayFromStartOnResume(
            isLiveMode, video_now, video_all, finishWatching
        )) {
        // 兼容清单会立即换播放器，重建前就要恢复亮屏与进度记录的播放语义。
        finishWatching = false
        markSeekTarget(0L)
        if (restartDashWindow(0L, play = true)) return
        ijkPlayer?.seekTo(0)
        if (hasDanmaku && mDanmakuView != null) seekDanmakuTo(0L)
        Logu.v("播完重播")
    }
    // 恢复播放前重新申请焦点（暂停时已放弃）；被拒绝也照常播，
    // 焦点只决定「别人出声时我们让不让路」，不该成为播放的前置条件。
    syncAudioFocusForOutput(starting = true)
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
        if (!isAudioOnlyMode && hasDanmaku && mDanmakuView != null) mDanmakuView!!.resume()
    }
    // #41：外挂音轨的起播走统一策略——暂停态不该被这里直接 start()，
    // 静音态也不该；对齐与起播都由 syncExternalAudioPlayback() 负责。
    syncExternalAudioPlayback()
    btn_control.setImageResource(R.drawable.btn_player_pause)
    if (mediaControls.hasSession) {
        updateMediaSessionPlaybackState()
    }
}

/** 只按播放器实际下发的软件增益决定是否占焦点；整机媒体音量仍由系统与用户管理。 */
internal fun PlayerActivity.syncAudioFocusForOutput(
    percent: Int = PlaybackVolumeMode.effectivePercent(this, volumeGainPercent),
    starting: Boolean = false
) {
    if (destroyed) return
    if (PlayerVolumePolicy.isMuted(percent)) {
        resumeOnFocusGain = false
        abandonAudioFocus()
    } else if (starting || (isPrepared && isPlaying && !awaitingSpeakerConfirm && audioFocusListener == null)) {
        // 已在播时从静音改回有声也须申请；初始化、暂停和外放确认弹窗不能因为调音就抢焦点。
        // 收到拒绝后保留原来的起播策略，不随滑条每一格重试。
        requestAudioFocusForPlayback()
    }
}

/**
 * 申请音频焦点（幂等：播放器重建会重复走到这里）。
 *
 * 复用 [audioManager]（findview 里已取好的系统服务），走 API 8 就有的
 * `requestAudioFocus(listener, stream, gain)`；minSdk 19 不用 API 26 的 AudioFocusRequest。
 *
 * @return 此刻是否持有焦点（页面已销毁 / 没有 AudioManager / 被拒 / 抛异常都是 false）。
 *   播放路径不看返回值（被拒也照常播），只有 [probeAudioFocusForAutoResume] 拿它当续播门槛。
 */
private fun PlayerActivity.requestAudioFocusForPlayback(): Boolean {
    if (destroyed) return false
    if (hasAudioFocus) return true
    val manager = audioManager ?: return false
    try {
        val listener = audioFocusListener ?: object : AudioManager.OnAudioFocusChangeListener {
            override fun onAudioFocusChange(change: Int) {
                // 已放弃的请求仍可能有回调在主线程排队。不能误暂停静音画面或把旧焦点还给新会话。
                if (audioFocusListener === this) handleAudioFocusChange(change)
            }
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
 * 本应用输出已静音时不打扰别的应用，可直接恢复无声画面；有声返回 true 时焦点已经到手。
 */
@Suppress("DEPRECATION")
internal fun PlayerActivity.probeAudioFocusForAutoResume(): Boolean {
    if (destroyed) return false
    val percent = PlaybackVolumeMode.effectivePercent(this, volumeGainPercent)
    if (PlayerVolumePolicy.isMuted(percent)) {
        syncAudioFocusForOutput(percent)
        return true
    }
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
private fun PlayerActivity.handleAudioFocusChange(change: Int) {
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
internal fun PlayerActivity.abandonAudioFocus() {
    val listener = audioFocusListener ?: return
    audioFocusListener = null
    hasAudioFocus = false
    try {
        audioManager?.abandonAudioFocus(listener)
    } catch (e: Exception) {
        Logu.w("音频焦点", "放弃异常：${e.message}")
    }
}

/**
 * 起播默认清晰度：只听用户配置（`NetworkPlaybackQuality.defaultQn`）。
 *
 * 26.11.07 这里曾用 `DeviceProfile.playQn` 给低端机封顶 360P，26.11.08 撤掉——除了下面这个
 * 兜底位，主链路根本走不到（详情页 `JumpToPlayerActivity` 先用 `NetworkPlaybackQuality`
 * 定好 qn，经 `currentQuality` extra 传进来），等于「用户设的清晰度被静默改写」，而
 * 低端机真正的卡顿原因不是清晰度，是解码方式（见 [hardwareDecodeEnabled]）。
 */
internal fun PlayerActivity.startupDefaultQn(): Int = NetworkPlaybackQuality.defaultQn(this)

/**
 * 硬解默认值：**默认恒为硬解**，用户显式设过 `player_codec` 就听用户的。
 *
 * 不要在这里加任何「按设备性能自动软解」的逻辑：26.11.07 曾让低端档
 * （`DeviceProfile.preferSoftwareDecode`）默认软解，真机诊断实测同一台 1GB 手表软解 720P
 * 只画得出 14~17fps（源 30fps，硬解同机 30fps），成了「有些设备放视频卡顿、上个版本没有」
 * 的根因；而「软解防花屏」在控制台全量反馈里没有任何证据。软解只能由用户在
 * 「渲染与解码 → 解码方式」里显式选择。
 */
private fun PlayerActivity.hardwareDecodeEnabled(): Boolean = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_CODEC, true)

internal fun PlayerActivity.showQualitySelectorCard() {
    // 只列这条视频真正支持的分辨率（26.12.16 用户要求）。
    // 合流提供的画质可能只到 720P，优先使用本片真实的 DASH 档位。
    val supported = DashRoutingPolicy.confirmedQualities(vodRouting.heights.keys, vodRouting.quality.servedMuxed)
    val nameList = ArrayList<String>()
    val valueList = ArrayList<Int>()
    if (supported.isNotEmpty()) {
        val heights = vodRouting.heights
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
        val names = qnStrList.orEmpty()
        val values = qnValueList
        for (i in names.indices) {
            val qn = values?.getOrNull(i) ?: continue
            nameList.add(names[i])
            valueList.add(qn)
        }
    }
    val actual = actualVodQuality()
    includePlayingQuality(nameList, valueList, actual, vodRouting.heights[actual] ?: 0)
    if (valueList.isEmpty()) {
        MsgUtil.showMsg(UiText.of("清晰度列表未加载"))
        return
    }
    val selected = if (isOnlineVideo && !isLiveMode && isPrepared && !isAudioOnlyMode) actual else currentQuality
    val strList = nameList.toTypedArray()
    val valList = valueList.toIntArray()

    runOnUiThread {
        newPlayerUi?.let { ui ->
            // 取流接口的 support_formats / accept_quality 里没有 vip 字段，徽标判据只能落在 qn 上：
            // 复用 QualityAccessPolicy 既有的「已登录非大会员最高 1080P」线（qn > 80），与接口文档的 qn 表一致。
            val vipFlags = valList.map { QualityAccessPolicy.requiresVip(it) }
            ui.showQualityPanel(getString(R.string.setting_player_btn_quality), strList.toList(), valList.indexOf(selected), vipFlags) { index ->
                if (index in valList.indices && valList[index] != currentQuality) switchQuality(valList[index])
            }
            return@runOnUiThread
        }
        val qualitySelectorRecycler = findViewById<RecyclerView>(R.id.quality_selector_list)
        val adapter = QualitySelectorAdapter()
        adapter.setData(strList, valList, selected)
        // 高于账号权限的档位显示成上锁、点了只弹原因并收起面板：服务端按账号权限发流，
        // 选了也只会拿到降级流，不如在列表里就说清楚（判据见 QualityAccessPolicy）。
        // 账号状态读缓存（AccountStateStore.mediaCached()）：面板是同步弹出的，不该等网络。
        val accountState = AccountStateStore.mediaCached()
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

internal fun PlayerActivity.switchQuality(requestedQuality: Int, userSelected: Boolean = true, onUnavailable: (() -> Unit)? = null) {
    if (!isOnlineVideo) {
        onUnavailable?.invoke()
        return
    }
    val newQuality = resolveSupportedQuality(requestedQuality)
    val token = ++vodRouting.switchToken
    vodRouting.fetchingTracks = false
    if (newQuality == currentQuality) {
        onUnavailable?.invoke()
        return
    }
    val before = ijkPlayer ?: run {
        onUnavailable?.invoke()
        return
    }
    val request = DashRequest.current(vodRequest(newQuality))
    val playerData = request.source.playerData()
    val wantsDash = nativeVod() && request.eligible
    fun valid() = !destroyed && !isFinishing && before === ijkPlayer &&
        token == vodRouting.switchToken && request.source == vodRequest(newQuality)

    MsgUtil.showMsg(UiText.of("正在切换清晰度..."))
    if (wantsDash) DashPreloadManager.prepare(request)
    CenterThreadPool.run {
        try {
            PlayerApi.getNativeVodForPlayback(playerData, false)
            val url = playerData.videoUrl?.takeIf { it.isNotBlank() } ?: throw IOException("缺少合流地址")
            val usable = url != DashRoutingPolicy.DASH_ONLY_SOURCE
            val needDash = wantsDash && request.wantsDash(playerData.servedMuxedQn, usable)
            val selection = if (needDash) resolveDash(request) else null
            runOnUiThread {
                if (!valid()) return@runOnUiThread
                val route = selectDash(request, url, selection)
                if (route == null && (!usable || (needDash && newQuality > DashRoutingPolicy.MUXED_MAX_QN))) {
                    MsgUtil.showMsg(UiText.of("没有对应画质的可用流"))
                    onUnavailable?.invoke()
                    return@runOnUiThread
                }
                playUrlOnUi(url, playerData, "切换清晰度", route, resolved = true)
                if (userSelected) videoFreezeDetector.onNewSource()
            }
        } catch (e: Exception) {
            runOnUiThread {
                if (!valid()) return@runOnUiThread
                MsgUtil.err(e)
                MsgUtil.showMsg(UiText.of("清晰度切换失败"))
                onUnavailable?.invoke()
            }
        }
    }
}

internal fun PlayerActivity.onPreparedImpl(mediaPlayer: IMediaPlayer) {
    // 两种清单都必须同时打开音视频，缺轨也按同一顺序切换。
    if (!destroyed && mediaPlayer === ijkPlayer && mediaPlayer === vodRouting.owner) {
        val tracks = runCatching { mediaPlayer.trackInfo }.getOrNull()
        if (tracks == null || tracks.none { it.trackType == 2 } ||
            (!isAudioOnlyMode && tracks.none { it.trackType == 1 })) {
            retryDashOrReturnToMuxed("DASH 缺轨，回退合流")
            return
        }
    }
    // 丢弃旧实例的迟到回调，不能让它重建外部音轨或启动新的当前播放器。
    if (destroyed || mediaPlayer !== ijkPlayer) return
    vodRouting.demandHandoff?.let { handoff ->
        vodRouting.demandHandoff = null
        val route = vodRouting.route
        val target = handoff.changedWindowTarget()
        // MPD 就绪后直接定位即可；旧 HLS 窗口已用旧目标打开时，只有新的手势才再串行定位。
        if (target != null && route != null && usesDashWindow) {
            playUrlOnUi(route.original, null, "DASH 用户定位", route, resume = target,
                pause = vodRouting.pauseOnPrepared, awaitOldRelease = true)
            return
        }
    }

    cancelLivePrepareWatchdog()
    // 反馈 #511：这一轮准备有结果了，准备超时看门狗撤掉
    cancelVodPrepareWatchdog()
    vodPreparePending = false
    liveUrlRefreshedInCycle = false
    isPrepared = true
    if (!isFinishing && !playerError) OptionalFeatures.interactionMediaEvent(this, mediaPlayer, 1)
    runOnUiThread {
        if (destroyed || mediaPlayer !== ijkPlayer) return@runOnUiThread
        dismissPrepareTimeout()
        val actual = actualVodQuality()
        if (actual > 0) {
            currentQuality = actual
            if (vodRouting.shouldNotifyFallback(aid, cid, actual)) {
                MsgUtil.showMsg(getString(R.string.msg_player_actual_quality,
                    DashRoutingPolicy.qnName(vodRouting.quality.requested),
                    DashRoutingPolicy.qnName(actual, vodRouting.heights[actual] ?: 0)))
            }
        }
    }
    video_all = (ijkPlayer!!.duration + dashStartMs).toInt()
    batteryUi.refreshFromLastBroadcast()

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
    awaitingSpeakerConfirm = needSpeakerWarn || awaitingSpeakerConfirm
    val holdStart = awaitingSpeakerConfirm || vodRouting.pauseOnPrepared
    vodRouting.pauseOnPrepared = false

    // 起播即申请音频焦点（幂等：切清晰度/重试会重建播放器再走一次本回调）；待外放确认时暂不申请。
    if (!holdStart) syncAudioFocusForOutput(starting = true)

    // 静音起播只说一次：否则用户只会以为播放器坏了。
    showSilentStartHintIfNeeded()

    changeVideoSize()

    // 起播弹幕：走 DanmakuManager 并带上当前播放位置。
    // 不能裸调 `mDanmakuView.start()`——DFM 的 START 会把时间轴锚到 0，
    // 续播/直播已经跑了一段时再 start 会让弹幕跳回开头闪一下。
    // 直播不绑媒体时钟，从头开始是正确的。待外放确认时延后到用户点播放再起。
    if (!isAudioOnlyMode && !holdStart && (isLiveMode || hasDanmaku)) danmakuManager?.start(video_now.toLong())
    // 26.11.06 起「弹幕按钮显不显示」由布局决定，这里只负责图标与点击
    // 数量保护抑制了自动加载时，按钮默认是「关」；点它 = 手动强制加载（见 onClick）。
    val danmakuSuppressed = danmakuLoadPolicy?.isSuppressed() == true
    // 「播放默认值 → 弹幕」：开/关直接决定；沿用上次读 pref_switch_danmaku
    // （沿用既有键，默认开 —— 与改造前完全一致）。
    val defaultDanmaku = PlayerDefaults.resolveTriState(
        SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DEFAULT_DANMAKU, SettingsKeys.PLAYER_DEFAULT_MODE_LAST),
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_LAST_DANMAKU, true)
    )
    val interactive = interactionData != null || (!isOnlineVideo && OptionalFeatures.isOfflineInteraction(this))
    setDanmakuVisibility(danmakuChoice.forPrepare(defaultDanmaku, interactive, danmakuSuppressed))
    btn_danmaku.setOnClickListener {
        if (mDanmakuView == null) return@setOnClickListener
        // 被数量保护跳过时，这次点击的语义是「强制加载」，而不是「显示一份从未加载的弹幕」
        if (danmakuLoadPolicy?.isSuppressed() == true) {
            forceLoadDanmaku()
            return@setOnClickListener
        }
        chooseDanmakuVisibility(!isDanmakuVisible)
    }
    btn_danmaku.visibility = View.VISIBLE

    if (!isLiveMode) {
        if (loop_enabled) btn_loop.setImageResource(R.drawable.icon_player_loop_on)
        else btn_loop.setImageResource(R.drawable.icon_player_loop_off)
        btn_loop.setOnClickListener {
            btn_loop.setImageResource(if (loop_enabled) R.drawable.icon_player_loop_off else R.drawable.icon_player_loop_on)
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
        val resumeTarget = if (usesDashWindow) dashStartMs else initialPositionMs()
        val explicitSeek = pendingExplicitSeekMs
        pendingExplicitSeekMs = 0L
        val internalResume = pendingInternalResumeMs
        pendingInternalResumeMs = -1L
        pendingLocalPageResumeMs = 0L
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
            if (!usesDashWindow) ijkPlayer!!.seekTo(resumeTarget)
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

    if (mediaControls.hasSession) {
        mediaControls.updateMetadata(videoTitle, video_all)
        updateMediaSessionPlaybackState()
    }

    btn_control.setOnClickListener { controlVideo() }
    btn_subtitle.setOnClickListener { CenterThreadPool.run { subtitleController.openPicker(true) } }

    if (hasBound_btn_video_info) {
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
private fun PlayerActivity.isBilibiliHost(url: String): Boolean {
    val host = try {
        java.net.URI(url).host.orEmpty()
    } catch (e: Throwable) {
        ""
    }
    return host.isNotEmpty() && NetWorkUtil.isBilibiliHost(host)
}
