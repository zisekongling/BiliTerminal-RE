package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar

import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.LinearLayout
import android.widget.TextView

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.HistoryVideoCardAdapter
import com.RobinNotBad.BiliClient.api.HistoryApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FavoriteSearchPolicy
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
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

    private var videoList: ArrayList<VideoCard> = ArrayList()
    private var videoCardAdapter: HistoryVideoCardAdapter? = null

    // 只用既有公开历史游标接口。搜索逐页读取当前账号服务端可提供的记录。
    private val allHistory = ArrayList<VideoCard>()
    private val historyKeys = HashSet<String>()
    private val deletedAids = HashSet<Long>()
    private val paging = HistoryPageRequests()
    private var accountGeneration = NetWorkUtil.getAccountGeneration()
    private var historyKeyword = ""
    private var historySearchBar: TextView? = null
    private var selectedYear = YearFilter.ALL_YEARS
    private var historyYearChip: TextView? = null
    private var autoPaused = false
    private var pagingFailed = false
    private var yearPages = 0
    private var historyScreenVisible = false

    companion object {
        private const val MAX_AUTO_YEAR_PAGES = 20
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<ViewStub>(R.id.filterBarStub).inflate()
        findViewById<ViewStub>(R.id.multiEntryBarStub).inflate()

        setPageName(UiText.of("历史记录"))

        recyclerView.setHasFixedSize(true)

        videoList = ArrayList()
        setupSearchBar()
        setupMultiEntryBar()
        emptyView?.setOnClickListener {
            if (pagingFailed || autoPaused) {
                if (historyKeyword.isNotEmpty()) resumeAutomaticSearch() else loadFirstPage()
            }
        }

        setOnRefreshListener { loadFirstPage() }
        loadFirstPage()
    }

    override fun onStart() {
        super.onStart()
        historyScreenVisible = true
    }

    override fun onResume() {
        super.onResume()
        if (accountGeneration != NetWorkUtil.getAccountGeneration()) resetForAccount()
    }

    override fun onStop() {
        historyScreenVisible = false
        // 不在手表后台无休止地扫描历史；返回后可从当前游标继续。
        if (historyKeyword.isNotEmpty() && !scopeComplete()) {
            autoPaused = true
            setRefreshing(false)
            applyHistoryFilter()
        }
        super.onStop()
    }

    private fun resetForAccount() {
        accountGeneration = NetWorkUtil.getAccountGeneration()
        paging.reset()
        deletedAids.clear()
        historyKeys.clear()
        allHistory.clear()
        bottom = false
        selectedYear = YearFilter.ALL_YEARS
        updateYearChip()
        applyHistoryFilter()
        loadFirstPage()
    }

    private fun loadFirstPage() {
        autoPaused = false
        pagingFailed = false
        yearPages = 0
        loadHistoryPage(refresh = true)
    }

    private fun continueLoading(@Suppress("UNUSED_PARAMETER") page: Int) {
        if (historyKeyword.isNotEmpty()) {
            // 手动滚动不与全量搜索抢同一游标；暂停时留给明确的继续操作。
            if (pagingFailed || autoPaused || scopeComplete()) setRefreshing(false)
            else if (!paging.busy) loadHistoryPage()
            return
        }
        if (!paging.busy) loadHistoryPage()
    }

    /** 所有请求、游标、列表更新都在主线程串联；旧刷新/切号回包不能覆盖新页面。 */
    private fun loadHistoryPage(refresh: Boolean = false) {
        if (isFinishing || isDestroyed) return
        val request = paging.begin(refresh) ?: return
        val owner = accountGeneration
        setRefreshing(true)
        updateSearchBar()
        CenterThreadPool.run {
            try {
                if (NetWorkUtil.getAccountGeneration() != owner) {
                    runOnUiThread { discardAccountResponse(request) }
                    return@run
                }
                val list = ArrayList<VideoCard>()
                val result = HistoryApi.getHistory(request.cursor, list)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (owner != NetWorkUtil.getAccountGeneration()) {
                        discardAccountResponse(request)
                        return@runOnUiThread
                    }
                    when (paging.finish(request, result)) {
                        HistoryPageRequests.Outcome.STALE -> return@runOnUiThread
                        HistoryPageRequests.Outcome.ERROR -> {
                            finishPageFailure(result.message)
                            return@runOnUiThread
                        }
                        HistoryPageRequests.Outcome.REPEATED_CURSOR -> {
                            finishPageFailure(getString(R.string.history_search_cursor_error))
                            return@runOnUiThread
                        }
                        HistoryPageRequests.Outcome.ACCEPTED -> Unit
                    }
                    if (request.refresh) {
                        allHistory.clear()
                        historyKeys.clear()
                    }
                    for (card in list) {
                        if (card.aid in deletedAids) continue
                        val key = HistoryPageRequests.recordKey(card)
                        if (historyKeys.add(key)) allHistory.add(card)
                    }
                    bottom = paging.bottom
                    pagingFailed = false
                    if (videoCardAdapter == null) {
                        videoCardAdapter = HistoryVideoCardAdapter(this, videoList).also { adapter ->
                            adapter.setOnLongClickListener { position -> showRecordMenu(position) }
                            setAdapter(adapter)
                        }
                        setOnLoadMoreListener { page -> continueLoading(page) }
                    }
                    if (selectedYear > YearFilter.ALL_YEARS && historyKeyword.isEmpty()) yearPages++
                    applyHistoryFilter()
                    if (shouldAutoPage()) {
                        // 串行请求并让主线程有机会显示逐步找到的结果。
                        recyclerView.postDelayed({
                            if (!isFinishing && !isDestroyed && !paging.busy && shouldAutoPage()) {
                                loadHistoryPage()
                            }
                        }, 250L)
                    } else {
                        setRefreshing(false)
                        onLoadComplete()
                        updateSearchBar()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (owner != NetWorkUtil.getAccountGeneration()) {
                        discardAccountResponse(request)
                        return@runOnUiThread
                    }
                    if (paging.fail(request)) {
                        finishPageFailure(getString(R.string.text_load_failed))
                    }
                }
            }
        }
    }

    private fun discardAccountResponse(request: HistoryPageRequests.Request) {
        if (paging.fail(request) && historyScreenVisible && !isFinishing && !isDestroyed) resetForAccount()
    }

    private fun finishPageFailure(message: String?) {
        pagingFailed = true
        setRefreshing(false)
        onLoadComplete()
        MsgUtil.showMsg(message ?: getString(R.string.text_load_failed))
        applyHistoryFilter()
    }

    private fun scopeComplete(): Boolean =
        paging.bottom || (paging.hasPage && YearFilter.beyondYear(paging.lastTimestamp, selectedYear))

    private fun shouldAutoPage(): Boolean =
        historyScreenVisible && !pagingFailed && !autoPaused && paging.hasPage && !scopeComplete() &&
            (historyKeyword.isNotEmpty() ||
                (selectedYear > YearFilter.ALL_YEARS && yearPages < MAX_AUTO_YEAR_PAGES))

    private fun resumeAutomaticSearch() {
        autoPaused = false
        pagingFailed = false
        yearPages = 0
        applyHistoryFilter()
        if (!paging.busy && !scopeComplete()) loadHistoryPage(refresh = !paging.hasPage)
    }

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
        bar.text = when {
            historyKeyword.isEmpty() -> getString(R.string.fav_port_history_search_entry)
            scopeComplete() -> getString(R.string.history_search_done, videoList.size)
            pagingFailed || autoPaused -> getString(R.string.history_search_partial, videoList.size)
            else -> getString(R.string.history_search_progress, allHistory.size)
        }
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

    /** 修改、清除、暂停/继续全量搜索；暂停不丢弃已读取的游标和结果。 */
    private fun showSearchMenu() {
        val items = mutableListOf(
            getString(R.string.fav_port_history_search_edit),
            getString(R.string.fav_port_history_search_clear)
        )
        if (!scopeComplete()) items.add(getString(
            if (autoPaused || pagingFailed) R.string.history_search_resume else R.string.history_search_pause
        ))
        TerminalDialog.menu(
            context = this,
            title = getString(R.string.fav_port_history_search_current, historyKeyword),
            items = items
        ) { which ->
            when (which) {
                0 -> showSearchInput()
                1 -> applyKeyword("")
                2 -> if (autoPaused || pagingFailed) resumeAutomaticSearch() else {
                    autoPaused = true
                    setRefreshing(false)
                    applyHistoryFilter()
                }
            }
        }.show()
    }

    private fun applyKeyword(keyword: String) {
        val normalized = keyword.trim()
        if (normalized == historyKeyword) return
        historyKeyword = normalized
        autoPaused = false
        pagingFailed = false
        yearPages = 0
        applyHistoryFilter()
        if (normalized.isNotEmpty() && !scopeComplete()) {
            resumeAutomaticSearch()
        } else if (!paging.busy) {
            setRefreshing(false)
            if (shouldAutoPage()) loadHistoryPage()
        }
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
        autoPaused = false
        pagingFailed = false
        yearPages = 0
        updateYearChip()
        applyHistoryFilter()
        if ((year > YearFilter.ALL_YEARS || historyKeyword.isNotEmpty()) && !scopeComplete()) {
            resumeAutomaticSearch()
        } else if (!paging.busy) {
            setRefreshing(false)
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
        if (videoList != filtered) {
            videoList.clear()
            videoList.addAll(filtered)
            videoCardAdapter?.updateList(videoList)
        }
        if (videoList.isEmpty()) {
            emptyView?.isClickable = pagingFailed || autoPaused
            emptyView?.text = when {
                historyKeyword.isNotEmpty() && !scopeComplete() && (pagingFailed || autoPaused) ->
                    getString(R.string.history_search_empty_partial)
                historyKeyword.isNotEmpty() && !scopeComplete() ->
                    getString(R.string.history_search_empty_loading)
                pagingFailed -> getString(R.string.text_list_empty_retry)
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
        updateSearchBar()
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
        val owner = accountGeneration
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.social_history_delete_title),
            message = getString(R.string.social_history_delete_single_message, card.title),
            confirmText = getString(R.string.social_history_delete_confirm),
            cancelText = getString(R.string.btn_cancel)
        ) {
            CenterThreadPool.run {
                try {
                    if (owner != NetWorkUtil.getAccountGeneration()) return@run
                    val code = HistoryApi.deleteHistory(card.aid, card.bvid ?: "")
                    runOnUiThread {
                        if (owner != NetWorkUtil.getAccountGeneration()) return@runOnUiThread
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
        val owner = accountGeneration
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
                if (owner != NetWorkUtil.getAccountGeneration()) return@run
                val succeeded = HistoryApi.deleteHistoryBatch(aids)
                val okCount = succeeded.size
                val failCount = aids.size - okCount
                runOnUiThread {
                    if (owner != NetWorkUtil.getAccountGeneration()) return@runOnUiThread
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
        this.deletedAids.addAll(deleted)
        // 全量列表同步移除：否则清掉搜索词后，已删除的记录会「复活」
        allHistory.removeAll { deleted.contains(it.aid) }
        applyHistoryFilter()
    }
}
