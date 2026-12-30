package com.RobinNotBad.BiliClient.activity.user.info

import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView

import androidx.annotation.NonNull
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.widget.ImageViewCompat

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.ui.widget.RoundSearchBar
import com.RobinNotBad.BiliClient.adapter.video.UserVideoAdapter
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.YearFilter
import kotlin.math.roundToInt

/** 空间投稿的一个排序档位：[labelRes] 是弹窗里的文案，[order] 直接就是接口参数值。 */
private data class SpaceVideoSortOption(@StringRes val labelRes: Int, val order: String)

/**
 * 用户主页「TA 的投稿」。
 *
 * <p>列表走 [RefreshListFragment] 那套刷新/翻页/空态，本类只多两件事：
 * <b>空间内搜索</b>（关键词直传 `space/wbi/arc/search`，服务端过滤）和<b>排序</b>
 * （order=pubdate 最新发布 / click 最多播放 / stow 最多收藏）。
 *
 * <p>搜索与排序都会重拉第一页，所以加载结果必须按「代数」丢弃过期响应：连点搜索/排序时
 * 先发的请求可能后回来，不拦的话旧关键词的结果会把新结果覆盖掉。
 */
class UserVideoFragment : RefreshListFragment() {

    private var mid: Long = 0
    /** 已从服务端拉取的全部投稿；[videoList] 只放经过年份筛选后的展示结果。 */
    private val allLoadedVideos: ArrayList<VideoCard> = ArrayList()
    private var videoList: ArrayList<VideoCard> = ArrayList()
    private var adapter: UserVideoAdapter? = null

    private var keywordInput: EditText? = null
    private var sortButton: AppCompatImageButton? = null
    private var yearChip: TextView? = null
    private var appBar: View? = null

    /** 当前关键词（已 trim）：空串 = 不过滤，等于「全部投稿」 */
    private var keyword = ""

    /** 当前排序档位。**@Volatile**：主线程写、加载线程读，避免后台读到旧档位拉回旧排序 */
    @Volatile
    private var sortOrder: String = UserInfoApi.ORDER_PUBDATE

    /** 当前选中的年份；[YearFilter.ALL_YEARS] 表示全部年份（不过滤）。 */
    @Volatile
    private var selectedYear: Int = YearFilter.ALL_YEARS

    /** 是否正在为年份筛选自动续翻，避免重复发起并发续翻。 */
    private var isAutoPagingYear: Boolean = false

    /**
     * 每次重拉第一页自增，迟到的旧响应直接丢弃。
     *
     * <p>自增必须发生在进后台线程**之前**：调用方（搜索/排序/下拉）一进来就先作废所有在途请求。
     */
    private var loadGeneration = 0

