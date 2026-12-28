package com.RobinNotBad.BiliClient.activity.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP
import com.RobinNotBad.BiliClient.player.LongPressSwitchPolicy
import com.RobinNotBad.BiliClient.player.PlayerDefaults
import com.RobinNotBad.BiliClient.player.PlayerSeekCancelHitPolicy
import com.RobinNotBad.BiliClient.player.PlayerSpeedLockPolicy
import com.RobinNotBad.BiliClient.player.PlayerSpeedPolicy
import com.RobinNotBad.BiliClient.player.SwipeSeekPlayheadPolicy
import com.RobinNotBad.BiliClient.player.clearLongPressSpeedLockOffer
import com.RobinNotBad.BiliClient.player.handleLongPressSpeedLockTouch
import com.RobinNotBad.BiliClient.player.markLongPressBoostStarted
import com.RobinNotBad.BiliClient.player.rejectSpeedLockChange
import com.RobinNotBad.BiliClient.player.shouldDeferLongPressSwitchForSpeedLock
import com.RobinNotBad.BiliClient.player.updateSpeedLockHint
import com.RobinNotBad.BiliClient.player.speedLockState
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.util.Haptics
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.UiText
import java.util.Locale
import kotlin.math.abs

internal fun PlayerActivity.refreshQuickScaleSettings() {
    scaleGestureDetector?.configureQuickScale(
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_QUICK_SCALE, true),
        PlayerQuickScaleHold.millis(SharedPreferencesUtil.getString(
            SettingsKeys.PLAYER_QUICK_SCALE_HOLD_MS, PlayerQuickScaleHold.DEFAULT))
    )
}

