package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import android.app.Activity.RESULT_CANCELED
import android.app.Activity.RESULT_OK
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Bundle
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.STATE_POSITION
import com.RobinNotBad.BiliClient.player.AudioFocusPolicy
import com.RobinNotBad.BiliClient.player.ForegroundResumeAction
import com.RobinNotBad.BiliClient.player.MediaVolumeRestorer
import com.RobinNotBad.BiliClient.player.PlayerSurfaceRebindPolicy
import com.RobinNotBad.BiliClient.service.PlaybackService
import com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode
import com.RobinNotBad.BiliClient.util.CacheAudioRepair
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DisguiseGesture
import com.RobinNotBad.BiliClient.util.DisguisePrefs
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PlaybackKeepAliveGuide
import com.RobinNotBad.BiliClient.util.PlaybackNotificationPolicy
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import java.util.Timer
import okhttp3.WebSocket
import org.greenrobot.eventbus.EventBus
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/** 与 BaseActivity 的统一开关同口径；放在顶部扩展里，避免在 PlayerActivity 重复声明占行数预算。 */
internal fun PlayerActivity.playerEventBusEnabled(): Boolean =
    SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.SNACKBAR_ENABLE, true)

internal fun PlayerActivity.onSaveInstanceStateImpl(outState: Bundle, callSuper: () -> Unit) {
    // 只存原始类型。存的是"播放到哪了"这个瞬时状态——官方 saving-states 指南里
    // 瞬时状态就该走 onSaveInstanceState（大对象才需要 ViewModel/持久化）。
    callSuper()
    if (!isLiveMode && isPrepared) outState.putInt(STATE_POSITION, video_now)
}

internal fun PlayerActivity.onPauseImpl(callSuper: () -> Unit) {
    callSuper()
    cancelPendingDoubleTap()
    liveDanmuResumed = false
    if (isLiveMode) releaseLiveDanmuConnection()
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
        backgroundPlaybackEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_BACKGROUND, true),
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
            if (!PlaybackService.start(this, this)) {
                pausedByBackground = wasPlayingBeforePause
                playerPause(byBackgroundPolicy = true)
                return
            }
            // 可选「切后台自动转听视频」：停掉视频解码，节省后台熄屏解码功耗，回前台再恢复画面
            if (PlayerBackgroundAudioPolicy.shouldSwitchToAudioOnBackground(
                    autoAudioEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_BG_AUTO_AUDIO, true),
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
    if (!playbackNotificationEnabled()) mediaControls.cancelNotification()
}

internal fun PlayerActivity.onResumeImpl(callSuper: () -> Unit) {
    callSuper()
    liveDanmuResumed = true
    if (isLiveMode && isPlaying) danmuSocketConnect()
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
    mediaControls.onResume(videoTitle)
    // 设置页里改完「字幕字号大小」返回播放页立即生效。
    // findview() 在异步 inflate 回调里才跑，onResume 可能先到，必须判初始化。
    if (hasBound_text_subtitle) subtitleController.refreshTextSize()
    // 设置页里改完按钮布局返回播放页立即生效（不这样就得重启播放页）
    if (hasBound_button_pool) applyPlayerButtonLayout()
    // 设置页里改完「电量显示百分比」返回播放页立即生效。排在按钮布局之后：
    // 新版 UI 的 render() 会重排顶栏（removeAllViews 后重新 addView），先刷新再排也不影响，
    // 但排在后面能保证百分比控件已经在树上、拿到的是最终状态。
    statusStrip?.refresh(newPlayerUi != null)
    batteryUi.refreshDisplay()
    // 设置页里改完「快退/快进步长」返回播放页立即生效：按钮上的文字就是步长
    if (hasBound_seek_back_btn) refreshSeekButtons()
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
            if (!isPlaying && !isLiveMode) surfaceLossTicket = null
            postPausedRepaint("TextureView回前台")
        }
        ForegroundResumeAction.RESUME_VOD -> {
            // 反馈 #751：surfaceCreated 先于 onResume 到达时票据处于 HOLD_FOR_RESUME，
            // 这里已完成否决与音频焦点判定；若命中 DASH 兼容窗口恢复则直接重开窗口，不再先 start 旧解码器。
            if (!surfaceDetached &&
                consumeSurfaceLossTicket(playIntentOverride = true) ==
                com.RobinNotBad.BiliClient.player.SurfaceLossAction.RESTART_DASH_WINDOW
            ) {
                // 已发起窗口重建，onPreparedImpl 会重新申请焦点并起播。
            } else {
                // 反馈 #524：只是被退后台/被别的页面盖住而暂停 → 回前台自动续播，
                // 并挂一个「迟迟没画面就重建」的看门狗，别停在黑屏。
                playerResume()
                armVodResumeWatchdog()
            }
        }
        ForegroundResumeAction.NONE -> {
            if (!isPlaying && !isLiveMode) surfaceLossTicket = null
        }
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

