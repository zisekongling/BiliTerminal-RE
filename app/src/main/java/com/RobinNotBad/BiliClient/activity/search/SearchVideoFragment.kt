package com.RobinNotBad.BiliClient.activity.search

import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RecommendPagePolicy
import com.RobinNotBad.BiliClient.util.recommend.BlockedKeywordStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendFilter

import org.json.JSONArray

class SearchVideoFragment : SearchFragment() {
    private var videoCardList = ArrayList<VideoCard>()
    private var videoCardAdapter: VideoCardAdapter? = null

    /**
     * 已经进过列表的 bvid。搜索接口翻页时会把上一页的条目再吐一遍，
     * 风控回退到旧接口时更容易整页重复，所以落库前一律按 bvid 去重
     * （26.11.11 反馈 #148）。去重实现复用推荐页那份，不在这里另抄一份。
     */
    private val loadedBvids = mutableSetOf<String>()

    companion object {
        fun newInstance(): SearchVideoFragment {
            return SearchVideoFragment()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun sortOptions(): List<SearchSortOption> = SearchSortOptions.VIDEO

    override fun onSortChanged(order: String) {
        refreshInternal()
    }

    override fun isListEmpty(): Boolean = videoCardList.isEmpty()

    override fun onViewCreated(@NonNull view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        resetCards()
        setOnRefreshListener { refreshInternal() }
        setOnLoadMoreListener { page -> continueLoading(page) }
    }

    private fun continueLoading(startPage: Int) {
        cardPageLoader().load(startPage, SearchPageLoader.Kind.VIDEO, ::fetchPage) { visible, end ->
            markSortBlocked(false)
            // 同一页可能被服务端重复返回；只在主线程登记真正上屏的 bvid（反馈 #148）。
            val fresh = RecommendPagePolicy.filterNewCards(visible, loadedBvids)
            if (end || fresh.isEmpty()) {
                bottom = true
            } else {
                val lastSize = videoCardList.size
                videoCardList.addAll(fresh)
                videoCardAdapter!!.notifyItemRangeInserted(lastSize, fresh.size)
            }
        }
    }

    private fun fetchPage(query: SearchPageLoader.Query, page: Int): SearchPageLoader.Batch<VideoCard> {
        val list = ArrayList<VideoCard>()
        if (query.order == SearchSortOptions.TOTALRANK) {
            // 综合排序走聚合搜索：它会把番剧结果混进第一页，且这条接口不支持 order。
            val result = SearchApi.search(query.keyword, page)
            if (result != null) SearchApi.getVideosFromSearchResult(result, list, page == 1)
        } else {
            val result = SearchApi.searchType(query.keyword, page, "video", query.order) as JSONArray?
            SearchApi.getVideosFromTypeResult(result, list)
        }
        // 本地过滤先于去重。原始条数用于区分「全被屏蔽」和「服务端已无结果」。
        val visible = RecommendFilter.withoutKeywords(
            OptionalFeatures.filterBlockedAuthors(list),
            BlockedKeywordStore.list()
        )
        return SearchPageLoader.Batch(list.size, visible)
    }

    override fun refreshInternal() {
        refreshCardSearch {
            resetCards()
            continueLoading(page)
        }
    }

    private fun resetCards() {
        loadedBvids.clear()
        videoCardList = ArrayList()
        videoCardAdapter = VideoCardAdapter(requireContext(), videoCardList, allowVideoBatch = true).also { attachBlockAuthor(it) }
        setAdapter(videoCardAdapter!!)
    }

    /**
     * 挂上可选的「按作者过滤」动作（反馈 #472）。
     *
     * 长按回落菜单里的这一项只在 [VideoCardAdapter.onBlockAuthor] 非空时才出现
     * （见 VideoCardAdapter 长按分支），所以两条建 adapter 的路径——[onViewCreated] 与
     * [refreshInternal]——都必须走这里；漏一条就等于那条路径上永远没有这个入口。
     */
    private fun attachBlockAuthor(adapter: VideoCardAdapter) {
        // 可选私有功能不在场时不注册回调，长按菜单里也就不会出现这一项
        if (OptionalFeatures.hasBlockAuthor()) {
            adapter.onBlockAuthor = { card -> removeBlockedAuthorCards(card.upMid) }
        }
    }

    /**
     * 过滤之后把该作者已经上屏的卡片立刻剔掉，不用等下拉刷新。
     *
     * 这里只做页面侧的收尾（与 RecommendActivity.blockAuthor 的做法一致）。从后往前删，保证每次
     * [VideoCardAdapter.notifyCardRemoved] 拿到的下标在删除当下仍然有效；适配器内部会再换算
     * 顶部卡片造成的位移（直接传卡片下标会整体错一位，见反馈 #349）。
     *
     * [upMid] 为 0（接口没给作者 mid）直接返回：把它当命中会误删所有「无作者 mid」的卡片。
     */
    private fun removeBlockedAuthorCards(upMid: Long) {
        if (upMid == 0L) return
        val adapter = videoCardAdapter ?: return
        for (i in videoCardList.size - 1 downTo 0) {
            if (videoCardList[i].upMid == upMid) {
                videoCardList.removeAt(i)
                adapter.notifyCardRemoved(i)
            }
        }
    }
}
