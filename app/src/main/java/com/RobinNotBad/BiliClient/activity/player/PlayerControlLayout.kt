package com.RobinNotBad.BiliClient.activity.player

import android.app.Activity
import androidx.core.content.ContextCompat
import androidx.core.view.ancestors
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.text.SpannableString
import android.text.Spanned
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.MIRROR_SYNC_INTERVAL_MS
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity.Companion.SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.player.PlayerTopbarLayout
import com.RobinNotBad.BiliClient.player.PlayerStatusStrip
import com.RobinNotBad.BiliClient.player.PlayerButtonSlots
import com.RobinNotBad.BiliClient.player.PlayerButtons
import com.RobinNotBad.BiliClient.player.PlayerCardChromePolicy
import com.RobinNotBad.BiliClient.player.PlayerLivePolicy
import com.RobinNotBad.BiliClient.player.PlayerNewUiController
import com.RobinNotBad.BiliClient.player.PlayerSeekStepPolicy
import com.RobinNotBad.BiliClient.player.PlayerSideStripPolicy
import com.RobinNotBad.BiliClient.player.PlayerSlider
import com.RobinNotBad.BiliClient.player.PlayerSpeedLockPolicy
import com.RobinNotBad.BiliClient.player.PlayerSurfaceBinder
import com.RobinNotBad.BiliClient.player.PlayerSurfaceRebindPolicy
import com.RobinNotBad.BiliClient.player.SurfaceLossAction
import com.RobinNotBad.BiliClient.player.SurfaceLossRecoveryPolicy
import com.RobinNotBad.BiliClient.player.PlayerUiLayout
import com.RobinNotBad.BiliClient.player.PlayerUiSwitch
import com.RobinNotBad.BiliClient.player.SurfaceReattachAction
import com.RobinNotBad.BiliClient.player.TextureFilterPolicy
import com.RobinNotBad.BiliClient.player.cancelSpeedLock
import com.RobinNotBad.BiliClient.player.rejectSpeedLockChange
import com.RobinNotBad.BiliClient.player.updateSpeedLockHint
import com.RobinNotBad.BiliClient.player.speedLockState
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.RobinNotBad.BiliClient.ui.widget.MarqueeTextView
import com.RobinNotBad.BiliClient.ui.widget.RadiusBackgroundSpan
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.view.CardScrimLayout
import com.google.android.material.R as MaterialR

/** 严格 M3 风格（见 [UiStyle]）。播放器拆成多个文件后，各 helper 也要读这一档。 */
internal val PlayerActivity.strictStyle: Boolean get() = UiStyle.isStrict()

/** 槽位布局和容量计算都接收 dp，统一按当前窗口的严格档尺寸换算。 */
internal val PlayerActivity.sideCellDp: Float
    get() = if (strictStyle) resources.getDimension(R.dimen.strict_player_side_button_size) / resources.displayMetrics.density else 28f

/** 严格 M3 底栏专用按钮尺寸（比侧栏及通用按钮紧凑，降低底栏占位）。 */
private val PlayerActivity.strictBottomCellDp: Float
    get() = resources.getDimension(R.dimen.strict_player_bottom_button_size) / resources.displayMetrics.density

private val PlayerActivity.strictBottomIconDp: Float
    get() = resources.getDimension(R.dimen.strict_player_bottom_icon_size) / resources.displayMetrics.density

