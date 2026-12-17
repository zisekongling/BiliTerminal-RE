package com.RobinNotBad.BiliClient.activity.player

import android.annotation.SuppressLint
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.AUDIO_RESYNC_COOLDOWN_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.DANMAKU_DRIFT_ALERT_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.DANMAKU_DRIFT_LOG_INTERVAL_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.POSITION_BACKJUMP_ALERT_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.POSITION_BACKJUMP_LOG_INTERVAL_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SEEK_HOLD_MAX_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SEEK_LANDING_CHECK_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SEEK_SETTLE_SUPPRESS_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SEEK_SETTLE_TOLERANCE_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SKIP_QUIET_AFTER_SEEK_MS
import com.RobinNotBad.BiliClient.player.DanmakuManager
import com.RobinNotBad.BiliClient.player.DanmakuStreamLoader
import com.RobinNotBad.BiliClient.player.DanmakuWindow
import com.RobinNotBad.BiliClient.player.PlayerSeekDamping
import com.RobinNotBad.BiliClient.player.PlayerSeekStepPolicy
import com.RobinNotBad.BiliClient.player.PlayerSurfaceRebindPolicy
import com.RobinNotBad.BiliClient.player.SeekSettleHoldPolicy
import com.RobinNotBad.BiliClient.player.SkipCancelPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.UiText
import java.util.Timer
import java.util.TimerTask
import kotlin.math.abs

/**
 * 上一个 / 下一个：与耳机线控完全同一条路径（顺序见媒体会话的 onSkipToNext/onSkipToPrevious）。
 *
 * 为什么要有按钮：手表上滑动手势容易误触，耳机线控又常被外套挡住；
 * 把「切集」固定成一个格子，追番/听播单时就不用去找系统播放器控件了。
 */
internal fun PlayerActivity.playNextVideo() {
    if (playNextFromQueue()) return
    val names = pagenames
    if (names != null && hasMultiplePages() && currentPageIndex < names.size - 1) {
        switchToPage(currentPageIndex + 1)
        return
    }
    MsgUtil.showMsg(getString(R.string.player_switch_no_next))
}

internal fun PlayerActivity.playPreviousVideo() {
    if (playPreviousFromQueue()) return
    if (hasMultiplePages() && currentPageIndex > 0) {
        switchToPage(currentPageIndex - 1)
        return
    }
    MsgUtil.showMsg(getString(R.string.player_switch_no_prev))
}

