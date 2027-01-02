package com.RobinNotBad.BiliClient.player

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R

/** 普通播放器的「更多」网格：持有分页、手势与布局状态，点击仍转交原按钮。 */
@SuppressLint("ClickableViewAccessibility")
internal class PlayerMorePanel(
    private val activity: Activity,
    private val viewport: () -> Viewport,
    private val density: () -> Float,
    private val palette: PlayerM3Palette,
    private val accentSoft: Int,
    private val accentWithAlpha: (Int) -> Int,
    private val slotOf: (String) -> View?,
    private val slotIsOn: (String) -> Boolean,
    private val onOpening: () -> Unit,
    private val onClosed: () -> Unit,
    private val syncControls: () -> Unit
) {
    data class Viewport(
        val spec: PlayerNewUiFormSpec.Spec,
        val round: Boolean,
        val widthDp: Float,
        val heightDp: Float
    )

    private val gridHost = FrameLayout(activity)
    private val grid = LinearLayout(activity)
    private val gridTitle = TextView(activity)
    private val gridHint = TextView(activity)
    private val gridDots = FrameLayout(activity)
    /** 「更多」面板的居中容器（网格[+点列行] + 提示），落点由 [PlayerNewUiFormSpec.gridFit] 算。 */
    private var gridCenterBlock: LinearLayout? = null
    /** 方屏面板右上角收起按钮（圆屏没有，设计稿 morePanel 口径）。 */
    private var gridCollapse: ImageButton? = null
    /** 最近一次算出的网格自适应几何；面板开着时尺寸变化要按它重摆。 */
    private var currentFit: PlayerNewUiFormSpec.GridFit? = null
    /** 翻页手势刚翻过页时置真：随后的那次 click 不该把面板关掉。 */
    private var gridFlinged = false
    private var gridKeys = listOf<String>()
    private var gridPage = 0

    /**
     * 「更多」分页网格（设计稿 morePanel）：不留卡片底，格子直接浮在画面上。
     *
     * 这里只搭**结构**，所有落点/字号/格尺寸由 [PlayerNewUiFormSpec.gridFit] 在
     * [renderGridPage] 里按真实屏幕算（见 [applyGridChrome]）——192dp 小方屏整块等比缩、
     * 圆屏整块落内接正方形且四角不切，热区恒 ≥24dp。结构沿用上一轮的居中容器：
     *
     * - 方屏：centerBlock(竖直, 内部 CENTER) 装 gridRow(网格 + 页码点横排) + 提示行；
     *   收起按钮是 gridHost 的绝对定位子层（顶栏时钟下方，极矮屏挪右下角）。
     * - 圆屏：centerBlock 装网格 + 提示行；页码点列直接挂 gridHost，绝对定位在网格右侧、
     *   对**屏幕中心**竖直居中（设计稿 dy116.5），不跟着网格块走。
     *
     * 翻页只走上下滑（播放页有右滑返回，横向翻页会抢手势）。
     */
    fun attach(overlay: ViewGroup) {
        val roundShape = viewport().round
        // 设计稿 morePanel 底下压着 dim 0.84 的视频层：整屏压暗，只剩面板。
        gridHost.setBackgroundColor(0xd6000000.toInt())
        gridHost.setOnClickListener {
            if (gridFlinged) { gridFlinged = false; return@setOnClickListener }
            close()
        }
        gridTitle.apply {
            text = activity.getString(R.string.player_more_panel_title)
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = if (roundShape) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
        }
        // 初值只是占位：面板打开前 gridHost 是 GONE，首次 renderGridPage 会按 fit 全部重设。
        gridHost.addView(gridTitle, FrameLayout.LayoutParams(-2, dp(16)))
        grid.orientation = LinearLayout.VERTICAL
        grid.gravity = Gravity.CENTER
        val centerBlock = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            // 容器自身高度 = 可用区域（标题区以下、底边距以上），内部 CENTER 让
            // 「网格 + 提示」整组居中：行数变化只动网格顶边，整块中心不漂移。
            gravity = Gravity.CENTER
        }
        if (roundShape) {
            centerBlock.addView(grid, LinearLayout.LayoutParams(-2, -2))
            gridHost.addView(gridDots, FrameLayout.LayoutParams(dp(24), dp(24)))
        } else {
            val gridRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false
            }
            gridRow.addView(grid, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_VERTICAL })
            gridRow.addView(gridDots, LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                marginStart = dp(2)
                gravity = Gravity.CENTER_VERTICAL
            })
            centerBlock.addView(gridRow, LinearLayout.LayoutParams(-2, -2))
        }
        gridHint.apply {
            setTextColor(palette.onSurfaceVariant)
            gravity = Gravity.CENTER
        }
        centerBlock.addView(gridHint, LinearLayout.LayoutParams(-2, dp(12)))
        gridHost.addView(centerBlock, FrameLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        })
        gridCenterBlock = centerBlock
        // 方屏收起按钮（设计稿 ib(214,25)：三点图标 more）；落点/热区由 fit 算，
        // 热区 ≥24dp 不缩，顶边压在顶栏时钟底边（32dp）以下，不压时钟。圆屏没有这个按钮。
        if (!roundShape) {
            gridCollapse = ImageButton(activity).apply {
                setImageResource(R.drawable.ic_player_v2_more)
                contentDescription = activity.getString(R.string.player_more_panel_collapse)
                background = null
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setOnClickListener { close() }
            }
            gridHost.addView(gridCollapse, FrameLayout.LayoutParams(dp(24), dp(24)).apply {
                gravity = Gravity.TOP or Gravity.START
            })
        }
        overlay.addView(gridHost, FrameLayout.LayoutParams(-1, -1))
        gridHost.visibility = View.GONE
        gridHost.setOnTouchListener { _, event -> handleGridTouch(event) }
    }

    fun open(keys: List<String>) {
        gridKeys = keys
        gridPage = 0
        onOpening()
        gridHost.visibility = View.VISIBLE
        renderGridPage()
    }

    fun close() {
        gridHost.visibility = View.GONE
        onClosed()
    }

    val isOpen: Boolean
        get() = gridHost.visibility == View.VISIBLE

    fun relayoutIfOpen() {
        if (isOpen) renderGridPage()
    }

    fun containsButton(view: View): Boolean {
        var current = view.parent
        while (current is View) {
            if (current === grid) return true
            current = current.parent
        }
        return false
    }

    /**
     * 「更多」面板的翻页手势。
     *
     * 原来只挂 `onFling`——它要求手指**甩得够快**（速度阈值），慢慢拖、短距离拖都判不出来，
     * 用户体感就是「划不动」。这里补两条更宽容的判据：
     * - 快速甩动（沿用 onFling）；
     * - **按下到抬起纵向位移超过阈值**（慢速长拖也算），按方向翻页。
     * 两者都不满足才交回给点击（点空白关闭面板）。
     */
    private var gridDownX = 0f
    private var gridDownY = 0f
    private var gridDragged = false

    private fun handleGridTouch(event: android.view.MotionEvent): Boolean {
        gridGesture.onTouchEvent(event)
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                gridDownX = event.x
                gridDownY = event.y
                gridDragged = false
            }
            android.view.MotionEvent.ACTION_UP -> {
                val dy = event.y - gridDownY
                val dx = event.x - gridDownX
                val minDrag = dp(gridDragThresholdDp())
                if (!gridDragged && kotlin.math.abs(dy) >= minDrag &&
                    kotlin.math.abs(dy) > kotlin.math.abs(dx)
                ) {
                    flipGridPage(if (dy < 0) 1 else -1)
                    gridDragged = true
                }
                if (gridDragged) {
                    // 这一串手势已经被判成翻页：吞掉随后的 click，别顺手把面板关掉。
                    gridFlinged = true
                }
            }
        }
        return false
    }

    /** 判定一次「拖动翻页」所需的纵向位移（dp）：取屏幕高度的 6%，再夹在 24~56dp 之间。 */
    private fun gridDragThresholdDp(): Float =
        (viewport().heightDp * 0.06f).coerceIn(24f, 56f)

    private fun flipGridPage(delta: Int) {
        val pages = PlayerNewUiGeometry.pages(gridKeys, gridPageSize())
        if (pages.size < 2) return
        gridPage = ((gridPage + delta) % pages.size + pages.size) % pages.size
        gridFlinged = true
        renderGridPage()
    }

    private val gridGesture by lazy {
        android.view.GestureDetector(activity, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent): Boolean = true
            override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
                val pages = PlayerNewUiGeometry.pages(gridKeys, gridPageSize())
                if (pages.size < 2 || kotlin.math.abs(vy) < kotlin.math.abs(vx)) return false
                gridPage = if (vy < 0) (gridPage + 1) % pages.size else (gridPage - 1 + pages.size) % pages.size
                gridFlinged = true
                renderGridPage()
                return true
            }
        })
    }

    /**
     * 页数估计：按每页 9 格估，喂给 [PlayerNewUiFormSpec.gridFit] 约束点列。
     * 实际行数 ≥3（fit 保证 3 行放得下），所以实际页数 ≤ 估计值，点列约束偏保守、安全。
     */
    private fun gridPageEstimate(): Int =
        ((gridKeys.size + PlayerNewUiGeometry.GRID_PAGE_SIZE - 1) / PlayerNewUiGeometry.GRID_PAGE_SIZE).coerceAtLeast(1)

    private fun fitForViewport(): PlayerNewUiFormSpec.GridFit {
        val current = viewport()
        return PlayerNewUiFormSpec.gridFit(current.spec, current.round, current.widthDp, current.heightDp, gridPageEstimate())
    }

    /** 当前网格几何：面板开着用最近一次算好的，没开过就按当前屏幕现算。 */
    private fun gridFitNow(): PlayerNewUiFormSpec.GridFit =
        currentFit ?: fitForViewport()

    /**
     * 这一页最多放几格：按 fit 给出的可用高度（标题区以下、提示区以上）算行数，3 列铺开。
     *
     * 用户要求「手机播放器一页展示全部的更多按钮」——固定 9 格分页在横屏/长屏上会把
     * 明明放得下的按钮硬拆成两页。改成按实际空间算：放得下就一页全给。
     */
    private fun gridPageSize(): Int {
        val fit = gridFitNow()
        return PlayerNewUiGeometry.gridCapacity(fit.cellH, fit.gap, fit.availH)
    }

    /**
     * 把 fit 算出的面板「外壳」参数一次性落到视图上：标题、居中容器、网格本体、提示、
     * 页码点列、收起按钮。格子内容由 [renderGridPage] 逐格重建。
     *
     * [gridH] 是**当前页实际行数**的网格高（可能不足 3 行）；居中容器会把「网格 + 提示」
     * 整组在可用区域里居中，行数变化只动顶边、中心不漂移。
     */
    private fun applyGridChrome(fit: PlayerNewUiFormSpec.GridFit, pageCount: Int, gridH: Float) {
        gridTitle.textSize = fit.titleText
        (gridTitle.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.height = dp(fit.titleH)
            it.topMargin = dp(fit.titleTop)
            if (fit.round) {
                // 圆屏标题按文字宽度居中；写成 -1 加左右 margin 时文字会偏左半个 margin。
                it.width = -2
                it.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                it.leftMargin = 0
            } else {
                // 方屏标题左对齐网格左缘，右缘不压收起按钮（fit 已扣好）。
                it.width = dp(fit.titleWidth)
                it.gravity = Gravity.TOP or Gravity.START
                it.leftMargin = dp(fit.titleLeft)
            }
            gridTitle.layoutParams = it
        }
        gridCenterBlock?.let { block ->
            (block.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.width = -2
                it.height = dp(fit.regionH)
                it.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                it.topMargin = dp(fit.regionTop)
                block.layoutParams = it
            }
        }
        (grid.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.width = dp(fit.gridW)
            it.height = dp(gridH)
            grid.layoutParams = it
        }
        gridHint.textSize = fit.hintText
        (gridHint.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.height = dp(fit.hintH)
            it.topMargin = dp(fit.hintGap)
            gridHint.layoutParams = it
        }
        val dots = fit.dotsFor(pageCount)
        if (fit.round) {
            // 圆屏点列：gridHost 绝对定位，网格右侧、对屏幕中心竖直居中，四角不出表圈。
            (gridDots.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.width = dp(dots.hot)
                it.height = dp(dots.height)
                it.gravity = Gravity.TOP or Gravity.START
                it.leftMargin = dp(fit.dotsLeft)
                it.topMargin = dp(fit.dotsTopFor(pageCount))
                gridDots.layoutParams = it
            }
        } else {
            // 方屏点列：行内 CENTER_VERTICAL，被收起按钮顶下去时靠 topMargin 额外下移。
            (gridDots.layoutParams as? LinearLayout.LayoutParams)?.let {
                it.width = dp(dots.hot)
                it.height = dp(dots.height)
                it.marginStart = dp(2f * fit.unit)
                it.topMargin = dp(fit.dotsShiftFor(pageCount))
                it.gravity = Gravity.CENTER_VERTICAL
                gridDots.layoutParams = it
            }
        }
        gridCollapse?.let { collapse ->
            val icon = 20f * fit.unit
            val pad = dp(((fit.collapseSize - icon) / 2f).coerceAtLeast(0f))
            collapse.setPadding(pad, pad, pad, pad)
            (collapse.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.width = dp(fit.collapseSize)
                it.height = dp(fit.collapseSize)
                it.gravity = Gravity.TOP or Gravity.START
                it.leftMargin = dp(fit.collapseLeft)
                it.topMargin = dp(fit.collapseTop)
                collapse.layoutParams = it
            }
        }
    }

    private fun renderGridPage() {
        // 每次渲染都按真实屏幕重算 fit：旋转 / 分屏 / 小屏都不会再拿旧落点硬摆。
        val fit = fitForViewport()
        currentFit = fit
        val pageSize = PlayerNewUiGeometry.gridCapacity(fit.cellH, fit.gap, fit.availH)
        val pages = PlayerNewUiGeometry.pages(gridKeys, pageSize)
        if (pages.isEmpty()) { close(); return }
        gridPage = gridPage.coerceIn(0, pages.lastIndex)
        val pageKeys = pages[gridPage]
        val rows = ((pageKeys.size + PlayerNewUiGeometry.GRID_COLUMNS - 1) / PlayerNewUiGeometry.GRID_COLUMNS).coerceAtLeast(1)
        val gridH = fit.cellH * rows + fit.gap * (rows - 1)
        applyGridChrome(fit, pages.size, gridH)
        grid.removeAllViews()
        gridDots.removeAllViews()
        for (rowIndex in 0 until rows) {
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val perRow = PlayerNewUiGeometry.GRID_COLUMNS
            for (col in 0 until perRow) {
                val key = pageKeys.getOrNull(rowIndex * perRow + col)
                val primary = key?.let { slotOf(it) }
                val cell: View = if (primary != null && key != null) gridCell(primary, key, fit.unit) else View(activity)
                line.addView(cell, LinearLayout.LayoutParams(dp(fit.cellW), dp(fit.cellH)).apply {
                    if (col > 0) marginStart = dp(fit.gap)
                })
            }
            grid.addView(line, LinearLayout.LayoutParams(-2, dp(fit.cellH)).apply { if (rowIndex > 0) topMargin = dp(fit.gap) })
        }
        // 页码点：设计稿竖排在网格右侧，选中那颗拉长。视觉点随 fit 缩，
        // 但每颗仍套 ≥24dp 的可点热区（fit.dots.hot），spacing ≥ hot 保证热区互不重叠。
        val dots = fit.dotsFor(pages.size)
        pages.indices.forEach { index ->
            val active = index == gridPage
            val dot = View(activity).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(dots.dot / 2f).toFloat()
                    setColor(if (active) Color.WHITE else 0x59ffffff)
                }
            }
            val hot = FrameLayout(activity).apply {
                isClickable = true
                contentDescription = activity.getString(R.string.player_more_panel_page_dot, index + 1)
                addView(dot, FrameLayout.LayoutParams(dp(dots.dot), dp(if (active) dots.dotActive else dots.dot), Gravity.CENTER))
                setOnClickListener {
                    if (gridPage == index) return@setOnClickListener
                    gridPage = index
                    renderGridPage()
                }
            }
            gridDots.addView(hot, FrameLayout.LayoutParams(dp(dots.hot), dp(dots.hot)).apply {
                topMargin = dp(index * dots.spacing)
            })
        }
        gridHint.text = if (pages.size > 1) {
            activity.getString(R.string.player_more_panel_hint, "${gridPage + 1}/${pages.size}")
        } else ""
        syncControls()
    }

    /** 「更多」面板的图标：直接照搬设计稿的 24 视口描边图标，而不是复用播放页按钮的图标。 */
    private fun moreIconRes(key: String): Int = when (key) {
        PlayerButtons.DANMAKU_SEND -> R.drawable.ic_player_more_send
        PlayerButtons.SUBTITLE -> R.drawable.ic_player_more_cc
        PlayerButtons.LOOP -> R.drawable.ic_player_more_loop
        PlayerButtons.AUDIO_ONLY -> R.drawable.ic_player_more_audio
        PlayerButtons.AUTO_NEXT -> R.drawable.ic_player_more_autonext
        PlayerButtons.VIEWPOINT -> R.drawable.ic_player_more_chapter
        PlayerButtons.VIDEO_INFO -> R.drawable.ic_player_more_info
        PlayerButtons.JUMP_TIME -> R.drawable.ic_player_more_clock
        PlayerButtons.QUEUE_MODE -> R.drawable.ic_player_more_queue
        PlayerButtons.LIKE -> R.drawable.ic_player_more_like
        PlayerButtons.COIN -> R.drawable.ic_player_more_coin
        PlayerButtons.FAVORITE -> R.drawable.ic_player_more_star
        PlayerButtons.DOWNLOAD -> R.drawable.ic_player_more_download
        PlayerButtons.SLEEP_TIMER -> R.drawable.ic_player_more_moon
        PlayerButtons.CAST -> R.drawable.ic_player_more_cast
        else -> 0
    }

    /** 面板里的名字用设计稿的短标签（「循环」而不是「循环播放」），与播放页按钮名各说各的。 */
    private fun moreLabelRes(key: String): Int = when (key) {
        PlayerButtons.DANMAKU_SEND -> R.string.player_more_send
        PlayerButtons.SUBTITLE -> R.string.player_more_cc
        PlayerButtons.LOOP -> R.string.player_more_loop
        PlayerButtons.AUDIO_ONLY -> R.string.player_more_audio
        PlayerButtons.AUTO_NEXT -> R.string.player_more_autonext
        PlayerButtons.VIEWPOINT -> R.string.player_more_chapter
        PlayerButtons.VIDEO_INFO -> R.string.player_more_info
        PlayerButtons.JUMP_TIME -> R.string.player_more_clock
        PlayerButtons.QUEUE_MODE -> R.string.player_more_queue
        PlayerButtons.LIKE -> R.string.player_more_like
        PlayerButtons.COIN -> R.string.player_more_coin
        PlayerButtons.FAVORITE -> R.string.player_more_star
        PlayerButtons.DOWNLOAD -> R.string.player_more_download
        PlayerButtons.SLEEP_TIMER -> R.string.player_more_moon
        PlayerButtons.SEEK_BACK -> R.string.player_more_seek_back
        PlayerButtons.SEEK_FORWARD -> R.string.player_more_seek_forward
        PlayerButtons.CAST -> R.string.player_more_cast
        else -> 0
    }

    /**
     * 一格：图标 20dp + 名称 9sp（设计稿 .cell），内部尺寸统一乘 [unit]（形态系数 × 网格 fit）。
     * 原按钮可能是文字按钮（±N 秒），那就把文字当图标位。
     */
    private fun gridCell(primary: View, key: String, unit: Float): View {
        val on = slotIsOn(key)
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(14f * unit).toFloat()
                setColor(if (on) accentWithAlpha(0x33) else palette.container)
            }
            // 设计稿的格子带上 data-act="close"：点一格就执行并收起面板。
            setOnClickListener { primary.performClick(); close() }
            setOnLongClickListener { primary.performLongClick() }
        }
        val iconRes = moreIconRes(key)
        val glyph: View = if (iconRes != 0) ImageView(activity).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            if (on) setColorFilter(accentSoft)
        } else TextView(activity).apply {
            // ±N 秒在设计稿里就是文字图标（「-10s」「+10s」）
            text = activity.getString(
                if (key == PlayerButtons.SEEK_BACK) R.string.player_more_seek_back_glyph
                else R.string.player_more_seek_forward_glyph
            )
            textSize = 9f * unit
            setTextColor(if (on) accentSoft else palette.onSurface)
            gravity = Gravity.CENTER
        }
        cell.addView(glyph, LinearLayout.LayoutParams(dp(20f * unit), dp(20f * unit)))
        val labelRes = moreLabelRes(key)
        cell.addView(TextView(activity).apply {
            text = if (labelRes != 0) activity.getString(labelRes)
            else PlayerButtons.byKey(key)?.let { activity.getString(it.nameRes) } ?: ""
            textSize = 9f * unit
            setTextColor(if (on) accentSoft else palette.onSurface)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-2, dp(15f * unit)).apply { topMargin = dp(4f * unit) })
        cell.contentDescription = primary.contentDescription
        return cell
    }

    private fun dp(value: Int) = (value * density()).toInt()
    private fun dp(value: Float) = (value * density()).toInt()
}