    companion object {
        /** 排序档位：与 web 端空间投稿的排序一致（顺序即弹窗里的顺序） */
        private val SORT_OPTIONS = listOf(
            SpaceVideoSortOption(R.string.text_space_video_sort_pubdate, UserInfoApi.ORDER_PUBDATE),
            SpaceVideoSortOption(R.string.text_space_video_sort_click, UserInfoApi.ORDER_CLICK),
            SpaceVideoSortOption(R.string.text_space_video_sort_stow, UserInfoApi.ORDER_STOW)
        )

        /**
         * 排序档位的视图状态键。
         *
         * 主题 / 密度变化会重建页面，`EditText` 的文字由视图状态自动恢复，字段不会；排序档位
         * 不一起恢复的话，重建后会出现「排序按钮显示最新发布、列表还是按播放排序」。
         */
        private const val STATE_SORT_ORDER = "space_video_sort_order"
        private const val STATE_YEAR = "space_video_year"

        /** 年份自动续翻上限：防止早年投稿极多的 UP 主无限翻页触发风控。 */
        private const val MAX_AUTO_YEAR_PAGE = 20
        private const val MAX_AUTO_YEAR_ITEMS = 800

        fun newInstance(mid: Long): UserVideoFragment {
            val fragment = UserVideoFragment()
            val args = Bundle()
            args.putLong("mid", mid)
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (arguments != null) {
            mid = arguments!!.getLong("mid")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // 比基类多一条搜索栏；列表仍是 fragment_simple_refresh（include 进去），
        // 基类 onViewCreated 按 id 找 emptyTip / swipeRefreshLayout / recyclerView 不受影响
        return inflater.inflate(R.layout.fragment_user_video, container, false)
    }

    override fun onViewCreated(@NonNull view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        allLoadedVideos.clear()
        videoList = ArrayList()
        appBar = view.findViewById(R.id.videoSearchAppBar)
        initSearchBar(view)
        setupAutoHideBars(appBar)
        setOnLoadMoreListener { page -> continueLoading(page) }
        // 注册下拉刷新：基类默认禁用且此前未注册，失败后只能退出重进；空态/失败态靠它重试
        setOnRefreshListener { loadFirstPage() }
        loadFirstPage()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SORT_ORDER, sortOrder)
        outState.putInt(STATE_YEAR, selectedYear)
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        // 主题 / 密度变化会重建页面：EditText 的文字由视图状态自动恢复，`keyword` / `sortOrder` /
        // `selectedYear` 这三个字段不会。不同步的话会出现「输入框里是关键词、列表却是全部投稿」，
        // 或者「筛选条件与列表不一致」。
        // onViewCreated 那次首屏请求已经发出，这里发现条件不一致就按恢复后的条件重拉一次——
        // loadFirstPage 会自增代次，旧请求的结果会被丢掉，不会覆盖新结果。
        val restoredKeyword = keywordInput?.text?.toString()?.trim().orEmpty()
        val restoredOrder = UserInfoApi.normalizeOrder(savedInstanceState?.getString(STATE_SORT_ORDER))
        val restoredYear = savedInstanceState?.getInt(STATE_YEAR, YearFilter.ALL_YEARS) ?: YearFilter.ALL_YEARS
        val keywordChanged = restoredKeyword != keyword
        val orderChanged = restoredOrder != sortOrder
        val yearChanged = restoredYear != selectedYear
        keyword = restoredKeyword
        if (orderChanged) {
            sortOrder = restoredOrder
        }
        if (yearChanged) {
            selectedYear = restoredYear
            updateYearChip()
        }
        if (orderChanged || yearChanged) {
            updateSortButton()
        }
        if (keywordChanged || orderChanged || yearChanged) loadFirstPage()
    }

    // ==================== 搜索栏与排序入口 ====================

    private fun initSearchBar(view: View) {
        keywordInput = view.findViewById(R.id.keywordInput)
        keywordInput?.let { input ->
            // Strict M3 restyles the input's padding. The XML start padding reserves
            // the overlaid sort button; don't let the text move underneath it.
            val sortSlot = input.paddingStart
            WearShapes.search(input)
            if (input.paddingStart < sortSlot) {
                input.setPaddingRelative(sortSlot, input.paddingTop, input.paddingEnd, input.paddingBottom)
            }
        }
        (activity as? BaseActivity)?.let { host ->
            RoundSearchBar.install(host, view.findViewById(R.id.videoSearchbar)) {
                appBar?.translationY?.roundToInt() ?: 0
            }
        }
        sortButton = view.findViewById(R.id.sortButton)
        yearChip = view.findViewById(R.id.yearChip)

        // 软键盘右下角就是「搜索」：回车即搜，不用先点图标再收键盘
        keywordInput?.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                submitSearch()
                true
            } else false
        }
        view.findViewById<View>(R.id.searchButton)?.setOnClickListener { submitSearch() }
        sortButton?.setOnClickListener { showFilterDialog() }
        yearChip?.setOnClickListener { clearYearFilter() }
        updateYearChip()
        updateSortButton()
    }

    /** 取输入框当前内容当关键词；同一个词再点一次不重复请求（列表还在那儿） */
    private fun submitSearch() {
        val newKeyword = keywordInput?.text?.toString()?.trim().orEmpty()
        hideKeyboard()
        if (newKeyword == keyword) return
        keyword = newKeyword
        loadFirstPage()
    }

    private fun hideKeyboard() {
        val input = keywordInput ?: return
        input.clearFocus()
        val host = context ?: return
        val imm = host.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(input.windowToken, 0)
    }

    /**
     * 筛选按钮：图标没有文字，用 contentDescription 把「排序：最多播放」读给读屏；
     * 非默认档位或已选定年份时图标染成主题主色，一眼能看出当前有筛选生效。
     */
    private fun updateSortButton() {
        val button = sortButton ?: return
        val current = SORT_OPTIONS.firstOrNull { it.order == sortOrder } ?: SORT_OPTIONS[0]
        button.contentDescription =
            getString(R.string.text_space_video_sort_button, getString(current.labelRes))
        val active = sortOrder != UserInfoApi.ORDER_PUBDATE || selectedYear != YearFilter.ALL_YEARS
        ImageViewCompat.setImageTintList(
            button,
            if (!active) null
            else ColorStateList.valueOf(ColorScheme.PRIMARY)
        )
    }

    private fun updateYearChip() {
        val chip = yearChip ?: return
        if (selectedYear <= YearFilter.ALL_YEARS) {
            chip.visibility = View.GONE
        } else {
            chip.text = getString(R.string.text_year_chip, selectedYear)
            chip.visibility = View.VISIBLE
        }
    }

    /** 点击年份 chip：回到「全部年份」，直接复用已加载数据不重拉网络。 */
    private fun clearYearFilter() {
        if (selectedYear == YearFilter.ALL_YEARS) return
        selectedYear = YearFilter.ALL_YEARS
        isAutoPagingYear = false
        updateYearChip()
        updateSortButton()
        applyYearFilter(scrollToTop = true)
    }

    /**
     * 筛选弹窗：上半「排序」+ 下半「年份」（只列已加载条目中出现过的年份，降序 + 常驻全部年份）。
     *
     * <p>选具体年份时自动切回「最新发布」，因为只有时间倒序才能用「最后一条年份 &lt; 目标年」判据做续翻。
     */
    private fun showFilterDialog() {
        val host = context ?: return
        val sortLabels = SORT_OPTIONS.map { getString(it.labelRes) }
        val sortChecked = SORT_OPTIONS.indexOfFirst { it.order == sortOrder }.coerceAtLeast(0)

        val years = YearFilter.yearsOf(allLoadedVideos)
        val yearOptions = listOf(YearFilter.ALL_YEARS) + years
        val yearLabels = yearOptions.map { year ->
            if (year == YearFilter.ALL_YEARS) getString(R.string.text_year_all)
            else year.toString()
        }
        val yearChecked = yearOptions.indexOf(selectedYear).let { if (it >= 0) it else 0 }

        TerminalDialog.singleGroupChoice(
            context = host,
            title = getString(R.string.text_space_video_filter_title),
            groups = listOf(
                TerminalDialog.SingleChoiceGroup(
                    header = getString(R.string.text_space_video_filter_group_sort),
                    items = sortLabels,
                    checked = sortChecked
                ),
                TerminalDialog.SingleChoiceGroup(
                    header = getString(R.string.text_space_video_filter_group_year),
                    items = yearLabels,
                    checked = yearChecked
                )
            )
        ) { sheet, groupIndex, itemIndex ->
            sheet.dialog.dismiss()
            if (groupIndex == 0) {
                val picked = SORT_OPTIONS.getOrNull(itemIndex) ?: return@singleGroupChoice
                if (picked.order == sortOrder) return@singleGroupChoice
                sortOrder = picked.order
                updateSortButton()
                loadFirstPage()
            } else if (groupIndex == 1) {
                val pickedYear = yearOptions.getOrNull(itemIndex) ?: return@singleGroupChoice
                if (pickedYear == selectedYear) return@singleGroupChoice
                selectedYear = pickedYear
                updateYearChip()
                if (selectedYear == YearFilter.ALL_YEARS) {
                    isAutoPagingYear = false
                    updateSortButton()
                    applyYearFilter(scrollToTop = true)
                } else if (sortOrder != UserInfoApi.ORDER_PUBDATE) {
                    // 选具体年份时强制切回最新发布并重拉，保证后续续翻按时间顺序推进
                    sortOrder = UserInfoApi.ORDER_PUBDATE
                    updateSortButton()
                    loadFirstPage()
                } else {
                    updateSortButton()
                    applyYearFilter(scrollToTop = true)
                    ensureYearLoaded()
                }
            }
        }.show()
    }

    // ==================== 列表 ====================

    /** 重拉第一页：换关键词 / 换排序 / 下拉刷新都走这里。 */
    private fun loadFirstPage() {
        val generation = ++loadGeneration
        isAutoPagingYear = false
        val requestKeyword = keyword
        val requestOrder = sortOrder
        page = 1
        bottom = false
        setRefreshing(true)
        CenterThreadPool.run {
            val list = ArrayList<VideoCard>()
            try {
                val result = UserInfoApi.getUserVideos(mid, 1, requestKeyword, requestOrder, list)
                runOnUiThread {
                    // 期间又换了关键词/排序：这批是过期数据，丢掉（新请求会自己收尾）
                    if (generation != loadGeneration) return@runOnUiThread
                    if (result == -1) {
                        // 业务失败（接口没给 data / 没有 vlist）：与网络异常同口径，**不能**像成功
                        // 那样清空并重设列表——下拉刷新或换排序失败时上一批数据还在屏幕上，
                        // 清掉等于「一次抖动整页消失」。页码也留在第 1 页（见下面异常分支的说明）。
                        setRefreshing(false)
                        page = 1
                        if (allLoadedVideos.isEmpty()) {
                            showEmptyView(getString(R.string.text_space_video_empty_failed))
                        } else {
                            MsgUtil.showMsgLong(getString(R.string.text_load_failed))
                        }
                        return@runOnUiThread
                    }
                    page = 1
                    allLoadedVideos.clear()
                    allLoadedVideos.addAll(list)
                    bottom = result == 1
                    applyYearFilter(scrollToTop = true)
                    if (selectedYear > YearFilter.ALL_YEARS && sortOrder == UserInfoApi.ORDER_PUBDATE) {
                        ensureYearLoaded()
                    } else {
                        setRefreshing(false)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    // 旧请求的异常不要弹给用户
                    if (generation != loadGeneration) return@runOnUiThread
                    loadFail(e)
                    // 基类 loadFail 会 page--（它假设失败的是 goOnLoad 刚自增过的翻页请求）。
                    // 这里是「重拉第一页」，列表里留着的仍是第 1 页的内容，所以页码必须回到 1：
                    // 不然 page 变 0，之后触底时 goOnLoad 自增到 1，会把第 1 页整页**再追加一遍**。
                    page = 1
                    // 只有「数据没上屏」时才能换成失败空态：下拉刷新 / 换排序失败时数据还留着，
                    // 无条件 showEmptyView 会把 recyclerView 设成 GONE，一次网络抖动就让整页投稿消失。
                    if (allLoadedVideos.isEmpty()) showEmptyView(getString(R.string.text_space_video_empty_failed))
                }
            }
        }
    }

    private fun continueLoading(requestPage: Int) {
        // 参数名不能叫 page：会遮蔽基类的 page 字段，而这里要改的是字段（失败回退页码）
        val generation = loadGeneration
        val requestKeyword = keyword
        val requestOrder = sortOrder
        CenterThreadPool.run {
            val list = ArrayList<VideoCard>()
            try {
                val result = UserInfoApi.getUserVideos(mid, requestPage, requestKeyword, requestOrder, list)
                runOnUiThread {
                    if (generation != loadGeneration) return@runOnUiThread
                    if (result == -1) {
                        // 翻页失败：与基类 loadFail 同口径回退页码，滑一下重试同一页，不会跳过这一页
                        page--
                    } else if (list.isEmpty()) {
                        // 这一页空 = 到底了。不置 bottom 的话滚到底会反复请求同一个空页
                        bottom = true
                    } else {
                        allLoadedVideos.addAll(list)
                        if (result == 1) bottom = true
                        applyYearFilter(scrollToTop = false)
                    }
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == loadGeneration) loadFail(e)
                }
            }
        }
    }

    /**
     * 选定具体年份且按最新发布排序时，自动续翻直到最后一条年份严格小于目标年、到底或达 20 页/800 条上限。
     * 复用 SwipeRefreshLayout 的顶部刷新指示器，不遮挡列表交互。
     */
    private fun ensureYearLoaded() {
        val targetYear = selectedYear
        if (targetYear <= YearFilter.ALL_YEARS || sortOrder != UserInfoApi.ORDER_PUBDATE || bottom) return
        if (isAutoPagingYear) return
        if (page >= MAX_AUTO_YEAR_PAGE || allLoadedVideos.size >= MAX_AUTO_YEAR_ITEMS) return
        val lastCreated = allLoadedVideos.lastOrNull()?.created ?: 0L
        if (allLoadedVideos.isNotEmpty() && YearFilter.beyondYear(lastCreated, targetYear)) return

        isAutoPagingYear = true
        setRefreshing(true)
        MsgUtil.showMsg(getString(R.string.text_year_loading_more, targetYear))
        loadNextPageForYear(loadGeneration, targetYear, keyword, sortOrder)
    }

    private fun loadNextPageForYear(
        generation: Int,
        targetYear: Int,
        requestKeyword: String,
        requestOrder: String
    ) {
        val nextPage = page + 1
        CenterThreadPool.run {
            val list = ArrayList<VideoCard>()
            try {
                val result = UserInfoApi.getUserVideos(mid, nextPage, requestKeyword, requestOrder, list)
                runOnUiThread {
                    if (generation != loadGeneration || selectedYear != targetYear) {
                        isAutoPagingYear = false
                        return@runOnUiThread
                    }
                    if (result == -1 || list.isEmpty()) {
                        if (result != -1) bottom = true
                        isAutoPagingYear = false
                        setRefreshing(false)
                        applyYearFilter(scrollToTop = false)
                        return@runOnUiThread
                    }
                    page = nextPage
                    allLoadedVideos.addAll(list)
                    if (result == 1) bottom = true
                    applyYearFilter(scrollToTop = false)

                    val lastCreated = allLoadedVideos.lastOrNull()?.created ?: 0L
                    val shouldContinue = !bottom &&
                        page < MAX_AUTO_YEAR_PAGE &&
                        allLoadedVideos.size < MAX_AUTO_YEAR_ITEMS &&
                        !YearFilter.beyondYear(lastCreated, targetYear)
                    if (shouldContinue) {
                        loadNextPageForYear(generation, targetYear, requestKeyword, requestOrder)
                    } else {
                        isAutoPagingYear = false
                        setRefreshing(false)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == loadGeneration) {
                        isAutoPagingYear = false
                        setRefreshing(false)
                    }
                }
            }
        }
    }

    /** 按 [selectedYear] 从 [allLoadedVideos] 重建展示列表 [videoList]（关键词已由服务端过滤，二者自然叠加）。 */
    private fun applyYearFilter(scrollToTop: Boolean) {
        val filtered = if (selectedYear <= YearFilter.ALL_YEARS) {
            allLoadedVideos
        } else {
            allLoadedVideos.filter { YearFilter.matchesYear(it.created, selectedYear) }
        }
        videoList.clear()
        videoList.addAll(filtered)
        val current = adapter
        if (current == null) {
            adapter = UserVideoAdapter(requireContext(), mid, videoList)
            setAdapter(adapter!!)
        } else {
            current.notifyDataSetChanged()
        }
        if (scrollToTop) {
            recyclerView.scrollToPosition(0)
            expandAutoHideBars()
        }
        if (videoList.isEmpty()) showEmptyView(emptyMessage(0, keyword))
        else hideEmptyView()
    }

    /** 空态/失败态文案：搜过和没搜过不是一回事，别让用户以为 TA 一条投稿都没有。 */
    private fun emptyMessage(result: Int, requestKeyword: String): CharSequence = when {
        result == -1 -> getString(R.string.text_space_video_empty_failed)
        selectedYear > YearFilter.ALL_YEARS -> getString(R.string.text_space_video_empty_year)
        requestKeyword.isNotEmpty() -> getString(R.string.text_space_video_empty_search)
        else -> getString(R.string.text_space_video_empty)
    }
}
