package com.RobinNotBad.BiliClient.activity.video.local

import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewStub
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.DownloadAdapter
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.service.formatDownloadSpeed
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DownloadListDiff
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.DragSelectTouch
import com.RobinNotBad.BiliClient.util.view.RoundBottomBarPolicy
import com.RobinNotBad.BiliClient.util.view.RoundDownloadGauge
import com.RobinNotBad.BiliClient.util.view.RoundGaugeGeometry
import com.RobinNotBad.BiliClient.util.view.WatchChrome
import com.RobinNotBad.BiliClient.util.view.physicalScreenSizePx
import java.lang.ref.WeakReference
import com.RobinNotBad.BiliClient.service.download.SerialPageQueue
import com.RobinNotBad.BiliClient.service.download.SerialPagePreparation
import java.io.File
import java.util.Locale
import java.util.Timer
import java.util.TimerTask

class DownloadListActivity : RefreshListActivity() {
    companion object {
        @JvmStatic
        var weakRef: WeakReference<DownloadListActivity>? = null

        /** 圆屏底栏单行自动缩字的下限（sp）：再小就认不出来了，宁可缩到这里为止。 */
        private const val MIN_AUTO_TEXT_SP = 8
    }

    /**
     * 列表 adapter：**整个页面只建一个实例**，之后每次刷新只换它手里的 list。
     *
     * 标记 @Volatile 是因为 Timer 线程（[onCreate] 里那个）会读它来跳过「还没建好」的 tick，
     * 而写它的是主线程（[render]）——没有 happens-before 边的话，Timer 可能长期读到 null。
     */
    @Volatile
    private var adapter: DownloadAdapter? = null
    private var timer: Timer? = null
    private var emptyTipShown: Boolean = false
    @Volatile
    private var created: Boolean = false

    /**
     * 当前这一批下载记录。与 [DownloadAdapter.downloadList] 是**同一个实例**，且只在主线程
     * （[render]）里一起换掉；后台线程（Timer / 条目点击）先取一份局部快照再用，
     * 不要在同一个方法里两次读这个字段。
     */
    @Volatile
    private var sections: ArrayList<DownloadSection>? = null

    // 多选删除（26.11.09）：长按条目进入多选，勾选后走顶部 manageBar 的「删除(n)」。
    private var selectionMode = false
    private val selectedIds = LinkedHashSet<Long>()
    private var manageToggle: TextView? = null
    private var manageSelectAll: TextView? = null
    private var manageDelete: TextView? = null
    private var unselectedColor = 0

    /**
     * 多选态的「长按起手、按住滑动连选」手势（26.12.11）。
     *
     * 本页 adapter 只建一次、之后整表换数据（见 [render] 那段注释），所以这里装一次就够，
     * 钩子在建 adapter 时挂上。
     */
    private var dragSelect: DragSelectTouch? = null

    // 底栏视图
    private var bottomBar: LinearLayout? = null
    /** 下载有进度需展示，与极小圆屏多选时临时隐藏浮层是两件事。 */
    private var summaryRequestedVisible = false
    /** 圆屏弧形底栏的高度（px）；0 表示不用叠加层（方屏，或没拿到表盘尺寸）。 */
    private var roundBarHeightPx = 0
    private var barTotalProgress: ProgressBar? = null
    private var textTotalPercent: TextView? = null
    private var textTotalSpeed: TextView? = null
    private var textTotalEta: TextView? = null

    /** 圆屏专用的弧形进度条；方屏恒为 null（见 [applyRoundBottomBar]）。 */
    private var roundGauge: RoundDownloadGauge? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<ViewStub>(R.id.manageBarStub).inflate()
        findViewById<ViewStub>(R.id.multiEntryBarStub).inflate()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setPageName(UiText.of("下载列表"))
        setRefreshing(false)
        weakRef = WeakReference(this)

        // 26.11.16 崩溃 #353（OWW263 / sdk30）：本页 Timer 每 400ms 逐行 notifyItemChanged，
        // 下载结束或增删任务时还会整表 notifyDataSetChanged；这个组合进行到一半（mState 还是
        // 上一帧的条数）时，GapWorker 仍按旧位置预取，tryGetViewHolderForPositionByDeadline
        // 取不到 holder 就直接抛「Inconsistency detected. Invalid item position 3(offset:3).state:4」。
        // 它崩在 GapWorker 的预取回调里，CustomLinearManager.onLayoutChildren 的 try/catch 兜不到。
        // 本页列表只有几行、又靠 notify 高频刷新，预取本来就没有收益，索性关掉这条路径。
        recyclerView.layoutManager?.isItemPrefetchEnabled = false

        dragSelect = DragSelectTouch(recyclerView) { adapter }.also { it.attach() }

        setupSelectionBar()

