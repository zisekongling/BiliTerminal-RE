package com.RobinNotBad.BiliClient.activity.search

import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.OptionalFeatures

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

        resetCards()
        setOnRefreshListener { refreshInternal() }
        setOnLoadMoreListener { page -> continueLoading(page) }
    }

    private fun continueLoading(startPage: Int) {
        val kind = if (moviesOnly) SearchPageLoader.Kind.MOVIE else SearchPageLoader.Kind.BANGUMI
        val ctx = requireContext()
        cardPageLoader().load(
            startPage, kind,
            fetch = { query, page ->
                val result = requestPage(query.keyword, page)
                val cards = ArrayList<VideoCard>()
                if (result != null) SearchApi.getBangumiFromSearchResult(result, cards, moviesOnly)
                SearchPageLoader.Batch(result?.length() ?: 0, cards)
            },
            // 番剧首屏先显示，再异步追加；即使主结果为空也要尝试补充。电影与翻页都不补。
            extras = { word, cards ->
                val seed = ArrayList(cards)
                try {
                    OptionalFeatures.appendBangumiSearchExtras(ctx, word, seed)
                } catch (e: Exception) {
                    Logu.w("SearchBangumi", "Bangumi 补充失败：" + e.message)
                }
                seed.drop(cards.size)
            },
        ) { items, end ->
            if (items.isNotEmpty()) {
                showEmptyView(false)
                val lastSize = bangumiCardList.size
                bangumiCardList.addAll(items)
                bangumiCardAdapter?.notifyItemRangeInserted(lastSize, items.size)
            }
            if (end) bottom = true
        }
    }

    /**
     * 请求一页并取出条目数组。
     *
     * 同一个接口不同 search_type 的 result 形态并不统一（本项目 SearchLiveFragment 里
     * live 就是 {"live_room":[...]}），所以不用 as 强转 —— 强转失败会抛 ClassCastException
     * 把整页打成"加载失败"；这里逐个 is 兜住，拿不到数组就当到底了。
     */
    private fun requestPage(keyword: String, page: Int): JSONArray? {
        val result = SearchApi.searchType(keyword, page, searchType)
        return when (result) {
            is JSONArray -> result
            // media_ft 理论上也是裸数组（实测），这里兜住"套一层同名 key"的降级形态
            is JSONObject -> result.optJSONArray("media_bangumi") ?: result.optJSONArray("media_ft")
            else -> null
        }
    }

    private fun resetCards() {
        bangumiCardList = ArrayList()
        bangumiCardAdapter = VideoCardAdapter(requireContext(), bangumiCardList)
        setAdapter(bangumiCardAdapter!!)
    }

    override fun isListEmpty(): Boolean = bangumiCardList.isEmpty()

    override fun refreshInternal() {
        refreshCardSearch {
            resetCards()
            continueLoading(page)
        }
    }
}