internal fun PlayerActivity.findview() {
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
    // 严格档让波形和进度条共用固定主色。
    if (!strictStyle) applyCoverTint()
    swipe_seek_overlay = findViewById(R.id.swipe_seek_overlay)
    swipe_seek_text = findViewById(R.id.swipe_seek_text)
    swipe_seek_delta = findViewById(R.id.swipe_seek_delta)
    swipe_seek_bar = findViewById(R.id.swipe_seek_bar)
    swipe_seek_bar_fill = findViewById(R.id.swipe_seek_bar_fill)
    swipe_seek_playhead = findViewById(R.id.swipe_seek_playhead)
    styleSwipeSeekBar()
    seek_cancel_hint = findViewById(R.id.seek_cancel_hint)
    seek_cancel_hint.alpha = PlayerSpeedLockPolicy.LOCKED_ALPHA
    loading_text0 = findViewById(R.id.loading_text0)
    loading_text1 = findViewById(R.id.loading_text1)
    text_title = findViewById(R.id.text_title)
    (text_title as? MarqueeTextView)?.keepMarqueeOnFocusLoss = true
    text_volume = findViewById(R.id.showsound)
    layout_volume = findViewById(R.id.layout_volume)
    seekbar_volume = findViewById(R.id.seekbar_volume)
    text_volume_title = findViewById(R.id.text_volume_title)
    text_newvolume = findViewById(R.id.text_newvolume)
    layout_video = findViewById(R.id.videoArea)
    bindDanmakuView()
    statusStrip = PlayerStatusStrip(layout_top)
    batteryUi.bindDisplay()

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
    PlayerSubtitleClearance.bind(text_subtitle, findViewById(R.id.speed_lock_hint))
    text_audio_title = findViewById(R.id.audio_title)
    text_audio_subtitle = findViewById(R.id.audio_subtitle)

    btn_video_info = findViewById(R.id.video_info_btn)
    // 复用编辑器图标，但视频上方不随亮色主题变深。
    btn_video_info.setColorFilter(ContextCompat.getColor(this, R.color.overlay_icon))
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
    btn_cast = findViewById(R.id.btn_cast)
    action_card = findViewById(R.id.action_card)
    action_card_title = findViewById(R.id.action_card_title)
    action_card_options = findViewById(R.id.action_card_options)
    batteryUi.bindBanner(screen_round)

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
    if (strictStyle) {
        PlayerSlider.applyTo(seekbar_speed)
        PlayerSlider.applyTo(seekbar_volume)
        btn_control.layoutParams = btn_control.layoutParams.apply {
            width = resources.getDimensionPixelSize(R.dimen.strict_player_bottom_button_size)
            height = width
        }
        seek_cancel_hint.setBackgroundResource(R.drawable.strict_player_action)
        seek_cancel_hint.setTextColor(ThemeAttrs.color(this, MaterialR.attr.colorPrimary))
        findViewById<TextView>(R.id.speed_lock_hint).setBackgroundResource(R.drawable.strict_player_action)
        findViewById<TextView>(R.id.speed_lock_hint).setTextColor(ThemeAttrs.color(this, MaterialR.attr.colorPrimary))
        text_title?.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_title_small))
        text_progress.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.strict_body_small))
        setSubtitleBottomMargin(PlayerActivity.SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP)
    }
    isolateSharedBackgrounds(findViewById(R.id.root_layout))
    initButtonSlots()
    // 新版播放器把弹幕视口收进视频画面。设计稿的顶栏 / 底栏渐变要压在弹幕之上，但弹幕是
    // 独立 Surface，普通 View 盖不住它（「更多」面板同样只能靠 hide() 绕开），所以只能让
    // 弹幕本身不出画面。画面一变（换视频、捏合、圆/方屏切换）就重新对齐一次。
    layout_video.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyNewUiDanmakuViewport() }

    // 字幕字号来自设置页，这里先按存档刷一次；之后每次 onResume 再刷（改完设置返回即生效）
    subtitleController.refreshTextSize()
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
private fun PlayerActivity.isolateSharedBackgrounds(root: View?) {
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
private fun PlayerActivity.initButtonSlots() {
    // 圆屏判定必须先落到 screen_round 上：新版控制器把屏形固化进构造参数
    // （尺寸、半径、弧进度全按它算，构造后不再更新），而 onCreate 里 screen_round
    // 的赋值在 initButtonSlots 之后，不在这里补读一次就会拿到默认的 false，
    // 于是圆屏手表按方屏布局摆按钮，底栏（y=252dp）直接掉到屏幕外。
    screen_round = RoundScreenCompat.isRoundModeEnabled(this)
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
                    PlayerButtons.SUBTITLE -> subtitleController.isEnabled
                    PlayerButtons.AUTO_NEXT -> auto_next_enabled
                    PlayerButtons.LOOP -> loop_enabled
                    else -> false
                }
            },
            // 弹幕画在独立 surface 上，遮罩压不住它：面板开着就先把它藏起来。
            // 面板是模态的（设计稿里点格子或点空白才关），顺带把 4 秒自动隐藏停掉，否则面板会自己消失。
            {
                shown ->
                danmakuChoice.panelOpen = shown
                refreshDanmakuDrawing()
                if (shown) layout_control.removeCallbacks(hidecon)
                else if (!PlayerLockPolicy.isLocked(lockPhase)) autohideReset()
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
            this::cancelTimelineDrag,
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
    if (strictStyle) PlayerSlider.applyTo(seekbar_progress)
    val slots = PlayerButtonSlots(this, button_pool) { key -> buttonViewById(key) }
    val sideIcon = if (strictStyle) {
        resources.getDimension(R.dimen.strict_player_side_icon_size) / resources.displayMetrics.density
    } else {
        sideCellDp
    }
    slots.bind(
        PlayerUiLayout.Region.LEFT, left_column_slots, left_group_scroll, left_group_slots,
        sideCellDp, sideCellDp, sideIcon, sideIcon,
        if (strictStyle) PlayerButtonSlots.IconAlign.CENTER else PlayerButtonSlots.IconAlign.START
    )
    slots.bind(
        PlayerUiLayout.Region.RIGHT, right_column_slots, right_group_scroll, right_group_slots,
        sideCellDp, sideCellDp, sideIcon, sideIcon,
        if (strictStyle) PlayerButtonSlots.IconAlign.CENTER else PlayerButtonSlots.IconAlign.END
    )
    // 底栏保留横向滚动，窄屏可滑到两侧的全部槽位。
    val bottomWidth = if (strictStyle) strictBottomCellDp else 32f
    val bottomHeight = if (strictStyle) strictBottomCellDp else 37f
    val iconWidth = if (strictStyle) strictBottomIconDp else bottomWidth
    val iconHeight = if (strictStyle) strictBottomIconDp else bottomHeight
    val gap = if (strictStyle) 2f else 3f
    slots.bind(
        PlayerUiLayout.Region.BOTTOM_LEFT, bottom_left_slots, bottom_group_scroll, bottom_group_slots,
        bottomWidth, bottomHeight, iconWidth, iconHeight, marginHorizontalDp = gap
    )
    slots.bind(
        PlayerUiLayout.Region.BOTTOM_RIGHT, bottom_right_slots, bottom_group_scroll, bottom_group_slots,
        bottomWidth, bottomHeight, iconWidth, iconHeight, marginHorizontalDp = gap
    )
    buttonSlots = slots
    slots.onGroupClick = { autohideReset() }
    // 展开/收起组会改变两侧列高，中线要重新对齐，展开条的层级与可用宽度也要跟着调整。
    slots.onLayoutChanged = {
        alignLeftControlToRight()
        applyLeftControlOrder()
        updateSideGroupStripMaxWidths()
    }
    applyPlayerButtonLayout()
    updateSideGroupStripMaxWidths()
    // 格数按这台机器实际放得下几格来算（反馈 #453）：顶部标题栏与底栏都是 wrap_content，
    // 首帧高度还是 0，所以放到 button_pool 的 post 里量一次；量到就写缓存并重摆一次。
    if (!capacityResolved) button_pool.post { resolveButtonCapacities() }
}

