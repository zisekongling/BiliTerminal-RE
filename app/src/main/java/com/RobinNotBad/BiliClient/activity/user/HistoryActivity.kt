package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.util.UiText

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
import com.RobinNotBad.BiliClient.util.view.MultiSelectItem

/**
 * 观看记录页。
 *
 * <p>批次 1 起，长按条目不再是「长按两次删除」的隐藏手势，而是弹出菜单：
 * 「删除这条记录」/「多选删除」。多选删除走 [TerminalDialog.multiChoice] 的通用多选型
 * （26.12.05 起；此前是本页自己拼的勾选列表），一次最多删 [HistoryApi.MAX_BATCH_DELETE] 条。
 *
 * <p>删除只复用既有的单条删除接口 [HistoryApi.deleteHistory]（批量是循环调用），
 * 没有新增任何写接口——B 站没有批量删历史的公开接口，硬造一个只会多一处不可用代码。
 */
class HistoryActivity : RefreshListActivity() {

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setPageName(UiText.of("历史记录"))

        recyclerView.setHasFixedSize(true)

        videoList = ArrayList()
        setupSearchBar()

        CenterThreadPool.run {
            try {
                val list: ArrayList<VideoCard> = ArrayList()
                lastResult = HistoryApi.getHistory(lastResult, list)
                if (lastResult.code == 0) {
                    runOnUiThread {
                        allHistory.addAll(list)
                        // 适配器在 UI 线程创建：它要绑的 videoList 刚被过滤视图填过
                        applyHistoryFilter()
                        videoCardAdapter = HistoryVideoCardAdapter(this, videoList)
                        videoCardAdapter!!.setOnLongClickListener { position ->
                            showRecordMenu(position)
                        }
                        setOnLoadMoreListener { page -> continueLoading(page) }
                        setRefreshing(false)
                        setAdapter(videoCardAdapter!!)
                        if (lastResult.isBottom) bottom = true
                    }
                } else {
                    MsgUtil.showMsg(lastResult.message)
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
            setOnClickListener { promptSearch() }
        }
        historySearchBar = bar
        filterBar.addView(bar)
        updateSearchBar()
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

    /** 用 [historyKeyword] 重建 [videoList]（显示视图），并同步空态文案。 */
    private fun applyHistoryFilter() {
        val filtered = FavoriteSearchPolicy.filter(allHistory, historyKeyword)
        videoList.clear()
        videoList.addAll(filtered)
        videoCardAdapter?.updateList(videoList)
        if (videoList.isEmpty()) {
            emptyView?.text =
                if (historyKeyword.isEmpty()) getString(R.string.text_list_empty)
                else getString(R.string.fav_port_history_search_empty)
            showEmptyView()
        } else {
            hideEmptyView()
        }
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
                getString(R.string.social_history_delete_multi)
            ),
            // 0 = 删除这条记录，破坏性操作走危险色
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
