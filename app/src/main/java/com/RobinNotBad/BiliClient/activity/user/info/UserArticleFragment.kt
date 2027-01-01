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

import androidx.annotation.NonNull
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.widget.ImageViewCompat

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.adapter.article.ArticleCardAdapter
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.ArticleCard
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.widget.RoundSearchBar
import com.RobinNotBad.BiliClient.util.ArticleSearchScanner
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.SpaceArticlePager
import com.RobinNotBad.BiliClient.util.TerminalDialog

/**
 * 用户主页「TA 的专栏」：空间内搜索 + 发布时间排序。
 *
 * <p>空间专栏接口没有服务端关键词参数（传了也被忽略），搜索按选定的时间顺序逐页拉取该 UP
 * 的专栏、按标题本地过滤，凑满一批再上屏；跨页逻辑在 [ArticleSearchScanner]。
 * 每次换关键词或排序都自增代数，迟到的旧响应直接丢弃。
 */
class UserArticleFragment : RefreshListFragment() {

    private var mid: Long = 0
    private var articleList: ArrayList<ArticleCard> = ArrayList()
    private var adapter: ArticleCardAdapter? = null

    private var keywordInput: EditText? = null
    private var sortButton: AppCompatImageButton? = null
    private var oldestFirst = false
    // 与当前上屏的数据、nextScanPage 配套；刷新成功才替换，刷新失败仍从原位置续扫。
    private var displayedPager: SpaceArticlePager? = null

    /** 当前关键词（已 trim）：空串 = 不过滤，直接展示全部专栏 */
    private var keyword = ""

    /** 下一批要从第几页开始扫（当前顺序的逻辑页码，与基类给翻页回调的计数无关，因为一批可能跨多页）。 */
    private var nextScanPage = 1

    /**
     * 每次重拉第一页自增，迟到的旧响应直接丢弃。
     *
     * <p>下拉刷新会换掉 [articleList] 和 adapter，在途的翻页响应再 addAll + notifyItemRangeInserted
     * 就会把旧页混进新列表（插入位置也可能和 adapter 对不上）。主线程写、加载线程读，故 @Volatile。
     */
    @Volatile
    private var loadGeneration = 0