/**
 * 新版底栏的清晰度槽位显示文字（设计稿画的是「720P」，不是那个三横线图标）。
 * 取当前 qn 在 [qnStrList] 里的名字，只留分辨率那一段（「1080P 高清」→「1080P」）。
 */
private fun PlayerActivity.currentQualityLabel(): String? {
    val online = isOnlineVideo && !isLiveMode && !isAudioOnlyMode
    val qn = if (online) actualVodQuality() else currentQuality
    if (qn <= 0) return null
    val index = qnValueList?.indexOf(qn) ?: -1
    return qnStrList?.getOrNull(index)?.substringBefore(' ')?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (online) com.RobinNotBad.BiliClient.player.DashRoutingPolicy.qnName(qn, vodRouting.heights[qn] ?: 0) else null
}

internal fun PlayerActivity.applyPlayerButtonLayout() {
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
    // 可选功能往旧右列补自己的工具（公开构建里是 no-op）；必须在 slots.render 之后，
    // 否则下一次重摆又会把它清掉。
    OptionalFeatures.refreshPlayerToolbar(this)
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
private fun PlayerActivity.resolveButtonCapacities() {
    if (capacityResolved) return
    if (!hasBound_layout_top) return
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
            if (vertical) PlayerUiLayout.capacityFor(region, availableHeightDp, sideCellDp)
            else region.capacity
        SharedPreferencesUtil.putInt(PlayerUiLayout.capacityCacheKey(region), capacity)
        Logu.d(
            "slots",
            "capacity " + region.name + "=" + capacity +
                if (vertical) " available=${availableHeightDp}dp cell=${sideCellDp}dp"
                else " 横向滚动，不裁"
        )
    }
    capacityResolved = true
    applyPlayerButtonLayout()
    // 窄屏的横向滚动条默认停在最左侧，自定义左侧三键时播放键会落在首屏外。
    if (strictStyle) {
        val scroll = findViewById<HorizontalScrollView>(R.id.bottom_scroll)
        scroll.post {
            scroll.scrollTo(btn_control.left + (btn_control.width - scroll.width) / 2, 0)
        }
    }
}

/**
 * 锁定期间把锁定按钮搬到 root 层的 [lock_holder]。
 *
 * 右列与底部两区的槽位在 `control_layout` 里面，锁定会把整条控制栏藏掉；用户把锁定按钮摆到
 * 那儿的话，锁屏后按钮跟着消失、就解不开锁了。所以锁定时搬到遮罩之上，按它原来所在的那一区
 * 贴边摆；解锁后再按用户布局摆回去（[applyPlayerButtonLayout]）。
 */
