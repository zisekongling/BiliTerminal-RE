package com.RobinNotBad.BiliClient.ui.shortvideo

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.user.info.UserInfoActivity
import com.RobinNotBad.BiliClient.activity.video.JumpToPlayerActivity
import com.RobinNotBad.BiliClient.activity.video.ShortVideoPlayerActivity
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.api.SpaceStatApi
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.api.WatchLaterApi
import com.RobinNotBad.BiliClient.model.ContentType
import com.RobinNotBad.BiliClient.model.FavoriteFolder
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.ShortVideoItem
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.player.PlayerM3Palette
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.widget.CrownSourcePolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryEncoderSupport
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 新版短视频的覆盖层与轻量面板。业务操作全部交给原 PageHolder 或已有 API。 */
class ShortVideoNewUi(
    private val root: View,
    private val activity: ShortVideoPlayerActivity,
    private val host: Host
) : View.OnAttachStateChangeListener {
    interface Host {
        fun isPlaying(): Boolean
        fun pause()
        fun resume()
        /** 中心键单击：暂停↔继续，复用宿主既有 togglePlayPause。 */
        fun togglePlayPause()
        fun seekTo(positionMs: Long)
        fun cycleSpeed()
        fun setSpeed(speed: Float)
        fun toggleDanmaku(): Boolean
        fun changeVolume(add: Boolean)
        fun changeQuality(quality: Int)
        /** 当前倍速（「更多」网格里要显示成「1.0×」）。 */
        fun currentSpeed(): Float
        /** 当前音量百分比（「更多」底注里显示）。 */
        fun currentVolumePercent(): Int
        /** 「旋转画面」：把画面顺时针转 90°（反馈 #635）。 */
        fun rotateVideo()
        /** 表冠换条：+1 下一条 / -1 上一条，复用竖向 pager 的既有翻页链路。 */
        fun switchVideo(offset: Int): Boolean
        /** 「只看 TA」：null = 当前这条钉在第 0 位继续播；非 null = 从那条开始。 */
        fun enterAuthorMode(startItem: ShortVideoItem?)
        /** 退出「只看 TA」，回推荐流记住位置的下一条。 */
        fun exitAuthorMode()
        /** 当前是否「只看 TA」：UP 行据此渲染成 chip。 */
        fun isAuthorMode(): Boolean
    }

    private val state = ShortVideoOverlayState()
    private val palette = PlayerM3Palette(root.context)
    private val handler = Handler(Looper.getMainLooper())
    private val controls = root.findViewById<View>(R.id.shortNewControls)
    private val topScrim = root.findViewById<View>(R.id.shortNewTopScrim)
    private val bottomScrim = root.findViewById<View>(R.id.shortNewBottomScrim)
    private val backButton = root.findViewById<View>(R.id.shortNewBack)
    private val moreButton = root.findViewById<View>(R.id.shortNewMore)
    private val actionBar = root.findViewById<View>(R.id.shortNewRight)
    private val authorRow = root.findViewById<View>(R.id.shortNewAuthorRow)
    private val authorAvatar = root.findViewById<ImageView>(R.id.shortNewAvatar)
    private val playCenter = root.findViewById<View>(R.id.playIcon)
    private val panel = root.findViewById<View>(R.id.shortNewPanel)
    private val moreLayer = root.findViewById<View>(R.id.shortNewMoreLayer)
    private val moreDim = root.findViewById<View>(R.id.shortNewMoreDim)
    private val moreTitle = root.findViewById<TextView>(R.id.shortNewMoreTitle)
    private val moreClose = root.findViewById<View>(R.id.shortNewMoreClose)
    private val moreGrid = root.findViewById<LinearLayout>(R.id.shortNewMoreGrid)
    private val moreFoot = root.findViewById<TextView>(R.id.shortNewMoreFoot)
    private val title = root.findViewById<TextView>(R.id.text_title)
    private val author = root.findViewById<TextView>(R.id.shortNewAuthor)
    // 「只看 TA」chip 的 ✕（普通 UP 行里隐藏）；退出后按这两份快照还原普通行样式
    private val authorClose = root.findViewById<ImageView>(R.id.shortNewAuthorClose)
    private val authorRowDefaultBackground = authorRow.background
    private val authorDefaultMarginStart =
        (author.layoutParams as? LinearLayout.LayoutParams)?.marginStart ?: 0
    private val views = root.findViewById<TextView>(R.id.shortNewViews)
    private val progress = root.findViewById<SeekBar>(R.id.videoprogress)
    private val time = root.findViewById<TextView?>(R.id.text_progress)
    private val favourite = root.findViewById<View>(R.id.shortNewFavourite)
    private val favouriteIcon = root.findViewById<ImageView>(R.id.shortNewFavouriteIcon)
    private val descriptionCell = root.findViewById<View>(R.id.shortNewDescription)
    private val commentsCell = root.findViewById<View>(R.id.shortNewComments)
    private val descriptionCount = root.findViewById<TextView>(R.id.shortNewDescriptionCount)
    private val descriptionIcon = root.findViewById<ImageView>(R.id.shortNewDescriptionIcon)
    private val commentsIcon = root.findViewById<ImageView>(R.id.shortNewCommentsIcon)
    private val commentsCount = root.findViewById<TextView>(R.id.shortNewCommentsCount)
    private val favouriteCount = root.findViewById<TextView>(R.id.shortNewFavouriteCount)
    private val scrim = root.findViewById<View>(R.id.shortNewPanelScrim)
    private val panelTitle = root.findViewById<TextView>(R.id.shortNewPanelTitle)
    private val panelContent = root.findViewById<LinearLayout>(R.id.shortNewPanelContent)
    private val clock = root.findViewById<TextView>(R.id.shortNewClock)
    private val topBar = root.findViewById<View>(R.id.top)
    // 沉浸细线与圆屏进度弧挂在画面层（常驻层之外），常驻层 GONE 时它们仍要画。
    private val idleFill = View(root.context)
    private val idleLine = FrameLayout(root.context)
    private val arcProgress = ShortVideoArcProgressView(root.context)
    internal val isScrubbing: Boolean get() = progress.isPressed || arcProgress.dragging
    private var rotaryAccumulated = 0f
    private val accent: Int
    private val accentLine: Int
    private var item: ShortVideoItem? = null
    private var followed = false
    private var favouriteFolderId = 0L
    private var resumeAfterPanel = false
    private var generation = 0
    private var durationMs = 0L
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    /** 当前屏的度量：宽度、高度与屏形。每次布局完成都会重算。 */
    private var metrics = ShortVideoLayoutSpec.Metrics(ShortVideoLayoutSpec.REF_WIDTH, ShortVideoLayoutSpec.REF_HEIGHT, false)

    private fun dp(value: Float): Int = (value * root.resources.displayMetrics.density).toInt()

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (state.shouldUpdateClock(now)) clock.text = clockFormat.format(Date(now))
            state.hideForIdle(now)
            renderControls()
            handler.postDelayed(this, 500L)
        }
    }

    // 翻页后仍可能留在 RecyclerView 的缓存里。只停本地刷新，不干预业务回调。
    override fun onViewAttachedToWindow(v: View) {
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onViewDetachedFromWindow(v: View) {
        handler.removeCallbacks(tick)
    }

    // 持有引用以便 release 时摘掉：holder 复用会重建实例，旧实例不该再响应共享 root 的布局
    private val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oL, oT, oR, oB ->
        if (right - left != oR - oL || bottom - top != oB - oT) {
            updateMetrics(right - left, bottom - top)
            applyLayout()
        }
    }

    init {
        val darkColors = ColorScheme.darkColors()
        accent = darkColors.PRIMARY
        // 设计稿：细线/小字对黑底不够 3:1 时自动退到浅一档，两档都不够才用白色。
        accentLine = ShortVideoTheme.lineColor(accent, darkColors.PRIMARY_LIGHT)
        views.setTextColor(palette.onSurfaceVariant)
        tintProgress(progress, accentLine, ShortVideoTheme.trackColor(accent))
        backButton.setOnClickListener { activity.onBackPressed() }
        moreButton.setOnClickListener { showMore() }
        // 「更多」是整屏弹层，设计稿规定「点空白收起」（方屏另有右上角 ⋯）。
        // 早先这两处都没装监听，打开后只能靠退出页面收场，返回键还会直接退页。
        moreDim.setOnClickListener { hideMore() }
        moreClose.setOnClickListener { hideMore() }
        descriptionCell.setOnClickListener { showDescription() }
        commentsCell.setOnClickListener { showComments() }
        authorRow.setOnClickListener { showAuthor() }
        authorAvatar.setOnClickListener { showAuthor() }
        favourite.setOnClickListener { toggleFavourite() }
        favourite.setOnLongClickListener { chooseFolder(); true }
        // 面板外的空白也要能关闭
        scrim.setOnClickListener { closePanel() }
        progress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) {
                    state.onInteraction(System.currentTimeMillis())
                    time?.text = StringUtil.toTime(value / 1000) + "/" + StringUtil.toTime(durationMs.toInt() / 1000)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {
                state.onInteraction(System.currentTimeMillis())
                applyProgressTrack(ShortVideoLayoutSpec.progressTrackHeightDragging(metrics))
            }
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                host.seekTo(seekBar.progress.toLong())
                state.onInteraction(System.currentTimeMillis())
                applyProgressTrack(ShortVideoLayoutSpec.progressTrackHeight(metrics))
            }
        })
        // 屏幕尺寸一变就按规格重摆；首次布局完成时也会触发一次。
        root.addOnLayoutChangeListener(layoutListener)
        // 沉浸细线：pivotX=0 + scaleX 表达进度，逐帧只改缩放、不动 layoutParams。
        idleFill.pivotX = 0f
        idleFill.scaleX = 0f
        idleFill.setBackgroundColor(accentLine)
        idleLine.alpha = 0.75f
        idleLine.visibility = View.GONE
        idleLine.setBackgroundColor(ShortVideoTheme.trackColor(accent))
        idleLine.addView(idleFill, FrameLayout.LayoutParams(-1, -1))
        arcProgress.visibility = View.GONE
        arcProgress.setColors(accentLine, ShortVideoTheme.trackColor(accent))
        // 与方屏 SeekBar 同语义：拖动中只刷新画面，松手才真正 seek。
        arcProgress.bind { fraction, finished ->
            state.onInteraction(System.currentTimeMillis())
            if (finished) host.seekTo((fraction * durationMs).toLong())
        }
        (root as ViewGroup).let { group ->
            // 插在中心键之前：盖过常驻层，但压在「更多」弹层与面板层下面。
            val index = group.indexOfChild(playCenter)
            group.addView(arcProgress, index, FrameLayout.LayoutParams(-1, -1))
            group.addView(idleLine, index, FrameLayout.LayoutParams(0, 0))
        }
        root.addOnAttachStateChangeListener(this)
        if (root.isAttachedToWindow) onViewAttachedToWindow(root)
    }

    /**
     * 重算屏形度量。圆屏判定沿用 Activity 的「圆屏适配」开关，
     * 与播放器/短视频其它地方同一口径。
     */
    private fun updateMetrics(widthPx: Int, heightPx: Int) {
        val density = root.resources.displayMetrics.density
        if (widthPx <= 0 || heightPx <= 0 || density <= 0f) return
        metrics = ShortVideoLayoutSpec.Metrics(
            widthDp = widthPx / density,
            heightDp = heightPx / density,
            round = activity.roundAdapted,
        )
    }

    fun bind(item: ShortVideoItem) {
        generation++
        this.item = item
        followed = false
        favouriteFolderId = 0L
        state.bind(host.isPlaying(), false)
        title.text = item.title
        // UP 行按当前模式渲染：普通 = 名字，「只看 TA」= chip（含 ✕）
        renderAuthorRow()
        views.text = UiText.of("${item.viewCount} 播放 · ${item.danmakuCount} 弹幕")
        // 动作条上的计数：设计稿要求三格都带数字。评论/收藏数来自详情接口，
        // 拿不到时留空（不显示 0，避免看起来像"没有"）。
        descriptionCount.text = ""
        commentsCount.text = ""
        favouriteCount.text = ""
        durationMs = item.duration * 1000L
        arcProgress.setProgress(0, 0)
        idleFill.scaleX = 0f
        if (item.authorFace.isNotEmpty() && GlideUtil.canLoad(root)) {
            GlideUtil.requestRound(authorAvatar, item.authorFace, R.mipmap.placeholder)
        }
        renderFavourite()
        closePanel(resume = false)
        renderControls()
        if (item.aid > 0) load(showError = false) {
            val info = VideoInfoApi.getVideoInfo(item.aid)
            val selected = info.stats.favoured
            val reply = info.stats.reply
            val fav = info.stats.favorite
            handler.post {
                if (this@ShortVideoNewUi.item?.aid == item.aid) {
                    state.setFavourite(selected)
                    renderFavourite()
                    commentsCount.text = if (reply > 0) StringUtil.toWan(reply.toLong()) else ""
                    favouriteCount.text = if (fav > 0) StringUtil.toWan(fav.toLong()) else ""
                }
            }
        }
    }

    /** 面板展开时由遮罩接管点击。常驻层隐藏时使用当前屏形的顶栏高度。 */
    internal fun immersiveTopHit(y: Float): Boolean {
        if (state.controlsVisible || state.panelVisible || moreLayer.visibility == View.VISIBLE) return false
        val height = if (metrics.round) ShortVideoLayoutSpec.roundTopBarHeight(metrics)
            else ShortVideoLayoutSpec.topBarHeight(metrics)
        return y >= 0f && y < dp(height)
    }

    fun toggleControls() {
        state.toggleControls(System.currentTimeMillis())
        renderControls()
    }

    /**
     * 页面级单击落点（itemView 坐标系）。中心键热区与「单击切控件层」在圆屏中心重叠，
     * 优先级交给 [ShortVideoTapPolicy]：暂停且落热区 = 播放/暂停，其余 = 切控件层。
     */
    fun onPageTap(x: Float, y: Float) {
        val cx = if (playCenter.width > 0) playCenter.left + playCenter.width / 2f else root.width / 2f
        val cy = if (playCenter.height > 0) playCenter.top + playCenter.height / 2f else root.height / 2f
        val action = ShortVideoTapPolicy.route(
            x, y,
            centerKeyVisible = playCenter.visibility == View.VISIBLE,
            centerX = cx, centerY = cy,
            hotHalf = dp(ShortVideoTapPolicy.touchSize(ShortVideoLayoutSpec.playSize(metrics))) / 2f,
            playing = state.playing,
            overlayOpen = state.panelVisible || moreLayer.visibility == View.VISIBLE,
        )
        when (action) {
            ShortVideoTapPolicy.Action.TOGGLE_PLAY_PAUSE -> host.togglePlayPause()
            ShortVideoTapPolicy.Action.TOGGLE_CONTROLS -> toggleControls()
            ShortVideoTapPolicy.Action.IGNORE -> Unit
        }
    }

    fun onProgress(positionMs: Int, duration: Int, playing: Boolean) {
        durationMs = duration.toLong().coerceAtLeast(0L)
        // 只在播放状态**真的变了**时才告诉状态机：onProgress 由播放位置变化驱动（约 250ms 一次），
        // 而 onPlayingChanged 会把 lastInteractionAt 刷成当前时刻——无条件调用等于每 250ms
        // 重置一次静置计时器，「静置 3 秒自动进沉浸」永远不可能触发。
        if (playing != state.playing) state.onPlayingChanged(playing, System.currentTimeMillis())
        if (!progress.isPressed) {
            progress.max = duration.coerceAtLeast(0)
            progress.progress = positionMs.coerceIn(0, duration.coerceAtLeast(0))
            time?.text = StringUtil.toTime(positionMs / 1000) + "/" + StringUtil.toTime(duration / 1000)
            arcProgress.setProgress(positionMs, duration.coerceAtLeast(0))
            idleFill.scaleX = if (duration > 0) positionMs.toFloat() / duration else 0f
        }
    }

    fun closePanel(): Boolean = closePanel(resume = true)

    private fun closePanel(resume: Boolean): Boolean {
        if (!state.closePanel()) return false
        scrim.visibility = View.GONE
        val shouldResume = resumeAfterPanel
        resumeAfterPanel = false
        if (resume && shouldResume && activity.currentShellPage() == 0) host.resume()
        state.onPlayingChanged(host.isPlaying(), System.currentTimeMillis())
        renderControls()
        return true
    }

    private fun openPanel(name: String, kind: ShortVideoLayoutSpec.PanelKind) {
        if (!state.panelVisible) {
            resumeAfterPanel = host.isPlaying()
            if (resumeAfterPanel) host.pause()
        }
        state.showPanel(System.currentTimeMillis())
        panelTitle.text = name
        panelContent.removeAllViews()
        scrim.visibility = View.VISIBLE
        // 面板高度按类型算；圆屏是内缩居中的圆角方块，方屏贴底，统一走规格函数。
        applyPanelHeight(kind)
        (panel.layoutParams as? FrameLayout.LayoutParams)?.let {
            if (metrics.round) {
                it.width = dp(ShortVideoLayoutSpec.roundPanelSize(metrics))
                it.gravity = Gravity.CENTER
            } else {
                it.width = dp(ShortVideoLayoutSpec.panelMaxWidth(metrics))
                it.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            panel.layoutParams = it
        }
        applyPanelShape()
        if (metrics.round) {
            val inset = ShortVideoLayoutSpec.roundPanelInset(metrics)
            scrim.setPadding(dp(inset), dp(inset), dp(inset), dp(inset))
        } else {
            scrim.setPadding(0, 0, 0, 0)
        }
        renderControls()
    }

    private fun renderControls() {
        controls.visibility = if (state.controlsVisible) View.VISIBLE else View.GONE
        // 设计稿：中心键仅在暂停时显示，且与常驻层同进退（沉浸态也显示播放按钮）。
        playCenter.visibility = if (!state.playing) View.VISIBLE else View.GONE
        topScrim.visibility = controls.visibility
        bottomScrim.visibility = controls.visibility
        // 进度弧 / 细线属于画面层：沉浸时圆屏弧变细、方屏留 1.5dp 细线（设置可关）；
        // 开着面板时「只留画面」，两者都不画。
        val idleProgress = !state.controlsVisible && !state.panelVisible && idleEnabled()
        arcProgress.visibility =
            if (metrics.round && !state.panelVisible && (state.controlsVisible || idleProgress)) View.VISIBLE else View.GONE
        arcProgress.setIdle(!state.controlsVisible)
        idleLine.visibility = if (!metrics.round && idleProgress) View.VISIBLE else View.GONE
    }

    /** 沉浸细线开关，与长视频 PlayerNewUiController.idleEnabled() 同一口径（默认开）。 */
    private fun idleEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_NEW_IDLE_PROGRESS, true)

    /**
     * 按 [ShortVideoLayoutSpec] 把常驻层各元素摆到位。屏幕尺寸一变就重摆。
     *
     * 所有坐标都从规格算出来，**不写死任何 dp**：换分辨率只换 [metrics]。
     * 圆屏走极坐标分支（可用宽度随高度变化，直排会贴到表圈外），方屏走直线锚定分支。
     */
    private fun applyLayout() {
        val m = metrics
        if (m.round) applyRoundLayout(m) else applySquareLayout(m)
        applyActionContent(m)
        // 中心播放键两形共用：⌀56、图标 24，padding 由规格推出而不是写死 16。
        placeCentered(playCenter, ShortVideoLayoutSpec.playCenterX(m), ShortVideoLayoutSpec.playCenterY(m),
            ShortVideoLayoutSpec.playSize(m))
        val pad = dp((ShortVideoLayoutSpec.playSize(m) - ShortVideoLayoutSpec.playIconSize(m)) / 2f)
        playCenter.setPadding(pad, pad, pad, pad)
        applyPanelShape()
        pendingPanelKind?.let { applyPanelHeight(it) }
        // UP 行最后摆：「只看 TA」时要把 placeRow 给的整行宽改成 wrap 的胶囊
        renderAuthorRow()
    }

    /** 方屏：顶部距顶、动作条贴右竖直一列、底部信息距底左对齐、进度条直线。 */
    private fun applySquareLayout(m: ShortVideoLayoutSpec.Metrics) {
        // 顶部一行：返回贴左、时钟居中、⋯ 贴右，纵向都在中线。
        placeCentered(backButton, ShortVideoLayoutSpec.backCenterX(m), ShortVideoLayoutSpec.topRowCenterY(m),
            ShortVideoLayoutSpec.touchSize(m))
        placeCentered(moreButton, ShortVideoLayoutSpec.moreCenterX(m), ShortVideoLayoutSpec.topRowCenterY(m),
            ShortVideoLayoutSpec.touchSize(m))
        placeCentered(clock, ShortVideoLayoutSpec.clockCenterX(m), ShortVideoLayoutSpec.topRowCenterY(m), -1f)
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.clockTextSize(m)))
        setHeight(topBar, ShortVideoLayoutSpec.topBarHeight(m))

        // 压暗渐变的高度。
        setHeight(topScrim, ShortVideoLayoutSpec.topScrimHeight(m))
        setHeight(bottomScrim, ShortVideoLayoutSpec.bottomScrimHeight(m))

        // 右侧动作条：整条竖直排布，三格中心对齐规格给的三个 y。
        val cellH = ShortVideoLayoutSpec.actionCellHeight(m)
        val actionYs = ShortVideoLayoutSpec.actionCenterYs(m)
        val barTop = actionYs.first() - cellH / 2f
        (actionBar.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.gravity = Gravity.TOP or Gravity.END
            it.topMargin = dp(barTop)
            it.rightMargin = dp(m.widthDp - ShortVideoLayoutSpec.actionCenterX(m) -
                ShortVideoLayoutSpec.actionCellWidth(m) / 2f)
            actionBar.layoutParams = it
        }
        // 格子是 FrameLayout（shortNewRight）的子 View，必须用 FrameLayout.LayoutParams；
        // 格间距 44 ≠ 格高 40，逐格按中心 y 定位而不是堆叠。
        listOf(descriptionCell, commentsCell, favourite).forEachIndexed { index, cell ->
            cell.layoutParams = FrameLayout.LayoutParams(
                dp(ShortVideoLayoutSpec.actionCellWidth(m)), dp(cellH)
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                topMargin = dp(actionYs[index] - barTop - cellH / 2f)
            }
        }

        // 底部四行各自绝对定位：y 全部由规格给出（距底锚定），不靠容器堆叠。
        val leftInset = ShortVideoLayoutSpec.contentInset(m)
        val rightInset = ShortVideoLayoutSpec.contentRightInset(m)
        placeRow(authorRow, ShortVideoLayoutSpec.authorCenterY(m), leftInset, rightInset)
        (authorRow as? LinearLayout)?.gravity = Gravity.CENTER_VERTICAL
        placeRow(title, ShortVideoLayoutSpec.titleTop(m), leftInset, rightInset, topAligned = true)
        title.gravity = Gravity.START
        placeRow(views, ShortVideoLayoutSpec.viewsTop(m), leftInset, rightInset, topAligned = true)
        views.gravity = Gravity.START
        author.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.authorTextSize(m)))
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.titleTextSize(m)))
        views.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.viewsTextSize(m)))
        applyAvatar(ShortVideoLayoutSpec.avatarSize(m))

        // 进度条：热区整高 24dp，轨道粗细靠上下 padding 表达（拖动时加粗到 4dp）。
        progress.visibility = View.VISIBLE
        placeRow(
            progress,
            ShortVideoLayoutSpec.progressCenterY(m) - ShortVideoLayoutSpec.progressTouchHeight(m) / 2f,
            ShortVideoLayoutSpec.progressInset(m),
            ShortVideoLayoutSpec.progressInset(m),
            topAligned = true,
        )
        applyProgressTrack(ShortVideoLayoutSpec.progressTrackHeight(m))
        // 新布局没有独立的时长文字（设计稿把时长并进播放量那一行），这里按可空处理。
        time?.setTextSize(TypedValue.COMPLEX_UNIT_SP, ShortVideoLayoutSpec.viewsTextSize(m))

        // 沉浸细线：比方屏常驻进度条更贴底边（距底 6.25dp）。
        val idleH = ShortVideoLayoutSpec.progressTrackHeightIdle(m)
        (idleLine.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.gravity = Gravity.TOP or Gravity.START
            it.width = dp(m.widthDp - 2f * ShortVideoLayoutSpec.progressInset(m))
            it.height = dp(idleH)
            it.leftMargin = dp(ShortVideoLayoutSpec.progressInset(m))
            it.topMargin = dp(m.heightDp - ShortVideoLayoutSpec.progressIdleOffsetFromBottom(m) - idleH / 2f)
            idleLine.layoutParams = it
        }
    }

    /** 圆屏：顶部与动作条走极坐标，底部三行水平居中，进度改用贴表圈的弧。 */
    private fun applyRoundLayout(m: ShortVideoLayoutSpec.Metrics) {
        val (bx, by) = ShortVideoLayoutSpec.roundTopPoint(m, right = false)
        placeCentered(backButton, bx, by, ShortVideoLayoutSpec.touchSize(m))
        val (mx, my) = ShortVideoLayoutSpec.roundTopPoint(m, right = true)
        placeCentered(moreButton, mx, my, ShortVideoLayoutSpec.touchSize(m))
        placeCentered(clock, m.centerX, ShortVideoLayoutSpec.roundClockCenterY(m), -1f)
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.roundClockTextSize(m)))
        setHeight(topBar, ShortVideoLayoutSpec.roundTopBarHeight(m))
        setHeight(topScrim, ShortVideoLayoutSpec.roundTopBarHeight(m))
        setHeight(bottomScrim, ShortVideoLayoutSpec.roundBottomScrimHeight(m))

        // 动作条三格不在同一竖直线上（27°/0°/-27°），逐格极坐标绝对定位。
        (actionBar.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.gravity = Gravity.TOP or Gravity.START
            it.topMargin = 0
            it.rightMargin = 0
            actionBar.layoutParams = it
        }
        val cellW = ShortVideoLayoutSpec.actionCellWidth(m)
        val cellH = ShortVideoLayoutSpec.actionCellHeight(m)
        listOf(descriptionCell, commentsCell, favourite).forEachIndexed { index, cell ->
            val (x, y) = ShortVideoLayoutSpec.roundPoint(
                m, ShortVideoLayoutSpec.roundActionRadius(m), ShortVideoLayoutSpec.ROUND_ACTION_ANGLES[index]
            )
            cell.layoutParams = FrameLayout.LayoutParams(dp(cellW), dp(cellH)).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = dp(x - cellW / 2f)
                topMargin = dp(y - cellH / 2f)
            }
        }

        // 底部三行：中线 y 由规格给出，水平居中（不是方屏的左对齐），宽度夹在弦宽内。
        placeRowCentered(authorRow, ShortVideoLayoutSpec.roundAuthorCenterY(m), ShortVideoLayoutSpec.roundAuthorMaxWidth(m))
        (authorRow as? LinearLayout)?.gravity = Gravity.CENTER
        placeRowCentered(title, ShortVideoLayoutSpec.roundTitleCenterY(m), ShortVideoLayoutSpec.roundTitleMaxWidth(m))
        title.gravity = Gravity.CENTER_HORIZONTAL
        placeRowCentered(views, ShortVideoLayoutSpec.roundViewsCenterY(m), ShortVideoLayoutSpec.roundViewsMaxWidth(m))
        views.gravity = Gravity.CENTER_HORIZONTAL
        author.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.roundAuthorTextSize(m)))
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.roundTitleTextSize(m)))
        views.setTextSize(TypedValue.COMPLEX_UNIT_SP, cappedSp(ShortVideoLayoutSpec.roundViewsTextSize(m)))
        applyAvatar(ShortVideoLayoutSpec.roundAvatarSize(m))

        // 圆屏不用直线 SeekBar，进度由 ShortVideoArcProgressView 贴表圈画（尺寸铺满，几何自理）。
        progress.visibility = View.GONE
    }

    /** 紧屏上限制最大 fontScale 为 1.25×，避免 2.0×（或系统大字号叠加）把标题撑到盖住进度条热区。 */
    private fun cappedSp(rawSp: Float): Float {
        if (!com.RobinNotBad.BiliClient.util.view.WatchChrome.isTight(root)) return rawSp
        val fontScale = root.resources.configuration.fontScale.coerceAtLeast(0.01f)
        if (fontScale <= 1.25f) return rawSp
        return if (Build.VERSION.SDK_INT >= 34) {
            val dm = root.resources.displayMetrics
            val targetPx = rawSp * dm.density * 1.25f
            TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, targetPx, dm)
        } else {
            rawSp * (1.25f / fontScale)
        }
    }

    /** 动作条三格的计数与图标尺寸：两形同一套规格（计数 9sp、图标 20dp 按 scale）。 */
    private fun applyActionContent(m: ShortVideoLayoutSpec.Metrics) {
        listOf(descriptionCount, commentsCount, favouriteCount).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, ShortVideoLayoutSpec.actionLabelSize(m))
        }
        val actionIcon = dp(ShortVideoLayoutSpec.iconSize(m))
        listOf(descriptionIcon, commentsIcon, favouriteIcon).forEach { icon ->
            icon.layoutParams = (icon.layoutParams as? LinearLayout.LayoutParams)?.apply {
                width = actionIcon; height = actionIcon
            } ?: LinearLayout.LayoutParams(actionIcon, actionIcon)
        }
    }

    private fun applyAvatar(size: Float) {
        (authorAvatar.layoutParams as? LinearLayout.LayoutParams)?.let {
            val s = dp(size)
            it.width = s
            it.height = s
            authorAvatar.layoutParams = it
        }
    }

    /**
     * UP 行两态渲染（bind 与每次布局都会调）：
     * - 普通：头像 + 名字，整行点开作者卡；
     * - 「只看 TA」：胶囊 chip = 小头像 + 「只看 {名字}」 + ✕，点任意处退出。
     *   设计稿 .chip：20% 主色底 + 主色描边，圆屏居中 / 方屏左对齐，宽度 wrap 且名字截断，
     *   整颗不超过规格上限（圆 141 / 方 150dp 随屏缩放）。
     */
    private fun renderAuthorRow() {
        val current = item ?: return
        val m = metrics
        val row = authorRow as? LinearLayout ?: return
        val avatarView = authorAvatar
        if (host.isAuthorMode()) {
            author.text = root.context.getString(R.string.text_sv_author_chip, current.authorName)
            author.typeface = Typeface.DEFAULT_BOLD
            authorClose.visibility = View.VISIBLE
            // 设计稿 .chip .x：✕ 热区是黑 35% 的圆底
            authorClose.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x59000000)
            }
            row.background = GradientDrawable().apply {
                cornerRadius = dp(m.s(999f)).toFloat()
                setColor(ShortVideoTheme.softAccentBackground(accent))
                setStroke(dp(1f), accentLine)
            }
            val padH = dp(ShortVideoLayoutSpec.authorChipPaddingH(m))
            val padV = dp(ShortVideoLayoutSpec.authorChipPaddingV(m))
            row.setPadding(padH, padV, padH, padV)
            row.gravity = Gravity.CENTER_VERTICAL
            val chipAvatar = dp(ShortVideoLayoutSpec.authorChipAvatarSize(m))
            (avatarView.layoutParams as? LinearLayout.LayoutParams)?.let {
                it.width = chipAvatar
                it.height = chipAvatar
                avatarView.layoutParams = it
            }
            val gap = dp(ShortVideoLayoutSpec.authorChipGap(m))
            (author.layoutParams as? LinearLayout.LayoutParams)?.let {
                it.marginStart = gap
                author.layoutParams = it
            }
            val closeSize = dp(ShortVideoLayoutSpec.authorChipCloseSize(m))
            val closePad = dp(
                (ShortVideoLayoutSpec.authorChipCloseSize(m) - ShortVideoLayoutSpec.authorChipCloseIconSize(m)) / 2f
            )
            (authorClose.layoutParams as? LinearLayout.LayoutParams)?.let {
                it.width = closeSize
                it.height = closeSize
                it.marginStart = gap
                authorClose.layoutParams = it
            }
            authorClose.setPadding(closePad, closePad, closePad, closePad)
            author.maxWidth = dp(
                ShortVideoAuthorPolicy.chipTextMaxWidth(
                    ShortVideoLayoutSpec.authorChipMaxWidth(m),
                    ShortVideoLayoutSpec.authorChipAvatarSize(m),
                    ShortVideoLayoutSpec.authorChipCloseSize(m),
                    ShortVideoLayoutSpec.authorChipGap(m),
                    ShortVideoLayoutSpec.authorChipPaddingH(m) * 2f
                )
            ).coerceAtLeast(dp(20f))
            // 胶囊宽度 wrap：方屏左对齐贴内容边距，圆屏水平居中；纵向中心仍落在 UP 行规格 y
            val lp = row.layoutParams as? FrameLayout.LayoutParams ?: return
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            lp.gravity = if (m.round) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.TOP or Gravity.START
            lp.leftMargin = if (m.round) 0 else dp(ShortVideoLayoutSpec.contentInset(m))
            lp.rightMargin = 0
            val y = if (m.round) ShortVideoLayoutSpec.roundAuthorCenterY(m) else ShortVideoLayoutSpec.authorCenterY(m)
            // post 到布局后：padding 改变后的高度才是准的，中心落点才不会偏
            row.post {
                lp.topMargin = dp(y) - row.height / 2
                row.layoutParams = lp
            }
            row.setOnClickListener { host.exitAuthorMode() }
            avatarView.setOnClickListener { host.exitAuthorMode() }
            authorClose.setOnClickListener { host.exitAuthorMode() }
        } else {
            author.text = current.authorName
            author.typeface = Typeface.DEFAULT
            author.maxWidth = Integer.MAX_VALUE
            authorClose.visibility = View.GONE
            authorClose.background = null
            row.background = authorRowDefaultBackground
            row.setPadding(0, 0, 0, 0)
            (author.layoutParams as? LinearLayout.LayoutParams)?.let {
                it.marginStart = authorDefaultMarginStart
                author.layoutParams = it
            }
            applyAvatar(if (m.round) ShortVideoLayoutSpec.roundAvatarSize(m) else ShortVideoLayoutSpec.avatarSize(m))
            if (m.round) {
                placeRowCentered(row, ShortVideoLayoutSpec.roundAuthorCenterY(m), ShortVideoLayoutSpec.roundAuthorMaxWidth(m))
                row.gravity = Gravity.CENTER
            } else {
                placeRow(row, ShortVideoLayoutSpec.authorCenterY(m),
                    ShortVideoLayoutSpec.contentInset(m), ShortVideoLayoutSpec.contentRightInset(m))
                row.gravity = Gravity.CENTER_VERTICAL
            }
            row.setOnClickListener { showAuthor() }
            avatarView.setOnClickListener { showAuthor() }
        }
    }

    /**
     * 方屏进度条轨道粗细：热区整高不变（24dp），用上下 padding 把轨道夹在中间。
     * 只在布局与拖动开始 / 结束时调，逐帧进度更新不动 layoutParams。
     */
    private fun applyProgressTrack(trackHeight: Float) {
        val touch = ShortVideoLayoutSpec.progressTouchHeight(metrics)
        val pad = dp(((touch - trackHeight) / 2f).coerceAtLeast(0f))
        progress.setPadding(progress.paddingLeft, pad, progress.paddingRight, pad)
        (progress.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.height = dp(touch)
            progress.layoutParams = it
        }
    }

    /** 面板外形：方屏贴底、顶部圆角 18；圆屏内缩后居中圆角方块 181×181、圆角 28。 */
    private fun applyPanelShape() {
        val m = metrics
        (panel.layoutParams as? FrameLayout.LayoutParams)?.let {
            if (m.round) {
                val size = dp(ShortVideoLayoutSpec.roundPanelSize(m))
                it.width = size
                it.height = size
                it.gravity = Gravity.CENTER
            } else {
                it.width = dp(ShortVideoLayoutSpec.panelMaxWidth(m))
                it.height = dp(ShortVideoLayoutSpec.panelHeight(m, pendingPanelKind ?: ShortVideoLayoutSpec.PanelKind.DETAIL))
                it.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            panel.layoutParams = it
        }
        val corner = dp(if (m.round) ShortVideoLayoutSpec.roundPanelCorner(m) else ShortVideoLayoutSpec.panelCorner(m)).toFloat()
        panel.background = GradientDrawable().apply {
            setColor(palette.container)
            cornerRadii = if (m.round) {
                floatArrayOf(corner, corner, corner, corner, corner, corner, corner, corner)
            } else {
                floatArrayOf(corner, corner, corner, corner, 0f, 0f, 0f, 0f)
            }
        }
    }

    /** 当前面板类型：openPanel 时记下来，尺寸变化时按同一档重算高度。 */
    private var pendingPanelKind: ShortVideoLayoutSpec.PanelKind? = null

    private fun applyPanelHeight(kind: ShortVideoLayoutSpec.PanelKind) {
        pendingPanelKind = kind
        (panel.layoutParams as? FrameLayout.LayoutParams)?.let {
            // 圆屏面板是内缩居中的圆角方块，高度不随面板类型变。
            it.height = dp(
                if (metrics.round) ShortVideoLayoutSpec.roundPanelSize(metrics)
                else ShortVideoLayoutSpec.panelHeight(metrics, kind)
            )
            panel.layoutParams = it
        }
    }

    /** 圆屏底部行：水平居中、宽度夹在规格给的最宽内，纵向中心落在 y。 */
    private fun placeRowCentered(view: View, y: Float, maxWidth: Float) {
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.leftMargin = 0
        lp.rightMargin = 0
        lp.width = dp(maxWidth)
        val apply = {
            lp.topMargin = dp(y) - view.height / 2
            view.layoutParams = lp
        }
        if (view.height > 0) apply() else view.post { apply() }
    }

    /** 把一个视图的中心摆到 (x, y)；[size] 为负表示只摆中心、不改尺寸。 */
    private fun placeCentered(view: View, x: Float, y: Float, size: Float) {
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.gravity = Gravity.TOP or Gravity.START
        if (size > 0f) {
            lp.width = dp(size)
            lp.height = dp(size)
            lp.leftMargin = dp(x - size / 2f)
            lp.topMargin = dp(y - size / 2f)
        } else {
            // 尺寸未知（wrap_content）：先量一次再居中，避免文字被截。
            view.post {
                val p = view.layoutParams as? FrameLayout.LayoutParams ?: return@post
                p.leftMargin = dp(x) - view.width / 2
                p.topMargin = dp(y) - view.height / 2
                view.layoutParams = p
            }
            return
        }
        view.layoutParams = lp
    }

    /**
     * 把一行内容摆到给定的 y。三件事：横向从 [leftInset] 到屏宽减 [rightInset]，
     * 纵向中心（或顶边）落在 [y]。
     *
     * 之所以每一行单独定位而不是塞进一个 LinearLayout：设计稿标注的是每行的绝对 y
     * （212 / 228 / 246 / 266），用容器堆叠时实际位置由文字高度决定，永远对不上。
     */
    private fun placeRow(
        view: View,
        y: Float,
        leftInset: Float,
        rightInset: Float,
        topAligned: Boolean = false,
    ) {
        val lp = view.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = dp(leftInset)
        lp.rightMargin = dp(rightInset)
        val apply = {
            lp.topMargin = if (topAligned) dp(y) else dp(y) - view.height / 2
            lp.width = dp(metrics.widthDp - leftInset - rightInset)
            view.layoutParams = lp
        }
        if (view.height > 0) apply() else view.post { apply() }
    }

    /**
     * 给进度条上色。
     *
     * `progressTintList` / `progressBackgroundTintList` 是 API 21 的接口，Android 4.4 上直接赋值会
     * `NoSuchMethodError`（这个页面在 4.4 上是进得去的）。低版本没有等价的两段式上色手段（进度与
     * 底轨共用同一份 drawable，整体涂一个颜色比默认还难看），所以保持主题默认样子。
     */
    private fun tintProgress(bar: ProgressBar, color: Int, track: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        bar.progressTintList = ColorStateList.valueOf(color)
        bar.progressBackgroundTintList = ColorStateList.valueOf(track)
    }

    /** 给图标上色：`imageTintList` 是 API 21，低版本退回 [ImageView.setColorFilter]（API 1，视觉等价）。 */
    @Suppress("DEPRECATION")
    private fun tintIcon(view: ImageView, color: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            view.imageTintList = ColorStateList.valueOf(color)
        } else {
            view.setColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
    }

    private fun setHeight(view: View, h: Float) {
        (view.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.height = dp(h)
            view.layoutParams = it
        }
    }

    private fun renderFavourite() {
        favouriteIcon.setImageResource(if (state.favourite) R.drawable.icon_fav_1 else R.drawable.icon_fav_0)
        tintIcon(favouriteIcon, ShortVideoTheme.favouriteTint(accent, state.favourite))
    }

    private fun text(content: String, size: Float = 13f, color: Int = Color.WHITE): TextView =
        TextView(root.context).apply {
            text = content
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
            setLineSpacing(0f, 1.15f)
        }

    private fun button(label: String, action: () -> Unit): TextView =
        text(label, 14f, accent).apply {
            val p = (10 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
            setOnClickListener { action() }
            val ripple = TypedValue().let {
                root.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
                if (it.resourceId != 0) AppCompatResources.getDrawable(root.context, it.resourceId) else null
            }
            // setForeground 是 API 23、Context#getDrawable 是 API 21；低版本退成背景
            // （这些按钮本来没有背景，观感一致，只是少了前景层）。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                foreground = ripple
            } else {
                background = ripple
            }
        }

    private fun loading(): TextView = text(UiText.of("加载中…"), 13f, 0xB3FFFFFF.toInt()).also {
        panelContent.addView(it)
    }

    private inline fun load(showError: Boolean = true, crossinline block: () -> Unit) {
        val token = generation
        CenterThreadPool.run {
            try {
                block()
            } catch (e: Exception) {
                handler.post {
                    if (showError && token == generation && state.panelVisible) {
                        panelContent.removeAllViews()
                        panelContent.addView(text(UiText.of("加载失败，请稍后重试")))
                    }
                }
                MsgUtil.err(UiText.of("短视频面板："), e)
            }
        }
    }

    /**
     * 作者卡（设计稿 authorBody）：head（头像 / 名字 / 统计副行 / 关注）+ 两个入口
     * （「TA 的短视频」原地换源、「进入空间」跳既有空间页）+「最新投稿」横滑缩略图。
     *
     * 数据四路各自兜底：getUserInfo（粉丝 / 关注态）、navnum（投稿数，无需登录）、
     * upstat（获赞，需任意登录态，拿不到就隐藏该段）、arc/search 第一页（缩略图）。
     * 任何一路失败都不弹错、不阻塞其余路。
     */
    private fun showAuthor() {
        val current = item ?: return
        val ctx = root.context
        val m = metrics
        val round = m.round
        openPanel(ctx.getString(R.string.pagename_sv_author), ShortVideoLayoutSpec.PanelKind.AUTHOR)

        // ---- head：方屏横排（头像 + 名字/副行 + 关注钮），圆屏竖排居中、关注钮单独一行 ----
        val head = LinearLayout(ctx).apply {
            orientation = if (round) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (round) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
        }
        val headAvatarSize = dp(ShortVideoLayoutSpec.authorHeadAvatarSize(m))
        val avatarView = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(headAvatarSize, headAvatarSize).apply {
                if (!round) marginEnd = dp(ShortVideoLayoutSpec.authorHeadGap(m))
            }
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if (current.authorFace.isNotEmpty() && GlideUtil.canLoad(root)) {
            GlideUtil.requestRound(avatarView, current.authorFace, R.mipmap.placeholder)
        }
        head.addView(avatarView)

        val nameView = text(current.authorName, ShortVideoLayoutSpec.authorHeadNameSize(m)).apply {
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val statView = text("", ShortVideoLayoutSpec.authorHeadStatSize(m), palette.onSurfaceVariant)
        val followButton = authorPillButton(
            ctx.getString(if (followed) R.string.btn_sv_author_followed else R.string.btn_sv_author_follow),
            ShortVideoLayoutSpec.authorFollowHeight(m),
            ShortVideoLayoutSpec.authorFollowTextSize(m),
            ShortVideoLayoutSpec.authorFollowPaddingH(m),
            filled = true
        ) {}
        followButton.setOnClickListener { followUser(followButton) }

        if (round) {
            val gap = dp(ShortVideoLayoutSpec.authorHeadRoundGap(m))
            nameView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = gap }
            statView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = gap }
            head.addView(nameView)
            head.addView(statView)
        } else {
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(nameView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            texts.addView(statView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            head.addView(texts)
            head.addView(followButton)
        }
        panelContent.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (round) {
            val followRow = LinearLayout(ctx).apply { gravity = Gravity.CENTER_HORIZONTAL }
            followRow.addView(followButton)
            panelContent.addView(followRow, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ShortVideoLayoutSpec.authorFollowRoundMarginTop(m)) })
        }

        // ---- 两个入口：方屏各占一半，圆屏居中排 ----
        val btnH = ShortVideoLayoutSpec.authorBtnHeight(m)
        val btnText = ShortVideoLayoutSpec.authorBtnTextSize(m)
        val btnPad = ShortVideoLayoutSpec.authorBtnPaddingH(m)
        val primary = authorPillButton(ctx.getString(R.string.btn_sv_author_videos), btnH, btnText, btnPad, filled = true) {
            // 当前这条钉在第 0 位继续播（原地换源，不开新页面）
            host.enterAuthorMode(null)
        }
        // 播放小图标：矢量必须走 AppCompat 加载（minSdk 19 原生 TextView 不认 vector）
        StringUtil.getDrawable(ctx, R.drawable.ic_sv_play)?.let { icon ->
            val iconSize = dp(ShortVideoLayoutSpec.authorBtnIconSize(m))
            icon.setBounds(0, 0, iconSize, iconSize)
            TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(primary, icon, null, null, null)
            primary.compoundDrawablePadding = dp(m.s(4f))
        }
        val secondary = authorPillButton(ctx.getString(R.string.btn_sv_author_space), btnH, btnText, btnPad, filled = false) {
            openAuthor()
        }
        val btns = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (round) Gravity.CENTER_HORIZONTAL else Gravity.NO_GRAVITY
        }
        if (round) {
            btns.addView(primary)
            btns.addView(secondary, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(btnH)
            ).apply { marginStart = dp(ShortVideoLayoutSpec.authorBtnsGap(m)) })
        } else {
            btns.addView(primary, LinearLayout.LayoutParams(0, dp(btnH), 1f))
            btns.addView(secondary, LinearLayout.LayoutParams(0, dp(btnH), 1f).apply {
                marginStart = dp(ShortVideoLayoutSpec.authorBtnsGap(m))
            })
        }
        panelContent.addView(btns, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ShortVideoLayoutSpec.authorBtnsMarginTop(m)) })

        // ---- 最新投稿：标题 + 横滑缩略图（第一条 = 播放中，带徽标与主色描边）----
        val latestTitle = text(
            ctx.getString(R.string.text_sv_author_latest),
            ShortVideoLayoutSpec.authorLatestTitleSize(m),
            palette.onSurfaceVariant
        ).apply { gravity = if (round) Gravity.CENTER_HORIZONTAL else Gravity.START }
        panelContent.addView(latestTitle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(ShortVideoLayoutSpec.authorLatestMarginTop(m))
            bottomMargin = dp(ShortVideoLayoutSpec.authorLatestMarginBottom(m))
        })
        val thumbsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val thumbsScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(thumbsRow, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        panelContent.addView(thumbsScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val loadingView = loading()

        if (current.authorMid <= 0) {
            panelContent.removeView(loadingView)
            return
        }
        load(showError = false) {
            // 四路请求各自 try/catch：upstat 未登录拿不到 → likes=-1 → 副行隐藏获赞段，
            // 不显示 0、不弹错；缩略图失败只影响横滑区，head 照常填充。
            val info = try { UserInfoApi.getUserInfo(current.authorMid) } catch (e: Exception) { null }
            val videoCount = SpaceStatApi.getVideoCount(current.authorMid)
            val likes = SpaceStatApi.getLikes(current.authorMid)
            val cards = ArrayList<VideoCard>()
            val cardsOk = try {
                UserInfoApi.getUserVideos(current.authorMid, 1, null, UserInfoApi.ORDER_PUBDATE, cards) == 0
            } catch (e: Exception) {
                false
            }
            handler.post {
                if (item?.aid != current.aid || !state.panelVisible) return@post
                panelContent.removeView(loadingView)
                if (info != null) {
                    followed = info.followed
                    refreshFollowButton(followButton)
                    if (info.name.isNotEmpty()) nameView.text = info.name
                    if (info.avatar.isNotEmpty() && GlideUtil.canLoad(root)) {
                        GlideUtil.requestRound(avatarView, info.avatar, R.mipmap.placeholder)
                    }
                }
                val fansText = info?.let {
                    ctx.getString(R.string.text_sv_author_stat_fans, StringUtil.toWan(it.fans.toLong()))
                }
                val videosText = if (videoCount >= 0) {
                    ctx.getString(R.string.text_sv_author_stat_videos, videoCount)
                } else null
                // 圆屏副行按设计稿只有「粉丝 · 投稿」，没有获赞
                val likesText = if (!round && likes >= 0) {
                    ctx.getString(R.string.text_sv_author_stat_likes, StringUtil.toWan(likes))
                } else null
                statView.text = ShortVideoAuthorPolicy.statLine(fansText, videosText, likesText)
                if (cardsOk) {
                    val face = info?.avatar?.takeIf { it.isNotEmpty() } ?: current.authorFace
                    val fetched = cards.map { ShortVideoAuthorPolicy.itemFromCard(it, current.authorMid, face) }
                    buildAuthorThumbs(
                        thumbsRow,
                        ShortVideoAuthorPolicy.orderAuthorItems(current, fetched),
                        current
                    )
                } else {
                    thumbsScroll.visibility = View.GONE
                    panelContent.addView(text(
                        ctx.getString(R.string.msg_sv_author_list_failed), 12f, palette.onSurfaceVariant
                    ))
                }
            }
        }
    }

    /** 作者卡里的胶囊按钮：主色浅底（filled）或白 7% 底，高度 / 字号 / 内边距全从规格取。 */
    private fun authorPillButton(
        label: String,
        height: Float,
        textSizeSp: Float,
        padH: Float,
        filled: Boolean,
        action: () -> Unit
    ): TextView = TextView(root.context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        setTextColor(if (filled) accentLine else Color.WHITE)
        gravity = Gravity.CENTER
        maxLines = 1
        val p = dp(padH)
        setPadding(p, 0, p, 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(metrics.s(999f)).toFloat()
            setColor(if (filled) ShortVideoTheme.softAccentBackground(accent) else palette.containerHigh)
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(height))
        setOnClickListener { action() }
    }

    /** 最新投稿横滑条：封面 + 右下播放量；当前播放那条带「播放中」徽标与主色描边。 */
    private fun buildAuthorThumbs(container: LinearLayout, list: List<ShortVideoItem>, current: ShortVideoItem) {
        container.removeAllViews()
        val m = metrics
        val ctx = root.context
        val w = dp(ShortVideoLayoutSpec.authorThumbWidth(m))
        val h = dp(ShortVideoLayoutSpec.authorThumbHeight(m))
        val corner = ShortVideoLayoutSpec.authorThumbCorner(m)
        list.forEachIndexed { index, video ->
            val isCurrent = video.aid == current.aid
            val cell = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(w, h).apply {
                    if (index > 0) marginStart = dp(ShortVideoLayoutSpec.authorThumbGap(m))
                }
                background = GradientDrawable().apply {
                    cornerRadius = dp(corner).toFloat()
                    setColor(0x33FFFFFF)
                    if (isCurrent) setStroke(dp(2f), accentLine)
                }
                // 点缩略图 = 从这一条开始「只看 TA」
                setOnClickListener { host.enterAuthorMode(video) }
            }
            val image = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            cell.addView(image)
            if (isCurrent) {
                val badge = text(ctx.getString(R.string.text_sv_author_playing), ShortVideoLayoutSpec.authorThumbLabelSize(m)).apply {
                    setTypeface(typeface, Typeface.BOLD)
                    // 小字号的实底徽标要用与实际底色对比度更高的文字色。
                    setTextColor(if (ShortVideoTheme.prefersDarkIcons(accent, palette.container)) palette.container else Color.WHITE)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(m.s(3f)).toFloat()
                        setColor(accent)
                    }
                    val p = dp(m.s(3f))
                    setPadding(p, 0, p, 0)
                }
                cell.addView(badge, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    topMargin = dp(m.s(3f))
                    marginEnd = dp(m.s(3f))
                })
            }
            if (video.viewCount.isNotEmpty()) {
                val count = text(video.viewCount, ShortVideoLayoutSpec.authorThumbLabelSize(m)).apply {
                    setShadowLayer(2f, 0f, 1f, Color.BLACK)
                }
                cell.addView(count, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.START
                    bottomMargin = dp(m.s(2f))
                    marginStart = dp(m.s(3f))
                })
            }
            if (video.cover.isNotEmpty() && GlideUtil.canLoad(root)) {
                GlideUtil.request(image, video.cover, corner.toInt(), R.mipmap.placeholder)
            }
            container.addView(cell)
        }
    }

    private fun refreshFollowButton(button: TextView) {
        button.text = root.context.getString(
            if (followed) R.string.btn_sv_author_followed else R.string.btn_sv_author_follow
        )
    }

    private fun followUser(button: TextView) {
        val current = item ?: return
        button.isEnabled = false
        load {
            val code = UserInfoApi.followUser(current.authorMid, !followed)
            handler.post {
                button.isEnabled = true
                if (code == 0) {
                    followed = !followed
                    refreshFollowButton(button)
                } else MsgUtil.showMsg(root.context.getString(R.string.msg_sv_operation_failed, code))
            }
        }
    }

    private fun openAuthor() {
        val current = item ?: return
        activity.startActivity(Intent(activity, UserInfoActivity::class.java).putExtra("mid", current.authorMid))
    }

    private fun showDescription() {
        val current = item ?: return
        openPanel(UiText.of("简介"), ShortVideoLayoutSpec.PanelKind.DETAIL)
        panelContent.addView(text(current.title, 16f))
        panelContent.addView(text(current.desc.ifBlank { UiText.of("这个视频没有简介") }))
    }

    private fun showComments() {
        val current = item ?: return
        openPanel(UiText.of("评论"), ShortVideoLayoutSpec.PanelKind.DETAIL)
        panelContent.addView(button(UiText.of("打开完整评论")) {
            activity.startActivity(Intent(activity, VideoInfoActivity::class.java)
                .putExtra("aid", current.aid).putExtra("bvid", current.bvid).putExtra("seekReply", 1L))
        })
        loading()
        load {
            val replies = ArrayList<Reply>()
            ReplyApi.getReplies(current.aid, 0, 1, ContentType.Video, 1, replies)
            handler.post {
                if (item?.aid == current.aid && state.panelVisible) {
                    panelContent.removeViewAt(panelContent.childCount - 1)
                    if (replies.isEmpty()) panelContent.addView(text(UiText.of("还没有评论")))
                    replies.take(10).forEach { reply ->
                        panelContent.addView(text(UiText.of("${reply.sender.name} · ${StringUtil.toWan(reply.likeCount.toLong())} 赞"), 12f, accent))
                        panelContent.addView(text(reply.message.toString()))
                    }
                }
            }
        }
    }

    private fun toggleFavourite() {
        val current = item ?: return
        favourite.isEnabled = false
        load {
            var folderId = favouriteFolderId
            if (folderId == 0L) {
                val folders = FavoriteApi.getFavoriteFolders(SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0))
                folderId = folders.firstOrNull { it.isDefault }?.mediaId ?: folders.firstOrNull()?.mediaId ?: 0L
                favouriteFolderId = folderId
            }
            val code = if (state.favourite) FavoriteApi.deleteFavorite(current.aid, folderId)
            else FavoriteApi.addFavorite(current.aid, folderId)
            handler.post {
                favourite.isEnabled = true
                if (code == 0) {
                    state.setFavourite(!state.favourite)
                    renderFavourite()
                    MsgUtil.showMsg(UiText.of(if (state.favourite) "已收藏" else "已取消收藏"))
                } else MsgUtil.showMsg(UiText.of("操作失败（$code）"))
            }
        }
    }

    private fun chooseFolder() {
        val current = item ?: return
        loadingFolderDialog(current)
    }

    private fun loadingFolderDialog(current: ShortVideoItem) {
        load {
            val folders = FavoriteApi.getFavoriteFolders(SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0))
            handler.post {
                if (item?.aid != current.aid) return@post
                TerminalDialog.singleChoice(root.context, root.context.getString(R.string.text_sv_choose_folder), folders.map { it.name },
                    folders.indexOfFirst { it.mediaId == favouriteFolderId }) { sheet, index ->
                    sheet.dialog.dismiss()
                    addToFolder(current, folders[index])
                }.show()
            }
        }
    }

    private fun addToFolder(current: ShortVideoItem, folder: FavoriteFolder) {
        load {
            val code = FavoriteApi.addFavorite(current.aid, folder.mediaId)
            handler.post {
                if (code == 0) {
                    favouriteFolderId = folder.mediaId
                    state.setFavourite(true)
                    renderFavourite()
                    MsgUtil.showMsg(root.context.getString(R.string.msg_sv_favourited_to, folder.name))
                } else MsgUtil.showMsg(UiText.of("操作失败（$code）"))
            }
        }
    }

    /**
     * 「更多」面板——整屏压暗 + 三列网格，与播放器 v2 稿的 morePanel 同一个控件形态。
     *
     * 设计稿 moreBody 的注释：「与 v2 稿 morePanel 同尺寸（圆屏格 46x46 / 间距 4，
     * 方屏格 64x58 / 间距 6）；短视频一页放完，不要页码点」。
     * 所以它不是底部弹层，也不分页。
     */
    private fun showMore() {
        moreLayer.visibility = View.VISIBLE
        // 打开弹层时「只留画面」：常驻层整层不画（设计稿 feedLayer 里的 showUI 判定）。
        controls.visibility = View.GONE
        topScrim.visibility = View.GONE
        bottomScrim.visibility = View.GONE
        arcProgress.visibility = View.GONE
        idleLine.visibility = View.GONE
        moreFoot.text = UiText.of("音量 " + host.currentVolumePercent() + "% · 点空白处收起")
        buildMoreGrid()
    }

    private fun hideMore() {
        moreLayer.visibility = View.GONE
        renderControls()
    }

    /** 网格一格：图标或文字（倍速/清晰度在设计稿里就是文字），加名称与开启态。 */
    private class MoreEntry(
        val icon: Int,
        val glyph: String?,
        val label: CharSequence,
        val on: Boolean,
        val action: () -> Boolean,
    )

    private fun moreEntries(): List<MoreEntry> = listOf(
        MoreEntry(R.drawable.ic_player_v2_danmaku, null, UiText.of("弹幕"), activity.isDanmakuVisible) {
            host.toggleDanmaku(); true
        },
        MoreEntry(0, fmtSpeed(host.currentSpeed()), UiText.of("倍速"), host.currentSpeed() != 1f) {
            showSpeed(); true
        },
        MoreEntry(0, currentQualityLabel(), UiText.of("清晰度"), false) {
            showQuality(); true
        },
        MoreEntry(R.drawable.ic_player_v2_voldown, null, UiText.of("音量 -"), false) {
            host.changeVolume(false); false
        },
        MoreEntry(R.drawable.ic_player_v2_volup, null, UiText.of("音量 +"), false) {
            host.changeVolume(true); false
        },
        MoreEntry(R.drawable.ic_player_more_clock, null, UiText.of("稍后再看"), false) {
            addWatchLater(); false
        },
        MoreEntry(R.drawable.ic_player_more_download, null, activity.getString(R.string.btn_download), false) {
            download(); false
        },
        MoreEntry(R.drawable.ic_sv_ext, null, UiText.of("完整详情"), false) {
            openFullDetail(); false
        },
        MoreEntry(R.drawable.ic_player_v2_rotate, null, activity.getString(activity.nextOrientationLabel()), false) {
            activity.togglePlaybackOrientation(); false
        },
        MoreEntry(R.drawable.ic_sv_rotate, null, UiText.of("旋转画面"), false) {
            host.rotateVideo(); false
        },
        MoreEntry(R.drawable.ic_sv_hand, null, UiText.of("手势说明"), false) {
            showGestureHelp(); true
        },
    )

    private fun fmtSpeed(value: Float): String =
        if (value % 1f == 0f) String.format(Locale.US, "%.1fx", value)
        else String.format(Locale.US, "%.2fx", value)

    private fun currentQualityLabel(): String {
        val current = item ?: return "--"
        val names = current.qnStrList ?: return "--"
        val values = current.qnValueList ?: return "--"
        val index = values.indexOf(current.currentQuality)
        if (index !in names.indices) return "--"
        return names[index].substringBefore(' ').trim().ifEmpty { "--" }
    }

    /**
     * 画「更多」网格。格子尺寸按规格缩放：方屏 64x58 / 间距 6，圆屏 46x46 / 间距 4。
     *
     * 项目数超过 3×3（含整屏/画面两种旋转，共 11 项 = 4 行）时，格高按规格里的
     * [ShortVideoLayoutSpec.moreGridCellHeight] 缩一点、网格顶边按
     * [ShortVideoLayoutSpec.moreGridTop] 夹在标题与底注之间，免得压住标题或底注。
     */
    private fun buildMoreGrid() {
        val m = metrics
        val round = metrics.round
        val entries = moreEntries()
        val rows = (entries.size + ShortVideoLayoutSpec.MORE_COLUMNS - 1) / ShortVideoLayoutSpec.MORE_COLUMNS
        val cellW = ShortVideoLayoutSpec.moreCellWidth(m)
        val cellH = ShortVideoLayoutSpec.moreGridCellHeight(m, rows)
        val gap = ShortVideoLayoutSpec.moreCellGap(m)
        val gridW = cellW * ShortVideoLayoutSpec.MORE_COLUMNS + gap * (ShortVideoLayoutSpec.MORE_COLUMNS - 1)
        val gridH = cellH * rows + gap * (rows - 1)
        moreGrid.removeAllViews()

        entries.chunked(ShortVideoLayoutSpec.MORE_COLUMNS).forEachIndexed { rowIndex, row ->
            val line = LinearLayout(root.context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            row.forEachIndexed { col, entry ->
                line.addView(
                    buildMoreCell(entry, round),
                    LinearLayout.LayoutParams(dp(cellW), dp(cellH)).apply {
                        if (col > 0) marginStart = dp(gap)
                    },
                )
            }
            repeat(ShortVideoLayoutSpec.MORE_COLUMNS - row.size) {
                line.addView(View(root.context), LinearLayout.LayoutParams(dp(cellW), dp(cellH)).apply {
                    marginStart = dp(gap)
                })
            }
            moreGrid.addView(line, LinearLayout.LayoutParams(-2, dp(cellH)).apply {
                if (rowIndex > 0) topMargin = dp(gap)
            })
        }

        // 标题：圆屏居中 y=20；方屏左对齐 18,16（与设计稿 moreBody 一致）。
        val titleTop = if (round) m.s(20f) else m.s(16f)
        (moreTitle.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.gravity = if (round) Gravity.TOP or Gravity.CENTER_HORIZONTAL
            else Gravity.TOP or Gravity.START
            it.topMargin = dp(titleTop)
            it.leftMargin = if (round) 0 else dp(m.s(18f))
            moreTitle.layoutParams = it
        }
        moreTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, m.scale * (if (round) 12f else 13f))

        // 收起按钮只在方屏显示（圆屏点空白收起）。
        moreClose.visibility = if (round) View.GONE else View.VISIBLE
        (moreClose.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.gravity = Gravity.TOP or Gravity.END
            it.rightMargin = dp(m.s(8f))
            it.topMargin = dp(m.s(7f))
            moreClose.layoutParams = it
        }

        (moreGrid.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(ShortVideoLayoutSpec.moreGridTop(m, rows))
            it.width = dp(gridW)
            it.height = dp(gridH)
            moreGrid.layoutParams = it
        }
        val footTop = ShortVideoLayoutSpec.moreFootTop(m)
        (moreFoot.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(footTop)
            it.width = dp(metrics.widthDp)
            moreFoot.layoutParams = it
        }
        moreFoot.setTextSize(TypedValue.COMPLEX_UNIT_SP, m.scale * 9f)
    }

    /** 一格：图标/文字在上、名称在下；开启态染强调色（设计稿：只有「已开启」上色）。 */
    private fun buildMoreCell(entry: MoreEntry, round: Boolean): View {
        val m = metrics
        val tint = if (entry.on) accentLine else ShortVideoTheme.WHITE
        val cell = LinearLayout(root.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(m.s(if (round) 8f else 10f)).toFloat()
                setColor(palette.containerHigh)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val keepOpen = entry.action()
                if (keepOpen) buildMoreGrid() else hideMore()
            }
        }
        val glyph = m.s(if (round) 18f else 20f)
        if (entry.glyph != null) {
            cell.addView(TextView(root.context).apply {
                text = entry.glyph
                setTextColor(tint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, m.scale * (if (round) 10f else 12f))
                gravity = Gravity.CENTER
                maxLines = 1
            }, LinearLayout.LayoutParams(-2, dp(glyph)))
        } else {
            cell.addView(ImageView(root.context).apply {
                setImageResource(entry.icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setColorFilter(tint)
            }, LinearLayout.LayoutParams(dp(glyph), dp(glyph)))
        }
        cell.addView(TextView(root.context).apply {
            text = entry.label
            setTextColor(tint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, m.scale * (if (round) 8f else 9f))
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-2, dp(m.s(if (round) 13f else 15f))).apply {
            topMargin = dp(m.s(if (round) 2f else 4f))
        })
        return cell
    }

    private fun addWatchLater() {
        val current = item ?: return
        load {
            val code = WatchLaterApi.add(current.aid)
            handler.post { MsgUtil.showMsg(UiText.of(if (code == 0) "已加入稍后再看" else "操作失败（$code）")) }
        }
    }

    private fun openFullDetail() {
        val current = item ?: return
        activity.startActivity(Intent(activity, VideoInfoActivity::class.java)
            .putExtra("aid", current.aid).putExtra("bvid", current.bvid))
    }

    /**
     * 手势说明：写进**面板层**，所以必须先把「更多」弹层收掉。
     *
     * 「更多」是独立的一层（整屏压暗 + 网格），面板层在它下面且此刻是 GONE。
     * 之前只往 panelContent 里塞文字而没人把面板置为可见，点了这一格什么也不会发生。
     */
    private fun showGestureHelp() {
        hideMore()
        openPanel("手势说明", ShortVideoLayoutSpec.PanelKind.DETAIL)
        panelContent.removeAllViews()
        panelContent.addView(text(UiText.of(
            "单击：进出沉浸（显隐全部常驻层）\n" +
                activity.getString(
                    if (SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_DOUBLETAP_RESTORE_SCREEN, true))
                        R.string.short_video_double_tap_restore else R.string.short_video_double_tap_pause
                ) +
                "按住：3 倍速，松手还原（放大时不生效）\n" +
                "上下滑 / 表冠：换条\n" +
                "双指：缩放；放大后单指 / 双指拖动画面\n" +
                activity.getString(R.string.short_video_gesture_help_toggle_orientation) +
                "更多 → 旋转画面：点一下转 90°，再点还原\n" +
                "静置 3 秒：播放时自动进沉浸"
        ), 12f))
    }

    private fun showSpeed() {
        val values = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        TerminalDialog.singleChoice(root.context, UiText.of("播放速度"), values.map { "${it}x" }, 2) { sheet, index ->
            sheet.dialog.dismiss()
            host.setSpeed(values[index])
        }.show()
    }

    private fun showQuality() {
        val current = item ?: return
        val names = current.qnStrList
        val values = current.qnValueList
        if (names == null || values == null || names.isEmpty() || values.isEmpty()) {
            MsgUtil.showMsg(root.context.getString(R.string.msg_sv_quality_not_loaded))
            return
        }
        TerminalDialog.singleChoice(root.context, UiText.of("清晰度"), names.toList(),
            values.indexOf(current.currentQuality).coerceAtLeast(0)) { sheet, index ->
            sheet.dialog.dismiss()
            if (index in values.indices) host.changeQuality(values[index])
        }.show()
    }

    private fun download() {
        val current = item ?: return
        val data = PlayerData()
        data.title = current.title
        data.aid = current.aid
        data.bvid = current.bvid
        data.cid = current.cid
        data.videoUrl = current.videoUrl
        data.danmakuUrl = current.danmakuUrl
        data.qn = current.currentQuality
        data.qnStrList = current.qnStrList
        data.qnValueList = current.qnValueList
        data.uploaderMid = current.authorMid
        activity.startActivity(Intent(activity, JumpToPlayerActivity::class.java)
            .putExtra("data", data).putExtra("download", 1))
    }

    /**
     * 表冠事件入口：由 Activity.dispatchGenericMotionEvent 在视图树分发**之前**调用，
     * 命中才消费。只接管编码器源（与 TutorialPagerActivity 同口径）；滚轮源的手感
     * 由兼容模式与既有兜底统一治理，这里不重造。返回 false 时事件走原分发链，老布局不受影响。
     */
    fun onRotaryEvent(event: MotionEvent): Boolean {
        if (CrownSourcePolicy.kindOf(event.action, event.source) != CrownSourcePolicy.ENCODER) return false
        // 兼容模式 = 整体回退最后一个正式版的口径，不在这条新路上接管。
        if (RotaryEncoderSupport.isCompatMode()) return false
        // 总开关关闭或灵敏度填 0 时 multipleOf 返回 0：尊重用户关闭，交回原链路。
        val multiple = RotaryEncoderSupport.multipleOf(com.RobinNotBad.BiliClient.util.CrownTuning.KIND_SCROLL)
        if (multiple <= 0f) return false
        // 「更多」是一页放完的整屏弹层，没有可滚内容：吞掉，免得背后的信息流被滚走。
        if (moreLayer.visibility == View.VISIBLE) return true
        // 面板打开时表冠滚面板内容而不是换条。兜底 handlePage 的 DFS 会先命中信息流
        // 的竖向 RecyclerView，盖不住面板，所以这里显式把事件交给面板的 ScrollView。
        if (state.panelVisible) {
            val scroll = panelContent.parent as? ScrollView ?: return true
            if (!scroll.canScrollVertically(1) && !scroll.canScrollVertically(-1)) return true
            return RotaryEncoderSupport.handle(scroll, event, multiple, false) { scroll.smoothScrollBy(0, it) }
        }
        val ratio = RotaryEventPolicy.rawScrollRatio(
            event.getAxisValue(MotionEvent.AXIS_SCROLL),
            event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        )
        val (accumulated, steps) = ShortVideoRotaryPolicy.feed(rotaryAccumulated, ratio, multiple)
        rotaryAccumulated = accumulated
        if (steps != 0) host.switchVideo(steps)
        return true
    }

    internal val inputOverlay: View?
        get() = when {
            moreLayer.visibility == View.VISIBLE -> moreLayer
            state.panelVisible -> panelContent.parent as? ScrollView ?: panel
            else -> null
        }

    fun syncPlayback() {
        // 只在真变化时通知状态机：onPlayingChanged 会重置静置计时器，
        // 无条件调用会让「静置 3 秒自动进沉浸」永远差最后一步。
        val playing = host.isPlaying()
        if (playing != state.playing) state.onPlayingChanged(playing, System.currentTimeMillis())
        renderControls()
    }

    fun release() {
        generation++
        item = null
        root.removeOnAttachStateChangeListener(this)
        handler.removeCallbacksAndMessages(null)
        root.removeOnLayoutChangeListener(layoutListener)
        // 共享布局会留在回收池。解除旧控制器的引用，并归还动态创建的面板内容。
        progress.setOnSeekBarChangeListener(null)
        favourite.setOnLongClickListener(null)
        for (view in arrayOf(backButton, moreButton, moreDim, moreClose, descriptionCell,
            commentsCell, authorRow, authorClose, authorAvatar,
            favourite, scrim)) {
            view.setOnClickListener(null)
        }
        scrim.visibility = View.GONE
        moreLayer.visibility = View.GONE
        panelContent.removeAllViews()
        moreGrid.removeAllViews()
        // 画面层子 View 是本实例插进去的：holder 复用重建新实例前先摘掉，避免叠两层弧/细线
        (arcProgress.parent as? ViewGroup)?.removeView(arcProgress)
        (idleLine.parent as? ViewGroup)?.removeView(idleLine)
    }
}
