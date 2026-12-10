package com.RobinNotBad.BiliClient.activity.search

import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SearchPaging

import org.json.JSONArray
import org.json.JSONObject

// 搜索结果-番剧页（电影页复用同一份实现，只换 search_type，见 #350 搜索页签）
class SearchBangumiFragment : SearchFragment() {
    private var bangumiCardList = ArrayList<VideoCard>()
    private var bangumiCardAdapter: VideoCardAdapter? = null

    /** 本页走哪个 `search_type`：番剧页 media_bangumi，电影页 media_ft（影视接口）。 */
    private var searchType: String = TYPE_BANGUMI

    /**
     * 只要电影：电影页的搜索走影视接口，一页结果里混着番剧 / 电视剧 / 纪录片 / 综艺，
     * 必须逐条过滤才是「电影页的搜索」（判据见 [SearchApi.isMovieEntry]）。
     */
    private var moviesOnly: Boolean = false

    companion object {
        /** 番剧页的搜索接口：`data.result` 就是番剧条目数组。 */
        const val TYPE_BANGUMI = "media_bangumi"

        /** 电影页的搜索接口：影视搜索，结果含电影与其他影视类型，需要客户端过滤。 */
        const val TYPE_MOVIE = "media_ft"

        private const val ARG_SEARCH_TYPE = "search_type"

        /**
         * [searchType] 缺省是番剧：搜索页（[SearchActivity]）也直接用它当「番剧」页签。
         *
         * 用 `arguments` 而不是构造参数传：Fragment 被系统回收重建后还要能拿回同一个类型，
         * 否则电影页的下拉刷新会突然变成番剧结果。
         */
        fun newInstance(searchType: String = TYPE_BANGUMI): SearchBangumiFragment {
            val fragment = SearchBangumiFragment()
            if (searchType != TYPE_BANGUMI) {
                fragment.arguments = Bundle().apply { putString(ARG_SEARCH_TYPE, searchType) }
            }
            return fragment
        }
    }

    /**
     * 从外部（番剧 / 电影页的「搜索」页签）发起一次搜索。
     *
     * [refreshInternal] 是 `protected`，页面侧拿不到，所以在这里开一个口子。
     *
     * 不能只写 `keyword` 再刷：基类的 [update] 除了设关键词，还要把 [bottom] 复位、作废在途请求
     * （`invalidateInFlightRequests`）并解锁排序按钮。少了 `bottom` 这一步，上一次「搜不到」留下的
     * `bottom = true` 会一直挂到下次重进页面——再搜到有结果时首屏正常、滑到底却不翻页
     * （26.12.02 审查 #46 发现）。[update] 里先归 `page` 再清 `bottom` 的顺序也不能反，见其注释。
     */
    fun searchFor(newKeyword: String) {
        if (newKeyword.isBlank()) return
        update(newKeyword)
        refreshInternal()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        searchType = arguments?.getString(ARG_SEARCH_TYPE) ?: TYPE_BANGUMI
        moviesOnly = searchType == TYPE_MOVIE
    }

    override fun onViewCreated(@NonNull view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        bangumiCardList = ArrayList()
        bangumiCardAdapter = VideoCardAdapter(requireContext(), bangumiCardList)
        setAdapter(bangumiCardAdapter!!)

        setOnRefreshListener { refreshInternal() }
        setOnLoadMoreListener { page -> continueLoading(page) }
    }

    /**
     * 取一页番剧 / 电影搜索结果。
     *
     * 真正的取页循环在 [loadPages]：电影页过滤后整页为空时要自动往后翻，放在这里会绕成一团。
     */
    private fun continueLoading(page: Int) {
        CenterThreadPool.run { loadPages(page) }
    }