    companion object {
        private const val STATE_OLDEST_FIRST = "space_article_oldest_first"

        fun newInstance(mid: Long): UserArticleFragment {
            val fragment = UserArticleFragment()
            val args = Bundle()
            args.putLong("mid", mid)
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        oldestFirst = savedInstanceState?.getBoolean(STATE_OLDEST_FIRST) ?: false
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
        return inflater.inflate(R.layout.fragment_user_article, container, false)
    }

    override fun onViewCreated(@NonNull view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        articleList = ArrayList()
        val bar = view.findViewById<View>(R.id.articleSearchAppBar)
        initSearchBar(view, bar)
        setupAutoHideBars(bar)
        setOnLoadMoreListener { continueLoading() }
        // 注册下拉刷新：基类默认禁用且此前未注册，失败后只能退出重进；失败空态靠它重试
        setOnRefreshListener { loadFirstPage() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_OLDEST_FIRST, oldestFirst)
    }

    override fun onDestroyView() {
        ++loadGeneration
        displayedPager = null
        sortButton = null
        keywordInput = null
        adapter = null
        super.onDestroyView()
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        // 等视图还原关键词再发首个请求，重建时不会先加载一轮错误的筛选条件。
        keyword = keywordInput?.text?.toString()?.trim().orEmpty()
        loadFirstPage(resetList = true)
    }

    // ==================== 搜索栏 ====================

    private fun initSearchBar(view: View, bar: View) {
        sortButton = view.findViewById(R.id.sortButton)
        sortButton?.setOnClickListener { showSortDialog() }
        updateSortButton()
        keywordInput = view.findViewById<EditText>(R.id.keywordInput).also { input ->
            (activity as? BaseActivity)?.let { host ->
                RoundSearchBar.installSpaceSearch(host, view.findViewById(R.id.articleSearchbar), bar, input)
            }
        }
        keywordInput?.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                submitSearch()
                true
            } else false
        }
        view.findViewById<View>(R.id.searchButton)?.setOnClickListener { submitSearch() }
    }

    private fun updateSortButton() {
        val button = sortButton ?: return
        val label = if (oldestFirst) R.string.text_space_article_sort_oldest else R.string.text_space_video_sort_pubdate
        button.contentDescription = getString(R.string.text_space_video_sort_button, getString(label))
        ImageViewCompat.setImageTintList(button, if (oldestFirst) ColorStateList.valueOf(ColorScheme.PRIMARY) else null)
    }

    private fun showSortDialog() {
        val host = context ?: return
        hideKeyboard()
        TerminalDialog.singleChoice(
            context = host,
            title = getString(R.string.text_space_article_sort_title),
            items = listOf(getString(R.string.text_space_video_sort_pubdate), getString(R.string.text_space_article_sort_oldest)),
            checked = if (oldestFirst) 1 else 0
        ) { sheet, which ->
            sheet.dialog.dismiss()
            val oldest = which == 1
            if (oldest != oldestFirst) {
                oldestFirst = oldest
                updateSortButton()
                loadFirstPage(resetList = true)
            }
        }.show()
    }

    /** 取输入框当前内容当关键词；同一个词再点一次不重复请求（列表还在那儿） */
    private fun submitSearch() {
        val newKeyword = keywordInput?.text?.toString()?.trim().orEmpty()
        hideKeyboard()
        if (newKeyword == keyword) return
        keyword = newKeyword
        loadFirstPage(resetList = true)
    }

    private fun hideKeyboard() {
        val input = keywordInput ?: return
        input.clearFocus()
        val host = context ?: return
        val imm = host.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(input.windowToken, 0)
    }

    /** 空列表时该显示的文案：搜索无结果与 TA 本来就没发过专栏分开。 */
    private fun emptyMessage(): String =
        getString(if (keyword.isNotEmpty()) R.string.text_space_article_empty_search else R.string.text_space_article_empty)

    // ==================== 加载 ====================

    /** 同条件刷新失败保留原列表与游标；换排序或关键词必须清掉它们，不能出现新旧条件混排。 */
    private fun loadFirstPage(resetList: Boolean = false) {
        val generation = ++loadGeneration
        val query = keyword
        val pager = SpaceArticlePager(oldestFirst) { servicePage -> UserInfoApi.getUserArticlePage(mid, servicePage) }
        if (resetList) {
            expandAutoHideBars()
            displayedPager = null
            articleList.clear()
            adapter?.notifyDataSetChanged()
            hideEmptyView()
            nextScanPage = 1
            page = 1
            bottom = true
        }
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                val batch = ArticleSearchScanner.collect(
                    keyword = query,
                    startPage = 1,
                    isCancelled = { generation != loadGeneration }
                ) { ordinal -> pager.page(ordinal) { generation != loadGeneration } }
                runOnUiThread {
                    // 期间又下拉刷新 / 换关键词 / 页面重建过：这批是过期数据，丢掉（新请求会自己收尾）
                    if (generation != loadGeneration) return@runOnUiThread
                    if (batch.failed) {
                        firstLoadFailed()
                        return@runOnUiThread
                    }
                    setRefreshing(false)
                    displayedPager = pager
                    page = 1
                    bottom = batch.exhausted
                    nextScanPage = batch.nextPage
                    articleList = ArrayList(batch.articles)
                    val newAdapter = ArticleCardAdapter(requireContext(), articleList)
                    adapter = newAdapter
                    setAdapter(newAdapter)
                    recyclerView.scrollToPosition(0)
                    // 上一轮显示过失败/空态的话要收起来，否则刷新成功后列表还是被空态盖着
                    if (bottom && articleList.isEmpty()) {
                        showEmptyView(emptyMessage())
                    } else {
                        hideEmptyView()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    // 旧请求的异常不要弹给用户
                    if (generation != loadGeneration) return@runOnUiThread
                    firstLoadFailed(e)
                }
            }
        }
    }

    private fun firstLoadFailed(error: Exception? = null) {
        // 基类 loadFail 假设本次请求已 page++，首屏与下拉刷新均没有。
        val previousPage = page
        if (error != null) loadFail(error) else loadFail()
        page = previousPage
        if (articleList.isEmpty()) showEmptyView(getString(R.string.text_space_video_empty_failed))
    }

    /** 触底续扫：从上次停下的逻辑页码继续，凑满一批或到底为止。基类给的页码不用，因为一批可能跨多页。 */
    private fun continueLoading() {
        val pager = displayedPager ?: return
        val generation = loadGeneration
        val query = keyword
        val startPage = nextScanPage
        CenterThreadPool.run {
            try {
                val batch = ArticleSearchScanner.collect(
                    keyword = query,
                    startPage = startPage,
                    isCancelled = { generation != loadGeneration }
                ) { ordinal -> pager.page(ordinal) { generation != loadGeneration } }
                runOnUiThread {
                    // 期间下拉刷新 / 换关键词过：这一批属于上一轮，丢掉（新请求会自己收尾）
                    if (generation != loadGeneration) return@runOnUiThread
                    nextScanPage = batch.nextPage
                    // 失败前已经扫到的命中照常上屏，失败的页码留作下次重试
                    if (batch.articles.isNotEmpty()) {
                        // 数据先累加（adapter 持有的就是 articleList 这个实例）
                        articleList.addAll(batch.articles)
                        // 首屏加载失败时 adapter 从未被赋值；view 已销毁时也不该再碰 UI。
                        // 26.10.16 线上 NPE(#43–#49) 即此处 adapter!! 在 adapter 为 null 时抛出的无 message NPE。
                        if (isAdded && view != null) {
                            // ArticleCardAdapter 无头部，插入起点就是 sizeBefore
                            adapter?.notifyItemRangeInserted(
                                articleList.size - batch.articles.size,
                                batch.articles.size
                            )
                        }
                    }
                    if (batch.failed) {
                        loadFail()
                    } else {
                        bottom = batch.exhausted
                        if (bottom && articleList.isEmpty()) {
                            showEmptyView(emptyMessage())
                        } else if (isAdded && view != null) {
                            hideEmptyView()
                        }
                    }
                }
            } catch (e: Exception) {
                // 旧请求的异常不要弹给用户；游标没动，下一页还会从同一页重试
                if (generation == loadGeneration) {
                    runOnUiThread {
                        if (generation == loadGeneration) loadFail(e)
                    }
                }
            } finally {
                // 成功、失败、以及上面 UI 回调里的提前放弃都不能卡住刷新态。
                // 期间下拉刷新过的话不能关：新一轮的刷新指示器还转着，关早了会让翻页在刷新途中插进来
                runOnUiThread { if (generation == loadGeneration) setRefreshing(false) }
            }
        }
    }
}
