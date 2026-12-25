package com.RobinNotBad.BiliClient.activity.player

import android.content.pm.PackageManager
import android.graphics.Matrix
import android.os.Build
import android.util.DisplayMetrics
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.StrictPlayerArc
import com.RobinNotBad.BiliClient.player.StrictPlayerArcHost
import com.RobinNotBad.BiliClient.player.PlayerUiSwitch
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerDisplayModePolicy
import com.RobinNotBad.BiliClient.player.PlayerSoftwareRotatePolicy
import com.RobinNotBad.BiliClient.player.TextureFilterPolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryZoomPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.view.PaddingSettings
import com.RobinNotBad.BiliClient.util.view.ScreenCalibration
import com.RobinNotBad.BiliClient.util.view.ScreenBand
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import kotlin.math.abs

/**
 * 「显示方式」设置现在是否要求用 TextureView。
 *
 * 存档是**字符串**（设置页「显示方式」按字符串写 `"TextureView"` / `"SurfaceView"`），
 * 以前这里按布尔读，`SharedPreferencesUtil` 把类型转换异常吞成默认值，于是这个开关从来没生效过。
 * 取值口径统一在 [PlayerDisplayModePolicy] 里（纯函数、有单测）。
 */
internal fun PlayerActivity.usesTextureView(): Boolean = PlayerDisplayModePolicy.useTextureView(
        SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DISPLAY, ""),
        Build.VERSION.SDK_INT
    )

/**
 * 给 TextureView 的画面加一个万分之一缩放的偏置（4.x 最近邻采样对策，见 [TextureFilterPolicy]）。
 *
 * 开关在设置页「播放器兼容 → 纹理线性过滤」，回播放页 onResume 重放一次即生效；
 * 关掉时把变换清回空，避免残留裁边。
 *
 * 可以整体覆盖纹理变换：软件旋屏只旋转根布局，纹理这一层没有别的变换要保留。
 */