internal fun PlayerActivity.parkLockButton() {
    newPlayerUi?.closeTransientPanels()
    if (lock_btn.parent === lock_holder) return
    // 新版按设计稿 lockView 摆：锁图标留在自己那一格（左列 r=94 θ=155 的位置），
    // 底下 34dp 圆底由 PlayerNewUiController 画；这里原地停靠，不再贴边。
    if (newPlayerUi != null && parkLockButtonInPlace()) return
    val gravity = lockButtonGravity()
    val side = ToolsUtil.dp2px(4f)
    // 贴在底部时要躲开底部的按钮行，别压在一起
    val bottom = if (gravity and Gravity.BOTTOM != 0) ToolsUtil.dp2px(12f) else side
    val sidePx = ToolsUtil.dp2px(sideCellDp)
    val lp = FrameLayout.LayoutParams(sidePx, sidePx, gravity)
    lp.setMargins(side, side, side, bottom)
    lock_btn.layoutParams = lp
    (lock_btn.parent as? ViewGroup)?.removeView(lock_btn)
    lock_holder.addView(lock_btn)
}

/** 新版锁定态：把按钮原地搬到遮罩层（坐标不变），成功返回 true。 */
private fun PlayerActivity.parkLockButtonInPlace(): Boolean {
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
private fun PlayerActivity.unparkLockButton() {
    if (lock_btn.parent === lock_holder) applyPlayerButtonLayout()
}

/** 锁定按钮被用户摆在哪一区，锁定态就贴哪一边显示；找不到就退回原来的左侧中部。 */
private fun PlayerActivity.lockButtonGravity(): Int {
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
private fun PlayerActivity.buttonViewById(key: String): View? = when (key) {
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
    PlayerButtons.CAST -> btn_cast
    else -> null
}

/**
 * 字幕在 control_layout 之外（锁定时不被整条控制栏一起置 GONE），底边距不会随控制栏显隐自动变化，
 * 所以这里手动调：控制栏收起后底下腾出空间，字幕要下沉，不能继续悬在控制栏原来的高度。
 */
internal fun PlayerActivity.setSubtitleBottomMargin(marginDp: Float) {
    val lp = text_subtitle.layoutParams as RelativeLayout.LayoutParams
    // 字幕按播放键、滑块相对原布局的高度变化避让。
    val extra = if (marginDp == PlayerActivity.SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP) {
        btn_control.layoutParams.height + seekbar_progress.layoutParams.height - ToolsUtil.dp2px(37f + 20f)
    } else 0
    lp.bottomMargin = ToolsUtil.dp2px(marginDp) + extra
    text_subtitle.layoutParams = lp
}

/**
 * 旋转 / 屏幕尺寸变化后就地重算严格档控制栏：滑块高度在可用高度 220dp 处分档，旋转不重建页面，
 * 必须重新应用一次；字幕避让随滑块高度变化，按控制栏当前显隐取抬升或下沉的底边距。
 */
internal fun PlayerActivity.refreshStrictControlsForScreen() {
    if (!strictStyle) return
    if (newPlayerUi == null) PlayerSlider.applyTo(seekbar_progress)
    PlayerSlider.applyTo(seekbar_speed)
    PlayerSlider.applyTo(seekbar_volume)
    val playSize = resources.getDimensionPixelSize(R.dimen.strict_player_bottom_button_size)
    btn_control.layoutParams = btn_control.layoutParams.apply {
        width = playSize
        height = playSize
    }
    val controlsVisible = if (newPlayerUi != null) newPlayerUi!!.isControlsVisible()
        else right_control.visibility == View.VISIBLE
    setSubtitleBottomMargin(
        if (controlsVisible) PlayerActivity.SUBTITLE_MARGIN_BOTTOM_CONTROLBAR_DP
        else PlayerActivity.SUBTITLE_MARGIN_BOTTOM_COLLAPSED_DP
    )
}

/** 左右两侧「更多」展开条单侧限宽至屏宽 70%（双侧同开退回中线，各自按本侧实测列宽计算，超出部分横向滑动）。 */
internal fun PlayerActivity.updateSideGroupStripMaxWidths() {
    if (destroyed || isFinishing || newPlayerUi != null) return
    val root = findViewById<ViewGroup>(R.id.root_layout) ?: return
    if (root.width <= 0) return
    // 旋转后排队的回调可能晚于整列移除。槽位仍有直接父节点，须确认两列都还在当前根布局内。
    if (left_column_slots.ancestors.none { it === root } ||
        right_column_slots.ancestors.none { it === root }) return
    // 两列的父布局不同。把布局后的边界换到同一个坐标系，圆屏留白和文字实宽都已包含在内。
    val bounds = Rect()
    left_column_slots.getDrawingRect(bounds)
    root.offsetDescendantRectToMyCoords(left_column_slots, bounds)
    val leftOccupied = bounds.right
    right_column_slots.getDrawingRect(bounds)
    root.offsetDescendantRectToMyCoords(right_column_slots, bounds)
    val rightOccupied = root.width - bounds.left
    val gap = ToolsUtil.dp2px(2f)
    val bothOpen = left_group_scroll.visibility == View.VISIBLE && right_group_scroll.visibility == View.VISIBLE
    left_group_scroll.maxWidthPx = PlayerSideStripPolicy.maxStripWidthPx(
        containerWidthPx = root.width,
        occupiedPx = leftOccupied,
        oppositeOccupiedPx = rightOccupied,
        bothOpen = bothOpen,
        gapPx = gap,
    )
    right_group_scroll.maxWidthPx = PlayerSideStripPolicy.maxStripWidthPx(
        containerWidthPx = root.width,
        occupiedPx = rightOccupied,
        oppositeOccupiedPx = leftOccupied,
        bothOpen = bothOpen,
        gapPx = gap,
    )
}

/**
 * 接线锁定相关的两个控件。
 *
 * 布局层级（`activity_player.xml` 末尾）：`lock_overlay` 全屏盖住 `control_layout` 与各种弹层，
 * `lock_btn` 声明在它之后、画在它上面——所以锁定时只有左下/左侧这个按钮可点。
 */
internal fun PlayerActivity.initLockUi() {
    lock_overlay.setOnClickListener { onLockScreenTap() }
    lock_btn.setOnClickListener { onLockButtonClick() }
    // 两列的格子数、组展开条都会改它们的高度与位置，布局一变就重新对齐一次。
    // 比较的是窗口坐标里两条列的中线（两列不在同一个 parent 下，raw top 不可比）；
    // translationY 不改 layout bounds，不会自激。
    left_control.addOnLayoutChangeListener(alignOnLayoutChange)
    right_control.addOnLayoutChangeListener(alignOnLayoutChange)
    // 根容器或任一侧列宽变化（如旋转、分屏、文字按钮显隐）时重算两列之间的可用宽度。
    val updateMaxWidthOnWidthChange = View.OnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
        if (left != oldLeft || right != oldRight) updateSideGroupStripMaxWidths()
    }
    findViewById<View>(R.id.root_layout)?.addOnLayoutChangeListener(updateMaxWidthOnWidthChange)
    left_column_slots.addOnLayoutChangeListener(updateMaxWidthOnWidthChange)
    right_column_slots.addOnLayoutChangeListener(updateMaxWidthOnWidthChange)
    left_control.addOnLayoutChangeListener(updateMaxWidthOnWidthChange)
    right_control.addOnLayoutChangeListener(updateMaxWidthOnWidthChange)
    // 调试按钮贴在左列上方，它自己的布局一变（显隐、尺寸）也要重贴一次；
    // translationY 不改 layout bounds，不会自激。
    btn_debug.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
        if (top != oldTop || bottom != oldBottom) alignDebugButtonAboveLeftControl()
    }
    alignLeftControlToRight()
    updateSideGroupStripMaxWidths()
}

