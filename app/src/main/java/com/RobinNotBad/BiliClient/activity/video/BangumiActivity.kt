package com.RobinNotBad.BiliClient.activity.video

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.base.adaptLegacyRefreshDistance
import com.RobinNotBad.BiliClient.activity.search.SearchBangumiFragment
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.BangumiApi
import com.RobinNotBad.BiliClient.api.BangumiIndexApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.PageSegmentPreferences
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.view.ImageAutoLoadScrollListener

/**
 * 番剧分区页：**推荐 / 追番 / 索引（动态筛选）** 三个页签共用一页。
 *
 * 三个页签的数据源与分页规则都不一样，所以没有继承 `RefreshMainActivity`（那套基类只服务
 * 单个列表），而是自己管三份「页码 + 到底 + 在飞 + 代际」状态：
 *
 * | 页签 | 数据源 | 分页 |
 * | --- | --- | --- |
 * | 推荐 | [BangumiIndexApi.getIndex]，排序固定「最多追番」、无筛选 | `page` 递增，`has_next` 判到底 |
 * | 追番 | [BangumiApi.getFollowingList] | `page` 递增，返回 1 表示到底 |
 * | 索引 | [BangumiIndexApi.getIndex]，条件来自筛选弹窗 | 同推荐 |
 *
 * 三处「代际」(`generation`) 是必须的：快速切页签 / 连点筛选项时，旧请求回来会把新条件的
 * 结果覆盖掉（表现为「选了日本却显示全部」），代际不匹配的回调直接丢弃。
 *
 * 筛选刻意**不做整排 chip**：`condition` 接口下发 9 组条件（风格一组就有 45 个选项），
 * 手表宽度下横滑到底也看不全，且会吃掉列表本来就不多的竖向空间。改成一行
 * 「筛选：当前条件」+ [TerminalDialog] 分组单选，与本项目「搜索排序」同一套交互。
 *
 * **电影页复用本页**（[MovieActivity]，反馈 #291）：同一份实现，只把 [seasonType] 换成
 * [BangumiIndexApi.SEASON_TYPE_MOVIE]。按类型分叉的只有四处：页名、页签名额（电影没有「追番」，
 * 那个接口把 type=1 写死）、推荐排序（接口对电影不给「最多追番」）、筛选默认键（电影只有 4 组）。
 * 加上搜索页签用的 `search_type`（[searchType]）共五处——电影页若沿用番剧搜索接口，
 * 搜出来全是番剧（用户反馈「电影页里搜索却搜到番剧」）。
 * 做成子类而不是给 Intent 加参数，是因为菜单页与启动页都只按 `MenuActivity.btnNames` 里的 Class
 * 起页、只多传一个 `from`；用子类这两个入口一行都不用改，也不会出现「点进电影、设成启动页却进番剧」。
 */
open class BangumiActivity : InstanceActivity() {

    private companion object {
        const val TAB_RECOMMEND = 0
        const val TAB_FOLLOWING = 1
        const val TAB_INDEX = 2

        /** 反馈 #350：番剧/电影页内直接搜，不必先退出去搜索页再切页签。 */
        const val TAB_SEARCH = 3
        const val TAB_COUNT = 4

        /** 三个列表页签：只有它们有 `refreshes` / `recyclers` 那两套控件。 */
        val LIST_TABS = intArrayOf(TAB_RECOMMEND, TAB_FOLLOWING, TAB_INDEX)

        /** 搜索结果 Fragment 的 tag（`ensureSearchTab` 建、`switchTab` 复用）。 */
        const val SEARCH_FRAGMENT_TAG = "bangumiSearch"

        /** 「全部」在 condition 接口里的通用 keyword。 */
        const val FILTER_ALL = "-1"
    }

    /**
     * 内容类型：番剧 [BangumiIndexApi.SEASON_TYPE_BANGUMI] / 电影 [BangumiIndexApi.SEASON_TYPE_MOVIE]。
     *
     * 子类覆写它就换了一个分区，本页其余逻辑全部按这个值分叉（见类注释）。
     */
    protected open val seasonType: Int get() = BangumiIndexApi.SEASON_TYPE_BANGUMI

    /** 是否电影页：决定页名、页签名额、推荐排序、筛选默认键与搜索用的 `search_type`。 */
    private val isMovie: Boolean get() = seasonType == BangumiIndexApi.SEASON_TYPE_MOVIE

