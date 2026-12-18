package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar

import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.HistoryVideoCardAdapter
import com.RobinNotBad.BiliClient.api.HistoryApi
import com.RobinNotBad.BiliClient.model.ApiResult
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FavoriteSearchPolicy
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.YearFilter
import com.RobinNotBad.BiliClient.util.view.MultiSelectItem

/**
 * 观看记录页。
 *
 * <p>批次 1 起，长按条目不再是「长按两次删除」的隐藏手势，而是弹出菜单：
 * 「删除这条记录」/「多选」（26.12.10 起与底栏入口合成一项，长按会预勾这一条）。
 * 多选删除走 [TerminalDialog.multiChoice] 的通用多选型
 * （26.12.05 起；此前是本页自己拼的勾选列表），一次最多删 [HistoryApi.MAX_BATCH_DELETE] 条。
 *
 * <p>删除只复用既有的单条删除接口 [HistoryApi.deleteHistory]（批量是循环调用），
 * 没有新增任何写接口——B 站没有批量删历史的公开接口，硬造一个只会多一处不可用代码。
 */
class HistoryActivity : RefreshListActivity() {

    override val appearancePageId: String = "user.history"

    private var lastResult = ApiResult()
    private var videoList: ArrayList<VideoCard> = ArrayList()
    private var videoCardAdapter: HistoryVideoCardAdapter? = null

    /**
     * 已从服务端加载的全部记录；[videoList] 只是它的「搜索结果视图」。
     *
     * <p>历史接口（`x/web-interface/history/cursor`）的参数只有 max/business/view_at/type/ps，
     * **没有 keyword/q**（见 `bilibili-API/docs/historytoview/history.md:17-23`），
     * 所以搜索只能在已加载记录里做客户端过滤，界面上要如实说明搜索范围。
     */
    private val allHistory: ArrayList<VideoCard> = ArrayList()
    private var historyKeyword: String = ""
    private var historySearchBar: TextView? = null
    private var selectedYear: Int = YearFilter.ALL_YEARS
    private var historyYearChip: TextView? = null
    private var yearFilterGeneration: Int = 0
    private var isAutoPagingYear: Boolean = false

    companion object {
        /** 历史年份续翻上限：防止历史记录极长时无限请求。 */
        private const val MAX_AUTO_YEAR_PAGES = 20
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setPageName(UiText.of("历史记录"))

        recyclerView.setHasFixedSize(true)

        videoList = ArrayList()
        setupSearchBar()
        setupMultiEntryBar()

        setOnRefreshListener { loadFirstPage() }
        loadFirstPage()
    }