internal fun PlayerActivity.applyTextureFilterBias() {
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

internal fun PlayerActivity.softwareRotate() {
    refreshScreenMetrics(swapIfSoftwareLandscape = true)

    if (isPrepared && !destroyed)
        runOnUiThread {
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
internal fun PlayerActivity.logRotateDecision(softwareRotateEnabled: Boolean) {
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
 * 「界面边距」与圆屏适配的内边距也在这里落到 `android.R.id.content`（与 BaseActivity 同一算法）。
 * 播放页不继承 BaseActivity，以前只有普通页面会收边距，播放器仍然贴着整屏显示（反馈 #662）。
 * 画面宽高是手算的，所以必须在扣除同一圈内边距**之后**再决定是否软件旋屏互换；只设 View padding
 * 而不更新 [screen_width]/[screen_height] 的话，画面仍按整屏居中并被裁掉一截。
 *
 * 只有软件旋屏横屏态才互换宽高（见 [softwareRotate]）；真旋转时系统已换过尺寸。
 */
internal fun PlayerActivity.refreshScreenMetrics(swapIfSoftwareLandscape: Boolean) {
    val displayMetrics = DisplayMetrics()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1)
        windowManager.defaultDisplay.getRealMetrics(displayMetrics)
    else windowManager.defaultDisplay.getMetrics(displayMetrics)
    val padding = PaddingSettings.readPercents()
    val profile = ScreenCalibration.current(this)
    val bandMode = ScreenBand.enabled(this, profile)
    val softwareLandscape = swapIfSoftwareLandscape &&
            screen_landscape &&
            SharedPreferencesUtil.getBoolean("dev_player_rotate_software", false)
    val explicitRound = if (SharedPreferencesUtil.contains(SettingsKeys.UI_ROUND))
        SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false) else null
    val arc = StrictPlayerArc.choose(strictStyle, !PlayerUiSwitch.isNewUiEnabled(),
        softwareLandscape || (Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode), profile, bandMode, explicitRound,
        { RoundScreenCompat.isRoundScreen(this) }, displayMetrics.widthPixels, displayMetrics.heightPixels, padding)
    findViewById<StrictPlayerArcHost>(R.id.bottom_buttons)?.configure(arc)
    val insets = if (profile == null) {
        RoundInsets.compute(
            displayMetrics.widthPixels,
            displayMetrics.heightPixels,
            padding.h,
            padding.top,
            padding.bottom,
            SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)
        )
    } else {
        // 按带适配开着时横向留白交给 [ScreenBand]：画面是 TextureView / SurfaceView，整棵子树豁免，
        // 允许铺满；控制栏按自己的纵向区间取 band。关掉时与从前一致，整页吃 safe()。
        val full = profile.safe(padding)
        if (bandMode) RoundInsets.Insets(0, full.top, 0, full.bottom) else full
    }
    if (bandMode) {
        findViewById<ViewGroup>(android.R.id.content)?.let { ScreenBand.install(it, this) }
    }
    applyPlayerContentPadding(insets)
    val size = PlayerScreenMetricsPolicy.viewportSize(
        displayMetrics.widthPixels,
        displayMetrics.heightPixels,
        insets,
        softwareLandscape
    )
    if (PlayerScreenMetricsPolicy.changed(screen_width, screen_height, size)) {
        Logu.d("screen", "屏幕尺寸更新 ${screen_width}x${screen_height} -> ${size.width}x${size.height}")
    }
    screen_width = size.width
    screen_height = size.height
    applySoftwareRotationLayout(size, softwareLandscape)
}

/**
 * 把界面边距设到内容容器上——与 BaseActivity 相同，只作用于子页面，不扩大窗口本身。
 *
 * 每次重算都显式写回四边（包括 0），否则用户在设置页把边距调回 0 后，重建页面前还会留着旧 padding。
 */
private fun PlayerActivity.applyPlayerContentPadding(insets: RoundInsets.Insets) {
    val content = findViewById<ViewGroup>(android.R.id.content) ?: return
    content.setPadding(insets.left, insets.top, insets.right, insets.bottom)
}

/** 尺寸与位置在首次进入、旋转、回前台和 Surface 重建时走同一口径。 */
private fun PlayerActivity.applySoftwareRotationLayout(
    viewport: PlayerScreenMetricsPolicy.Size,
    softwareLandscape: Boolean
) {
    val rootLayout = findViewById<ViewGroup>(R.id.root_layout) ?: return
    // 未使用软件旋屏时保留普通窗口自适应；由 90° 回到 0° 时恢复 XML 的 match_parent。
    if (!softwareLandscape && rootLayout.rotation == 0f) return
    val params = rootLayout.layoutParams
    val width = if (softwareLandscape) viewport.width else ViewGroup.LayoutParams.MATCH_PARENT
    val height = if (softwareLandscape) viewport.height else ViewGroup.LayoutParams.MATCH_PARENT
    if (params.width != width || params.height != height) {
        params.width = width
        params.height = height
        rootLayout.layoutParams = params
    }
    val transform = PlayerScreenMetricsPolicy.rootTransform(viewport, softwareLandscape)
    rootLayout.pivotX = 0f
    rootLayout.pivotY = 0f
    rootLayout.translationX = transform.translationXPx
    rootLayout.rotation = transform.degrees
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
internal fun PlayerActivity.reapplyVideoGeometry() {
    if (destroyed) return
    // findview() 在异步 inflate 回调里才跑，onResume 可能先到：布局还没就绪就先别动
    if (!hasBound_layout_video || !hasBound_layout_control) return
    refreshScreenMetrics(swapIfSoftwareLandscape = true)
    changeVideoSize()
}

/** 画面当前是否处于缩放状态。判据在 [PlayerZoomPolicy]，不要改读手势标志。 */
internal fun PlayerActivity.isVideoZoomed(): Boolean = PlayerZoomPolicy.isZoomed(layout_video.scaleX, layout_video.scaleY)

/**
 * 放大按钮：未放大时放大到 [PlayerZoomPolicy.BUTTON_SCALE]（2 倍），已放大时复原。
 *
 * 判据用 [isVideoZoomed]（画面真实比例），所以用户先用手势捏到 3 倍再点按钮，点的语义仍是
 * 「复原」——按钮图标也是按这个状态画的，两处不会各说各话。
 *
 * 设置里关掉「手势缩放」时整页缩放都不可用（手势链路根本没建），这里给一句提示后什么都不做：
 * 不给按钮单独开一条「关掉设置也能放大」的后门。
 */
internal fun PlayerActivity.toggleVideoZoom() {
    if (!hasBound_layout_video) return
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
internal fun PlayerActivity.refreshZoomIcon() {
    if (!hasBound_btn_zoom || !hasBound_layout_video) return
    val zoomed = isVideoZoomed()
    if (zoomIconZoomed == zoomed) return
    zoomIconZoomed = zoomed
    btn_zoom.setImageResource(if (zoomed) R.drawable.ic_player_zoom_on else R.drawable.ic_player_zoom)
}

/** 诊断开关：沿用「互动视频调试」，不新造开关。 */
internal fun PlayerActivity.zoomDiagOn(): Boolean = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_INTERACTION_DEBUG, false)

private fun PlayerActivity.zoomDiagVisibility(view: View): String = when (view.visibility) {
    View.VISIBLE -> "VISIBLE"
    View.GONE -> "GONE"
    View.INVISIBLE -> "INVISIBLE"
    else -> "UNKNOWN(${view.visibility})"
}

/** 设置里的存档值。显示方式取**原始字符串**：播放器读它用的是布尔，两者对不上时要看得见。 */
private fun PlayerActivity.zoomDiagSaved(): PlayerZoomDiagnostics.Saved = PlayerZoomDiagnostics.Saved(
        scaleEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true),
        displayValue = SharedPreferencesUtil.getString(SettingsKeys.PLAYER_DISPLAY, ""),
        doubleMoveEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DOUBLEMOVE, true),
    )

