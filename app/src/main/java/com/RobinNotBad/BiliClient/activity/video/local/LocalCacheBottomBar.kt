package com.RobinNotBad.BiliClient.activity.video.local

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import com.RobinNotBad.BiliClient.util.UiText

/** 负责缓存列表底栏的视图绑定、按钮显隐、圆屏收敛与滚动折叠。 */
internal class LocalCacheBottomBar(
    private val activity: LocalListActivity,
    private val selectionMode: () -> Boolean,
    private val sortMode: () -> Boolean,
    private val searchKeyword: () -> String,
    private val isFolderPage: () -> Boolean,
    private val hasSelectableItems: () -> Boolean,
    private val isAllVisibleSelected: () -> Boolean,
    private val hasVideos: () -> Boolean,
    private val selectedCount: () -> Int,
    private val canScrollUp: () -> Boolean,
    private val enterSelectionMode: () -> Unit,
    private val exitSelectionMode: () -> Unit,
    private val toggleSelectAllVisible: () -> Unit,
    private val showBatchMenu: () -> Unit,
    private val showSortMenu: () -> Unit,
    private val enterSortMode: () -> Unit,
    private val exitSortMode: () -> Unit,
    private val showSearchDialog: () -> Unit,
    private val clearSearch: () -> Unit,
    private val listenCurrentPageAll: () -> Unit,
) {
    fun expandIfVisible() {
        if (::multiSelectBar.isInitialized && (multiSelectBar.visibility == View.VISIBLE || selectionBarMotion.isCollapsed)) {
            selectionBarMotion.expandNow()
        }
    }

    private lateinit var multiSelectBar: ViewGroup
    private val selectionBarMotion by lazy(LazyThreadSafetyMode.NONE) {
        LocalCacheSelectionBarMotion(
            multiSelectBar,
            activity.findViewById(R.id.recyclerView)
        )
    }

    fun handleSelectionBarScroll(dy: Int) {
        if (!::multiSelectBar.isInitialized) return
        if (multiSelectBar.visibility == View.GONE || selectionMode() || sortMode()) return
        if (searchKeyword().isNotEmpty()) return
        selectionBarMotion.handleScroll(dy) { canScrollUp() }
    }

    fun handleSelectionBarScrollStateChanged(newState: Int) {
        if (!::multiSelectBar.isInitialized) return
        if (multiSelectBar.visibility == View.GONE || selectionMode() || sortMode()) return
        if (searchKeyword().isNotEmpty()) return
        selectionBarMotion.handleScrollStateChanged(newState) { canScrollUp() }
    }

    /** 圆屏下的底部条收敛器；方屏为 null（见 [RoundBottomBar]）。 */
    private var selectionBarOverflow: RoundBottomBar.Overflow? = null

    private lateinit var textSelectedCount: TextView
    private lateinit var btnMultiSelect: TextView

    /** 多选态的「全选 / 全不选」（26.11.11，反馈 #94）。 */
    private lateinit var btnMultiSelectAll: TextView
    private lateinit var btnMultiOperate: TextView
    private lateinit var btnMultiExit: TextView

    private lateinit var btnSort: TextView
    private lateinit var btnDrag: TextView
    private lateinit var btnSearch: TextView
    private lateinit var btnSearchClear: TextView

    /** 底栏「本机」（反馈 #485）：进本机视频页。缓存页之外没人用这个 id，布局里默认 gone。 */
    private lateinit var btnDeviceVideo: TextView
    /** 底栏「听全部」：在缓存根目录与缓存文件夹内直接可见，一键进入听歌模式。 */
    private lateinit var btnListenAll: TextView

    fun setupSelectionBar() {
        multiSelectBar = activity.findViewById(R.id.multiSelectBar)
        selectionBarMotion.attachOverlay()
        textSelectedCount = activity.findViewById(R.id.textSelectedCount)
        btnMultiSelect = activity.findViewById(R.id.btnMultiSelect)
        btnMultiSelectAll = activity.findViewById(R.id.btnMultiSelectAll)
        btnMultiOperate = activity.findViewById(R.id.btnMultiOperate)
        btnMultiExit = activity.findViewById(R.id.btnMultiExit)
        btnSort = activity.findViewById(R.id.btnSort)
        btnDrag = activity.findViewById(R.id.btnDrag)
        btnSearch = activity.findViewById(R.id.btnSearch)
        btnSearchClear = activity.findViewById(R.id.btnSearchClear)
        btnListenAll = activity.findViewById(R.id.btnListenAll)
        btnDeviceVideo = activity.findViewById(R.id.btnDeviceVideo)

        btnMultiSelect.setOnClickListener { enterSelectionMode() }
        btnMultiSelectAll.setOnClickListener { toggleSelectAllVisible() }
        btnMultiExit.setOnClickListener { exitSelectionMode() }
        btnMultiOperate.setOnClickListener { showBatchMenu() }
        // 26.12.03（反馈 #385）：「排序」弹字段菜单，「拖动」才进长按拖动模式（原来一个按钮兼两件事）
        btnSort.setOnClickListener { showSortMenu() }
        btnDrag.setOnClickListener { if (sortMode()) exitSortMode() else enterSortMode() }
        btnSearch.setOnClickListener { showSearchDialog() }
        btnSearchClear.setOnClickListener { clearSearch() }
        btnListenAll.setOnClickListener { listenCurrentPageAll() }
        // 反馈 #485：从浏览器或别的应用下载的视频不在缓存目录里，这条路是它们唯一的入口
        btnDeviceVideo.setOnClickListener {
            activity.startActivity(Intent(activity, DeviceVideoListActivity::class.java))
        }
        // 圆屏下这条通栏要收进圆内、按钮要收敛，方屏也按实际宽度折叠。优先级按状态排：
        // 多选态只有「全选 / 操作 / 退出」三颗可见，它们排最前就正好全留（「退出」再靠前一位——
        // 万一真放不下，进 ⋯ 的应该是「全选」而不是它）；平态是「多选 / 排序 / 拖动 / 搜索 /
        // 听全部 / 本机」，前两颗是主操作，其余按常用度排进 ⋯。
        selectionBarOverflow = RoundBottomBar.Overflow.install(
            activity,
            multiSelectBar,
            intArrayOf(
                R.id.btnMultiExit,
                R.id.btnMultiOperate,
                R.id.btnMultiSelectAll,
                R.id.btnMultiSelect,
                R.id.btnSort,
                R.id.btnDrag,
                R.id.btnSearch,
                R.id.btnSearchClear,
                R.id.btnListenAll,
                R.id.btnDeviceVideo
            ),
            maxPrimary = if (RoundBottomBar.isRound(activity)) 3 else Int.MAX_VALUE,
            includeSquare = true
        )
    }

    /**
     * 按当前数据、多选态、排序模式、搜索状态刷新底部条。
     *
     * - 多选态但已经没得勾了（比如在文件夹里删完最后一条）：先退出多选。
     * - 拖动模式：左边提示「长按条目拖动排序」，右边「拖动」变「完成」，其余按钮全藏，避免误触。
     * - 没有任何可选项、也没在搜索：只剩「本机」——缓存空着的时候，用户来这一页多半就是想看
     *   本机视频（反馈 #485），整条藏掉等于把唯一出口堵了；只是别留「多选」那种点了没反应的死按钮。
     * - 搜索中即使 0 条也要显示：列表里只剩「没有匹配的缓存」，底部「清除」是唯一出口。
     * - 非多选：多选 / 排序 / 拖动 / 搜索 / 清除（只有搜索中才亮）同排；多选态把它们全藏起来，避免误触。
     */
    fun updateSelectionBar() {
        applySelectionBarVisibility()
        // 圆屏下条上排不下 6~7 颗按钮（180dp 表盘只有约 134dp 宽）：按优先级留几颗、其余压进 ⋯。
        // 方屏和圆屏都要在按钮显隐变化后重新计算宽度
        selectionBarOverflow?.refresh()
    }

    /** [updateSelectionBar] 的本体：只按数据决定每颗按钮的可见性，不管圆屏怎么收敛。 */
    private fun applySelectionBarVisibility() {
        val canSelect = hasSelectableItems()
        if (selectionMode() && !canSelect) {
            exitSelectionMode()
            return
        }
        if (sortMode() && !canSelect) {
            // 拖动模式下没有可拖的东西了（缓存被清空 / 在空文件夹里）：直接退出，别留一个点不动的「完成」
            exitSortMode()
            return
        }
        // 仅在「业务隐藏(GONE)」恢复可见或进入多选/排序/搜索态时展开；
        // 自动收起态(INVISIBLE)在普通数据刷新时保持收起，避免无故弹回。
        val wasGone = multiSelectBar.visibility == View.GONE
        val mustExpand = wasGone || selectionMode() || sortMode() || searchKeyword().isNotEmpty()
        if (mustExpand) {
            multiSelectBar.visibility = View.VISIBLE
            selectionBarMotion.expandNow()
        } else if (!selectionBarMotion.isCollapsed) {
            multiSelectBar.visibility = View.VISIBLE
        }
        if (sortMode()) {
            // 拖动模式只需要「提示 + 完成」两个东西：左边复用计数 TextView 显示提示，
            // 右边把「拖动」换成「完成」（26.12.03 起「排序」腾给了字段菜单）
            textSelectedCount.visibility = View.VISIBLE
            textSelectedCount.text = activity.getString(R.string.text_cache_sort_hint)
            btnMultiSelect.visibility = View.GONE
            btnMultiSelectAll.visibility = View.GONE
            btnMultiOperate.visibility = View.GONE
            btnMultiExit.visibility = View.GONE
            btnSort.visibility = View.GONE
            btnDrag.visibility = View.VISIBLE
            btnDrag.text = activity.getString(R.string.btn_cache_sort_done)
            btnSearch.visibility = View.GONE
            btnSearchClear.visibility = View.GONE
            btnListenAll.visibility = View.GONE
            btnDeviceVideo.visibility = View.GONE
            return
        }
        if (!selectionMode()) {
            // 退出拖动模式后把「拖动」的文字恢复（进拖动模式时被改成了「完成」）
            btnDrag.text = activity.getString(R.string.btn_cache_drag)
            textSelectedCount.visibility = View.GONE
            btnMultiOperate.visibility = View.GONE
            btnMultiExit.visibility = View.GONE
            btnMultiSelect.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnMultiSelectAll.visibility = View.GONE
            btnSort.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnDrag.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnSearch.visibility = if (canSelect) View.VISIBLE else View.GONE
            btnSearchClear.visibility = if (searchKeyword().isNotEmpty()) View.VISIBLE else View.GONE
            // 无论在缓存文件夹内（LocalFolderActivity）还是缓存顶层页，只要有可听条目就显式亮出「听全部」
            btnListenAll.visibility = if (hasVideos()) View.VISIBLE else View.GONE
            // 「本机」与缓存内容无关：一条缓存都没有时它才是唯一有用的入口（反馈 #485）
            btnDeviceVideo.visibility = if (isFolderPage()) View.GONE else View.VISIBLE
            return
        }

        val count = selectedCount()
        textSelectedCount.visibility = View.VISIBLE
        textSelectedCount.text = UiText.fmt("已选 %1\$d 项", count)
        btnMultiSelect.visibility = View.GONE
        // 全选 / 全不选（反馈 #94）：只作用于「当前看得见」的条目——搜索过滤后就是过滤结果那几条
        btnMultiSelectAll.visibility = View.VISIBLE
        btnMultiSelectAll.text = if (isAllVisibleSelected()) {
            activity.getString(R.string.btn_unselect_all)
        } else {
            activity.getString(R.string.btn_select_all)
        }
        btnMultiOperate.visibility = View.VISIBLE
        btnMultiExit.visibility = View.VISIBLE
        btnSort.visibility = View.GONE
        btnDrag.visibility = View.GONE
        btnSearch.visibility = View.GONE
        btnSearchClear.visibility = View.GONE
        btnListenAll.visibility = View.GONE
        btnDeviceVideo.visibility = View.GONE
        // 一条都没勾时「操作」压暗，点了也只会提示「先选几条吧~」（收藏夹多选的同款处理）
        btnMultiOperate.alpha = if (count == 0) 0.5f else 1f
    }

    internal companion object {
        /** 菜单档位顺序：手动在最前，其余按「名字 / 下载时间 / 大小 / 时长」。 */
        fun sortMenuFields(): List<com.RobinNotBad.BiliClient.util.CacheSortOrder.Field> = listOf(
            com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.MANUAL,
            com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.NAME,
            com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.TIME,
            com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.SIZE,
            com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.DURATION,
            com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.COLLECTION
        )

        /** 一档菜单文案：当前档显示当前方向，其余档显示点下去会变成的默认方向。 */
        fun sortMenuItemText(
            context: android.content.Context,
            current: com.RobinNotBad.BiliClient.util.CacheSortOrder.Spec,
            field: com.RobinNotBad.BiliClient.util.CacheSortOrder.Field
        ): String {
            val ascending = if (current.field == field) current.ascending else field.defaultAscending
            return when (field) {
                com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.MANUAL ->
                    context.getString(R.string.text_cache_sort_manual)
                com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.NAME ->
                    context.getString(if (ascending) R.string.text_cache_sort_name_asc else R.string.text_cache_sort_name_desc)
                com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.TIME ->
                    context.getString(if (ascending) R.string.text_cache_sort_time_asc else R.string.text_cache_sort_time_desc)
                com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.SIZE ->
                    context.getString(if (ascending) R.string.text_cache_sort_size_asc else R.string.text_cache_sort_size_desc)
                com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.DURATION ->
                    context.getString(if (ascending) R.string.text_cache_sort_duration_asc else R.string.text_cache_sort_duration_desc)
                com.RobinNotBad.BiliClient.util.CacheSortOrder.Field.COLLECTION ->
                    context.getString(R.string.text_cache_sort_collection)
            }
        }
    }
}