/** 按设置刷新两个按钮上的文字与无障碍描述（设置页改完步长回来要重算）。 */
internal fun PlayerActivity.refreshSeekButtons() {
    if (!hasBound_seek_back_btn || !hasBound_seek_forward_btn) return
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
internal fun PlayerActivity.seekByStep(deltaSeconds: Int) {
    val durationMs = ijkPlayer?.duration ?: 0L
    val target = PlayerJumpTimePolicy.clampMs(
        PlayerSeekStepPolicy.offsetMs(video_now.toLong(), deltaSeconds),
        durationMs
    ) ?: return
    if (target == video_now.toLong()) return
    seekToPosition(target, true)
    Logu.d("±N秒", (if (deltaSeconds < 0) "快退 " else "快进 ") + deltaSeconds + "s → " + target + "ms")
}

internal fun PlayerActivity.progressChange() {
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
                        subtitleController.hideWhenNoTrack()

                        if (viewPointAdapter != null && viewPoints != null && viewPoints!!.isNotEmpty()) {
                            viewPointAdapter!!.updateCurrentPosition(currSec.toInt())
                        }
                        subtitleController.render(currSec)
                    }
                    // 复用同一个主线程定时器做片头/片尾判定，不另起 Timer
                    maybeAutoSkipOpEd(currSec.toDouble())
                    // 附加标注同理（另一个数据源，判定与片头片尾完全分开）
                    maybeAutoSkipSegment(currSec.toDouble())

                    // 只在整秒变化时上报，避免每 250ms 一次 MediaSession Binder IPC
                    if (video_now / 1000 != lastMediaSessionSecond) {
                        lastMediaSessionSecond = video_now / 1000
                        if (mediaControls.hasSession) {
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
internal fun PlayerActivity.ensureProgressLoopRunning() {
    if (destroyed || !isPrepared) return
    if (!isPlaying && !isBuffering) return
    if (progressRunnable == null) {
        progressChange()
    }
}

/** 按 [PlayerKeepScreenOnPolicy] 同步窗口亮屏标志，仅在状态变化时调用 Window API。 */
internal fun PlayerActivity.syncKeepScreenOn() {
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

internal fun PlayerActivity.initSeekbars() {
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
 * 给进度条装「二次缓出阻尼」拖动（控制台反馈 #449，算法见 [PlayerSeekDamping]）。
 *
 * 为什么用 OnTouchListener：SeekBar 自己的拖动是「手指绝对位置 → 进度」，改不掉。装一层
 * 触摸监听并返回 true 就把它接管过来——进度全部按位移算出来再写回 `progress`，写回仍会走
 * OnSeekBarChangeListener 的 onProgressChanged，时间文案与拖动预览照旧跟着刷新。
 *
 * 点一下（位移不到 [PlayerSeekDamping.TAP_SLOP_DP]）保持原语义：跳到按下的位置。
 */
@SuppressLint("ClickableViewAccessibility")
private fun PlayerActivity.attachDampedSeek(bar: SeekBar) {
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
                // 阻尼监听接管了原生触摸，手动同步 M3 抓手的按压态。
                if (strictStyle) bar.isPressed = true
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
                if (strictStyle) bar.isPressed = false
                val target = if (dragged) bar.progress.toLong()
                else (tapFraction * bar.max).toInt().toLong()
                Logu.d("seek", "damp up target=" + target + " dragged=" + dragged)
                stopSeekDrag(bar, target, dragged)
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                // 触摸被父容器/系统收走：不跳转，只把拖动状态与预览收回来
                if (strictStyle) bar.isPressed = false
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
private fun PlayerActivity.startSeekDrag() {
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
private fun PlayerActivity.stopSeekDrag(bar: SeekBar, target: Long, fromDrag: Boolean) {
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
 * 跳转入口。
 *
 * @param userInitiated 是否由**用户手势/按键**发起。必须由调用点如实声明：自动跳过自己
 *   调这个方法时传 `false`，否则它会被当成「用户想留在这段里」而把片段误标成已处理，
 *   真正该跳的片段就被吃掉了（26.10.22「乱跳」的成因之一，见 [SkipCancelPolicy]）。
 */
internal fun PlayerActivity.seekToPosition(position: Long, userInitiated: Boolean = true) {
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
internal fun PlayerActivity.seekToVideo(position: Long, userInitiated: Boolean = true) {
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
private fun PlayerActivity.rebuildDanmakuTimeline(position: Long): Boolean {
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
internal fun PlayerActivity.markSeekTarget(position: Long) {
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
internal fun PlayerActivity.isSeekSettlingInto(position: Int): Boolean {
    if (intendedSeekTargetMs < 0) return false
    if (android.os.SystemClock.elapsedRealtime() > seekSettleUntilMs) return false
    return Math.abs(position - intendedSeekTargetMs) <= SEEK_SETTLE_TOLERANCE_MS
}

/**
 * 进度条时间文案：`00:31 / 01:43`，有可跳片段时补一个括号 `00:31 / 01:43 (1:34)`。
 *
 * 括号里是**扣掉可跳片段之后的时长**（[OptionalFeatures.SegmentOverlay.savedMs]），不是"还剩多久"：用户在进度条
 * 上看的是"这片刻完广告实际多长"，跳完之后自己看到的片子就是括号里那个数。
 */
private fun PlayerActivity.formatProgressText(positionMs: Int): String {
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
private fun PlayerActivity.updateProgressText(positionMs: Int) {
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
internal fun PlayerActivity.refreshProgressText() {
    if (!hasBound_text_progress) return
    if (isLiveMode) return
    updateProgressText(seekbar_progress.progress)
}