/**
 * 把左侧按钮列对齐到右侧竖列（弹幕/旋转/更多）的竖向中线。
 *
 * 右列的上下锚点（`top` 与 `bottom_control`）都在 `control_layout` 内部，位于 root 层的
 * `left_control` 够不到它们，所以这里量两条列在**窗口坐标**里的中线差、用 translationY 平移。
 * 列高可变（格子数、组展开），因此布局变化时由 [alignOnLayoutChange] 重新量，不是一次性的。
 */
private fun PlayerActivity.alignLeftControlToRight() {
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
private fun PlayerActivity.applyLeftControlOrder() {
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
internal fun PlayerActivity.applyLeftControlAlignment() {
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
internal fun PlayerActivity.alignDebugButtonAboveLeftControl() {
    if (!hasBound_btn_debug || btn_debug.visibility != View.VISIBLE) return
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

internal fun PlayerActivity.onLockButtonClick() {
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

private fun PlayerActivity.onLockScreenTap() {
    applyLockPhase(PlayerLockPolicy.phaseAfterScreenTap(lockPhase), PlayerLockPolicy.ICON_VISIBLE_MS)
}

/**
 * 把锁定状态落到视图上；[autoHideMs] > 0 时在这么多毫秒后自动隐去浮现的按钮。
 *
 * 状态只由 [PlayerLockPolicy] 决定，这里不重复判断"该不该锁"。
 */
internal fun PlayerActivity.applyLockPhase(phase: PlayerLockPolicy.Phase, autoHideMs: Long = 0L) {
    // 26.11.06 起「显示锁定按钮」开关由布局取代：锁定按钮放没放进槽位是用户的自由，
    // 没放就点不到、也就进不了锁定态，不再需要开关关闭时的死锁互斥。
    val target = phase
    lockPhase = target
    if (PlayerLockPolicy.isLocked(target)) {
        statusStrip?.setCollapsed(false)
        if (onLongClick) endLongPressBoost()
        batteryUi.hideBanner()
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
            showconImpl()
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
    updateSpeedLockHint()
    if (autoHideMs > 0L) mainHandler?.postDelayed(hideLockIcon, autoHideMs)
    // 锁定/解锁改了 control_layout 的可见性，正是「捏合没反应」的可疑时机，状态变了留一条
    zoomDiagTraceState("lock")
}

private fun PlayerActivity.showLockHintIfNeeded() {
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
internal fun PlayerActivity.interceptLockedExit(): Boolean {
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
internal fun PlayerActivity.initJumpToTimeButton() {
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
private fun PlayerActivity.showJumpTimeCard() {
    // 同一时刻只留一张卡片：与「发送弹幕」互斥，否则两张卡片会叠在屏幕正中
    batteryUi.hideBanner()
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
private fun PlayerActivity.confirmJumpTime() {
    // 直播/未 prepare 时 duration<=0，没有「时间点」概念；菜单虽然已隐藏，这里再兜一次时序缝隙
    val durationMs = if (isPrepared) video_all.toLong() else 0L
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
private fun PlayerActivity.onCardScrimChanged(open: Boolean) {
    statusStrip?.setCardOpen(open)
    val ui = newPlayerUi ?: return
    when (PlayerCardChromePolicy.actionFor(open, PlayerLockPolicy.isLocked(lockPhase))) {
        PlayerCardChromePolicy.Action.HIDE_CONTROLS -> {
            // 播放中直接 setControlsVisible(false) 会被 PlayerNewUiControlPolicy.autoHideAllowed 拒掉，
            // 先置「用户主动收起」意图才收得动（与 clickUI 单击收起同一条路）
            ui.requestManualHide()
            ui.setControlsVisible(false)
        }

        PlayerCardChromePolicy.Action.RESTORE_CONTROLS -> {
            statusStrip?.setCollapsed(false)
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
internal fun PlayerActivity.hideAllCards() {
    newPlayerUi?.closeTransientPanels()
    layout_card_bg.visibility = View.GONE
    card_subtitle.visibility = View.GONE
    card_danmaku_send.visibility = View.GONE
    card_jump_time.visibility = View.GONE
    card_page_selector.visibility = View.GONE
    card_quality_selector.visibility = View.GONE
    card_viewpoint_selector.visibility = View.GONE
    // 26.11.15：睡眠定时 / 投币 / 收藏共用这张，漏掉它就会留一层半透明卡片压着画面
    if (hasBound_action_card) action_card.visibility = View.GONE
}

internal fun PlayerActivity.initSpeedButton() {
    text_speed.visibility = if (!isLiveMode && !isAudioOnlyMode) View.VISIBLE else View.GONE
    text_speed.setOnClickListener {
        if (speedLockState.active) rejectSpeedLockChange() else layout_speed.visibility = View.VISIBLE
    }
    // 反馈 #287：长按倍速文字直接输数值；新 UI 那个小字是独立控件，点它也能进。
    text_speed.setOnLongClickListener {
        if (speedLockState.active) rejectSpeedLockChange() else showSpeedInputDialog()
        true
    }
    text_newspeed.setOnClickListener { showSpeedInputDialog() }
    findViewById<TextView>(R.id.speed_lock_hint).setOnClickListener { cancelSpeedLock(announceUnlock = true) }
    layout_speed.setOnClickListener { layout_speed.visibility = View.GONE }
    if (!isLiveMode && !speedDefaultApplied) {
        speedDefaultApplied = true
        applyDefaultSpeed()
    }
    updateSpeedLockHint()
    if (hasBound_button_pool) buttonSlots?.syncMirrors()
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
internal fun PlayerActivity.initSeekButtons() {
    val vis = if (isLiveMode) View.GONE else View.VISIBLE
    seek_back_btn.visibility = vis
    seek_forward_btn.visibility = vis
    seek_back_btn.setOnClickListener { seekByStep(-PlayerSeekStepPolicy.load()) }
    seek_forward_btn.setOnClickListener { seekByStep(PlayerSeekStepPolicy.load()) }
    refreshSeekButtons()
}

/**
 * 起「影子对齐 / 空组格刷新」定时器；没有影子也没有组格就什么都不挂。
 *
 * 从前是 onResume 无条件挂 400ms 轮询：只摆了一份按钮的机器上影子集合是空的，
 * 每次唤醒都在空转。现在只在真有影子或组格（空组格要动态显隐）时才有定时器，
 * 布局变了（[applyPlayerButtonLayout]）也会重新判断一次。
 */
internal fun PlayerActivity.startMirrorSync() {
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
 * 拉当前 cid 的拖动预览数据（可选私有功能，实现不在开源仓）。
 *
 * 失败不打扰用户：拿不到就把数据留空，预览退化成「只有三行文字」。
 */
internal fun PlayerActivity.loadSeekThumbIfNeeded() {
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

/**
 * 消费真实掉面票据（反馈 #751）：`onSurfaceReattached` / `onResume` 时判定该不该重开兼容窗口。
 *
 * 判据全部来自 [SurfaceLossRecoveryPolicy]（纯策略、有 JVM 单测）：
 * - 播放器已换代（`playUrlOnUi` / 切 P / 切清晰度 / 销毁）→ 丢弃票据，旧恢复绝不作用于新播放器；
 * - 非真实掉面（首次 Surface、重复回调、`release` 清理）→ 本来就不会有票据；
 * - 非窗口路线（`usesDashWindow == false`，全局位置 == 原生位置）→ 丢弃票据，沿用既有
 *   `SEEK_CURRENT` / `REPAINT_PAUSED` 行为，不在此重复动作；
 * - 播放意图以消费时的权威状态（`playIntentOverride ?: isPlaying`）为准，不读取掉面瞬间可能已过期的快照；
 * - 暂停态但 `pausedByBackground && !autoResumeVetoed`（`surfaceCreated` 先于 `onResume`）→ 返回
 *   [SurfaceLossAction.HOLD_FOR_RESUME] 保留票据，交由 `onResume` 完成否决与焦点检查后再决定；
 * - 新 Surface 尚不可用（又掉了）→ 返回 [SurfaceLossAction.HOLD_FOR_SURFACE] 保留票据等下一次 `deliver`；
 * - 其余条件全部满足 → `restartDashWindow(video_now, play = true)` 重开窗口。
 *   若 `restartDashWindow` 返回 `false`，降级返回 [SurfaceLossAction.NONE] 由调用方走常规重挂/续播。
 */
internal fun PlayerActivity.consumeSurfaceLossTicket(playIntentOverride: Boolean? = null): SurfaceLossAction {
    val binder = surfaceBinder ?: return SurfaceLossAction.NONE
    val ticket = surfaceLossTicket ?: return SurfaceLossAction.NONE
    val playIntent = playIntentOverride ?: isPlaying
    val waitingForBackgroundResume = !playIntent && pausedByBackground && !autoResumeVetoed
    val action = SurfaceLossRecoveryPolicy.decide(
        ticketPlayerGeneration = ticket.playerGeneration,
        currentPlayerGeneration = playerGeneration,
        surfaceUsable = binder.isUsableFor(ticket.surfaceGenerationAtAttach),
        isPrepared = isPrepared,
        isLiveMode = isLiveMode,
        audioLike = isAudioOnlyMode || isLocalAudioFile,
        playerError = playerError,
        finishWatching = finishWatching,
        usesDashWindow = usesDashWindow,
        playIntent = playIntent,
        waitingForBackgroundResume = waitingForBackgroundResume
    )
    Logu.d(
        "surface",
        "surfaceLossTicket action=$action playerGen=$playerGeneration ticketGen=${ticket.playerGeneration} " +
            "surfaceGen=${binder.surfaceGeneration} lossGen=${binder.lossGeneration} dashWindow=$usesDashWindow " +
            "playIntent=$playIntent waitResume=$waitingForBackgroundResume"
    )
    return when (action) {
        SurfaceLossAction.NONE -> {
            surfaceLossTicket = null
            SurfaceLossAction.NONE
        }
        SurfaceLossAction.HOLD_FOR_SURFACE, SurfaceLossAction.HOLD_FOR_RESUME -> action
        SurfaceLossAction.RESTART_DASH_WINDOW -> {
            surfaceLossTicket = null
            if (restartDashWindow(video_now.toLong(), play = true)) {
                SurfaceLossAction.RESTART_DASH_WINDOW
            } else {
                // 状态在消费前又变了（切 P / 报错 / 收尾）：窗口恢复让位，后续流程自会接管。
                Logu.w("surface", "DASH 窗口重挂恢复未执行（restartDashWindow=false）")
                SurfaceLossAction.NONE
            }
        }
    }
}

internal fun PlayerActivity.initUI() {
    // 26.11.06 起按钮显不显示由用户布局决定（放没放进槽位），不再有「显示××按钮」开关
    btn_rotate.visibility = View.VISIBLE

    screen_round = RoundScreenCompat.isRoundModeEnabled(this)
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
        updateSideGroupStripMaxWidths()

        // 新版把 DanmakuView 包进了 danmaku_container（FrameLayout），这里只能用 MarginLayoutParams：
        // 强转 RelativeLayout.LayoutParams 会在手机/旧版共存路径上抛 ClassCastException（26.11.19 真机崩溃）。
        val danmakuParams = mDanmakuView!!.layoutParams as? ViewGroup.MarginLayoutParams
        if (danmakuParams != null) {
            danmakuParams.setMargins(0, padding * 3, 0, padding * 3)
            mDanmakuView!!.layoutParams = danmakuParams
        }

        text_subtitle.maxWidth = (screen_width * 0.65).toInt()
    }
    if (!PlayerUiSwitch.isNewUiEnabled()) {
        // 只摆播放器自己的顶栏，不让标题位置改变进度、字幕或视频区域。
        PlayerTopbarLayout.read(this).bindLegacy(layout_top, screen_width)
    }

    // 顶部标题栏三件套开关（26.11.08 接线）：这三个键 26.11.06 就加进设置页了，
    // 但一直没有读取方——拨上拨下都只是往存档里写了个布尔值，顶栏照旧全显示。
    // 默认 true，与「补开关之前恒显示」的行为一致；这里只管用户不想看的那一半，
    // 「取不到电量」导致的 GONE 在上面初始化时已经处理过，不在这里翻回 VISIBLE。
    if (!SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_SHOW_TITLE, true))
        text_title!!.visibility = View.GONE
    statusStrip?.refresh(newPlayerUi != null)
    // 电量这一件（电池图标 / 百分比数字二选一）交给 batteryUi.refreshDisplay()，它自己读开关
    batteryUi.refreshDisplay()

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
            // 反馈 #751：先判定真实掉面票据再 attach——命中 RESTART_DASH_WINDOW 时直接重开窗口，
            // 不必先对即将销毁的旧解码器调用 setDisplay/setSurface 触发多余换面重配；
            // Surface 暂不可用（HOLD_FOR_SURFACE）时也跳过挂载，保留票据等下一次 deliver。
            // HOLD_FOR_RESUME 则保留票据并照常挂面，等待随后的 onResume 决定。
            val ticketAction = consumeSurfaceLossTicket()
            if (ticketAction == SurfaceLossAction.RESTART_DASH_WINDOW ||
                ticketAction == SurfaceLossAction.HOLD_FOR_SURFACE
            ) {
                return@PlayerSurfaceBinder
            }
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
                    if (!usesDashWindow) ijkPlayer?.seekTo(video_now.toLong())
                }
                SurfaceReattachAction.REPAINT_PAUSED -> {
                    postPausedRepaint("Surface重建")
                }
                SurfaceReattachAction.RECONNECT_LIVE -> {
                    reconnectLiveAfterBackground("Surface重建重连")
                }
            }
        },
        onSurfaceLost = {
            surfaceDetached = true
            // 反馈 #751：只在「当前播放器代际确实挂过 Surface 且发生真实掉面」时记账，供重挂后消费。
            surfaceBinder?.captureSurfaceLossTicket(playerGeneration)?.let { surfaceLossTicket = it }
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
        batteryUi.hideBanner()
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

/** 当前视频的 BVID：Intent 带了就用，没带就按 aid 现查一次（结果缓存到 [bvid]）。 */
internal fun PlayerActivity.resolveBvid(): String {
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
internal fun PlayerActivity.setPlayerTitle(raw: String?) {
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
internal fun PlayerActivity.renderPlayerTitle() {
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
    val badgeEnd = badge.length + 2
    span.setSpan(
        RadiusBackgroundSpan(
            0,
            resources.getDimension(R.dimen.card_round).toInt(),
            Color.WHITE,
            ColorScheme.PRIMARY,
            // 自备胶囊明文：部分手表 ROM 的跑马灯标题会把 span 区间画成 U+FFFC（反馈 #632）
            label = span.subSequence(0, badgeEnd).toString(),
        ),
        0,
        badgeEnd,
        Spanned.SPAN_INCLUSIVE_EXCLUSIVE,
    )
    view.text = span
}

/**
 * 字幕按钮在这条视频上有没有意义（26.11.21，反馈 #262）。
 *
 * 直播没有字幕轨；第三方直链（在线播放但没有 aid/cid）在 B 站也没有对应稿件，字幕接口只会返回空数据。
 * 这两种情况下 [PlayerSubtitleController.openPicker] 只能静默 return，按钮留在那里就是「点了没反应」——用户报的正是这个：
 * 直播页 CC 按钮就在发送弹幕按钮右边，点下去什么都不发生。
 *
 * 旧版界面按它直接隐藏按钮（[refreshSubtitleButton]），新版界面交给 [slotAvailableFor] 把槽位留空；
 * **不要**改判据去读 `btn_subtitle.visibility`——那个值会随控制栏自动隐藏一起变。
 */
private fun PlayerActivity.canUseSubtitle(): Boolean = !isLiveMode && (!isOnlineVideo || (aid > 0L && cid > 0L))

/** 按 [canUseSubtitle] 同步旧版界面的 CC 按钮；新版界面的槽位由 [slotAvailableFor] 自己过滤。 */
internal fun PlayerActivity.refreshSubtitleButton() {
    if (!hasBound_btn_subtitle) return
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
private fun PlayerActivity.slotAvailableFor(key: String): Boolean = when (key) {
    // 直播：没有清晰度与选集，其余（音量/弹幕/倍速/锁定）都在。
    PlayerButtons.QUALITY -> isOnlineVideo && !isLiveMode
    PlayerButtons.SUBTITLE -> canUseSubtitle()
    PlayerButtons.PAGE_SELECTOR -> canOpenPageSelector()
    PlayerButtons.AUTO_NEXT -> hasMultiplePages()
    PlayerButtons.AUDIO_ONLY -> !isLocalAudioFile
    else -> true
}