        // 添加底栏
        val rootLayout = findViewById<View>(R.id.swipeRefreshLayout).parent as? android.view.ViewGroup
        if (rootLayout != null) {
            val barView = LayoutInflater.from(this).inflate(R.layout.download_bottom_bar, rootLayout, false)
            bottomBar = barView.findViewById(R.id.download_bottom_bar)
            barTotalProgress = barView.findViewById(R.id.bar_total_progress)
            textTotalPercent = barView.findViewById(R.id.text_total_percent)
            textTotalSpeed = barView.findViewById(R.id.text_total_speed)
            textTotalEta = barView.findViewById(R.id.text_total_eta)
            // 圆屏（反馈 #377）：先把底栏收进圆内、把三列文字改成两行
            applyRoundBottomBar()
            if (roundBarHeightPx > 0) {
                // 圆屏下底栏不占布局高度，改成叠在页面最底部的浮层：列表铺满整屏、一路透到屏幕下沿
                val content = findViewById<android.view.ViewGroup>(android.R.id.content)
                content.addView(
                    barView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM
                    )
                )
                // 浮层初始隐藏；可见时才按实际状态给列表留出可撤销的弧高。
                recyclerView.clipToPadding = false
            } else {
                configureSquareDownloadSummary(barView)
                rootLayout.addView(barView)
                // 调整 SwipeRefreshLayout 使其在底栏上方
                val swipeLp = swipeRefreshLayout.layoutParams as? RelativeLayout.LayoutParams
                swipeLp?.addRule(RelativeLayout.ABOVE, R.id.download_bottom_bar)
            }
        }

        CenterThreadPool.run {
            created = true
            // 顺手收拾历史失败任务的目录残留（反馈 #136）：升级前失败的任务会留下
            // `.DOWNLOADING`，视频详情页看到目录就只弹「已在下载队列」，于是永远点不进下载。
            DownloadService.cleanupFailedResidues()
            refreshList(false)

            timer = Timer()
            timer!!.schedule(object : TimerTask() {
                override fun run() {
                    if (adapter == null || !created || isDestroyed)
                        return

                    if (DownloadService.started) {
                        // 逐条进度：位置必须按「主线程上 adapter 此刻真正挂着的那份 list」算。
                        // 原来是在 Timer 线程先算好位置再 post notifyItemChanged，那条路和
                        // 「后台换表 + 主线程 notifyDataSetChanged」交错时，算出的位置会落在
                        // 已经换掉的新表之外（详见 docs/agents/pitfalls.md 里同一主线程 turn 那条）。
                        runOnUiThread { refreshProgressRows() }
                    } else {
                        // 下载已结束，隐藏底栏
                        runOnUiThread { setBottomBarVisible(false) }
                    }

                    // 更新底栏
                    runOnUiThread { updateBottomBar() }
                }
            }, 300, 400)
        }
    }

    /**
     * 圆屏下把下载总进度底栏换成「弧形进度条」（反馈 #377 第二轮，参照用户给的图）。
     *
     * 图上的样子：进度是一条贴着表盘下沿的大弧，弧内侧一圈小刻度，末端一个白色圆点滑块。
     * 第一版把矩形底栏收进圆的内接正方形——虽然一定不会被裁，但两端离弧边很远，看着像一块
     * 「浮在圆里的板子」，用户直接否了，要求照图重做。
     *
     * <h3>弧为什么与表盘严格同心、不裁切不出界</h3>
     * 参考 `RoundChoiceListOverlay.ArcScrollbarOverlayView`：以窗口 `rootView` 短边为直径、
     * 窗口正中为圆心，描边 3dp、外缘距表盘物理边缘 3dp（中心线内缩 `3dp + 1.5dp = 4.5dp`），
     * 扫角 112°（34°~146°，与听歌模式 `AudioArcProgressView` 一致）。底栏四向 padding 归零，
     * 避免 XML 里左右 12dp 把弧半径压小、底部 6dp 把弧抬离下沿。
     *
     * <h3>三处数据竖排在弧的碗底</h3>
     * 三行顺序按「碗越往下越窄」定：百分比（第 2 行，最长）→ 速度（第 1 行）→ 预计剩余（第 0 行，最短）。
     * 每行宽度取 [RoundGaugeGeometry.textLineWidthPx]（弧内缘再内缩 3dp 的同心圆弦宽）并套单行自动缩字
     * （下限 [MIN_AUTO_TEXT_SP]），四角不碰弧线、不折行。
     *
     * <h3>底部一个黑底也不留</h3>
     * 圆屏分支把底栏自身与三行文字的背景全部撤成透明：弧两侧与文字下方都直接透出列表，文字叠在列表上显示。
     *
     * <h3>底栏得从布局里拿出来，浮在列表上</h3>
     * 光把底色撤掉还不够：底栏原本是列表根布局（竖排 LinearLayout）里的最后一个兄弟，列表在它
     * 上方就结束，撤掉底色露出的是页面背景，还是黑。所以圆屏下底栏改挂到 android.R.id.content 上
     * 当浮层（FrameLayout + Gravity.BOTTOM），列表铺满整屏一路透到屏幕下沿；同时给列表补上等于
     * 弧高的底部留白（[setListBottomInset]），最后一条才滚得到弧上方、不被弧与文字压住。
     * 浮层里没有可点的子 View，触摸事件会继续落到下面的列表上。
     *
     * <h3>方屏一点不动</h3>
     * 开关没开就直接 return：横向进度条、三列文字、边距、字号全是原样，本轮的弧一个像素都不画。
     */
    private fun applyRoundBottomBar() {
        if (!RoundScreenCompat.isRoundModeEnabled(this)) return
        val screen = physicalScreenSizePx(this)
        val diameter = minOf(screen[0], screen[1])
        val bar = bottomBar
        val percent = textTotalPercent
        val speed = textTotalSpeed
        val eta = textTotalEta
        if (bar == null || percent == null || speed == null || eta == null) return

        // 弧本身就是进度：圆屏上不再显示那条横向进度条
        barTotalProgress?.visibility = View.GONE
        // 弧横向铺满底栏（再左右内缩只会让它离开表盘），底边也不留边——弧的最低点就压在底边上
        (bar.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.leftMargin = 0
            lp.rightMargin = 0
            lp.bottomMargin = 0
            bar.layoutParams = lp
        }
        // 圆屏下底栏铺满表盘底部，四向内边距全部归零：
        // - 左右保留 XML 的 12dp 会把弧半径硬压小，导致两端离开表圈；
        // - 底部保留 6dp 会把弧抬离下沿；
        // - 顶部空间由 gaugeHeight 自己兜住，不额外垫高底栏。
        bar.setPadding(0, 0, 0, 0)

        // 三处数据从原来那一行里整体取出来，那一行自己也不要了（圆屏上不放弧外面的文字）
        val infoRow = percent.parent as? LinearLayout ?: return
        infoRow.removeView(percent)
        infoRow.removeView(speed)
        infoRow.removeView(eta)
        bar.removeView(infoRow)

        // 底栏自身那块主题底色要撤掉：它会铺满整条底栏（弧上方 + 弧左右两侧），把列表压黑一片。
        bar.background = null
        // 没有背景就没有轮廓，elevation 的投影也不该再出现（否则会在黑底位置留一圈灰影）
        ViewCompat.setElevation(bar, 0f)

        val insetPx = ToolsUtil.dp2px(RoundGaugeGeometry.INSET_DP).toFloat()
        val strokePx = ToolsUtil.dp2px(RoundGaugeGeometry.STROKE_DP).toFloat()
        val gapPx = ToolsUtil.dp2px(RoundGaugeGeometry.TEXT_INNER_GAP_DP).toFloat()
        val textBottomInset = ToolsUtil.dp2px(RoundGaugeGeometry.TEXT_BOTTOM_INSET_DP)
        val textLineHeight = ToolsUtil.dp2px(RoundGaugeGeometry.TEXT_LINE_HEIGHT_DP)
        val gaugeHeight = RoundGaugeGeometry.viewHeightPx(
            diameterPx = diameter,
            insetPx = insetPx,
            strokeWidthPx = strokePx,
            textBottomInsetPx = textBottomInset,
            textLineHeightPx = textLineHeight
        )
        // 弧和文字叠在同一块里：弧铺满整块，文字三行竖排、整体贴着碗底居中
        val gaugeBox = FrameLayout(this)
        val gauge = RoundDownloadGauge(this)
        gaugeBox.addView(
            gauge,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val textStack = LinearLayout(this)
        textStack.orientation = LinearLayout.VERTICAL
        textStack.gravity = Gravity.CENTER_HORIZONTAL
        // 文字也不铺底色：弧两侧与文字下方全部透出列表，文字直接叠在列表上。
        // 从上到下：百分比（第 2 行，碗最宽处）→ 速度（第 1 行）→ 预计剩余（第 0 行，碗最窄处）。
        // 每行宽度按弧内缘再内缩 gap 的弦宽收紧，确保自动缩字后四角都不碰弧线。
        val linesFromTop = listOf(percent to 2, speed to 1, eta to 0)
        for ((line, lineFromBottom) in linesFromTop) {
            line.gravity = Gravity.CENTER_HORIZONTAL
            val lineBottom = RoundGaugeGeometry.textLineBottomPx(textBottomInset, textLineHeight, lineFromBottom)
            val safeWidth = RoundGaugeGeometry.textLineWidthPx(
                diameterPx = diameter.toFloat(),
                insetPx = insetPx,
                strokeWidthPx = strokePx,
                gapPx = gapPx,
                lineBottomAboveBottomPx = lineBottom.toFloat()
            )
            textStack.addView(
                line,
                LinearLayout.LayoutParams(
                    if (safeWidth > 0) safeWidth else LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        gaugeBox.addView(
            textStack,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = textBottomInset }
        )

        bar.addView(
            gaugeBox,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, gaugeHeight)
        )
        roundGauge = gauge
        // 记下弧高：外层要按它把底栏做成浮层，并给列表让出同样高的底部留白
        roundBarHeightPx = gaugeHeight

        // 单行 + 自动缩字：放不下就缩字号，不折行、也不横向出界
        applySingleLineAutoSize(percent, 13)
        applySingleLineAutoSize(speed, 12)
        applySingleLineAutoSize(eta, 12)
    }

    /** 单行 + 自动缩字：上限 [maxSp]（即原来的字号），下限 [MIN_AUTO_TEXT_SP]。 */
    private fun applySingleLineAutoSize(text: TextView, maxSp: Int) {
        text.maxLines = 1
        text.ellipsize = TextUtils.TruncateAt.END
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            text,
            MIN_AUTO_TEXT_SP,
            maxSp,
            1,
            TextViewCompat.AUTO_SIZE_TEXT_TYPE_UNIFORM
        )
    }

    /**
     * 主线程：把「正在下载」的那几行重绑一次。
     *
     * 这条路径每 400ms 跑一趟，只走逐条 `notifyItemChanged`，绝不整表重建：重建会把滚动位置、
     * 正在推进的进度条和封面一起弄没。位置按 [DownloadAdapter.downloadList] 现算，
     * 因此永远落在这个 adapter 真正持有、并且已经通知过的主线程数据上。
     */
    private fun refreshProgressRows() {
        if (!created || isDestroyed) return
        val current = adapter ?: return
        for (position in downloadingPositions(current.downloadList)) {
            current.notifyItemChanged(position)
        }
    }

    /**
     * 找出列表中所有正在下载的项目位置。
     * 通过检查进度映射表来判断，避免依赖可能过期的内存数据。
     */
    private fun downloadingPositions(list: List<DownloadSection>): List<Int> =
        list.indices.filter { DownloadService.getDownloadProgress(list[it].id) != null }

    /**
     * 刷新下载列表。取数在调用线程（后台）跑，落地一律回主线程。
     *
     * **取数可以留在后台，换表与通知必须一起回主线程**：`DownloadService.getAll()` 是 DB IO，
     * 不能挪到主线程；而「把新 list 赋给 [DownloadAdapter.downloadList]」会让 `getItemCount()`
     * 立刻变成新长度，此时 ViewHolder 还按旧数据挂着，主线程下一趟 layout 就会抛
     * `IndexOutOfBoundsException: Inconsistency detected. Invalid view holder adapter position`
     * （线上 26.11.09.02 / OPPO OWW211 那条崩溃，与 docs/agents/pitfalls.md 记的是同一个坑）。
     */
    fun refreshList(fromOutside: Boolean) {
        if (this.isDestroyed || !created)
            return
        Log.d("debug", "刷新下载列表")

        val fetched = DownloadService.getAll() ?: ArrayList()
        SerialPagePreparation.appendTo(fetched)
        runOnUiThread { render(fetched) }
    }

    /**
     * 主线程：把一批取数结果整份落到界面（换表 + 通知 + 勾选集 + 空态 + 底栏）。
     *
     * <h3>为什么不像收藏夹列表页那样「换 list 就换 adapter」</h3>
     * 收藏夹那页换 adapter 是硬要求（它的 adapter 开了 stable id 并按位置取卡片）；本页不同：
     * adapter 由 Timer 每 400ms 逐条 `notifyItemChanged` 推进度，整表换实例会把这条高频路径
     * 打断（新实例上还得重挂两个监听器、重带多选态），而且 `setAdapter()` 会把列表滚回顶部——
     * 用户「边下边滚」时会莫名其妙跳回去。所以这里**同一个 adapter 实例**换表，只要
     * 「换 `getItemCount()` 的数据」与「通知」落在同一个主线程 turn 里（本方法整段都在主线程
     * 消息里跑，中间不会被 layout 插进来），RecyclerView 的一致性校验就看不到中间态。
     *
     * 结构没变时只逐条通知状态变了的行（见 [com.RobinNotBad.BiliClient.util.DownloadListDiff]），
     * 免得每次状态回包都把整屏重绑一遍。
     */
    @SuppressLint("NotifyDataSetChanged")
    private fun render(fetched: ArrayList<DownloadSection>?) {
        if (isDestroyed || !created) return
        val list = fetched ?: ArrayList()
        val previous: List<DownloadSection> = sections ?: emptyList()

        // 换表：sections 与 adapter.downloadList 始终是同一个实例，且只在主线程一起换
        sections = list
        val current = adapter
        if (current == null) {
            // 首屏：adapter 在主线程建并挂上，别在后台建好、过一会儿再 setAdapter
            adapter = DownloadAdapter(this, list).also {
                it.selectedIds = selectedIds
                it.selectionMode = selectionMode
                // 多选态长按起手拖动连选（26.12.11）：起不来（占位行）就回落到原来的勾选；
                // 滑过的行交给 toggleSelected，走与单击勾选同一条路径
                it.onSelectionDragStart = { position -> dragSelect?.begin(position) == true }
                it.onSelectionDragToggle = { position -> toggleSelected(position) }
                it.setOnClickListener(object : OnItemClickListener {
                    override fun onItemClick(position: Int) {
                        // 多选态下点击 = 勾选/取消勾选，不再暂停/恢复任务
                        if (selectionMode) {
                            runOnUiThread { toggleSelected(position) }
                            return
                        }
                        CenterThreadPool.run {
                            Log.d("debug-download", "click:" + position)
                            // 位置是按绑定时的数据算的：这里取一份快照再校验，
                            // 别在「判越界」和「取条目」之间让后台换掉这张表
                            val snapshot = sections ?: return@run
                            if (position < 0 || position >= snapshot.size)
                                return@run

                            val section = snapshot[position]
                            when (section.state) {
                                "preparing" -> return@run
                                // 点击下载中的任务：暂停该任务（不停止其他并行任务）
                                "downloading" -> {
                                    DownloadService.pauseDownload(section.id)
                                    runOnUiThread { MsgUtil.showMsg(UiText.of("已暂停下载")) }
                                    refreshList(false)
                                }
                                // 点击已暂停的任务：恢复下载
                                "paused" -> {
                                    DownloadService.resumeDownload(section.id)
                                    runOnUiThread { MsgUtil.showMsg(UiText.of("已恢复下载")) }
                                    refreshList(false)
                                }
                                "error" -> {
                                    DownloadService.setState(section.id, "none")
                                    DownloadService.start(section.id)
                                }
                                else -> DownloadService.start(section.id)
                            }
                        }
                    }
                })

                it.setOnLongClickListener(object : OnItemLongClickListener {
                    override fun onItemLongClick(position: Int) {
                        // 长按回调本身就在主线程：sections 只在主线程换，读一次就够
                        val snapshot = sections ?: return
                        if (position < 0 || position >= snapshot.size)
                            return
                        // 长按进入多选并勾中这一条（取代原来的「再长按一次删除」）；
                        // 多选态下长按同样是勾选/取消勾选。
                        if (selectionMode) toggleSelected(position)
                        else enterSelectionMode(position)
                    }
                })
            }
            setAdapter(adapter!!)
        } else {
            current.downloadList = list
            // 「换 getItemCount() 的数据」与「通知」就是这两行，同一个主线程 turn 里做完
            if (DownloadListDiff.sameStructure(previous, list)) {
                for (position in DownloadListDiff.changedPositions(previous, list)) {
                    current.notifyItemChanged(position)
                }
            } else {
                current.notifyDataSetChanged()
            }
        }

        // 已删除/已消失的任务不能继续留在勾选里，否则「删除(n)」会拿旧 id 去删一个不存在的项。
        // 列表空了就没得选；只是「勾选项没了」则留在多选里，让用户重新勾。
        if (selectionMode) {
            val alive = list.mapTo(HashSet(list.size * 2)) { it.id }
            selectedIds.retainAll(alive)
            if (alive.isEmpty()) exitSelectionMode()
        }
        updateSelectionBar()

        if (list.isEmpty()) {
            if (!emptyTipShown) {
                emptyTipShown = true
                MsgUtil.showMsg(UiText.of("下载列表为空"))
                showEmptyView()
            }
        } else {
            if (emptyTipShown) {
                emptyTipShown = false
                hideEmptyView()
            }
            for (s in list) {
                Log.d("debug-download", s.name_short)
            }
        }
        Log.d("debug-adapter", (adapter?.itemCount ?: 0).toString())
    }

    // ==================== 多选删除（26.11.09） ====================

    /**
     * 复用 activity_simple_refresh 的 manageBar：非多选态整条隐藏，长按条目进入多选后才出现
     * 「退出多选 / 全选 / 删除(n)」。下载列表底部另有一条常驻的下载总进度条，不抢它的位置。
     */
    private fun setupSelectionBar() {
        manageToggle = findViewById(R.id.manageToggle)
        manageSelectAll = findViewById(R.id.manageSelectAll)
        manageDelete = findViewById(R.id.manageDelete)
        if (unselectedColor == 0) unselectedColor = manageToggle?.currentTextColor ?: 0
        manageToggle?.setOnClickListener { exitSelectionMode() }
        manageSelectAll?.setOnClickListener { toggleSelectAll() }
        manageDelete?.setOnClickListener { confirmDeleteSelected() }
        // manageBar 在列表下方，圆屏下同样要把整条按钮收进底部弦宽内。
        findViewById<View>(R.id.manageBar)?.let { RoundBottomBar.inset(this, it) }
        // 底栏的「多选」入口：点一下直接进多选、不预勾任何条目
        // （长按条目进多选仍会勾中那一条，保持不变）
        findViewById<TextView>(R.id.multiEntrySelect).setOnClickListener { enterSelectionMode(-1) }
        updateSelectionBar()
    }

    private fun updateSelectionBar() {
        updateMultiEntryBar()
        val bar = findViewById<View>(R.id.manageBar) ?: return
        if (!selectionMode) {
            bar.visibility = View.GONE
            updateRoundSummaryInsets()
            return
        }
        bar.visibility = View.VISIBLE
        updateRoundSummaryInsets()
        manageToggle?.text = getString(R.string.uitext_favoritevideolistactivity_013)
        manageToggle?.setTextColor(ColorScheme.PRIMARY)
        // 全选 / 全不选（反馈 #94）：已经全勾中时文字变「全不选」，再点一次取消全部
        val total = sections?.size ?: 0
        val allSelected = total > 0 && selectedIds.size >= total
        manageSelectAll?.visibility = View.VISIBLE
        manageSelectAll?.text =
            if (allSelected) getString(R.string.btn_unselect_all) else getString(R.string.btn_select_all)
        manageSelectAll?.setTextColor(ColorScheme.PRIMARY)
        manageDelete?.text =
            if (selectedIds.isEmpty()) getString(R.string.accountswitch_delete_confirm)
            else getString(R.string.uitext_favoritevideolistactivity_017, selectedIds.size)
        manageDelete?.alpha = if (selectedIds.isEmpty()) 0.5f else 1f
        manageDelete?.setTextColor(if (selectedIds.isEmpty()) unselectedColor else ColorScheme.PRIMARY)
        if (WatchChrome.isTight(this) || RoundBottomBar.isRound(this)) {
            listOf(manageToggle, manageSelectAll, manageDelete).forEach { button ->
                val lp = button?.layoutParams as? LinearLayout.LayoutParams ?: return@forEach
                val targetWeight = RoundBottomBarPolicy.selectionBarWeight(button.text)
                if (lp.weight != targetWeight) {
                    lp.weight = targetWeight
                    button.layoutParams = lp
                }
            }
        }
    }

    /**
     * 底栏「多选」入口显隐：列表为空、已在多选态时不显示；圆屏下弧形进度浮层亮着时也不显示
     * （浮层没有背景，叠上去会压住入口文字），此时仍可长按条目进多选。
     */
    private fun updateMultiEntryBar() {
        val arcShowing = roundBarHeightPx > 0 && bottomBar?.visibility == View.VISIBLE
        val entryBar = findViewById<View>(R.id.multiEntryBar)
        entryBar.visibility =
            if (selectionMode || sections.isNullOrEmpty() || arcShowing) View.GONE else View.VISIBLE
        // 圆屏下这条通栏要收进圆内（方屏什么都不做）
        RoundBottomBar.inset(this, entryBar)
    }

    private fun enterSelectionMode(initialPosition: Int) {
        if (selectionMode) return
        selectionMode = true
        selectedIds.clear()
        sections?.getOrNull(initialPosition)?.let { selectedIds.add(it.id) }
        adapter?.let {
            it.selectionMode = true
            it.selectedIds = selectedIds
            it.notifyDataSetChanged()
        }
        updateSelectionBar()
        MsgUtil.showMsg(getString(R.string.msg_download_select_hint))
    }

    private fun exitSelectionMode() {
        if (!selectionMode) return
        selectionMode = false
        selectedIds.clear()
        // 拖动到一半退出多选：手势与自动滚动一起收掉
        dragSelect?.cancel()
        adapter?.let {
            it.selectionMode = false
            it.notifyDataSetChanged()
        }
        updateSelectionBar()
    }

    private fun toggleSelected(position: Int) {
        val section = sections?.getOrNull(position) ?: return
        if (!selectedIds.remove(section.id)) selectedIds.add(section.id)
        adapter?.notifyItemChanged(position)
        updateSelectionBar()
    }

    /**
     * 全选 / 全不选（反馈 #94）：一键勾中当前下载列表的全部任务；已经全勾中时再点一次取消全部。
     *
     * 只动内存里的勾选集，不碰任何任务状态（暂停 / 恢复仍走条目的点击）；列表刷新时
     * [refreshList] 会自己把已经失效的 id 摘掉，所以这里不需要校验 id 是否还活着。
     */
    private fun toggleSelectAll() {
        if (!selectionMode) return
        val all = sections ?: return
        if (all.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_downloadlistactivity_003))
            return
        }
        val allSelected = selectedIds.size >= all.size
        selectedIds.clear()
        if (!allSelected) for (section in all) selectedIds.add(section.id)
        adapter?.notifyDataSetChanged()
        updateSelectionBar()
    }

    private fun selectedSections(): List<DownloadSection> {
        val current = sections ?: return emptyList()
        return current.filter { selectedIds.contains(it.id) }
    }

    private fun confirmDeleteSelected() {
        val targets = selectedSections()
        if (targets.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_favoritevideolistactivity_005))
            return
        }
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.text_download_delete_title),
            message = getString(R.string.text_download_delete_message, targets.size),
            confirmText = getString(R.string.accountswitch_delete_confirm),
            cancelText = getString(R.string.btn_cancel),
            confirmIsDanger = true
        ) {
            CenterThreadPool.run { deleteSections(targets) }
        }.show()
    }

    /**
     * 批量删除（需在后台线程调用）。
     * 正在下载的任务先打暂停标记，让下载线程在下一轮 IO 循环退出，再删除记录与文件；
     * 不会停止整个下载服务，其他并行任务不受影响。
     * 逐条删除成功与否只影响汇总提示，不中断整批。
     */
    private fun deleteSections(targets: List<DownloadSection>) {
        var deleted = 0
        var failed = 0
        var fileLeft = 0
        for (section in targets) {
            val result = deleteSectionData(section)
            if (result.deleted) deleted++
            else failed++
            if (result.fileLeft) fileLeft++
        }
        runOnUiThread { exitSelectionMode() }
        refreshList(false)
        runOnUiThread {
            val msg = when {
                failed > 0 && fileLeft > 0 ->
                    getString(R.string.msg_download_delete_partial_all, deleted, failed, fileLeft)
                failed > 0 -> getString(R.string.uitext_locallistactivity_030, deleted, failed)
                fileLeft > 0 -> getString(R.string.msg_download_delete_file_left, deleted, fileLeft)
                else -> getString(R.string.uitext_favoritevideolistactivity_019, deleted)
            }
            MsgUtil.showMsgLong(msg)
        }
    }

    /** 删一条：先暂停，再删文件与记录；返回记录是否删掉、文件是否没删干净。 */
    private fun deleteSectionData(section: DownloadSection): DeleteResult {
        return try {
            if (section.state == "preparing") return DeleteResult(SerialPagePreparation.remove(section.id), false)
            if (section.partCount > 0) {
                val removed = SerialPageQueue.cancel(section.id) { DownloadService.abandonDownload(it) }
                DownloadService.removeDownloadProgress(section.id)
                return DeleteResult(true, !removed)
            }
            if (section.state == "downloading" || DownloadService.getDownloadProgress(section.id) != null) {
                // 用 abandon 而不是 pauseDownload（26.11.22 修正）：pause 只是置标志、不是同步停止，
                // 而下面的 removeDownloadProgress 会清掉 pausedMap。弱网下 worker 回来时
                // 早已看不到暂停，会继续往已删除的 inode 写（空间不释放），
                // 并在「删了立刻重下」时与新的 worker 写同一目录。
                // abandon 走独立的 abandonedIds，只有 worker 自己退出时才清。
                DownloadService.abandonDownload(section.id)
            }

            // 用 peekPath() 而不是 getPath()：后者会对不存在的视频目录顺手 mkdirs，
            // 先建一个空目录再 exists() 必然为真，就判不出文件原本在不在、也报不出「文件未删干净」。
            val folder = section.peekPath()
            val fileGone = !folder.exists() || FileUtil.deleteFolderRecursively(folder)

            DownloadService.deleteSection(section.id)
            DownloadService.removeDownloadProgress(section.id)
            DeleteResult(true, !fileGone)
        } catch (e: Exception) {
            MsgUtil.err(e)
            DeleteResult(false, false)
        }
    }

    private data class DeleteResult(val deleted: Boolean, val fileLeft: Boolean)

    /**
     * 底栏显隐。圆屏下底栏是浮在列表上的叠加层（见 [applyRoundBottomBar]），所以显隐必须同时
     * 同步列表底部留白——否则藏起来以后列表下方空出一条弧那么高的白，浮起来以后最后一条又被弧压住。
     * 方屏（[roundBarHeightPx] 为 0）底栏本来就占布局高度，这里只切 visibility。
     */
    private fun setBottomBarVisible(visible: Boolean) {
        val bar = bottomBar ?: return
        summaryRequestedVisible = visible
        if (roundBarHeightPx > 0) updateRoundSummaryInsets()
        else bar.visibility = if (visible) View.VISIBLE else View.GONE
        updateMultiEntryBar()
    }

    /**
     * 圆屏下载进度是独立于列表列的底部浮层。多选栏同时出现时，让它排在整个浮层上方，
     * 而不是与碗底三行进度文字重叠；保留进度显示及实时更新。此时外层固定栏已让出空间，
     * 因此不再给列表重复增加弧形留白。极小窗口若连一片列表都留不下，选态暂时只展示操作栏，
     * 退出后立即恢复仍在运行的进度；下载本身始终继续。
     */
    private fun updateRoundSummaryInsets() {
        if (roundBarHeightPx <= 0) return
        val summary = bottomBar ?: return
        val summaryHeight = roundBarHeightPx + summary.paddingTop + summary.paddingBottom
        val content = findViewById<View>(android.R.id.content)
        val windowHeight = content.height.takeIf { it > 0 } ?: screen_height
        val topBottom = findViewById<View>(R.id.top)?.bottom ?: 0
        // 按稳定的窗口及顶栏尺寸判断，不用已受 margin 影响的列表高度，避免反复显隐。
        val actionsBudget = resources.getDimensionPixelSize(R.dimen.action_bar_min_height)
        val minListHeight = (48f * resources.displayMetrics.density).toInt()
        val roomForSummary = windowHeight - topBottom - summaryHeight - actionsBudget >= minListHeight
        val hasSummary = summaryRequestedVisible && (!selectionMode || roomForSummary)
        summary.visibility = if (hasSummary) View.VISIBLE else View.GONE
        val hasSelectionSummary = selectionMode && hasSummary
        val actions = findViewById<View>(R.id.manageBar)
        val lp = actions?.layoutParams as? LinearLayout.LayoutParams
        val margin = if (hasSelectionSummary) summaryHeight else 0
        if (lp != null && lp.bottomMargin != margin) {
            lp.bottomMargin = margin
            actions.layoutParams = lp
        }
        setListBottomInset(if (hasSummary && !hasSelectionSummary) roundBarHeightPx else 0)
        updateMultiEntryBar()
    }

    /** 动态弧高交给圆屏视口与既有安全内距合并，不能被首次扫描固化成基础 padding。 */
    private fun setListBottomInset(insetPx: Int) {
        RoundChoiceListOverlay.setFloatingBottomInset(recyclerView, insetPx)
    }

    private fun updateBottomBar() {
        if (bottomBar == null) return

        val currentSections = sections
        if (currentSections == null || currentSections.isEmpty() || !DownloadService.started) {
            setBottomBarVisible(false)
            return
        }

        // 总体进度按**字节**算：已下字节 / 全批次总字节。已完成的任务出队后由 batchStats
        // 继续贡献字节，所以中途新增/结束任务都不会让进度条往回掉（见 DownloadSectionBytes）
        val overallProgress = DownloadService.computeOverallProgress(currentSections)
        val activeRemainingBytes = DownloadService.getActiveRemainingBytes(currentSections)

        // 统计下载中/等待中项目数（失败项目计入已结束，不参与分母之外的进度）
        var downloadingCount = 0
        var activeCount = 0
        var waitingCount = 0
        for (s in currentSections) {
            if (DownloadService.getDownloadProgress(s.id) != null) {
                downloadingCount++
                activeCount++
            } else if (s.state == "none") {
                waitingCount++
            }
        }

        // 更新进度条
        barTotalProgress?.let {
            it.max = 1000
            it.progress = (overallProgress * 1000).toInt()
        }
        // 圆屏的弧形进度条与横向进度条吃同一份数据（方屏时恒为 null）
        roundGauge?.progress = overallProgress

        // 更新进度文本：已完成/总任务 | X% | 并行数
        val doneUnits = DownloadService.batchStats.completed + DownloadService.batchStats.failed
        val totalUnits = doneUnits + activeCount + waitingCount
        val parallelInfo = if (downloadingCount > 1) " ${downloadingCount}并行" else ""
        textTotalPercent?.text = String.format(Locale.CHINA, "%d/%d%s (%.1f%%)",
            doneUnits, totalUnits, parallelInfo, overallProgress * 100)

        // 更新总速度：各活跃任务速度之和（字节/秒），0 表示还没测出来（刚开下或都卡住了）
        val speedBytes = DownloadService.getTotalSpeedBps()
        textTotalSpeed?.text = when {
            speedBytes > 0 -> formatDownloadSpeed(speedBytes)
            downloadingCount > 0 -> UiText.of("准备中...")
            else -> "--"
        }

        // 更新预估剩余时间：下载中项目的剩余字节数 / 总速度
        val etaStr = when {
            overallProgress >= 1f -> UiText.of("即将完成")
            speedBytes > 0 && activeRemainingBytes > 0 ->
                formatDuration(activeRemainingBytes * 1000 / speedBytes)
            else -> UiText.of("计算中...")
        }
        textTotalEta?.text = etaStr

        setBottomBarVisible(true)
    }

    private fun formatDuration(ms: Long): String {
        if (ms <= 0) return UiText.of("即将完成")
        val seconds = ms / 1000
        return when {
            seconds < 60 -> "${seconds}秒"
            seconds < 3600 -> {
                val min = seconds / 60
                val sec = seconds % 60
                "${min}分${sec}秒"
            }
            else -> {
                val hour = seconds / 3600
                val min = (seconds % 3600) / 60
                "${hour}时${min}分"
            }
        }
    }

    override fun onBackPressed() {
        // 多选态下按返回只退出多选，不直接离开下载列表（与缓存页/收藏夹多选一致）
        if (selectionMode) {
            exitSelectionMode()
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        dragSelect?.detach()
        dragSelect = null
        if (timer != null)
            timer!!.cancel()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        weakRef = null
        super.onDestroy()
    }
}


/** 窄方屏或大字号下把较长的任务数与百分比独占第一行，速度和预计时间平分第二行。 */
internal fun configureSquareDownloadSummary(bar: View) {
    val config = bar.resources.configuration
    if (config.screenWidthDp >= 260 * config.fontScale) return
    if (bar !is LinearLayout) return
    val percent = bar.findViewById<TextView>(R.id.text_total_percent)
    val row = percent.parent as LinearLayout
    // 已调整过就保持原位；圆屏的弧形底栏不会走这个入口。
    if (row === bar) return
    row.removeView(percent)
    bar.addView(percent, bar.indexOfChild(row), LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    percent.gravity = Gravity.CENTER_HORIZONTAL
    (row.layoutParams as LinearLayout.LayoutParams).apply { topMargin = 0 }
    row.findViewById<TextView>(R.id.text_total_speed).gravity = Gravity.START
}