internal fun PlayerActivity.onStopImpl(callSuper: () -> Unit) {
    callSuper()
    Logu.v("onStop")
    isInForeground = false
    if (isLiveMode && (isPrepared || ijkPlayer != null)) {
        liveWentBackground = true
    } else if (!isLiveMode && isPrepared && !isPlaying) {
        vodWentBackgroundWhilePaused = true
    }
    batteryUi.unregister()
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
            backgroundPlaybackEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_BACKGROUND, true),
            isPlaying = isPlaying,
            isFinishing = isFinishing
        )
    ) {
        abandonAudioFocus()
    }
}

internal fun PlayerActivity.onDestroyImpl(callSuper: () -> Unit) {
    board = null
    surfaceHandoff.clear()
    resetDashState()
    dismissPrepareTimeout()
    // 无条件清理：系统因内存压力/"不保留活动"销毁本页时 isFinishing == false，
    // 旧代码在此提前 return 会跳过 ijkPlayer/Timer/WebSocket/EventBus 的全部释放，
    // 泄漏的回调还会继续操作已销毁的 Activity。用 destroyed 标志防止重复释放。
    if (destroyed) {
        callSuper()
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
    // 页面销毁：掉面票据随播放器代际一起作废（反馈 #751）。
    surfaceLossTicket = null
    runCatching { speakerWarnDialog?.dismiss() }
    speakerWarnDialog = null
    awaitingSpeakerConfirm = false
    // 蓝牙插拔回调跟着页面走，别留在 AudioManager 里操作已销毁的播放器
    audioOutputWatch?.close()
    audioOutputWatch = null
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
    batteryUi.cancelBannerTimeout()
    batteryUi.unregister()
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

    // 网络回调线程和页面销毁是并发的：先停掉直播回调与心跳并立即断开 socket，再拆本地弹幕栈。
    releaseLiveDanmuConnection()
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

    mediaControls.release()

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

    callSuper()
}

/**
 * 在后台线程释放播放器，主线程不等（反馈 #117）。
 *
 * 用独立 Thread 而不是 `CenterThreadPool`：退出时线程池里可能排着一串网络请求，
 * 播放器的 native 资源会迟迟不释放；这里要的是「立刻开始释放」。
 * 切换点播时，新实例最迟在等待上限后接管显示面。退出时直接释放。
 */
internal fun PlayerActivity.releaseIjkPlayerAsync(player: IjkMediaPlayer?, afterRelease: ((Boolean) -> Unit)? = null) {
    if (player == null) { afterRelease?.invoke(true); return }
    val handler = mainHandler
    val done = if (!destroyed && !isLiveMode && handler != null) {
        surfaceBinder?.cancelAwait()
        surfaceHandoff.beginRelease().also { handler.postDelayed(it, PlayerSurfaceHandoff.RELEASE_TIMEOUT_MS) }
    } else null
    Thread({
        var released = false
        try {
            // 断流时 stop 自己也可能等待 native 读循环，不能在 UI 线程调用。
            if (afterRelease != null) runCatching { player.stop() }
            player.release()
            released = true
            Logu.v("播放器", "后台释放播放器完成")
        } catch (t: Throwable) {
            // 已销毁的播放器在 native 层抛异常不奇怪，别让线程带着异常死掉、也别外传
            Logu.e("播放器", "后台释放播放器失败：${t.message}")
        } finally {
            if (done != null && handler != null) {
                handler.removeCallbacks(done)
                handler.post(done)
            }
            if (afterRelease != null) runOnUiThread { afterRelease(released) }
        }
    }, "ijk-player-release").start()
}

private fun PlayerActivity.cancelAllTimers() {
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
    if (hasBound_layout_volume) layout_volume.removeCallbacks(hideVolumePanel)
    seekbar_progress.removeCallbacks(progressbarEnable)
}

internal fun PlayerActivity.initMediaSession() {
    mediaControls.start(
        onPlay = { playFromMediaKey() },
        onPause = { pauseFromMediaKey() },
        onNext = { skipFromMediaKey(true) },
        onPrevious = { skipFromMediaKey(false) },
        onSeek = { position ->
            seekToPosition(position)
            updateMediaSessionPlaybackState()
        }
    )
}

internal fun PlayerActivity.updateMediaSessionPlaybackState() {
    if (!mediaControls.hasSession) return
    // 媒体键算的是用户手动能不能切，单曲循环仍允许手动切。
    val queueCanNext = playQueue?.canNext(false) == true
    val queueCanPrev = playQueue?.canPrevious() == true
    mediaControls.updatePlaybackState(
        isPlaying,
        if (isPrepared) video_now.toLong() else 0L,
        queueCanNext || (hasMultiplePages() && currentPageIndex < pagenames!!.size - 1),
        queueCanPrev || (hasMultiplePages() && currentPageIndex > 0)
    )
}

/**
 * 「后台播放通知」开关（控制台反馈 #241），默认开。
 *
 * 关掉后：退后台不再起前台服务保活（也就没有那条「后台播放」通知），播放页的媒体控件
 * 通知也不挂，退到后台即暂停。判定规则与默认值在 [PlaybackNotificationPolicy]。
 */
internal fun PlayerActivity.playbackNotificationEnabled(): Boolean = SharedPreferencesUtil.getBoolean(
        SettingsKeys.PLAYBACK_NOTIFICATION,
        PlaybackNotificationPolicy.DEFAULT_ENABLED
    )

internal fun PlayerActivity.onStartImpl(callSuper: () -> Unit) {
    callSuper()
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
    if (playerEventBusEnabled() && !eventBusInit) {
        EventBus.getDefault().register(this)
        Logu.v("event", "register")
        eventBusInit = true
    }
    // 伪装的「双击顶栏」：本页不继承 BaseActivity（那边统一安装），必须自己接一次线。
    // 观看中是最需要一键遮屏的场景，所以播放页不能漏。
    // 关掉开关时要摘掉：install 只在开启时生效，但已装上的触摸层不会自己消失，
    // 不摘的话单击顶栏会一直多等一个双击判定窗口。
    if (hasBound_layout_top) {
        if (DisguisePrefs.isEnabled()) DisguiseGesture.install(this, layout_top)
        else DisguiseGesture.detach(layout_top)
    }
    batteryUi.register()
}

internal fun PlayerActivity.finishImpl(callSuper: () -> Unit) {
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
    callSuper()
}

/** 两个恢复入口可能在同一帧到达。只允许原实例、原重绘代次在可见窗口上补帧。 */
internal fun PlayerActivity.postPausedRepaint(reason: String) {
    val attached = ijkPlayer ?: return
    val generation = pausedSurfaceRepaintGeneration
    mainHandler?.post {
        if (attached !== ijkPlayer || generation != pausedSurfaceRepaintGeneration ||
            destroyed || isFinishing || !isInForeground || surfaceDetached || !isPrepared ||
            isPlaying || isLiveMode || isAudioOnlyMode || playerError || finishWatching) return@post
        repaintPausedSurfaceFrame(attached, reason)
    }
}