    /**
     * 搜索页签走哪个 `search_type`：番剧页 media_bangumi，电影页 media_ft（影视接口）。
     *
     * 电影页不能沿用番剧接口——那样搜出来的全是番剧。影视接口的结果混着电视剧 / 纪录片 / 综艺，
     * 由 [SearchBangumiFragment] 按 `season_type` 只留电影。以后再加「纪录片页」这类分区，
     * 子类覆写这个属性即可。
     */
    protected open val searchType: String
        get() = if (isMovie) SearchBangumiFragment.TYPE_MOVIE else SearchBangumiFragment.TYPE_BANGUMI

    /**
     * 本页实际参与的页签下标。
     *
     * 电影没有「追番」：[BangumiApi.getFollowingList] 把 type=1 写死，拉回来全是番剧；
     * 所有遍历页签的地方都走这份集合，漏改一处就会出现「空页签」或点进去没内容。
     * 「搜索」两边都有（反馈 #350），电影页因此是三格、番剧页是四格，宽度都由 weight 自动均分。
     */
    private val activeTabs: IntArray
        get() = if (isMovie) intArrayOf(TAB_RECOMMEND, TAB_INDEX, TAB_SEARCH)
        else intArrayOf(TAB_RECOMMEND, TAB_FOLLOWING, TAB_INDEX, TAB_SEARCH)

    private lateinit var tabs: Array<TextView>
    private lateinit var refreshes: Array<SwipeRefreshLayout>
    private lateinit var recyclers: Array<RotaryRecyclerView>
    private lateinit var emptyTip: TextView
    private lateinit var filterEntry: TextView

    // ===== 搜索页签（反馈 #350）=====
    private lateinit var searchPanel: View
    private lateinit var bangumiSearchInput: EditText
    private lateinit var bangumiSearchGo: TextView

    /** 懒建的搜索结果列表；只在本页存活期间复用，切走再切回不重新搜。 */
    private var searchFragment: SearchBangumiFragment? = null

    private var currentTab = TAB_RECOMMEND
    private val loaded = BooleanArray(TAB_COUNT)

    // ===== 推荐 =====
    private val recommendList = ArrayList<VideoCard>()
    private var recommendAdapter: VideoCardAdapter? = null
    private var recommendPage = 1
    private var recommendEnd = false
    private var recommendLoading = false
    private var recommendError = false
    private var recommendGeneration = 0

    // ===== 追番 =====
    private val followingList = ArrayList<VideoCard>()
    private var followingAdapter: VideoCardAdapter? = null
    private var followingPage = 1
    private var followingEnd = false
    private var followingLoading = false
    private var followingError = false
    private var followingNotLogin = false
    private var followingGeneration = 0

    /** 回到本页时的静默重拉是否在途（反馈 #516）；在途时不再叠一次 */
    private var followingSilentRefreshing = false

    // ===== 索引 =====
    private val indexList = ArrayList<VideoCard>()
    private var indexAdapter: VideoCardAdapter? = null
    private var indexPage = 1
    private var indexEnd = false

    /**
     * 索引请求闸门：同一时刻只放行一轮，并把「在飞期间条件变了」记成待办。
     *
     * 旧实现用一个 `indexLoading` 布尔判断「在飞就丢弃这次调用」，于是用户在请求在飞时改筛选
     * 会被整个丢掉：筛选行是新条件、列表还是旧条件（26.11.08 验收：筛选 loading 竞态）。
     */
    private val indexGate = BangumiIndexLoadGate()
    private var indexError = false
    private var indexGeneration = 0

    /** condition 接口下发的排序项 / 筛选组；为 null 表示还没拿到（或失败）。 */
    private var indexCondition: BangumiIndexApi.Condition? = null

    /** 选中排序 field，空串 = 用接口默认值。 */
    private var selectedOrder = ""