private fun PlayerActivity.zoomDiagSnapshot(): PlayerZoomDiagnostics.Snapshot = PlayerZoomDiagnostics.Snapshot(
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
internal fun PlayerActivity.zoomDiagOnGestureDown() {
    zoomDiagBranch = PlayerTouchBranch.NONE
    zoomDiagSwallowedBy = null
    zoomDiagLastMoveLogAt = 0L
    scaleGestureListener?.resetDiagCounters()
    val snapshot = zoomDiagSnapshot()
    PlayerZoomLastSnapshot.last = snapshot
    Logu.i("zoom_diag", PlayerZoomDiagnostics.downLine(zoomDiagSaved(), snapshot))
}

/** MOVE 按 800ms 节流：一次拖动只留几条，不刷屏。 */
internal fun PlayerActivity.zoomDiagLogMove() {
    if (!zoomDiagOn()) return
    val now = System.currentTimeMillis()
    if (zoomDiagLastMoveLogAt != 0L && now - zoomDiagLastMoveLogAt < zoomDiagMoveLogIntervalMs) return
    zoomDiagLastMoveLogAt = now
    Logu.i("zoom_diag", PlayerZoomDiagnostics.moveLine(zoomDiagSnapshot()))
}

/** 每轮手势结束只打一条摘要，并刷新给设置页读的快照。 */
internal fun PlayerActivity.zoomDiagOnGestureEnd() {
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
internal fun PlayerActivity.zoomDiagTraceState(reason: String) {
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

/**
 * 把画面按 [dx]/[dy] 移动，并夹回「放大后多出来的那部分」以内（边界算法见
 * [PlayerZoomPolicy.offsetLimit]）。
 *
 * [trackGesture] 传 false 时只夹取、不置 [gesture_moved]：缩放过程中边界会跟着变，
 * 需要重新夹一次，但那不是用户在拖画面。
 */
internal fun PlayerActivity.videoMoveBy(dx: Float, dy: Float, trackGesture: Boolean = true) {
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
internal fun PlayerActivity.clampVideoOffset() {
    videoMoveBy(0f, 0f, trackGesture = false)
    // 手势捏合到 1 倍或又放大，都会从这里过一遍，放大按钮的图标跟着换（反馈 #293）
    refreshZoomIcon()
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
internal fun PlayerActivity.rotaryZoom(event: MotionEvent): Boolean {
    // 开关关着：完全不改变现状（一次判断之外什么都不做，等价于没有这段代码）
    if (!com.RobinNotBad.BiliClient.util.OptionalFeatures.inputZoomEnabled(
            com.RobinNotBad.BiliClient.util.OptionalFeatures.INPUT_KIND_VIDEO
        )
    ) {
        return false
    }
    if (!hasBound_layout_video) return false
    if (!RotaryEventPolicy.isRotaryEvent(event.actionMasked, event.source)) {
        return false
    }
    // 画面被藏起来时（纯音频页等）没有可缩的对象
    if (layout_video.visibility != View.VISIBLE) return false
    if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_SCALE, true)) {
        return false
    }
    if (!PlayerLockPolicy.scaleAllowed(lockPhase)) return false
    if (hasBound_layout_card_bg && layout_card_bg.visibility == View.VISIBLE) {
        return false
    }
    val rawAxis = RotaryEventPolicy.rawScrollRatio(
        event.getAxisValue(MotionEvent.AXIS_SCROLL),
        event.getAxisValue(MotionEvent.AXIS_VSCROLL)
    )
    // 这一格没有滚动量（表冠转到头时有的机型报 0）：不消费
    if (rawAxis == 0f) return false
    val axis = com.RobinNotBad.BiliClient.util.OptionalFeatures.inputZoomAxis(rawAxis)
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

internal fun PlayerActivity.applyVideoScale(current: Float, target: Float): Boolean {
    if (target == current) return false
    layout_video.scaleX = target
    layout_video.scaleY = target
    // 边界半径随倍率变，先夹一次位移（内含 refreshZoomIcon），顺序与 toggleVideoZoom 一致
    clampVideoOffset()
    refreshZoomIcon()
    // 表冠也算「用户还在操作」，把控件自动隐藏的计时推后（同其它操作入口）
    if (hasBound_layout_control) autohideReset()
    return true
}