    /**
     * 从 [startPage] 起往后取，直到取到有卡片的页、或确定真的没有更多。
     *
     * <p>26.11.05 提速：B 站结果先渲染，Bangumi 独有条目（可选私有功能）**后台补**、回来再追加。
     * 以前两者串在同一个后台任务里，`appendBangumiSearchExtras` 里的搜索 + 最多 8 条详情补全
     * 会把整个页面的首屏拖到 8~10s（手机实测），而它对用户只是「末尾多几张 B 站没有的番剧」。
     *
     * <p>26.12.05 电影页过滤：影视接口一页 20 条里可能只有一两条电影，整页被过滤空是常态。
     * 这时**不能**置 `bottom`——基类会立刻弹「已经到底啦」，后面页里的电影就永远看不到了。
     * 判定集中在前面的纯函数 [SearchPaging] 里，行为有单测钉住。
     */
    private fun loadPages(startPage: Int) {
        val generation = loadGeneration
        var pageToLoad = startPage
        var autoContinued = 0
        try {
            while (true) {
                // 新一轮搜索（下拉 / 换词）已经把这一轮请求作废：别再往列表里追加旧结果
                if (generation != loadGeneration) break

                val resultArray = requestPage(pageToLoad)
                val rawCount = resultArray?.length() ?: 0
                val list = ArrayList<VideoCard>()
                if (resultArray != null) SearchApi.getBangumiFromSearchResult(resultArray, list, moviesOnly)
                // 第一步：先把 B 站自己的结果贴出来，并立即停掉下拉/刷新圈——BGM 补充只影响
                // 列表末尾多几张卡片，不该让用户一直看着转圈。
                if (list.isNotEmpty()) appendToAdapter(list)
                CenterThreadPool.runOnUiThread { if (isAdded) setRefreshing(false) }

                // 第二步：后台补 Bangumi 独有条目（B 站没有的番剧）；翻页不追加，避免越滚越多。
                // 注意：B 站搜不到时 data 里连 result 字段都没有（numResults=0），
                // 所以这一步必须在 resultArray 判空之外——否则「B 站没有、Bangumi 有」的番剧
                // 会整页空白。具体实现在可选私有功能里；不在场时什么也不加。
                // 电影页不补：那是番剧条目，塞进「只要电影」的列表里就是本轮刚修掉的 bug。
                var extrasCount = 0
                val ctx = context
                if (pageToLoad == 1 && !moviesOnly && ctx != null) {
                    // 私有实现用传入的已有卡片做去重与封面借用，所以先把 B 站结果拷一份进去
                    val seed = ArrayList<VideoCard>(list)
                    try {
                        OptionalFeatures.appendBangumiSearchExtras(ctx, keyword.orEmpty(), seed)
                    } catch (e: Exception) {
                        Logu.w("SearchBangumi", "Bangumi 补充失败：" + e.message)
                    }
                    if (seed.size > list.size) {
                        val extras = ArrayList(seed.subList(list.size, seed.size))
                        extrasCount = extras.size
                        appendToAdapter(extras)
                    }
                }

                // 电影页：这一页原始有条目、过滤后一个电影都没有 → 继续往后翻（不能置 bottom）
                if (SearchPaging.shouldAutoContinue(moviesOnly, list.size, rawCount, autoContinued)) {
                    autoContinued++
                    pageToLoad++
                    continue
                }

                // 记住真正取到第几页：下一次滑到底要从下一页继续取，不能回头重取
                page = pageToLoad
                val hitLimit = SearchPaging.hitAutoContinueLimit(moviesOnly, list.size, rawCount, autoContinued)
                if (SearchPaging.shouldMarkEnd(list.size, extrasCount, hitLimit)) bottom = true
                break
            }
        } catch (e: Exception) {
            loadFail(e)
        }
        // 无论成功失败都必须复位下拉刷新，否则刷新圈会一直转（见 docs/archive/review/fork-fix-worklog.md P18）
        setRefreshing(false)
    }

    /**
     * 请求一页并取出条目数组。
     *
     * 同一个接口不同 search_type 的 result 形态并不统一（本项目 SearchLiveFragment 里
     * live 就是 {"live_room":[...]}），所以不用 as 强转 —— 强转失败会抛 ClassCastException
     * 把整页打成"加载失败"；这里逐个 is 兜住，拿不到数组就当到底了。
     */
    private fun requestPage(page: Int): JSONArray? {
        val result = SearchApi.searchType(keyword, page, searchType)
        return when (result) {
            is JSONArray -> result
            // media_ft 理论上也是裸数组（实测），这里兜住"套一层同名 key"的降级形态
            is JSONObject -> result.optJSONArray("media_bangumi") ?: result.optJSONArray("media_ft")
            else -> null
        }
    }

    /** 把一批卡片追加进列表（主线程）；分两次调用，保证 B 站结果先上屏。 */
    private fun appendToAdapter(items: List<VideoCard>) {
        CenterThreadPool.runOnUiThread {
            if (!isAdded || view == null) return@runOnUiThread
            // 电影页常常第 2 页起才有电影（前面整页被过滤）：只要有卡片上屏就撤掉空态，
            // 不能只在 page==1 时撤
            showEmptyView(false)
            val lastSize = bangumiCardList.size
            bangumiCardList.addAll(items)
            bangumiCardAdapter?.notifyItemRangeInserted(lastSize, items.size)
        }
    }

    override fun isListEmpty(): Boolean = bangumiCardList.isEmpty()

    override fun refreshInternal() {
        CenterThreadPool.runOnUiThread {
            if (!isAdded || view == null) return@runOnUiThread
            page = 1
            // 刷新必须复位 bottom，否则到底过一次后再下拉也翻不动
            bottom = false
            if (this.bangumiCardAdapter == null)
                this.bangumiCardAdapter = VideoCardAdapter(this.requireContext(), this.bangumiCardList)
            val size_old = this.bangumiCardList.size
            this.bangumiCardList.clear()
            if (size_old != 0) this.bangumiCardAdapter!!.notifyItemRangeRemoved(0, size_old)
            CenterThreadPool.run { continueLoading(page) }
        }
    }
}
