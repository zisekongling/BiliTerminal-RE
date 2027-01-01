package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshMainActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.api.WatchLaterApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.VirtualCollectionPrefs
import com.RobinNotBad.BiliClient.util.VirtualCollectionStart

/**
 * 稍后再看。
 *
 * 26.11.25 起它同时是「菜单」，所以基类从 [RefreshListActivity]（二级列表页）换成
 * [RefreshMainActivity]（一级菜单页，顶栏点击开菜单）；布局改回带筛选条的
 * activity_simple_refresh —— 一级页基类默认用 activity_simple_main_refresh，那边没有
 * filterBar / clearWatched，本页的「全部 / 未看完 / 搜索排序」就没地方放了。
 * 两个布局空态与翻页提示的 id 相同，滚动自动收回由基类统一提供。
 *
 * 顶栏左上角按**入口**分派（26.11.28 修）：菜单 / 启动页进来时本页是一级页，顶栏＝展开主菜单；
 * 从「我的」或视频详情长按进来时是二级页，顶栏＝退出。判据见 onCreate 里的 from extra。
 */
class WatchLaterActivity : RefreshMainActivity() {

    override fun contentLayoutRes(): Int = R.layout.activity_simple_refresh

    /** 接口返回的完整列表（不受筛选影响），删除时两张表要同步改 */
    private val allList = ArrayList<VideoCard>()

    /** 当前展示给 adapter 的列表（按当前条件筛选排序），adapter 持有同一个引用 */
    private val shownList = ArrayList<VideoCard>()

    private var adapter: VideoCardAdapter? = null
    private var showUnfinishedOnly = false
    private val listRequests = WatchLaterListRequests()

    private lateinit var filterAll: TextView
    private lateinit var filterUnfinished: TextView
    private lateinit var queryEntry: TextView
    private var query = WatchLaterQuery()
    private var hasData = false
    private val owner = NetWorkUtil.getAccountGeneration()

    private fun currentAccount() = owner == NetWorkUtil.getAccountGeneration()

    override fun onResume() {
        super.onResume()
        // 旧页的菜单、确认框和查询条件都属于原账号，不复用到新账号。
        if (!currentAccount()) {
            listRequests.invalidate()
            allList.clear()
            shownList.clear()
            recyclerView.visibility = View.GONE
            recreate()
        }
    }