    /**
     * 拉第一页（首屏与下拉刷新共用）。
     *
     * <p>失败时也要收掉转圈：业务码非 0 时此前只弹一条提示，转圈会一直转、页面一片空白，
     * 用户除了退出去重进没有别的办法——下拉刷新就是那个重试入口。
     * 已经加载过内容时不清空列表（已经看到的内容比空白页有用），此时也不再显示空态。
     */
    private fun loadFirstPage() {
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                val list: ArrayList<VideoCard> = ArrayList()
                // 下拉刷新要从第一页重拉：游标必须归零，否则拿旧游标请求回来的是「下一页」
                val result = HistoryApi.getHistory(ApiResult(), list)
                if (result.code == 0) {
                    lastResult = result
                    runOnUiThread {
                        allHistory.clear()
                        allHistory.addAll(list)
                        // 适配器在 UI 线程创建：它要绑的 videoList 刚被过滤视图填过
                        applyHistoryFilter()
                        if (videoCardAdapter == null) {
                            videoCardAdapter = HistoryVideoCardAdapter(this, videoList)
                            videoCardAdapter!!.setOnLongClickListener { position ->
                                showRecordMenu(position)
                            }
                            setOnLoadMoreListener { page -> continueLoading(page) }
                            setAdapter(videoCardAdapter!!)
                        }
                        // 刷新后必须按新结果复位 bottom，否则到底过一次就再也翻不动
                        bottom = result.isBottom
                        setRefreshing(false)
                    }
                } else {
                    // 失败不覆盖 lastResult：失败的返回不带游标，刷新失败后再翻页会从第一页重拉、列表重复
                    setRefreshing(false)
                    runOnUiThread {
                        if (allHistory.isEmpty()) showEmptyView()
                        notifyListSurface(failed = true)
                    }
                    MsgUtil.showMsg(result.message)
                }

            } catch (e: Exception) {
                loadFail(e)
            }
        }
    }

    private fun continueLoading(page: Int) {
        CenterThreadPool.run {
            try {
                val list: MutableList<VideoCard> = ArrayList()
                lastResult = HistoryApi.getHistory(lastResult, list)
                if (lastResult.code == 0) {
                    runOnUiThread {
                        allHistory.addAll(list)
                        applyHistoryFilter()
                    }
                    if (lastResult.isBottom) {
                        bottom = true
                    }
                }
                setRefreshing(false)
                onLoadComplete()
            } catch (e: Exception) {
                loadFail(e)
            }
        }
    }

    // ==================== 历史记录搜索（客户端过滤已加载记录） ====================

    /**
     * 搜索入口：复用公共布局的 `filterBar`（隐藏它自带的三项「稍后再看」筛选）。
     *
     * <p>不新增 res/layout：写权限里没有布局目录，且手表屏多一行就少一条记录。
     */
    private fun setupSearchBar() {
        val filterBar = findViewById<LinearLayout>(R.id.filterBar) ?: return
        filterBar.visibility = View.VISIBLE
        findViewById<View>(R.id.filterAll)?.visibility = View.GONE
        findViewById<View>(R.id.filterUnfinished)?.visibility = View.GONE
        findViewById<View>(R.id.clearWatched)?.visibility = View.GONE

        val bar = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.CENTER
            minHeight = resources.getDimensionPixelSize(R.dimen.touch_min)
            val padV = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4f, resources.displayMetrics).toInt()
            setPadding(0, padV, 0, padV)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { promptSearch() }
        }
        historySearchBar = bar
        filterBar.addView(bar)
        updateSearchBar()

        // 年份筛选 chip 放在搜索条右侧：复用同款 30dp 高度，不新增 layout，不挤占搜索区
        val dp4 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4f, resources.displayMetrics).toInt()
        val dp10 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, resources.displayMetrics).toInt()
        val dp30 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 30f, resources.displayMetrics).toInt()
        val chip = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp30).apply {
                marginStart = dp4
            }
            gravity = Gravity.CENTER
            setPadding(dp10, 0, dp10, 0)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            isSingleLine = true
            setBackgroundResource(R.drawable.background_searchbar)
            setOnClickListener {
                if (selectedYear > YearFilter.ALL_YEARS) {
                    applyYear(YearFilter.ALL_YEARS)
                } else {
                    showYearDialog()
                }
            }
        }
        historyYearChip = chip
        filterBar.addView(chip)
        updateYearChip()
    }

    private fun updateSearchBar() {
        val bar = historySearchBar ?: return
        bar.text =
            if (historyKeyword.isEmpty()) getString(R.string.fav_port_history_search_entry)
            else getString(R.string.fav_port_history_search_active, historyKeyword)
    }

    private fun promptSearch() {
        if (historyKeyword.isEmpty()) showSearchInput() else showSearchMenu()
    }

    private fun showSearchInput() {
        TerminalDialog.input(
            context = this,
            title = getString(R.string.fav_port_history_search_dialog_title),
            hint = getString(R.string.fav_port_history_search_hint),
            initialText = historyKeyword,
            confirmText = getString(R.string.fav_port_search_confirm),
            cancelText = getString(R.string.fav_port_search_cancel)
        ) { keyword -> applyKeyword(keyword) }.show()
    }

    /** 已有关键词时的菜单：修改 / 清除（输入框留空不会回调，清除必须走这里）。 */
    private fun showSearchMenu() {
        TerminalDialog.menu(
            context = this,
            title = getString(R.string.fav_port_history_search_current, historyKeyword),
            items = listOf(
                getString(R.string.fav_port_history_search_edit),
                getString(R.string.fav_port_history_search_clear)
            )
        ) { which ->
            if (which == 0) showSearchInput() else applyKeyword("")
        }.show()
    }

    private fun applyKeyword(keyword: String) {
        val normalized = keyword.trim()
        if (normalized == historyKeyword) return
        historyKeyword = normalized
        updateSearchBar()
        // 历史搜索没有服务端接口，过滤范围就是「已加载的这么多条」，说清楚免得用户以为搜了全部
        if (historyKeyword.isNotEmpty()) {
            MsgUtil.showMsg(getString(R.string.fav_port_history_search_scope, allHistory.size))
        }
        applyHistoryFilter()
    }

    private fun updateYearChip() {
        val chip = historyYearChip ?: return
        chip.text =
            if (selectedYear <= YearFilter.ALL_YEARS) getString(R.string.text_history_year_entry)
            else getString(R.string.text_year_chip, selectedYear)
    }

    /** 历史年份选择：只列已加载记录中出现过的观看年份（降序）+ 全部年份。 */
    private fun showYearDialog() {
        val years = YearFilter.yearsOf(allHistory) { it.viewAt }
        val options = listOf(YearFilter.ALL_YEARS) + years
        val labels = options.map { y ->
            if (y == YearFilter.ALL_YEARS) getString(R.string.text_year_all) else y.toString()
        }
        val checked = options.indexOf(selectedYear).let { if (it >= 0) it else 0 }
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.text_history_year_dialog_title),
            items = labels,
            checked = checked
        ) { sheet, which ->
            sheet.dialog.dismiss()
            val picked = options.getOrNull(which) ?: return@singleChoice
            applyYear(picked)
        }.show()
    }

    private fun applyYear(year: Int) {
        if (year == selectedYear) return
        selectedYear = year
        yearFilterGeneration++
        isAutoPagingYear = false
        updateYearChip()
        applyHistoryFilter()
        if (selectedYear > YearFilter.ALL_YEARS) {
            ensureHistoryYearLoaded()
        }
    }

    /** 选定年份后自动续翻，直到最后一条观看年份严格小于目标年、到底或达到页数上限。 */
    private fun ensureHistoryYearLoaded() {
        val targetYear = selectedYear
        if (targetYear <= YearFilter.ALL_YEARS || bottom || lastResult.isBottom || isAutoPagingYear) return
        val lastViewAt = allHistory.lastOrNull()?.viewAt ?: 0L
        if (allHistory.isNotEmpty() && YearFilter.beyondYear(lastViewAt, targetYear)) return

        isAutoPagingYear = true
        setRefreshing(true)
        MsgUtil.showMsg(getString(R.string.text_year_loading_more, targetYear))
        loadNextHistoryForYear(yearFilterGeneration, targetYear, 0)
    }

    private fun loadNextHistoryForYear(generation: Int, targetYear: Int, pagesFetched: Int) {
        if (pagesFetched >= MAX_AUTO_YEAR_PAGES) {
            isAutoPagingYear = false
            setRefreshing(false)
            onLoadComplete()
            return
        }
        CenterThreadPool.run {
            try {
                val list: MutableList<VideoCard> = ArrayList()
                val result = HistoryApi.getHistory(lastResult, list)
                runOnUiThread {
                    if (generation != yearFilterGeneration || selectedYear != targetYear) {
                        isAutoPagingYear = false
                        return@runOnUiThread
                    }
                    lastResult = result
                    if (result.code == 0) {
                        allHistory.addAll(list)
                        if (result.isBottom) bottom = true
                        applyHistoryFilter()
                        val lastViewAt = allHistory.lastOrNull()?.viewAt ?: 0L
                        val shouldContinue = !bottom &&
                            !result.isBottom &&
                            list.isNotEmpty() &&
                            !YearFilter.beyondYear(lastViewAt, targetYear)
                        if (shouldContinue) {
                            loadNextHistoryForYear(generation, targetYear, pagesFetched + 1)
                            return@runOnUiThread
                        }
                    }
                    isAutoPagingYear = false
                    setRefreshing(false)
                    onLoadComplete()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == yearFilterGeneration) {
                        isAutoPagingYear = false
                        loadFail(e)
                    }
                }
            }
        }
    }

    /** 用 [historyKeyword] 与 [selectedYear] 重建 [videoList]（显示视图），并同步空态文案。 */
    private fun applyHistoryFilter() {
        val byKeyword = FavoriteSearchPolicy.filter(allHistory, historyKeyword)
        val filtered = if (selectedYear <= YearFilter.ALL_YEARS) {
            byKeyword
        } else {
            byKeyword.filter { YearFilter.matchesYear(it.viewAt, selectedYear) }
        }
        videoList.clear()
        videoList.addAll(filtered)
        videoCardAdapter?.updateList(videoList)
        if (videoList.isEmpty()) {
            emptyView?.text = when {
                selectedYear > YearFilter.ALL_YEARS && historyKeyword.isNotEmpty() ->
                    getString(R.string.fav_port_history_search_empty) + "\n" + getString(R.string.text_history_year_empty)
                selectedYear > YearFilter.ALL_YEARS ->
                    getString(R.string.text_history_year_empty)
                historyKeyword.isNotEmpty() ->
                    getString(R.string.fav_port_history_search_empty)
                else ->
                    getString(R.string.text_list_empty)
            }
            showEmptyView()
        } else {
            hideEmptyView()
        }
        updateMultiEntryBar()
    }

    // ==================== 底栏「多选」入口 ====================

    /**
     * 底栏的「多选」入口：点一下直接开多选删除面板，**不预勾任何条目**
     * （长按条目走菜单里的「多选」也是同一个面板，会预勾长按的那条）。
     *
     * <p>显隐跟着列表走：没有记录时隐藏（与缓存页「别留点了没反应的死按钮」一致）。
     */
    private fun setupMultiEntryBar() {
        findViewById<TextView>(R.id.multiEntrySelect).setOnClickListener { showBatchDeleteDialog(-1) }
        updateMultiEntryBar()
    }

    private fun updateMultiEntryBar() {
        val entryBar = findViewById<View>(R.id.multiEntryBar)
        entryBar.visibility = if (videoList.isEmpty()) View.GONE else View.VISIBLE
        // 圆屏下这条通栏要收进圆内（方屏什么都不做）
        RoundBottomBar.inset(this, entryBar)
    }

    // ==================== 长按菜单（批次 1） ====================

    private fun showRecordMenu(position: Int) {
        if (position < 0 || position >= videoList.size) return
        val card = videoList[position]
        TerminalDialog.menu(
            context = this,
            title = card.title,
            items = listOf(
                getString(R.string.social_history_delete_single),
                // 与底栏同一个面板，区别只是这里会预勾长按的那条（26.12.10 起合成一项）
                getString(R.string.uitext_favoritevideolistactivity_009)
            ),
            // 0 = 删除这条记录，破坏性操作走危险色（「多选」追加在末尾，不动危险项的下标）
            danger = setOf(0)
        ) { which ->
            when (which) {
                0 -> confirmDeleteSingle(card)
                1 -> showBatchDeleteDialog(position)
            }
        }.show()
    }

    /** 删除单条：先确认（记录删除不可恢复），成功后直接本地移除，不整页重拉。 */
    private fun confirmDeleteSingle(card: VideoCard) {
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.social_history_delete_title),
            message = getString(R.string.social_history_delete_single_message, card.title),
            confirmText = getString(R.string.social_history_delete_confirm),
            cancelText = getString(R.string.btn_cancel)
        ) {
            CenterThreadPool.run {
                try {
                    val code = HistoryApi.deleteHistory(card.aid, card.bvid ?: "")
                    runOnUiThread {
                        if (code == 0) {
                            MsgUtil.showMsg(getString(R.string.social_history_deleted_ok, 1))
                            removeDeletedFromList(listOf(card.aid))
                        } else {
                            MsgUtil.showMsg(getString(R.string.social_history_delete_failed_code, code))
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { report(e) }
                }
            }
        }.show()
    }

    // ==================== 多选删除 ====================

    /**
     * 多选删除面板：走 [TerminalDialog.multiChoice] 的通用多选型（26.12.05 起）。
     *
     * <p>此前这里自己拼 [TerminalDialog.Sheet]：行、计数行、全选行、上限判定各写一份，与
     * [com.RobinNotBad.BiliClient.util.view.MultiSelectModel] 的规则重复。现在只给条目和回调，
     * 「已选 N 项 / 全选 / 上限」都由组件维护。
     */
    private fun showBatchDeleteDialog(initialPosition: Int) {
        // 快照：按 aid 去重、跳过脏条目、最多 MAX_BATCH_DELETE 条
        val snapshot = HistoryApi.buildSelectableSnapshot(videoList, HistoryApi.MAX_BATCH_DELETE)
        if (snapshot.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.social_history_batch_empty))
            return
        }
        // 长按的那条默认勾上，省一次点击
        val initialAid = if (initialPosition >= 0 && initialPosition < videoList.size) videoList[initialPosition].aid else 0
        val initial = snapshot.indices.filter { snapshot[it].aid == initialAid }.toSet()

        TerminalDialog.multiChoice(
            context = this,
            title = getString(R.string.social_history_delete_title),
            items = snapshot.map { card -> MultiSelectItem(batchRowTitle(card), tag = card) },
            limit = HistoryApi.MAX_BATCH_DELETE,
            initialChecked = initial,
            confirmText = getString(R.string.social_history_delete_selected),
            cancelText = getString(R.string.btn_cancel),
            confirmIsDanger = true,
            hint = getString(R.string.social_history_batch_hint),
            onLimitReached = { max -> MsgUtil.showMsg(getString(R.string.social_history_batch_limit, max)) },
            onEmptyConfirm = { MsgUtil.showMsg(getString(R.string.social_history_batch_empty)) },
            onConfirm = { picked ->
                confirmDeleteBatch(picked.mapNotNull { it.tag as? VideoCard }.map { it.aid })
            }
        ).show()
    }

    /** 多选条目太长会把表盘整屏占满，按 40 字截断（只是展示，删除仍按 aid）。 */
    private fun batchRowTitle(card: VideoCard): String {
        val title = card.title ?: ""
        return if (title.length > 40) title.substring(0, 40) + "…" else title
    }

    private fun confirmDeleteBatch(aids: List<Long>) {
        if (HistoryApi.exceedsBatchLimit(aids.size)) {
            MsgUtil.showMsg(getString(R.string.social_history_batch_limit, HistoryApi.MAX_BATCH_DELETE))
            return
        }
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.social_history_delete_title),
            message = getString(R.string.social_history_delete_batch_message, aids.size),
            confirmText = getString(R.string.social_history_delete_confirm),
            cancelText = getString(R.string.btn_cancel)
        ) {
            CenterThreadPool.run {
                val succeeded = HistoryApi.deleteHistoryBatch(aids)
                val okCount = succeeded.size
                val failCount = aids.size - okCount
                runOnUiThread {
                    val msg = when {
                        okCount == 0 -> getString(R.string.social_history_deleted_none)
                        failCount == 0 -> getString(R.string.social_history_deleted_ok, okCount)
                        else -> getString(R.string.social_history_deleted_partial, okCount, failCount)
                    }
                    MsgUtil.showMsg(msg)
                    if (okCount > 0) removeDeletedFromList(succeeded)
                }
            }
        }.show()
    }

    /** 把已删除的记录从本地列表移除：服务端已经是删除态，本地再等一次刷新没有意义。 */
    private fun removeDeletedFromList(deletedAids: List<Long>) {
        if (deletedAids.isEmpty()) return
        val deleted = HashSet(deletedAids)
        // 全量列表同步移除：否则清掉搜索词后，已删除的记录会「复活」
        allHistory.removeAll { deleted.contains(it.aid) }
        applyHistoryFilter()
    }
}
