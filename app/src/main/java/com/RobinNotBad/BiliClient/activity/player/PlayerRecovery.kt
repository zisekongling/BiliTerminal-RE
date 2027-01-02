package com.RobinNotBad.BiliClient.activity.player

import android.os.Handler
import android.os.Looper
import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.MAX_STALL_RETRY
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.STALL_RECOVERED_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.STALL_RETRY_COOLDOWN_MS
import com.RobinNotBad.BiliClient.api.LiveApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.LiveRefreshPolicy
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy
import com.RobinNotBad.BiliClient.player.MuxedRecovery
import com.RobinNotBad.BiliClient.player.PlayerErrorPolicy
import com.RobinNotBad.BiliClient.player.PlayerLineFailoverPolicy
import com.RobinNotBad.BiliClient.player.PlayerSurfaceRebindPolicy
import com.RobinNotBad.BiliClient.player.VideoFreezeDetector
import com.RobinNotBad.BiliClient.player.VodPrepareTimeoutPolicy
import com.RobinNotBad.BiliClient.player.VodResumeWatchdogAction
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.live.LiveStreamSelector
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import tv.danmaku.ijk.media.player.IjkMediaPlayer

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
internal fun PlayerActivity.checkStall() {
    if (destroyed) return
    // 未准备/暂停/拖拽/已知错误态都不算停滞：这些都是"用户意图"或"已有处理路径"
    if (!isPrepared || !isPlaying || isSeeking || playerError) {
        firstFrameStartPosition = null
        videoFreezeDetector.suspend()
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

    // 反馈 #889：DASH 双轨 / 兼容清单下视频轨可能先结束或断流，音频时钟仍推着进度条走；
    // 位置停滞看门狗对此无感，这里单独按「输出帧率」判断画面是否还在更新。
    val freezePlayer = ijkPlayer
    val freezeEligible = isInForeground && isPrepared && isPlaying && !isSeeking && !playerError &&
        !isBuffering && !isLiveMode && !isAudioOnlyMode && !isLocalAudioFile && !surfaceDetached &&
        !finishWatching && (video_all <= 0 || video_all - video_now > VideoFreezeDetector.FREEZE_TIMEOUT_MS) &&
        intendedSeekTargetMs < 0 && now >= seekSettleUntilMs &&
        !vodRouting.demandHandoffPending && freezePlayer != null && freezePlayer.videoWidth > 0
    val freeze = if (textureView != null) {
        videoFreezeDetector.onTextureSample(freezeEligible, video_now,
            surfaceBinder?.presentedTextureSerial ?: -1L, now)
    } else {
        val fps = if (freezeEligible) freezePlayer?.videoOutputFramesPerSecond ?: 0f else 0f
        videoFreezeDetector.onSample(freezeEligible, video_now, fps, now)
    }
    when (freeze) {
        VideoFreezeDetector.Action.REBUILD -> {
            Logu.w(
                "画面冻结",
                "位置 ${video_now}ms 仍在前进但连续无视频输出帧，第 ${videoFreezeDetector.rebuildCount} 次自动恢复" +
                    "（DASH=${vodRouting.route != null} 兼容=${vodRouting.route?.compat}）"
            )
            // DASH 优先走既有降级链：非兼容先试兼容清单，兼容清单直接回合流单文件（不再有音画分轨）。
            if (vodRouting.route != null) retryDashOrReturnToMuxed("画面冻结")
            else retryAfterPlayerError(video_now.toLong())
            return
        }
        VideoFreezeDetector.Action.GIVE_UP -> {
            Logu.w(
                "画面冻结",
                "位置 ${video_now}ms 仍在前进但画面未恢复，已连续自动恢复 ${VideoFreezeDetector.MAX_REBUILDS} 次"
            )
            val anchor = findViewById<View>(android.R.id.content) ?: return
            val action = MsgUtil.Action(UiText.of(getString(R.string.player_port_err_action_retry)), View.OnClickListener {
                if (destroyed || isFinishing || ijkPlayer !== freezePlayer ||
                    !videoFreezeDetector.awaitingManualRetry || !isInForeground) return@OnClickListener
                videoFreezeDetector.onNewSource()
                retryAfterPlayerError()
            })
            MsgUtil.createSnack(anchor, UiText.of(getString(R.string.player_video_freeze_giveup)),
                com.google.android.material.snackbar.Snackbar.LENGTH_LONG, action).show()
            return
        }
        VideoFreezeDetector.Action.NONE -> Unit
    }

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
        if ((autoRetryUsed > 0 || autoQualityFallbackUsed > 0) &&
            video_now - autoRetryBaselineMs >= STALL_RECOVERED_MS) {
            autoRetryUsed = 0
            autoQualityFallbackUsed = 0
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
private fun PlayerActivity.resetStallTracking() {
    stallLastPosition = video_now
    stallLastAdvanceMs = 0L
}

/** 两种刷新共用详情页传入的请求档位；没有新字段的旧入口维持旧默认。 */
private fun PlayerActivity.refetchLiveCandidates(): List<String> {
    return LiveStreamSelector.refreshUrls(intent.getIntExtra("requestedQuality", -1),
        intent.getStringArrayExtra("live_route_profile")?.toList(),
        intent.getBooleanExtra("live_route_https", false)) { qn -> LiveApi.getRoomPlayInfo(aid, qn) }
}

/**
 * 直播换线路：按候选表顺序切到下一个地址后重建播放器；
 * 若单线路或已轮完一圈仍不可用且尚未刷新过本轮流地址，先后台拉一次最新播放地址再重试，
 * 防止旧流鉴权过期或全部节点假死时原地用过期 URL 死磕。
 */
private fun PlayerActivity.switchLiveCandidate() {
    val nextIndex = if (liveUrlCandidates.size < 2) 0 else (liveCandidateIndex + 1) % liveUrlCandidates.size
    val wrappedOrSingle = liveUrlCandidates.size < 2 || nextIndex == 0
    if (wrappedOrSingle && !liveUrlRefreshedInCycle && aid > 0L) {
        liveUrlRefreshedInCycle = true
        val gen = ++liveReconnectGeneration
        Logu.d("直播恢复", "候选已轮完或单线路，刷新直播房间流地址 aid=$aid")
        MsgUtil.showMsg(getString(R.string.msg_player_live_refreshing))
        CenterThreadPool.run {
            val refreshed = try {
                refetchLiveCandidates()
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

private fun PlayerActivity.advanceLiveCandidateOrFallback() {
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
internal fun PlayerActivity.refreshLiveStream() {
    if (!isLiveMode) return
    val now = android.os.SystemClock.elapsedRealtime()
    if (!LiveRefreshPolicy.shouldAcceptTap(now, liveRefreshTapMs)) return
    liveRefreshTapMs = now
    requestFreshLiveStream()
}

/** 显式刷新/直播错误引导共用实际的取流与世代检查；自动换线仍只按原预算进行。 */
private fun PlayerActivity.requestFreshLiveStream() {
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
            refetchLiveCandidates()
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
internal fun PlayerActivity.armVodResumeWatchdog() {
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

internal fun PlayerActivity.cancelVodResumeWatchdog() {
    vodResumeWatchdogGeneration++
    vodResumeWatchdog?.let { mainHandler?.removeCallbacks(it) }
    vodResumeWatchdog = null
}

/** 直播 prepareAsync 卡住看门狗：避免重连时长期停留在「载入直播中」无响应。 */
internal fun PlayerActivity.armLivePrepareWatchdog() {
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

internal fun PlayerActivity.cancelLivePrepareWatchdog() {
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
internal fun PlayerActivity.armVodPrepareWatchdog() {
    // setDisplay 有可能从后台线程进来（onCreate 里的 CenterThreadPool），状态只在主线程碰
    if (Looper.myLooper() === Looper.getMainLooper()) armVodPrepareWatchdogOnMain()
    else CenterThreadPool.runOnUiThread { armVodPrepareWatchdogOnMain() }
}

private fun PlayerActivity.armVodPrepareWatchdogOnMain() {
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
internal fun PlayerActivity.cancelVodPrepareWatchdog() {
    if (Looper.myLooper() === Looper.getMainLooper()) cancelVodPrepareWatchdogOnMain()
    else CenterThreadPool.runOnUiThread { cancelVodPrepareWatchdogOnMain() }
}

private fun PlayerActivity.cancelVodPrepareWatchdogOnMain() {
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
internal fun PlayerActivity.reconnectLiveAfterBackground(reason: String) {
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
internal fun PlayerActivity.retryAfterPlayerError(resumePositionMs: Long = video_now.toLong()) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        runOnUiThread { retryAfterPlayerError(resumePositionMs) }
        return
    }
    if (destroyed || isFinishing) return
    if (nativeVod()) {
        val url = video_url.orEmpty()
        if (url.isNotBlank()) {
            liveReconnectGeneration++
            playUrlOnUi(url, null, "手动重试", resume = resumePositionMs, pause = false)
            return
        }
    }
    val generation = ++liveReconnectGeneration
    playerError = false
    cancelVodPrepareWatchdog()
    liveReconnectDeferred = false
    cancelPausedSurfaceRepaint(restoreVolume = false)
    cancelLivePrepareWatchdog()
    cancelVodResumeWatchdog()
    isPrepared = false
    isPlaying = false
    loadingRunnable?.let { mainHandler?.removeCallbacks(it) }
    loadingRunnable = null
    isBuffering = false
    bufferingAdvanceTicks = 0
    syncKeepScreenOn()
    releaseAudioTrack()
    val old = ijkPlayer
    ijkPlayer = null
    loading_info.visibility = View.VISIBLE
    anim_loading?.start()
    loading_text0.text = UiText.of("重新载入")

    // 只在主线程交接实例。重复点击重试也要等同一个旧实例退出，不能用固定延时猜测。
    if (old != null) {
        val done = CountDownLatch(1)
        retryRelease = done
        Thread({
            try {
                runCatching { old.stop() }
                runCatching { old.release() }
            } finally {
                done.countDown()
            }
        }, "ijk-retry-release").start()
    }
    val pending = retryRelease
    CenterThreadPool.run {
        val ready = try {
            pending.await(12, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        runOnUiThread {
            if (destroyed || isFinishing || generation != liveReconnectGeneration || ijkPlayer != null) return@runOnUiThread
            if (!ready) {
                playerError = true
                loading_info.visibility = View.GONE
                anim_loading?.stop()
                showErrorGuide(PlayerErrorPolicy.Kind.UNKNOWN, 0, 0, nativeResourceFailure = true)
                return@runOnUiThread
            }
            val player = createIjkPlayerOrBail()
            if (player == null) {
                loading_info.visibility = View.GONE
                anim_loading?.stop()
                return@runOnUiThread
            }
            ijkPlayer = player
            pendingInternalResumeMs = resumePositionMs
            progress_history = resumePositionMs
            setDisplay()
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
internal fun PlayerActivity.startPrepare(url: String?) {
    if (vodRouting.pendingMuxedStart != null && vodRouting.pendingMuxedStart === vodRouting.proxy) return
    markPlayStart()
    if (!PlayerErrorPolicy.isBlankUrl(url)) {
        val u = url!!
        if (awaitDash(u)) return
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

/**
 * 播放器 onError 的统一入口（26.11.30，反馈 #335 的 -10000）。
 *
 * 旧实现只弹一句「错误码：-10000」，用户能做的只有退出；而反馈里那句「有时可以通过多次尝试
 * 播放解决」说明这类错误多半只是分配到的线路没给数据，重新取流换个节点就恢复了。所以这里：
 * 记错误态（controlVideo 见到它会把「点播放」当重试）→ 有预算就静默重试 → 预算用完才弹引导。
 */
internal fun PlayerActivity.handlePlayerError(what: Int, extra: Int, nativeResourceFailure: Boolean = false,
                                          afterSameQualityFailed: Boolean = false, allowAutoRecovery: Boolean = true,
                                          sourceRejectedBeforePrepare: Boolean = false) {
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
    if (isLiveMode) {
        // 正式版反馈也能看出是否经过回环，地址与签名都不落在这一条日志里。
        Logu.e("ijk-err", "live transport=" + if (vodRouting.proxy != null) "loopback-flv" else "direct")
    }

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
            if (mediaControls.hasSession) {
                updateMediaSessionPlaybackState()
            }
        }
    }

    if (!firstError || destroyed) return

    // 错误码 10000：当前清晰度这条流在这台设备上放不了（部分手表会这样），换一档通常就正常。
    // 同一档重试或换线救不回来，所以不占普通重试预算，直接自动降一档清晰度续播。
    if (allowAutoRecovery && !nativeResourceFailure && PlayerErrorPolicy.shouldAutoSwitchQuality(
            what, extra, isOnlineVideo, isLiveMode, isAudioOnlyMode, autoQualityFallbackUsed,
            afterSameQualityFailed, sourceRejectedBeforePrepare
        )) {
        val next = PlayerErrorPolicy.nextLowerQuality(availableQualities(), currentQuality)
        if (next > 0) {
            autoQualityFallbackUsed++
            autoRetryBaselineMs = video_now.toLong()
            Logu.d("ijk-err", "自动切换清晰度 $currentQuality -> $next（错误码 $what/$extra）")
            switchQuality(next, userSelected = false) {
                if (!destroyed) showErrorGuide(kind, what, extra, nativeResourceFailure = false)
            }
            return
        }
    }

    // Both the fresh exact-quality safe MP4 and same-grade DASH budget have
    // already been spent on an explicitly rejected startup source. Do not route
    // it into legacy generic refetch/direct retries (or a synthetic -10000).
    val canAutoRetry = allowAutoRecovery && !nativeResourceFailure && PlayerErrorPolicy.isRetryableKind(kind) &&
        PlayerErrorPolicy.shouldAutoRetry(isOnlineVideo, autoRetryUsed,
            rejectedGateBudgetSpent = sourceRejectedBeforePrepare && afterSameQualityFailed)
    if (canAutoRetry) {
        autoRetryUsed++
        autoRetryBaselineMs = video_now.toLong()
        Logu.d("ijk-err", "自动重试 " + autoRetryUsed + "/" + PlayerErrorPolicy.MAX_AUTO_RETRY + "（" + kind + "）")
        MsgUtil.showMsg(
            getString(R.string.player_port_err_retrying, autoRetryUsed, PlayerErrorPolicy.MAX_AUTO_RETRY)
        )
        autoRetryAfterPlayerError(autoRetryUsed, kind)
    } else {
        showErrorGuide(kind, what, extra, nativeResourceFailure = nativeResourceFailure)
    }
}

/** 当前视频可选的清晰度档位：优先用已解析到的 DASH 档位，其次用接口给的列表。 */
private fun PlayerActivity.availableQualities(): List<Int> {
    val known = DashRoutingPolicy.confirmedQualities(vodRouting.heights.keys, vodRouting.quality.servedMuxed)
    if (known.isNotEmpty()) return known
    return qnValueList?.toList().orEmpty()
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
private fun PlayerActivity.autoRetryAfterPlayerError(attempt: Int, kind: PlayerErrorPolicy.Kind = PlayerErrorPolicy.Kind.UNKNOWN) {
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

    val token = ++vodRouting.recoveryToken
    val before = ijkPlayer
    val source = vodRequest()
    // 正式代理逐跳验证。旧通用探测会自动跟重定向，既重复请求也可能绕过本次拒绝。
    val protectedRelay = nativeVod()
    val recoveryKey = muxedRecoveryKey(source)
    val securityRejected = protectedRelay && vodRouting.muxedRecovery.hasRejection(recoveryKey)
    val blocked = vodRouting.muxedRecovery.rejectedSnapshot(recoveryKey)
    val candidates = videoUrlCandidates.filter { blocked.isEmpty() || MuxedRecovery.allowed(it, blocked) }
    val tried = videoLineTried.toMutableSet()
    val deadHosts = videoDeadHosts.toSet()
    val canSwap = PlayerLineFailoverPolicy.shouldSwitchLine(attempt, candidates, tried, deadHosts)
    fun valid() = !destroyed && !isFinishing && before === ijkPlayer && token == vodRouting.recoveryToken &&
        source == vodRequest() && video_url.orEmpty() == failedUrl
    if (protectedRelay && !sameVodAccount(source)) {
        showErrorGuide(PlayerErrorPolicy.Kind.SOURCE_REJECTED, 1, -13)
        return
    }
    CenterThreadPool.run {
        try {
            val alternative = when {
                !canSwap -> null
                protectedRelay -> candidates.getOrNull(PlayerLineFailoverPolicy.pickNext(candidates, tried, deadHosts))
                else -> workingLine(candidates, tried, deadHosts)
            }
            if (alternative != null) {
                runOnUiThread {
                    if (!valid() || protectedRelay && !sameVodAccount(source)) return@runOnUiThread
                    videoLineTried.addAll(tried)
                    MsgUtil.showMsg(UiText.of(getString(R.string.player_port_line_switching)))
                    playUrlOnUi(alternative, null, "换线")
                }
                return@run
            }
            // 安全拒绝后的专用阶梯已消费同档刷新/DASH预算；通用重取不能绕过预算。
            if (securityRejected) {
                runOnUiThread {
                    if (valid()) showErrorGuide(kind, 1, -10000)
                }
                return@run
            }
            Thread.sleep(PlayerErrorPolicy.retryDelayMs(attempt))
            if (protectedRelay && !sameVodAccount(source)) return@run
            val data = source.playerData()
            PlayerApi.getNativeVodForPlayback(data, false)
            val fresh = data.videoUrlCandidates.orEmpty().filter { blocked.isEmpty() || MuxedRecovery.allowed(it, blocked) }
            val index = PlayerLineFailoverPolicy.pickAfterRefetch(fresh, deadHosts)
            val url = fresh.getOrNull(index) ?: data.videoUrl?.takeIf { blocked.isEmpty() ||
                it == DashRoutingPolicy.DASH_ONLY_SOURCE || MuxedRecovery.allowed(it, blocked) }.orEmpty()
            runOnUiThread {
                if (!valid() || protectedRelay && !sameVodAccount(source)) return@runOnUiThread
                if (PlayerErrorPolicy.isBlankUrl(url)) {
                    showErrorGuide(PlayerErrorPolicy.Kind.NO_URL, 0, 0)
                } else {
                    playUrlOnUi(url, data, "重新取流")
                }
            }
        } catch (e: Exception) {
            Logu.e("ijk-err", "自动重试取流失败 ${e.javaClass.simpleName}")
            runOnUiThread {
                if (valid()) showErrorGuide(PlayerErrorPolicy.Kind.UNKNOWN, 0, 0)
            }
        }
    }
}

/** 探测只改本次请求的已试集合，避免分 P 切换后污染新片。 */
private fun PlayerActivity.workingLine(
    candidates: List<String>, tried: MutableSet<String>, deadHosts: Set<String>
): String? {
    repeat(PlayerLineFailoverPolicy.MAX_PROBE_COUNT) {
        val index = PlayerLineFailoverPolicy.pickNext(candidates, tried, deadHosts)
        val url = candidates.getOrNull(index) ?: return null
        tried.add(url)
        if (probeLine(url)) return url
    }
    return null
}

/**
 * 探测一条线路是否真的给数据：Range GET 前 1 字节，超时内拿到 200/206 才算可用。
 *
 * 为什么不能只连 TCP：-10000 时 CDN 常常"连得上但不吐数据"，必须真读一点内容。
 * 请求头与真正播放时完全一致（同一个 [headersFor]），否则 CDN 的鉴权判断会不一样。
 */
private fun PlayerActivity.probeLine(url: String): Boolean {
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
        usable && response.body()?.source()?.request(1L) == true
    } catch (e: Exception) {
        Logu.w("线路换线", "探测 " + PlayerLineFailoverPolicy.hostOf(url) + " 失败：" + e.message)
        false
    } finally {
        try { response?.close() } catch (_: Exception) { }
        try { call?.cancel() } catch (_: Exception) { }
    }
}

/** 切线、切画质、听视频和重新定位共用一次主线程交接。 */
internal fun PlayerActivity.playUrlOnUi(
    url: String,
    playerData: PlayerData?,
    note: String,
    route: DashRoute? = null,
    resolved: Boolean = route != null,
    resume: Long? = null,
    pause: Boolean = if (isPrepared) !isPlaying && !playerError else vodRouting.pauseOnPrepared,
    awaitOldRelease: Boolean = false
) {
    if (destroyed || isFinishing) return
    val position = resume ?: if (isPrepared) video_now.toLong() else null
    if (route != null && route.tracks === vodRouting.route?.tracks) {
        route.preload = vodRouting.proxy?.snapshot() ?: route.preload
    }
    val oldPlayer = ijkPlayer
    ijkPlayer = null
    // 播放器换代：旧代际的掉面票据作废，避免旧恢复作用于新实例（反馈 #751）。
    surfaceLossTicket = null
    vodRouting.invalidate()
    vodRouting.detach()
    vodRouting.route = route
    vodRouting.resolvedUrl = if (resolved) url else null
    vodRouting.pauseOnPrepared = pause
    if (playerData != null) {
        vodRouting.bypassRelayFor = null
        vodRouting.quality = VodRouteQuality(playerData.qn, playerData.servedMuxedQn)
        videoUrlCandidates = ArrayList(playerData.videoUrlCandidates.orEmpty())
        videoLineTried.clear()
        videoLineTried.add(url)
        if (playerData.qnStrList != null && playerData.qnValueList != null) {
            qnStrList = playerData.qnStrList
            qnValueList = playerData.qnValueList
        }
    }
    currentQuality = route?.tracks?.servedQn ?: vodRouting.quality.muxedDisplay
    playerError = false
    cancelVodResumeWatchdog()
    cancelVodPrepareWatchdog()
    cancelPausedSurfaceRepaint(restoreVolume = false)
    loadingRunnable?.let { mainHandler?.removeCallbacks(it) }
    loadingRunnable = null
    if (hasDanmaku && mDanmakuView != null) mDanmakuView!!.pause()
    danmakuPausedForBackground = false
    isPrepared = false
    isPlaying = false
    isBuffering = false
    bufferingAdvanceTicks = 0
    syncKeepScreenOn()
    releaseAudioTrack()
    if (isOnlineVideo) audioTrackUrl = null
    if (!awaitOldRelease) {
        runCatching { oldPlayer?.stop() }
        releaseIjkPlayerAsync(oldPlayer)
    }

    video_url = url
    if (position != null) {
        pendingInternalResumeMs = position
        progress_history = position
    }
    loading_info.visibility = View.VISIBLE
    anim_loading!!.start()
    loading_text0.text = UiText.of(getString(R.string.player_port_reload))
    fun startReplacement() {
        ijkPlayer = createIjkPlayerOrBail() ?: run { vodRouting.demandHandoff = null; return }
        Logu.d("线路换线", "重试开播（" + note + "）：" + PlayerLineFailoverPolicy.hostOf(url))
        setDisplay()
    }
    if (!awaitOldRelease) { startReplacement(); return }
    // 中断的旧 IJK 还可能在 native 读循环里。600ms 显示面兜底不是释放完成的证据。
    val handoff = com.RobinNotBad.BiliClient.player.DashDemandHandoff()
    vodRouting.demandHandoff = handoff
    releaseIjkPlayerAsync(oldPlayer) { released ->
        if (vodRouting.demandHandoff !== handoff) return@releaseIjkPlayerAsync
        if (destroyed || isFinishing || ijkPlayer != null) {
            vodRouting.demandHandoff = null
            return@releaseIjkPlayerAsync
        }
        if (released) startReplacement() else {
            vodRouting.demandHandoff = null
            handlePlayerError(android.media.MediaPlayer.MEDIA_ERROR_UNKNOWN,
                android.media.MediaPlayer.MEDIA_ERROR_IO, nativeResourceFailure = true)
        }
    }
}

/**
 * 重试用尽后的引导：一句人话 + 至多三个动作（重试 / 换清晰度 / 退出）。
 *
 * 之前这里只有一句「错误码：-10000」，等于把排查丢给用户。现在至少说清"是什么问题、还能做什么"；
 * 入口集合交给 PlayerErrorPolicy 决定（直播与本地没有换清晰度，单档视频也不给这种假选项）。
 */
private fun PlayerActivity.showErrorGuide(kind: PlayerErrorPolicy.Kind, what: Int, extra: Int, prepareTimeout: Boolean = false, nativeResourceFailure: Boolean = false) {
    if (destroyed || isFinishing()) return
    // 反馈 #511：引导已经给出，这一轮准备不再等结果
    vodPreparePending = false
    cancelVodPrepareWatchdog()
    runOnUiThread {
        if (destroyed || isFinishing() || retryGuideShown) return@runOnUiThread
        if (prepareTimeout && (isPrepared || playerError || !isInForeground)) return@runOnUiThread
        retryGuideShown = true

        val head = if (nativeResourceFailure) UiText.of("播放器资源不足，请稍后手动重试")
        else if (prepareTimeout) getString(R.string.player_prepare_retry) else when (kind) {
            PlayerErrorPolicy.Kind.NO_URL -> getString(R.string.player_port_err_msg_no_url)
            PlayerErrorPolicy.Kind.NO_FILE -> getString(R.string.player_port_err_msg_no_file)
            PlayerErrorPolicy.Kind.SOURCE_REJECTED -> getString(R.string.player_port_err_msg_source)
            PlayerErrorPolicy.Kind.NETWORK -> getString(R.string.player_port_err_msg_network)
            PlayerErrorPolicy.Kind.DECODE -> getString(R.string.player_port_err_msg_decode)
            PlayerErrorPolicy.Kind.QUALITY -> getString(R.string.player_port_err_msg_quality)
            PlayerErrorPolicy.Kind.UNKNOWN -> getString(R.string.player_port_err_msg_unknown)
        }
        val lines = mutableListOf(head)
        // what 才是用户与日志里看到的「错误码」（-10000 就在这一位），extra 是附加码
        val code = if (what != 0) what else extra
        if (code != 0) lines.add(getString(R.string.player_port_err_code, code))
        if (autoRetryUsed > 0) lines.add(getString(R.string.player_port_err_retried, autoRetryUsed))
        if (!prepareTimeout && !nativeResourceFailure && isOnlineVideo && mid == 0L) lines.add(getString(R.string.player_port_err_login_hint))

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
                    videoFreezeDetector.onNewSource()
                    // 用户主动重试：预算是新的，否则点一下又立刻弹回这个弹窗
                    autoRetryUsed = 0
                    autoQualityFallbackUsed = 0
                    retryGuideShown = false
                    // 自动轮换可能已用尽这批旧地址。直播 I/O/源端失败时，手动重试按原画质重取，
                    // 不把点播定位、资源不足等其他原因改成取流。每个弹窗只能选择一次。
                    if (isLiveMode && (kind == PlayerErrorPolicy.Kind.NETWORK ||
                                kind == PlayerErrorPolicy.Kind.SOURCE_REJECTED) && !nativeResourceFailure) {
                        requestFreshLiveStream()
                    } else {
                        retryAfterPlayerError()
                    }
                }
                PlayerErrorPolicy.Action.SWITCH_QUALITY -> {
                    autoRetryUsed = 0
                    autoQualityFallbackUsed = 0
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
internal fun PlayerActivity.dismissPrepareTimeout() {
    val guide = prepareTimeoutDialog ?: return
    prepareTimeoutDialog = null
    retryGuideShown = false
    guide.dismiss()
}