    /** 选中的筛选：field → keyword（"-1" 等于不筛）。 */
    private val selectedFilters = LinkedHashMap<String, String>()

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bangumi)
        setMenuClick()

        setPageName(getString(if (isMovie) R.string.pagename_movie else R.string.pagename_bangumi))

        tabs = arrayOf(
            findViewById(R.id.tabRecommend),
            findViewById(R.id.tabFollowing),
            findViewById(R.id.tabIndex),
            findViewById(R.id.tabSearch)
        )
        refreshes = arrayOf(
            findViewById(R.id.refreshRecommend),
            findViewById(R.id.refreshFollowing),
            findViewById(R.id.refreshIndex)
        )
        recyclers = arrayOf(
            findViewById(R.id.recyclerRecommend),
            findViewById(R.id.recyclerFollowing),
            findViewById(R.id.recyclerIndex)
        )
        emptyTip = findViewById(R.id.emptyTip)
        filterEntry = findViewById(R.id.filterEntry)

        // 搜索页签（反馈 #350）：番剧说「搜索番剧」、电影说「搜索电影」，只是 hint 不同
        searchPanel = findViewById(R.id.searchPanel)
        bangumiSearchInput = findViewById(R.id.bangumiSearchInput)
        WearShapes.search(bangumiSearchInput)
        bangumiSearchGo = findViewById(R.id.bangumiSearchGo)
        bangumiSearchInput.setHint(
            if (isMovie) R.string.text_bangumi_search_hint_movie
            else R.string.text_bangumi_search_hint_bangumi
        )
        bangumiSearchGo.setOnClickListener { submitSearch() }
        bangumiSearchInput.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                submitSearch()
                true
            } else false
        }

        // 电影页没有「追番」页签：把那一格藏掉，剩下两格按 layout_weight 自动均分整条（布局不用改）
        if (isMovie) tabs[TAB_FOLLOWING].visibility = View.GONE

        for (i in LIST_TABS) {
            // 下拉刷新转圈统一到主题主色（SwipeRefreshLayout 默认色与主题无关）
            refreshes[i].setColorSchemeColors(ColorScheme.PRIMARY)
            refreshes[i].adaptLegacyRefreshDistance()
            refreshes[i].isRefreshing = false
            recyclers[i].layoutManager = CustomLinearManager(this)
            recyclers[i].setHasFixedSize(true)
            ImageAutoLoadScrollListener.installIfEnabled(recyclers[i])
        }
        // 页签点击：三个列表 + 「搜索」都要能点，所以遍历 activeTabs（电影页没有「追番」）
        for (i in activeTabs) {
            val tab = i
            tabs[i].setOnClickListener { switchTab(tab) }
        }
        // 三个页签（推荐 / 追番 / 索引）：玻璃轨道 + 选中格子的主色胶囊（设计稿 E 方案）
        val tabBar = findViewById<ViewGroup>(R.id.tabBar)
        SegmentedBarStyle.applyTrack(tabBar)
        // 整条可以按住横向拖动切换（三格等宽，扫到哪格就选哪格）
        SegmentedBarStyle.installDrag(tabBar)
        refreshSegmentBarVisibility()

        refreshes[TAB_RECOMMEND].setOnRefreshListener { loadRecommend(true) }
        refreshes[TAB_FOLLOWING].setOnRefreshListener { loadFollowing(true) }
        refreshes[TAB_INDEX].setOnRefreshListener { loadIndex(true) }

        bindLoadMore(recyclers[TAB_RECOMMEND]) { loadRecommend(false) }
        bindLoadMore(recyclers[TAB_FOLLOWING]) { loadFollowing(false) }
        bindLoadMore(recyclers[TAB_INDEX]) { loadIndex(false) }

        filterEntry.setOnClickListener { openFilterDialog() }

        // 筛选条件先拉一次：失败不阻塞索引页（索引仍按「全部 + 默认排序」可用），
        // 只是筛选入口打开时给出「稍后重试」的提示。
        loadCondition()

        switchTab(TAB_RECOMMEND)
    }

    /**
     * 从登录页回来时，「追番」页此前停在「未登录」空态，登录成功后要能自己恢复，
     * 而不是逼用户手动下拉刷新（手表上很容易漏掉这一步）。
     */
    override fun onResume() {
        super.onResume()
        refreshSegmentBarVisibility()
        if (followingNotLogin && SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) != 0L) {
            followingNotLogin = false
            loaded[TAB_FOLLOWING] = false
            if (currentTab == TAB_FOLLOWING) loadFollowing(true)
        }
        // 从详情页 / 播放器看完一集再回来，账号上的「已看 N 集」已经变了，列表要跟上（反馈 #516）
        refreshFollowingSilently()
    }

    /**
     * 触底续拉：`dy > 0` 才触发（往回滚不该再请求），离底部 3 项内就预取。
     * 重入、到底、代际都在各自的 load 方法里判，这里不重复。
     */
    private fun bindLoadMore(recycler: RecyclerView, loadMore: () -> Unit) {
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val manager = rv.layoutManager as? LinearLayoutManager ?: return
                if (manager.itemCount == 0) return
                if (manager.findLastVisibleItemPosition() >= manager.itemCount - 3) loadMore()
            }
        })
    }

    // ===================== 页签 =====================

    private fun refreshSegmentBarVisibility() {
        val page = if (isMovie) PageSegmentPreferences.Page.MOVIE else PageSegmentPreferences.Page.BANGUMI
        findViewById<View>(R.id.tabBar).visibility =
            if (PageSegmentPreferences.isShown(page)) View.VISIBLE else View.GONE
    }

    private fun switchTab(tab: Int) {
        currentTab = tab
        // 换页时先收起上一个页签留下的空态/失败态提示，避免「切过来先看到别人的报错」
        hideEmptyState()
        for (i in activeTabs) {
            // 选中态 = 玻璃胶囊 + 主色竖条 + 亮文字，未选中 = 次级灰文字；
            // 色值/材质全部交给 SegmentedBarStyle（走 ColorScheme，切主题与亮暗模式自动跟着变）
            SegmentedBarStyle.applyItem(tabs[i], i == tab)
        }
        // 只有三个列表页签有 refreshes，搜索页签是独立的 searchPanel（反馈 #350）
        for (i in LIST_TABS) {
            refreshes[i].visibility = if (i == tab) View.VISIBLE else View.GONE
        }
        searchPanel.visibility = if (tab == TAB_SEARCH) View.VISIBLE else View.GONE
        filterEntry.visibility = if (tab == TAB_INDEX) View.VISIBLE else View.GONE

        when (tab) {
            TAB_RECOMMEND -> if (!loaded[TAB_RECOMMEND]) loadRecommend(true) else renderEmpty()
            TAB_FOLLOWING -> {
                // 详情页刚追番时，返回触发的静默请求可能仍读到旧空表，切回时允许重查。
                if (!loaded[TAB_FOLLOWING] || (followingList.isEmpty() && !followingSilentRefreshing && !followingLoading)) {
                    loadFollowing(true)
                } else renderEmpty()
            }
            TAB_INDEX -> if (!loaded[TAB_INDEX]) loadIndex(true) else renderEmpty()
            TAB_SEARCH -> {
                ensureSearchTab()
                // 键盘只在用户主动切到搜索页签时才弹，避免刚进页面就顶起软键盘
                bangumiSearchInput.requestFocus()
            }
        }
        refreshFilterEntry()
    }

    // ===================== 搜索页签（反馈 #350）=====================

    /** 搜索页签的 Fragment 懒加载：第一次切过去才建，之后复用（结果与滚动位置都保留）。 */
    private fun ensureSearchTab() {
        if (searchFragment != null) return
        val fragment = SearchBangumiFragment.newInstance(searchType)
        supportFragmentManager.beginTransaction()
            .replace(R.id.bangumiSearchContainer, fragment, SEARCH_FRAGMENT_TAG)
            .commitAllowingStateLoss()
        searchFragment = fragment
    }

    /** 把输入框里的词交给结果列表；空词不动（避免一次空搜索把已有结果清掉）。 */
    private fun submitSearch() {
        val keyword = bangumiSearchInput.text?.toString()?.trim().orEmpty()
        if (keyword.isEmpty()) return
        ensureSearchTab()
        searchFragment?.searchFor(keyword)
        // 收起软键盘，否则手表上键盘会一直盖住结果列表
        hideSoftKeyboard()
    }

    private fun hideSoftKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(bangumiSearchInput.windowToken, 0)
    }

    // ===================== 空态 / 失败态 =====================

    /** 按当前页签的数据状态决定要不要显示提示块；`retry` 非空时提示可点重试。 */
    private fun setEmptyState(text: String, retry: (() -> Unit)?) {
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            emptyTip.text = text
            emptyTip.isClickable = retry != null
            emptyTip.setOnClickListener { retry?.invoke() }
            emptyTip.visibility = View.VISIBLE
        }
    }

    private fun hideEmptyState() {
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            emptyTip.visibility = View.GONE
        }
    }

    /**
     * 重建当前页签的空态。
     *
     * 只在「已加载完且确实没数据」或「加载失败」时显示：还在加载时显示提示块会跟转圈叠在一起。
     */
    private fun renderEmpty() {
        when (currentTab) {
            TAB_RECOMMEND -> when {
                recommendError && recommendList.isEmpty() ->
                    setEmptyState(getString(R.string.text_bangumi_empty_recommend)) { retryRecommend() }
                loaded[TAB_RECOMMEND] && recommendList.isEmpty() ->
                    setEmptyState(getString(R.string.text_bangumi_empty_recommend_empty), null)
                else -> hideEmptyState()
            }
            TAB_FOLLOWING -> when {
                followingNotLogin -> setEmptyState(
                    getString(R.string.text_bangumi_empty_following_login)
                ) { openLogin() }
                followingError && followingList.isEmpty() ->
                    setEmptyState(getString(R.string.text_bangumi_empty_following_failed)) { retryFollowing() }
                loaded[TAB_FOLLOWING] && followingList.isEmpty() ->
                    setEmptyState(getString(R.string.text_bangumi_empty_following), null)
                else -> hideEmptyState()
            }
            TAB_INDEX -> when {
                indexError && indexList.isEmpty() ->
                    setEmptyState(getString(R.string.text_bangumi_empty_index_failed)) { retryIndex() }
                loaded[TAB_INDEX] && indexList.isEmpty() ->
                    setEmptyState(getString(R.string.text_bangumi_empty_index), null)
                else -> hideEmptyState()
            }
            else -> hideEmptyState()
        }
    }

    private fun openLogin() {
        startActivity(android.content.Intent(this, LoginActivity::class.java))
    }

    private fun retryRecommend() {
        hideEmptyState()
        refreshes[TAB_RECOMMEND].isRefreshing = true
        loadRecommend(true)
    }

    private fun retryFollowing() {
        hideEmptyState()
        refreshes[TAB_FOLLOWING].isRefreshing = true
        loadFollowing(true)
    }

    private fun retryIndex() {
        hideEmptyState()
        refreshes[TAB_INDEX].isRefreshing = true
        loadIndex(true)
    }

    // ===================== 推荐 =====================

    @SuppressLint("NotifyDataSetChanged")
    private fun loadRecommend(reset: Boolean) {
        if (isFinishing) return
        if (recommendLoading) {
            refreshes[TAB_RECOMMEND].isRefreshing = false
            return
        }
        if (reset) {
            recommendPage = 1
            recommendEnd = false
        } else if (recommendEnd) {
            return
        }
        recommendLoading = true
        val generation = ++recommendGeneration
        val page = recommendPage
        if (reset) refreshes[TAB_RECOMMEND].isRefreshing = true

        CenterThreadPool.run {
            var cards: List<VideoCard>? = null
            var hasNext = false
            var error: Exception? = null
            try {
                // 推荐 = 索引接口 + 固定排序、不带任何筛选条件。
                // 电影没有「最多追番」这个排序（接口对它只给 8/2/0/4），退回综合排序。
                val recommendOrder = if (isMovie) {
                    BangumiIndexApi.ORDER_DEFAULT
                } else {
                    BangumiIndexApi.ORDER_MOST_FOLLOWED
                }
                val result = BangumiIndexApi.getIndex(
                    null, recommendOrder, page, seasonType = seasonType
                )
                cards = result.cards
                hasNext = result.hasNext
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                // 代际不匹配：这条响应已经过期（下拉刷新 / 重进页签），直接丢弃
                if (isFinishing || generation != recommendGeneration) return@runOnUiThread
                recommendLoading = false
                refreshes[TAB_RECOMMEND].isRefreshing = false
                val err = error
                if (err != null) {
                    recommendError = true
                    report(err)
                    MsgUtil.showMsgLong(getString(R.string.msg_bangumi_recommend_failed))
                    loaded[TAB_RECOMMEND] = true
                    renderEmpty()
                    return@runOnUiThread
                }
                recommendError = false
                val items = cards ?: emptyList()
                if (reset) recommendList.clear()
                recommendList.addAll(items)
                recommendPage = page + 1
                recommendEnd = !hasNext || items.isEmpty()
                loaded[TAB_RECOMMEND] = true
                if (recommendAdapter == null) {
                    recommendAdapter = VideoCardAdapter(this, recommendList)
                    recyclers[TAB_RECOMMEND].adapter = recommendAdapter
                } else {
                    recommendAdapter?.notifyDataSetChanged()
                }
                renderEmpty()
            }
        }
    }

    // ===================== 追番 =====================

    @SuppressLint("NotifyDataSetChanged")
    private fun loadFollowing(reset: Boolean) {
        if (isFinishing) return
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) == 0L) {
            // 未登录：不请求接口（会拿到 code=-101 的失败），直接给可点去登录的空态
            followingNotLogin = true
            loaded[TAB_FOLLOWING] = true
            refreshes[TAB_FOLLOWING].isRefreshing = false
            if (currentTab == TAB_FOLLOWING) renderEmpty()
            return
        }
        followingNotLogin = false
        if (followingLoading) {
            refreshes[TAB_FOLLOWING].isRefreshing = false
            return
        }
        if (reset) {
            followingPage = 1
            followingEnd = false
        } else if (followingEnd) {
            return
        }
        followingLoading = true
        val generation = ++followingGeneration
        val page = followingPage
        if (reset) refreshes[TAB_FOLLOWING].isRefreshing = true

        CenterThreadPool.run {
            var cards: List<VideoCard>? = null
            var atEnd = false
            var error: Exception? = null
            try {
                val list = ArrayList<VideoCard>()
                atEnd = BangumiApi.getFollowingList(page, list) == 1
                cards = list
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                if (isFinishing || generation != followingGeneration) return@runOnUiThread
                followingLoading = false
                refreshes[TAB_FOLLOWING].isRefreshing = false
                val err = error
                if (err != null) {
                    followingError = true
                    report(err)
                    MsgUtil.showMsgLong(getString(R.string.msg_bangumi_following_failed))
                    loaded[TAB_FOLLOWING] = true
                    renderEmpty()
                    return@runOnUiThread
                }
                followingError = false
                val items = cards ?: emptyList()
                val prevSize = followingList.size
                if (reset) followingList.clear()
                followingList.addAll(items)
                followingPage = page + 1
                followingEnd = atEnd || items.isEmpty()
                loaded[TAB_FOLLOWING] = true
                if (followingAdapter == null) {
                    followingAdapter = VideoCardAdapter(this, followingList)
                    recyclers[TAB_FOLLOWING].adapter = followingAdapter
                } else if (reset) {
                    followingAdapter?.notifyDataSetChanged()
                } else if (items.isNotEmpty()) {
                    followingAdapter?.notifyCardsInserted(prevSize, items.size)
                }
                renderEmpty()
            }
        }
    }

    /**
     * 回到本页时静默重拉追番列表（反馈 #516）。
     *
     * 从详情页 / 播放器看完一集再返回，账号上的「已看 N 集」已经变了，列表要跟上；
     * 但不能打断用户：不转圈、不清空旧列表、失败就当没发生（保留旧列表）。
     * 只重拉已经加载过的那几页，下拉刷新与加载更多的既有逻辑一概不动。
     */
    @SuppressLint("NotifyDataSetChanged")
    private fun refreshFollowingSilently() {
        if (isFinishing || followingSilentRefreshing) return
        if (!loaded[TAB_FOLLOWING] || followingLoading || followingNotLogin) return
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) == 0L) return
        val pages = followingPage - 1
        if (pages <= 0) return

        followingSilentRefreshing = true
        val generation = followingGeneration
        CenterThreadPool.run {
            var cards: List<VideoCard>? = null
            var atEnd = false
            try {
                val list = ArrayList<VideoCard>()
                for (page in 1..pages) {
                    if (BangumiApi.getFollowingList(page, list) == 1) {
                        atEnd = true
                        break
                    }
                }
                cards = list
            } catch (ignored: Exception) {
                // 静默：拉不到就保留旧列表，不提示
            }
            runOnUiThread {
                followingSilentRefreshing = false
                // 期间用户下拉刷新 / 触底续拉过（代际前进，或正在加载）：那份结果更新，直接丢弃这里的结果
                if (isFinishing || generation != followingGeneration || followingLoading) return@runOnUiThread
                val items = cards ?: return@runOnUiThread
                followingList.clear()
                followingList.addAll(items)
                // 页数没变，followingPage 不动；到底状态按这次重拉的结果校正
                followingEnd = atEnd || items.isEmpty()
                followingError = false
                followingAdapter?.notifyDataSetChanged()
                if (currentTab == TAB_FOLLOWING) renderEmpty()
            }
        }
    }

    // ===================== 索引 =====================

    @SuppressLint("NotifyDataSetChanged")
    private fun loadIndex(reset: Boolean) {
        if (isFinishing) return
        if (!indexGate.start(reload = reset)) {
            if (reset) {
                // 条件变了但还有一轮在飞：作废它的结果（别把旧条件的结果画到新条件的列表上），
                // 它收尾时 gate.finish() 会告诉我们「该重拉了」（26.11.08 筛选 loading 竞态）
                indexGeneration++
            } else {
                // 触底翻页在飞：丢掉这次触底就行，不用排重拉
                refreshes[TAB_INDEX].isRefreshing = false
            }
            return
        }
        if (reset) {
            indexPage = 1
            indexEnd = false
        } else if (indexEnd) {
            indexGate.finish()
            return
        }
        // 代际：连点筛选项时只认最后一轮的结果
        val generation = ++indexGeneration
        val page = indexPage
        val filters = LinkedHashMap(selectedFilters)
        val order = selectedOrder
        if (reset) refreshes[TAB_INDEX].isRefreshing = true

        CenterThreadPool.run {
            var cards: List<VideoCard>? = null
            var hasNext = false
            var error: Exception? = null
            try {
                val result = BangumiIndexApi.getIndex(filters, order, page, seasonType = seasonType)
                cards = result.cards
                hasNext = result.hasNext
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                // 先收闸门：无论这批结果是要丢弃还是上屏，请求都已结束
                val reloadAgain = indexGate.finish()
                refreshes[TAB_INDEX].isRefreshing = false
                if (generation != indexGeneration) {
                    // 这轮是过期条件的结果：不上屏，但把在飞期间记下的「条件变了」补上
                    if (reloadAgain) loadIndex(true)
                    return@runOnUiThread
                }
                val err = error
                if (err != null) {
                    // 失败与「没有下一页」严格区分：不能把错误当成到底，否则翻页永久停在这一页
                    indexError = true
                    report(err)
                    MsgUtil.showMsgLong(getString(R.string.msg_bangumi_index_failed))
                    loaded[TAB_INDEX] = true
                    renderEmpty()
                    return@runOnUiThread
                }
                indexError = false
                val items = cards ?: emptyList()
                val prevSize = indexList.size
                if (reset) indexList.clear()
                indexList.addAll(items)
                indexPage = page + 1
                indexEnd = !hasNext || items.isEmpty()
                loaded[TAB_INDEX] = true
                if (indexAdapter == null) {
                    indexAdapter = VideoCardAdapter(this, indexList)
                    recyclers[TAB_INDEX].adapter = indexAdapter
                } else if (reset) {
                    indexAdapter?.notifyDataSetChanged()
                } else if (items.isNotEmpty()) {
                    indexAdapter?.notifyCardsInserted(prevSize, items.size)
                }
                renderEmpty()
            }
        }
    }

    // ===================== 筛选 =====================

    private fun loadCondition() {
        CenterThreadPool.run {
            var condition: BangumiIndexApi.Condition? = null
            try {
                condition = BangumiIndexApi.getCondition(seasonType)
            } catch (e: Exception) {
                report(e)
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val loadedCondition = condition ?: return@runOnUiThread
                indexCondition = loadedCondition
                // 默认排序取接口给的第一个（综合排序），筛选默认全部
                if (selectedOrder.isEmpty() && loadedCondition.orders.isNotEmpty()) {
                    selectedOrder = loadedCondition.orders[0].value
                }
                for (group in loadedCondition.filters) {
                    if (!selectedFilters.containsKey(group.field)) {
                        selectedFilters[group.field] = FILTER_ALL
                    }
                }
                refreshFilterEntry()
            }
        }
    }

    /**
     * 筛选入口的文案：`筛选：排序名 · 组名值 …`。
     *
     * 只列**非全部**的组，全部选中时退回单纯一个「筛选」，避免这一行被 9 个「全部」刷满。
     */
    private fun refreshFilterEntry() {
        val condition = indexCondition
        if (condition == null) {
            filterEntry.text = getString(R.string.text_bangumi_filter)
            return
        }
        val parts = ArrayList<String>()
        parts.add(orderName(condition))
        for (group in condition.filters) {
            val value = selectedFilters[group.field] ?: FILTER_ALL
            if (value == FILTER_ALL) continue
            val option = group.options.firstOrNull { it.value == value } ?: continue
            parts.add(option.name)
        }
        filterEntry.text = getString(R.string.text_bangumi_filter_summary, parts.joinToString(" · "))
    }

    private fun orderName(condition: BangumiIndexApi.Condition): String {
        val order = condition.orders.firstOrNull { it.value == selectedOrder }
        return order?.name ?: getString(R.string.text_bangumi_filter_order)
    }

    /**
     * 点筛选入口：先弹「排序 + 各组」的菜单，选一组再进单选。
     *
     * 走 `TerminalDialog` 而不是自绘 chip 行：手表上 9 组 × 最多 45 个选项无法在一屏里铺开，
     * 弹窗自带滚动区，且「菜单 → 单选」两级正好对应用户的两次决策（选哪组、选哪个值）。
     */
    private fun openFilterDialog() {
        val condition = indexCondition
        if (condition == null) {
            // 条件还没拿到：这里顺手重试一次，别让用户以为筛选坏了
            MsgUtil.showMsg(getString(R.string.text_bangumi_condition_failed))
            loadCondition()
            return
        }
        val entries = ArrayList<String>()
        entries.add(getString(R.string.text_bangumi_filter_order) + "：" + orderName(condition))
        for (group in condition.filters) {
            val value = selectedFilters[group.field] ?: FILTER_ALL
            val current = group.options.firstOrNull { it.value == value }?.name ?: ""
            entries.add(if (current.isEmpty()) group.name else group.name + "：" + current)
        }

        TerminalDialog.menu(
            this,
            getString(R.string.text_bangumi_filter_title),
            entries
        ) { which ->
            if (which == 0) openOrderChooser(condition) else openGroupChooser(condition, which - 1)
        }.show()
    }

    private fun openOrderChooser(condition: BangumiIndexApi.Condition) {
        if (condition.orders.isEmpty()) return
        val items = condition.orders.map { it.name }
        val checked = condition.orders.indexOfFirst { it.value == selectedOrder }
        var picked = false
        TerminalDialog.singleChoice(
            this,
            getString(R.string.text_bangumi_filter_order),
            items,
            if (checked < 0) 0 else checked
        ) { sheet, index ->
            if (picked) return@singleChoice
            picked = true
            sheet.dialog.dismiss()
            selectedOrder = condition.orders[index].value
            refreshFilterEntry()
            reloadIndex()
        }.show()
    }

    private fun openGroupChooser(condition: BangumiIndexApi.Condition, groupIndex: Int) {
        val group = condition.filters.getOrNull(groupIndex) ?: return
        if (group.options.isEmpty()) return
        val items = group.options.map { it.name }
        val current = selectedFilters[group.field] ?: FILTER_ALL
        val checked = group.options.indexOfFirst { it.value == current }
        var picked = false
        TerminalDialog.singleChoice(
            this,
            group.name,
            items,
            if (checked < 0) 0 else checked
        ) { sheet, index ->
            if (picked) return@singleChoice
            picked = true
            sheet.dialog.dismiss()
            selectedFilters[group.field] = group.options[index].value
            refreshFilterEntry()
            reloadIndex()
        }.show()
    }

    /** 条件变了：清空当前结果、回到第一页重拉（代际在 [loadIndex] 里递增，旧响应自然作废）。 */
    private fun reloadIndex() {
        indexPage = 1
        indexEnd = false
        indexError = false
        val size = indexList.size
        indexList.clear()
        if (size > 0) indexAdapter?.notifyItemRangeRemoved(0, size)
        loaded[TAB_INDEX] = false
        refreshFilterEntry()
        if (currentTab == TAB_INDEX) {
            hideEmptyState()
            refreshes[TAB_INDEX].isRefreshing = true
            loadIndex(true)
        }
    }
}
