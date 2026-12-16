package com.RobinNotBad.BiliClient.activity.user.info

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.adapter.article.ArticleCardAdapter
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.ArticleCard
import com.RobinNotBad.BiliClient.util.ArticleSearchScanner
import com.RobinNotBad.BiliClient.util.CenterThreadPool

/**
 * 用户主页「TA 的专栏」：空间内搜索 + 列表。
 *
 * <p>空间专栏接口没有服务端关键词参数（传了也被忽略），搜索只能从第一页起逐页拉取该 UP
 * 的专栏、按标题本地过滤，凑满一批再上屏；跨页逻辑在 [ArticleSearchScanner]。
 * 每次换关键词都自增代数，迟到的旧响应直接丢弃。
 */
class UserArticleFragment : RefreshListFragment() {

    private var mid: Long = 0
    private var articleList: ArrayList<ArticleCard> = ArrayList()
    private var adapter: ArticleCardAdapter? = null

    private var keywordInput: EditText? = null

    /** 当前关键词（已 trim）：空串 = 不过滤，直接展示全部专栏 */
    private var keyword = ""

    /** 下一批要从第几页开始扫（服务端页码，与基类给翻页回调的计数无关，因为一批可能跨多页）。 */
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
        initSearchBar(view)
        setOnLoadMoreListener { continueLoading() }
        // 注册下拉刷新：基类默认禁用且此前未注册，失败后只能退出重进；失败空态靠它重试
        setOnRefreshListener { loadFirstPage() }
        loadFirstPage()
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        // 主题 / 密度变化会重建页面：EditText 的文字由视图状态自动恢复，`keyword` 字段不会。
        // 不同步会出现「输入框里是关键词、列表却是全部专栏」。首屏请求已经发出，这里发现
        // 条件不一致就按恢复后的关键词重拉一次，loadFirstPage 自增代数会丢掉旧结果。
        val restoredKeyword = keywordInput?.text?.toString()?.trim().orEmpty()
        if (restoredKeyword != keyword) {
            keyword = restoredKeyword
            loadFirstPage()
        }
    }

    // ==================== 搜索栏 ====================

    private fun initSearchBar(view: View) {
        keywordInput = view.findViewById(R.id.keywordInput)
        keywordInput?.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                submitSearch()
                true
            } else false
        }
        view.findViewById<View>(R.id.searchButton)?.setOnClickListener { submitSearch() }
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

    /** 空列表时该显示的文案：搜索无结果与 TA 本来就没发过专栏分开。 */
    private fun emptyMessage(): String =
        getString(if (keyword.isNotEmpty()) R.string.text_space_article_empty_search else R.string.text_space_article_empty)

    /** 按服务端页码拉一页，把 UserInfoApi 的三态返回值包成扫描器认识的 [ArticleSearchScanner.Page]。 */
    private fun fetchPage(servicePage: Int): ArticleSearchScanner.Page {
        val list = ArrayList<ArticleCard>()
        val result = UserInfoApi.getUserArticles(mid, servicePage, list)
        return ArticleSearchScanner.Page(
            articles = list,
            exhausted = result == 1,
            failed = result == -1
        )
    }

    // ==================== 加载 ====================

    /** 重拉第一批：首屏、下拉刷新与换关键词都走这里。 */
    private fun loadFirstPage() {
        val generation = ++loadGeneration
        val query = keyword
        // 这一轮的数据只进这个 list，成功后才换上去：下拉刷新失败时上一批文章还留在屏幕上
        val list = ArrayList<ArticleCard>()
        page = 1
        nextScanPage = 1
        bottom = false
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                val batch = ArticleSearchScanner.collect(
                    keyword = query,
                    startPage = 1,
                    isCancelled = { generation != loadGeneration }
                ) { servicePage -> fetchPage(servicePage) }
                runOnUiThread {
                    // 期间又下拉刷新 / 换关键词 / 页面重建过：这批是过期数据，丢掉（新请求会自己收尾）
                    if (generation != loadGeneration) return@runOnUiThread
                    setRefreshing(false)
                    if (batch.failed) {
                        // 业务失败（接口没给 data）或中途出错：与网络异常同口径，**不能**清空并重设列表——
                        // 下拉刷新失败时上一批数据还在屏幕上，清掉等于「一次抖动整页消失」。
                        loadFail()
                        page = 1
                        nextScanPage = 1
                        if (articleList.isEmpty()) {
                            showEmptyView(getString(R.string.text_space_video_empty_failed))
                        }
                        return@runOnUiThread
                    }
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
                    setRefreshing(false)
                    loadFail(e)
                    // 基类 loadFail 会 page--（它假设失败的是 goOnLoad 刚自增过的翻页请求）。
                    // 这里是「重拉第一批」，列表里留着的仍是旧内容，所以游标必须回到第 1 页：
                    // 不然下次翻页会从错位的页码开始。
                    page = 1
                    nextScanPage = 1
                    // 只有「数据没上屏」时才能换成失败空态：下拉刷新/换词失败时旧数据还留着，
                    // 无条件 showEmptyView 会把 recyclerView 设成 GONE，一次网络抖动就让整页文章消失。
                    if (articleList.isEmpty()) showEmptyView(getString(R.string.text_space_video_empty_failed))
                }
            }
        }
    }

    /** 触底续扫：从上次停下的服务端页码继续，凑满一批或到底为止。基类给的页码不用，因为一批可能跨多页。 */
    private fun continueLoading() {
        val generation = loadGeneration
        val query = keyword
        val startPage = nextScanPage
        CenterThreadPool.run {
            try {
                val batch = ArticleSearchScanner.collect(
                    keyword = query,
                    startPage = startPage,
                    isCancelled = { generation != loadGeneration }
                ) { servicePage -> fetchPage(servicePage) }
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
                if (generation == loadGeneration) setRefreshing(false)
            }
        }
    }
}