@SuppressLint("ClickableViewAccessibility")
internal fun PlayerActivity.setVideoGestures() {
    val levels = PlayerLevelGesture(this)
    val doubleTapSeekEnabled = SharedPreferencesUtil.getBoolean("player_doubletap_seek", false)
    swipeSeekEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SWIPE_SEEK, false)

    // 反馈 #479：双击判定只留这一条链路。以前 clickUI 还用自己记的时间戳再判一次，
    // 两套判据会对同一次点击给出不同结论（比如两下隔着大半个屏幕也算双击）；
    // 现在统一由 GestureDetector 认双击、副作用交给 scheduleDoubleTapAction 推迟执行，
    // 没开「双击快进」时它照样要认双击，所以这个检测器**无条件创建**。
    doubleTapGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
        private val slop = ViewConfiguration.get(this@setVideoGestures).scaledTouchSlop.toFloat()
        private var rejectDraggedTap = false
        private var secondX = 0f
        private var secondY = 0f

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
                MotionEvent.ACTION_DOWN -> {
                    secondX = e.x
                    secondY = e.y
                    rejectDraggedTap = scaleGestureDetector != null &&
                        !SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_QUICK_SCALE, true)
                }
                MotionEvent.ACTION_MOVE -> if (rejectDraggedTap) {
                    // 关掉单指缩放后，上下拖不再触发 onScale，但真拖动也不应落成暂停/快进。
                    val dx = e.x - secondX
                    val dy = e.y - secondY
                    if (dx * dx + dy * dy > slop * slop) cancelPendingDoubleTap()
                }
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
        refreshQuickScaleSettings()

        val doublemove_enabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DOUBLEMOVE, true)

        // 单指平移从这次落指计起，与画面此前已经移到哪里无关。
        val singlePan = PlayerSinglePan(ViewConfiguration.get(this).scaledTouchSlop.toFloat()) { dx, dy ->
            gesture_moved = true
            cancelPendingDoubleTap()
            videoMoveBy(dx, dy, trackGesture = false)
        }
        layout_control.setOnTouchListener { _, event ->
            // 缩放诊断（反馈 #128 / #102）：开关打开时才收集现场；关掉时只多一次
            // SharedPreferences 读取和几个字段赋值，不拼字符串、不打日志。
            val zoomDiag = zoomDiagOn()
            if (zoomDiag && event.actionMasked == MotionEvent.ACTION_DOWN) zoomDiagOnGestureDown()
            // task-14 ②③：点弹幕空降 / 长按后纵向划切视频，先于缩放与横滑判定处理。
            if (handlePlayerTouchExtras(event)) {
                singlePan.cancel()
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
            if (gesture_scaling || scaleGestureDetector!!.quickDragRejected) cancelPendingDoubleTap()

            if (!gesture_scaled && gesture_scaling) gesture_scaled = true

            val adjusting = levels.onTouch(event)
            when (action) {
                MotionEvent.ACTION_MOVE -> {
                    if (singleTouch) {
                        if (gesture_scaling) {
                            singlePan.cancel()
                            videoMoveBy(0f, 0f, trackGesture = false)
                            if (zoomDiag) {
                                zoomDiagBranch = PlayerTouchBranch.SCALE
                                zoomDiagLogMove()
                            }
                        } else {
                            // 诊断要知道横滑门闸有没有吃掉这次 MOVE，所以先把结果存下来再判。
                            // 语义与原来的短路写法完全一致：只在「这一轮没在捏合」时才调它。
                            val seekHandled = adjusting || handleSwipeSeekTouch(event)
                            val canPan = !seekHandled && doublemove_enabled && isVideoZoomed() &&
                                !onLongClick && !PlayerLockPolicy.isLocked(lockPhase)
                            val dragging = if (canPan) singlePan.move(event.x, event.y) else {
                                singlePan.cancel()
                                false
                            }
                            if (zoomDiag) {
                                zoomDiagBranch = when {
                                    seekHandled -> PlayerTouchBranch.SWIPE_SEEK
                                    dragging -> PlayerTouchBranch.DRAG
                                    else -> PlayerTouchBranch.NONE
                                }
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
                        singlePan.begin(event.x, event.y)
                        handleSwipeSeekTouch(event)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    singlePan.cancel()
                    handleSwipeSeekTouch(event) // 第二根手指接管后，本轮不再提交单指 seek。
                    if (doubleTouch) {
                        previousX = (event.getX(0) + event.getX(1)) / 2
                        previousY = (event.getY(0) + event.getY(1)) / 2
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (doubleTouch) {
                        val index = event.actionIndex
                        val remaining = if (index == 0) 1 else 0
                        singlePan.begin(event.getX(remaining), event.getY(remaining))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    singlePan.cancel()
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
            if (!levels.onTouch(motionEvent)) handleSwipeSeekTouch(motionEvent)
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
            !isLiveMode && !externalAudioSpeedLocked && !speedLockState.active
        ) {
            if (!onLongClick && !gesture_click_disabled) {
                hidecon.run()
                // #61：倍率来自设置页，每次长按重读（改完即生效），默认 3.0 与改造前一致
                val boostSpeed = longPressSpeed()
                if (applySpeedToExternalAudio(boostSpeed)) {
                    vodRouting.audioFollower?.reset()
                    ijkPlayer?.setSpeed(boostSpeed)
                    danmakuManager?.setSpeed(boostSpeed)
                    text_speed.text = PlayerLongPressPolicy.labelOf(boostSpeed)
                } else {
                    return@setOnLongClickListener false
                }
                // task-14 ④：长按提示尺寸可调（80%~150%），且长按会先 hidecon 把控制层与左列藏掉，
                // 将 text_speed 临时停靠到 lock_holder，确保无论倍速按钮摆在哪一区甚至未摆进布局，都能看到提示。
                applyLongPressHintScale()
                parkSpeedHintForLongPress()
                onLongClick = true
                markLongPressBoostStarted(boostSpeed)
                Logu.v("gesture", "longclick_down speed=$boostSpeed")
                return@setOnLongClickListener true
            }
            return@setOnLongClickListener false
        }
        false
    }
}

internal fun PlayerActivity.autohideReset() {
    layout_control.removeCallbacks(hidecon)
    if (!touchingOpenGroup) layout_control.postDelayed(hidecon, 4000)
}

/**
 * 单击：收放控制栏。**不再兼职判双击**（反馈 #479）。
 *
 * 双击只由 [doubleTapGestureDetector] 识别（副作用统一推迟到 [scheduleDoubleTapAction]），
 * 这里要是再按自己的时间戳判一次，就变成两套判据：一次「看着像双击」的点击会被两处
 * 各判一次，结论还可能相反——那正是双击暂停与双击后拖动缩放互相打架的来源。
 */
internal fun PlayerActivity.clickUI() {
    if (layout_top.visibility == View.GONE) showconImpl()
    else {
        // 新版：单击属于用户主动收起，暂停时也得收得掉（常驻只针对自动隐藏）。
        newPlayerUi?.requestManualHide()
        hidecon.run()
    }
}

private fun PlayerActivity.handleDoubleTapAction() {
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
            else playerResume(fromUser = true)
            showconImpl()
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
internal fun PlayerActivity.scheduleDoubleTapAction(tapX: Float?) {
    cancelPendingDoubleTap()
    doubleTapDueAt = android.os.SystemClock.uptimeMillis() + ViewConfiguration.getDoubleTapTimeout()
    val runnable = Runnable {
        pendingDoubleTap = null
        if (tapX == null) {
            handleDoubleTapAction()
            return@Runnable
        }
        if (ijkPlayer == null || !isPrepared || isLiveMode) return@Runnable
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
                val duration = video_all.toLong()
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
internal fun PlayerActivity.cancelPendingDoubleTap() {
    pendingDoubleTap?.let { mainHandler?.removeCallbacks(it) }
    pendingDoubleTap = null
}

/**
 * 缩放到上下限时的提示（反馈 #479）。
 *
 * 震动在 [Haptics] 里做，这里只判开关；日志不管开关都打，方便 logcat 核对 400ms 节流。
 */
private fun PlayerActivity.onZoomBoundaryHint(boundary: PlayerZoomPolicy.Boundary) {
    Logu.d("zoom", "boundary " + boundary.name)
    // 默认关，与设置页 PlayerSettingsGroups.zoomBoundaryHint 的默认值必须一致
    if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_ZOOM_BOUNDARY_HINT, false)) return
    Haptics.tick()
}

@SuppressLint("SetTextI18n")
internal fun PlayerActivity.showconImpl() {
    // 锁定期间控制栏必须整体保持隐藏，任何「显示控制栏」的路径都在这里被挡掉
    if (PlayerLockPolicy.isLocked(lockPhase)) return
    statusStrip?.setCollapsed(false)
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
    batteryUi.refreshDisplay()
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

internal fun PlayerActivity.showLoadingSpeed() {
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
internal fun PlayerActivity.defaultOrientationMode(): String = if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_AUTOLANDSCAPE, false) ||
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_LANDSCAPE, false)
    ) SettingsKeys.PLAYER_DEFAULT_ORIENTATION_LANDSCAPE
    else SettingsKeys.PLAYER_DEFAULT_ORIENTATION_PORTRAIT

/**
 * 「按视频分辨率选择」：等拿到真实视频宽高后判一次方向。
 *
 * 只判一次（[autoOrientationApplied]）——本方法会被 `onConfigurationChanged` 再次调到，
 * 转屏后重新判定会来回抖；用户手动旋转也不该被拽回来。
 */
private fun PlayerActivity.applyAutoOrientationIfNeeded(videoWidth: Int, videoHeight: Int) {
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
internal fun PlayerActivity.applyDefaultSpeed() {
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
internal fun PlayerActivity.applySpeed(raw: Float, persist: Boolean = false) {
    // 锁定 3X 时所有入口（滑条、自定义输入、重建播放器后的恢复等）都只能得到 3.0。
    val speed = PlayerSpeedLockPolicy.speedFor(speedLockState, raw)
    // 外挂音轨已锁 1x（旧系统或不支持变速的设备）时拒绝非 1x：视频、弹幕、状态与文案都不能先跑。
    if (!applySpeedToExternalAudio(speed)) return
    currentSpeed = speed
    val label = PlayerSpeedPolicy.label(speed)
    text_speed.text = label
    text_newspeed.text = label
    vodRouting.audioFollower?.reset()
    ijkPlayer?.setSpeed(speed)
    danmakuManager?.setSpeed(speed)
    if (persist && !speedLockState.active) {
        SharedPreferencesUtil.putFloat(SettingsKeys.PLAYER_LAST_SPEED, speed)
    }
}

/**
 * 按滑条当前档位重新应用到播放器与弹幕。
 *
 * 重建播放器（切清晰度 / 切听视频 / 重试）后会再次走 `onPrepared`，此时必须沿用本次会话里
 * 用户选的倍速，否则会掉回 1x —— 原实现就是这样（滑条还显示着别的值，属于隐性不一致）。
 */
internal fun PlayerActivity.applySpeedFromSeekbar() {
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
internal fun PlayerActivity.showSpeedInputDialog(initialText: String = PlayerSpeedPolicy.inputText(currentSpeed)) {
    // 直播没有倍速概念；外挂音轨已被锁 1x（旧系统或不支持变速的设备）时也别让用户白填一遍。
    if (isLiveMode) return
    if (speedLockState.active) {
        rejectSpeedLockChange()
        return
    }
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
private fun PlayerActivity.longPressSpeed(): Float = PlayerLongPressPolicy.fromStored(
        SharedPreferencesUtil.getString(PlayerLongPressPolicy.KEY, PlayerLongPressPolicy.DEFAULT_STORED)
    )

internal fun PlayerActivity.changeVideoSize() {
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

    if (RoundScreenCompat.isPlayerRoundVideoFitEnabled()) {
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

/**
 * 左右滑动控制进度（横向滑动快进/快退）。返回 true 表示事件已被滑动进度消费。
 * 仅在开启设置、未缩放视频、非直播、已准备就绪且**没有按住长按加速**时生效。
 */
internal fun PlayerActivity.handleSwipeSeekTouch(event: MotionEvent): Boolean {
    // 缩放状态取画面的实际比例，不读 gesture_scaled（那个标志在 ACTION_UP 就复位，
    // 捏合放大松手后会把调进度重新放行——26.10.20 修的正是这个）。
    // 长按加速期间同理：按住时不消费横滑，松手（含 ACTION_CANCEL）后自动恢复。
    val seekAllowed = PlayerSwipeSeekPolicy.isSeekAllowed(
        swipeSeekEnabled, isPrepared, isLiveMode, ijkPlayer != null,
        layout_video.scaleX, layout_video.scaleY, onLongClick
    )
    if (!seekAllowed || event.pointerCount != 1 || event.actionMasked == MotionEvent.ACTION_CANCEL ||
        layout_control.width <= 0
    ) {
        val consumed = swipeSeekActive
        cancelSwipeSeekIfActive()
        return consumed
    }

    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            swipeSeekStartX = event.x
            swipeSeekArmed = true
            swipeSeekActive = false
            // 反馈 #449：每条手势都从「没取消」开始，胶囊等真正激活横滑时才出现
            swipeSeekCancelled = false
            // 拖动是"相对起点 + 位移"，起点用 video_now 即可，不必为了几十毫秒的精度在主线程上摸 native 锁
            swipeSeekStartPos = video_now.toLong()
            return false
        }
        MotionEvent.ACTION_MOVE -> {
            if (!swipeSeekArmed) return false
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
                swipeSeekDamped = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SEEK_DAMPING, true)
                gesture_click_disabled = true
                // 新版：滑动空降开始时收起控件也是用户主动行为，暂停时同样要收。
                newPlayerUi?.requestManualHide()
                hidecon.run()
                swipe_seek_overlay.visibility = View.VISIBLE
                // 反馈 #449：横滑一开始就把底部中央的「取消」胶囊摆出来
                swipeSeekCancelled = false
                seek_cancel_hint.setText(R.string.player_seek_cancel)
                seek_cancel_hint.visibility = View.VISIBLE
                // 横滑的底部取消胶囊优先；3X 常驻胶囊先让位，横滑收掉后再按锁定状态恢复。
                updateSpeedLockHint()
                Logu.d("seek", "swipe active start=" + swipeSeekStartPos)
            }
            if (swipeSeekActive) {
                val duration = video_all.toLong()
                updateSwipeSeekCancelState(event.rawX, event.rawY)
                val target = if (swipeSeekCancelled) swipeSeekStartPos else surfaceSeekTarget(event.x, duration)
                Logu.d("seek", "swipe move deltaX=" + deltaX + " target=" + target + " cancelled=" + swipeSeekCancelled)
                seekbar_progress.progress = target.toInt()
                updateSwipeSeekOverlay(target, duration)
                return true
            }
            return false
        }
        MotionEvent.ACTION_UP -> {
            swipeSeekArmed = false
            if (swipeSeekActive) {
                // UP 可与最后一帧 MOVE 不同；用抬手处命中取消区/计算最终落点。
                updateSwipeSeekCancelState(event.rawX, event.rawY)
                val cancelled = swipeSeekCancelled
                val duration = video_all.toLong()
                val target = surfaceSeekTarget(event.x, duration)
                if (cancelled) {
                    MsgUtil.showMsg(UiText.of(getString(R.string.player_seek_cancelled)))
                } else if (duration > 0L && !destroyed) {
                    seekToPosition(target)
                    Logu.d("seek", "swipe commit target=" + target)
                }
                // 等 seek 更新 video_now 后再收浮层：暂停时也能立即显示最终落点。
                cancelSwipeSeekIfActive()
                autohideReset()
                return true
            }
            return false
        }
    }
    return false
}

private fun PlayerActivity.surfaceSeekTarget(x: Float, duration: Long): Long =
    PlayerSwipeSeekScalePolicy.targetMs(swipeSeekStartPos, x - swipeSeekStartX, layout_control.width.toFloat(),
        duration, swipeSeekScale, swipeSeekDamped)

private fun PlayerActivity.parkSpeedHintForLongPress() {
    if (!hasBound_text_speed || !hasBound_lock_holder) return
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

internal fun PlayerActivity.unparkSpeedHintAfterLongPress() {
    if (!hasBound_text_speed || !hasBound_lock_holder) return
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

private fun View.isAttachedToWindowCompat(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) isAttachedToWindow else windowToken != null

/**
 * 结束长按加速，恢复用户选中的倍速与文案。
 *
 * **ACTION_UP 与 ACTION_CANCEL 都要调用**：长按加速期间横滑不再消费（见 [PlayerSwipeSeekPolicy]
 * 的 longPressBoost 门闸），若触摸被父容器/失焦 CANCEL 后 `onLongClick` 卡在 true，
 * 滑动调进度会被永久拦掉、播放速度也停在长按倍速上。
 */
internal fun PlayerActivity.endLongPressBoost() {
    if (!onLongClick) return
    onLongClick = false
    // 反馈 #287：还回去的是用户真正选的那个倍速，不一定是滑条档位（可能是 1.37）。
    applySpeed(currentSpeed)
    unparkSpeedHintAfterLongPress()
    text_speed.visibility = if (!isLiveMode && !isAudioOnlyMode) View.VISIBLE else View.GONE
    clearLongPressSpeedLockOffer()
}

/**
 * 长按提示（text_speed）按设置里的百分比缩放。
 *
 * 每次长按重读存档（改完即生效），脏值/缺失由 [LongPressSwitchPolicy.hintScale] 回默认 1.0。
 */
private fun PlayerActivity.applyLongPressHintScale() {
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
private fun PlayerActivity.handlePlayerTouchExtras(event: MotionEvent): Boolean {
    // 缩放诊断（反馈 #128 / #102）：这两个分支跑在缩放判定之前，谁把事件抢走了要留痕，
    // 否则「捏合没反应」在日志里看不出是被前一个分支吞掉的。只是字段赋值，不影响返回值。
    if (handleLongPressSpeedLockTouch(event)) {
        zoomDiagSwallowedBy = PlayerTouchBranch.SPEED_LOCK_CAPSULE
        return true
    }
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
private fun PlayerActivity.handleLongPressSwitchTouch(event: MotionEvent): Boolean {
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
            if (direction == LongPressSwitchPolicy.PREVIOUS &&
                shouldDeferLongPressSwitchForSpeedLock(
                    rawX = event.rawX,
                    rawY = event.rawY,
                    dyPx = event.y - longPressSwitchStartY,
                )
            ) return false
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

/** 收掉可能残留的滑动进度浮层；浮层与标志都不存在时不动 UI。 */
private fun PlayerActivity.cancelSwipeSeekIfActive() {
    swipeSeekArmed = false
    if (!swipeSeekActive && swipe_seek_overlay.visibility != View.VISIBLE) return
    swipeSeekActive = false
    seekbar_progress.progress = video_now
    newPlayerUi?.syncProgress()
    swipe_seek_overlay.visibility = View.GONE
    // 反馈 #449：作废标志与「取消」胶囊一起收，否则下一次横滑会带着上一轮的取消态进来
    swipeSeekCancelled = false
    seek_cancel_hint.visibility = View.GONE
    updateSpeedLockHint()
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
private fun PlayerActivity.updateSwipeSeekCancelState(rawX: Float, rawY: Float) {
    val overHint = seek_cancel_hint.visibility == View.VISIBLE &&
        isTouchOnCapsule(seek_cancel_hint, rawX, rawY)
    if (overHint == swipeSeekCancelled) return
    swipeSeekCancelled = overHint
    seek_cancel_hint.setText(if (overHint) R.string.player_seek_cancel_release else R.string.player_seek_cancel)
    Logu.d("seek", "swipe cancel hint over=" + overHint)
}

/**
 * 屏幕坐标 ([rawX], [rawY]) 是否压在底部胶囊**画出来的那块**上。
 *
 * 胶囊矩形是窗口坐标，触摸点是屏幕坐标，两者之差就是窗口在屏幕上的原点——
 * 用 `decorView` 的位置取它（DecorView 恒在窗口原点，窗口内边距落在内容视图上，不会带偏）。
 * 这样命中区跟着窗口走，与胶囊真正被画出来的位置一致，不受状态栏 / 挖孔 / 悬浮窗影响。
 * 横滑「取消」与长按 3X 的锁定胶囊共用这套坐标口径。
 */
internal fun PlayerActivity.isTouchOnCapsule(capsule: View, rawX: Float, rawY: Float): Boolean {
    if (!capsule.getGlobalVisibleRect(swipeSeekCancelRect)) return false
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
 * 长按 3X 向下拖向胶囊时，判断手指是否还在「可能落到胶囊上」的走廊里：
 * 横向放宽 [extraPx]，纵向只要求还没越过胶囊下沿（上面整段都要让路，否则半路就先触发切上一条）。
 * 超过下沿或横向移出走廊后返回 false，让原有「长按后纵向划切视频」继续接管。
 */
internal fun PlayerActivity.isRawPointWithinSpeedLockReach(
    capsule: View,
    rawX: Float,
    rawY: Float,
    extraPx: Float,
): Boolean {
    if (!capsule.getGlobalVisibleRect(swipeSeekCancelRect)) return false
    val decorView = window?.decorView ?: return false
    decorView.getLocationOnScreen(swipeSeekWindowOrigin)
    val left = swipeSeekCancelRect.left + swipeSeekWindowOrigin[0] - extraPx
    val right = swipeSeekCancelRect.right + swipeSeekWindowOrigin[0] + extraPx
    val bottom = swipeSeekCancelRect.bottom + swipeSeekWindowOrigin[1] + extraPx
    return rawX >= left && rawX <= right && rawY <= bottom
}

/**
 * 横划浮层中排进度条的配色：轨道半透明、填充实色，圆角取条高的一半（胶囊条）。
 *
 * 颜色走播放器皮肤属性 ?attr/playerOnSurface（M3 与「经典」两套风格各有一份取值），
 * 不写死白色——「经典」风格在浅色主题下配的是浅底，白条会看不见。
 */
internal fun PlayerActivity.styleSwipeSeekBar() {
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
private fun PlayerActivity.keepSwipeSeekOverlayClearOfHint() {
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
private fun PlayerActivity.updateSwipeSeekOverlay(targetMs: Long, durationMs: Long) {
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
 * 浮层开着时才刷新竖线：关着时每 250ms 算一次位置纯属浪费
 * （progressChange 的闭包里拿不到 Activity 的绑定引用，所以这段判断单独成函数）。
 */
internal fun PlayerActivity.refreshSwipeSeekPlayheadIfVisible() {
    if (!this.hasBound_swipe_seek_overlay) return
    if (swipe_seek_overlay.visibility != View.VISIBLE) return
    updateSwipeSeekPlayhead(video_all.toLong())
}

private fun PlayerActivity.updateSwipeSeekPlayhead(durationMs: Long) {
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