    private fun postIfCurrent(action: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed && currentAccount()) action()
        }
    }

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<ViewStub>(R.id.filterBarStub).inflate()
        setPageName(UiText.of("稍后再看"))
        // 顶栏左上角按入口分派：本页在 26.11.25 换成了菜单页基类，而 InstanceActivity 子类
        // 不会自动获得顶栏监听（BaseActivity.onStart 只给非 InstanceActivity 装 setTopbarExit），
        // 之前两处都没调，于是菜单入口进来点左上角毫无反应。
        // 判据用 MenuActivity.killAndJump / SplashActivity 统一塞的 "from" extra：
        // 带它的是菜单类入口（＝一级页，顶栏开菜单，图标同时被换成 arrow_down）；
        // 不带的「我的」入口 / 视频详情长按入口仍是二级页，顶栏退出，图标保持布局里的 arrow_back。
        if (getIntent()?.getStringExtra("from") != null) setMenuClick() else setTopbarExit()
        recyclerView.setHasFixedSize(true)

        // 筛选条：默认隐藏的分组，只有本页把它亮出来
        val filterBar = findViewById<ViewGroup>(R.id.filterBar)
        filterBar.visibility = View.VISIBLE
        // 共享布局的空态覆盖整个顶栏下方。给筛选条让出触摸区域，否则无结果时无法切档。
        filterBar.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ ->
            emptyView?.let { tip ->
                val params = tip.layoutParams as ViewGroup.MarginLayoutParams
                if (params.topMargin != bottom) {
                    params.topMargin = bottom
                    tip.layoutParams = params
                }
            }
        }
        // 玻璃轨道把「全部 / 未看完 / 搜索排序」框成一组（设计稿 E 方案）
        SegmentedBarStyle.applyTrack(filterBar)
        // 列表一滚动就把这条收回去（手表屏小，收起来多露出一行视频）
        setupAutoHideBars(filterBar)
        filterAll = findViewById(R.id.filterAll)
        filterUnfinished = findViewById(R.id.filterUnfinished)
        filterAll.setOnClickListener {
            if (showUnfinishedOnly) {
                showUnfinishedOnly = false
                reloadForFilter()
            }
        }
        filterUnfinished.setOnClickListener {
            if (!showUnfinishedOnly) {
                showUnfinishedOnly = true
                reloadForFilter()
            }
        }
        updateFilterColors()

        // 复用第三格，方屏不再加一行。拖动只在前两个筛选项间切换。
        queryEntry = findViewById(R.id.clearWatched)
        queryEntry.visibility = View.VISIBLE
        queryEntry.setText(R.string.watch_later_tools)
        SegmentedBarStyle.applyItem(queryEntry, false)
        queryEntry.setOnClickListener { showQueryMenu() }
        SegmentedBarStyle.installDrag(filterBar, queryEntry)
        setOnRefreshListener { loadWatchLater() }
        loadWatchLater()
    }

    private fun showQueryMenu() {
        if (!currentAccount()) return
        val durations = resources.getStringArray(R.array.watch_later_durations).toList()
        val sorts = resources.getStringArray(R.array.watch_later_sorts).toList()
        val items = listOf(
            if (query.keyword.isEmpty()) getString(R.string.watch_later_hint)
            else getString(R.string.watch_later_keyword, query.keyword),
            getString(R.string.watch_later_duration, durations[query.duration]),
            getString(R.string.watch_later_sort, sorts[query.sort]),
            getString(R.string.watch_later_reset),
            getString(R.string.text_activitysimplerefresh_04)
        )
        TerminalDialog.menu(this, getString(R.string.watch_later_tools), items, danger = setOf(items.lastIndex)) { index ->
            if (!currentAccount()) return@menu
            when (index) {
                0 -> TerminalDialog.input(
                    this, title = getString(R.string.watch_later_hint),
                    hint = getString(R.string.watch_later_input), initialText = query.keyword,
                    confirmText = getString(R.string.fav_port_search_confirm), allowEmpty = true
                ) { updateQuery(query.copy(keyword = it.trim())) }.show()
                1, 2 -> {
                    val duration = index == 1
                    TerminalDialog.singleChoice(
                        this, title = items[index], items = if (duration) durations else sorts,
                        checked = if (duration) query.duration else query.sort
                    ) { sheet, which ->
                        sheet.dialog.dismiss()
                        updateQuery(if (duration) query.copy(duration = which) else query.copy(sort = which))
                    }.show()
                }
                3 -> updateQuery(WatchLaterQuery())
                4 -> confirmClearWatched()
            }
        }.show()
    }

    private fun updateQuery(next: WatchLaterQuery) {
        if (!currentAccount()) return
        query = next
        applyFilter()
        if (shownList.isNotEmpty()) recyclerView.scrollToPosition(0)
        expandAutoHideBars()
    }

    /**
     * 切档位要**重新请求**：筛选是服务端 viewed 参数，不是本地过滤，本地那张表里
     * 只有当前档位的数据（PiliPlus 同样每档一个 controller 各自请求）。
     */
    private fun reloadForFilter() {
        hasData = false
        allList.clear()
        applyFilter()
        // 切档位后列表从第一页重来，用户已经滚不回「上一屏」了，工具条必须回到位，
        // 否则会一直收着，只能靠再滚一下才出来
        expandAutoHideBars()
        loadWatchLater()
    }

    private fun loadWatchLater() {
        // 筛选值和请求归属均在主线程确定，后台线程不再读取可变筛选状态。
        if (!currentAccount()) return
        if (!hasData) hideEmptyView()
        val request = listRequests.begin(currentViewed())
        setRefreshing(true)
        CenterThreadPool.run {
            if (!currentAccount()) return@run
            try {
                val list = WatchLaterApi.getWatchLaterList(request.viewed)
                postIfCurrent {
                    if (!listRequests.finish(request)) return@postIfCurrent
                    allList.clear()
                    allList.addAll(list)
                    hasData = true
                    if (adapter == null) {
                        adapter = VideoCardAdapter(this, shownList).also { it.setOnLongClickListener(::onItemLongClick) }
                        setAdapter(adapter!!)
                    }
                    applyFilter()
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                postIfCurrent {
                    // 旧请求的失败同样不能关掉新请求的刷新状态或弹失败提示。
                    if (!listRequests.finish(request)) return@postIfCurrent
                    loadFail(e)
                    if (!hasData) {
                        emptyView?.setText(R.string.watch_later_retry)
                        emptyView?.setOnClickListener { loadWatchLater() }
                        showEmptyView()
                        expandAutoHideBars()
                    }
                }
            }
        }
    }

    private fun currentViewed(): Int =
        if (showUnfinishedOnly) WatchLaterApi.VIEWED_UNFINISHED else WatchLaterApi.VIEWED_ALL

    /**
     * 「清除所有已看完」——破坏性且不可撤销，必须先过二次确认，确认按钮走危险色。
     */
    private fun confirmClearWatched() {
        TerminalDialog.confirm(
            context = this,
            title = UiText.of("清除所有已看完"),
            message = UiText.of("将把所有看完了的稿件从稍后再看里移除，此操作不可撤销。确定继续吗？"),
            confirmText = UiText.of("清除")
        ) {
            clearWatched()
        }.show()
    }

    private fun clearWatched() {
        CenterThreadPool.run {
            if (!currentAccount()) return@run
            try {
                val code = WatchLaterApi.clearWatched()
                postIfCurrent {
                    if (code == 0) {
                        MsgUtil.showMsg(UiText.of("已清除所有已看完"))
                        // 清除成功后重新请求，自动作废此前的读请求。
                        loadWatchLater()
                    } else {
                        MsgUtil.showMsg(UiText.fmt("清除失败，错误码：%1\$s", code))
                    }
                }
            } catch (e: Exception) {
                postIfCurrent { MsgUtil.err(e) }
            }
        }
    }

    /**
     * 用当前筛选档位重建展示列表。
     *
     * 「未看完」是**服务端**过滤（viewed=2），真实数据由 [loadWatchLater] 拉取，
     * 这里只做一次本地兜底过滤：服务端若忽略了 viewed 参数、或返回了脏数据，
     * 也不会把「已看完」的混进「未看完」档位。
     */
    private fun applyFilter() {
        shownList.clear()
        shownList.addAll(query.apply(WatchLaterApi.filterUnfinished(allList, showUnfinishedOnly)))
        queryEntry.text = if (query == WatchLaterQuery() || !hasData) getString(R.string.watch_later_tools)
            else getString(R.string.watch_later_count, shownList.size)
        updateFilterColors()
        adapter?.notifyDataSetChanged()
        if (!hasData) return
        if (shownList.isEmpty()) {
            val filtered = allList.isNotEmpty() && (query.keyword.isNotEmpty() || query.duration != 0)
            emptyView?.setText(if (filtered) R.string.watch_later_no_match else R.string.watch_later_empty)
            emptyView?.setOnClickListener {
                if (filtered) updateQuery(query.copy(keyword = "", duration = 0)) else loadWatchLater()
            }
            showEmptyView()
            expandAutoHideBars()
        } else hideEmptyView()
    }

    private fun updateFilterColors() {
        // 选中态 = 玻璃胶囊 + 主色竖条 + 亮文字，未选中 = 次级灰文字（外观全部由 SegmentedBarStyle 决定）
        SegmentedBarStyle.applyItem(filterAll, !showUnfinishedOnly)
        SegmentedBarStyle.applyItem(filterUnfinished, showUnfinishedOnly)
    }

    /**
     * 长按条目 → 管理菜单（视频详情 / 以虚拟合集连播 / 移除稍后再看）。
     *
     * 原来是「4 秒内连按两次长按」才删，且没有任何弹窗。那样做有两个问题：
     * ① 本页**没有任何入口进视频详情页**——点击条目会直接起播，也没有收藏夹那样的
     *    「虚拟合集」开关可以关回去，用户想看某条的信息只能干瞪眼；
     * ② 手势不可发现，第一次长按只得到一句 toast，不知道长按能删。
     *
     * 「移除」是破坏性操作，菜单里标危险色，且再走一次确认（见 [confirmRemove]）。
     *
     * 「以虚拟合集连播」与收藏夹长按菜单同一把闸（功能一「虚拟合集」，见
     * VirtualCollectionPrefs.collectionEnabled）：关着时这一项不出现，菜单退回两项。
     * 因此「移除」的下标随菜单项增减变化，不能写死。
     */
    private fun onItemLongClick(position: Int) {
        if (!currentAccount()) return
        val card = shownList.getOrNull(position) ?: return
        val offerCollection = VirtualCollectionPrefs.collectionEnabled()
        val items = ArrayList<String>()
        items.add(UiText.of("视频详情"))
        if (offerCollection) items.add(UiText.of("以虚拟合集连播"))
        items.add(UiText.of("移除稍后再看"))
        val collectionIndex = if (offerCollection) 1 else -1
        val removeIndex = items.size - 1
        TerminalDialog.menu(
            context = this,
            title = card.title,
            items = items,
            danger = setOf(removeIndex)
        ) { which ->
            if (!currentAccount()) return@menu
            when (which) {
                0 -> TerminalContext.getInstance()
                    .enterVideoDetailPage(this, card.aid, card.bvid, "video")
                collectionIndex -> playWatchLaterVirtualCollection(position, card.aid)
                removeIndex -> confirmRemove(card)
            }
        }.show()
    }

    /**
     * 以虚拟合集连播：把**当前展示的列表**（「全部」或「未看完」，看筛选档）组成合集，交给播放器连播。
     *
     * 做法照收藏夹的 FavoriteVideoListActivity.playFavoriteVirtualCollection（样板，本页不引用它）：
     * cids 里装的是各条的 **aid** 而不是 cid，靠 virtualCollection 标记让播放器切集时现查 cid。
     *
     * @param startPosition 长按的那条在展示列表里的位置（界面直接给的，权威值）
     * @param startAid      长按的那条的 aid
     */
    private fun playWatchLaterVirtualCollection(startPosition: Int, startAid: Long) {
        if (shownList.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.text_list_empty))
            return
        }

        // 后台线程只读快照：菜单开着的时候列表可能已经刷新 / 换过筛选档，
        // 直接迭代它会踩 ConcurrentModificationException，也拿不到一份前后一致的列表
        val snapshot = ArrayList(shownList)

        CenterThreadPool.run {
            if (!currentAccount()) return@run
            try {
                val pagenames = ArrayList<String>()
                val cids = ArrayList<Long>()
                var firstCid: Long = 0

                for (v in snapshot) {
                    pagenames.add(v.title)
                    cids.add(v.aid) // 装 aid 不是 cid：播放器切集时按 virtualCollection 标记现查
                }

                // 起播项：长按位置是权威值；列表刷新过（位置上对不上 aid）才按 aid 反查。
                // 定不下来时明说，不猜第 0 条（见 VirtualCollectionStart）。
                val startPageIndex = VirtualCollectionStart.resolveOnline(startPosition, startAid, cids)
                if (startPageIndex < 0) {
                    postIfCurrent {
                        MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_034))
                    }
                    return@run
                }

                // 起播这条的 aid 必须与 startPageIndex 取自同一处，
                // 否则会"选集高亮在第 3 条、实际播的是第 1 条"
                val firstAid = snapshot[startPageIndex].aid
                val videoInfo = VideoInfoApi.getVideoInfo(firstAid)
                if (videoInfo != null && videoInfo.cids.isNotEmpty()) {
                    firstCid = videoInfo.cids[0]
                }

                if (firstCid <= 0) {
                    postIfCurrent { MsgUtil.showMsg(getString(R.string.uitext_videoquickcache_001)) }
                    return@run
                }

                val playerData = PlayerData(PlayerData.TYPE_VIDEO)
                playerData.title = UiText.fmt(
                    getString(R.string.uitext_locallistactivity_035),
                    getString(R.string.uitext_watchlateractivity_003)
                )
                playerData.aid = firstAid
                playerData.cid = firstCid
                playerData.pagenames = pagenames
                playerData.cids = cids
                playerData.currentPageIndex = startPageIndex
                // 标记"cids 里装的是 aid 不是 cid"：播放器切集时必须靠这个标志走对分支，
                // 否则会把 aid 当 cid（或反过来）去取流
                playerData.virtualCollection = true
                // 起播这条不走播放器的 switchToOnlinePage，它拿不到 videoInfo；顺手带过去，
                // 这条要是多P 或属于某个真实合集，播放器的选集卡片上才会有「进入分P / 进入合集」
                playerData.enterableInfo = videoInfo
                // 连播「按 UP 主投稿」要的是这条视频的作者，不是登录账号的 mid（见 PlayerData#uploaderMid）
                playerData.uploaderMid = videoInfo?.uploaderMid() ?: 0L

                // 在主线程启动播放
                postIfCurrent {
                    try {
                        PlayerApi.startGettingUrl(playerData)
                    } catch (e: Exception) {
                        MsgUtil.err(e)
                    }
                }
            } catch (e: Exception) {
                postIfCurrent { MsgUtil.err(e) }
            }
        }
    }

    /** 「移除稍后再看」——破坏性且不可撤销，先过二次确认，确认按钮走危险色。 */
    private fun confirmRemove(card: VideoCard) {
        TerminalDialog.confirm(
            context = this,
            title = UiText.of("移除稍后再看"),
            message = UiText.fmt("确定把《%1\$s》从稍后再看里移除吗？", card.title),
            confirmText = UiText.of("移除"),
            confirmIsDanger = true
        ) {
            CenterThreadPool.run {
                if (!currentAccount()) return@run
                try {
                    val result = WatchLaterApi.delete(card.aid)
                    postIfCurrent {
                        if (result == 0) {
                            MsgUtil.showMsg(UiText.of("已移除"))
                            // 已成功删除，旧 GET 即使同筛选档也可能包含此视频。作废它；若还在加载，
                            // 用删除之后发出的 GET 补齐当前档位（不能只取消，否则筛选页可能不完整）。
                            val reload = listRequests.invalidate()
                            // 确认期间顺序可能已变，按 aid 删除后按最新查询重建。
                            allList.removeAll { it.aid == card.aid }
                            applyFilter()
                            if (reload) loadWatchLater()
                        } else {
                            MsgUtil.showMsg(UiText.fmt("移除失败，错误码：%1\$s", result))
                        }
                    }
                } catch (e: Exception) {
                    postIfCurrent { report(e) }
                }
            }
        }.show()
    }
}