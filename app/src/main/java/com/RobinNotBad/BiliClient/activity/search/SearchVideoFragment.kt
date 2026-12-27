package com.RobinNotBad.BiliClient.activity.search

import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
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

    /**
     * 连续「整页都被本地过滤掉」的次数（反馈 #467）。
     *
     * 只给自动跳页封顶用：一页被本地条件滤空不能判到底（下一页多半有内容），
     * 但若无条件一直往下拉，遇到服务端在某页码之后反复返回同一批被滤内容就会无限翻页。
     * 连跳 [RecommendPagePolicy.FILTER_SKIP_MAX] 页仍全空，就当这批到头。
     */
    private var skippedPages = 0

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

        videoCardList = ArrayList()
        videoCardAdapter = VideoCardAdapter(requireContext(), videoCardList, allowVideoBatch = true).also { attachBlockAuthor(it) }
        setAdapter(videoCardAdapter!!)

        setOnRefreshListener { refreshInternal() }
        setOnLoadMoreListener { page -> continueLoading(page) }
    }

    private fun continueLoading(page: Int) {
        CenterThreadPool.run {
            // 发请求时抓一份"当时是谁的结果"：网络慢的时候用户可能已经切了排序、换了关键词，
            // 甚至切了又切回来。只有这三样都没变，这批结果才准落到界面上。
            val genAtRequest = loadGeneration
            val keywordAtRequest = keyword
            val orderAtRequest = sortOrder
            fun stale() = genAtRequest != loadGeneration ||
                    keywordAtRequest != keyword || orderAtRequest != sortOrder
            try {
                val list = ArrayList<VideoCard>()
                if (orderAtRequest == SearchSortOptions.TOTALRANK) {
                    // 综合排序走聚合搜索：它会把番剧结果混进第一页，且这条接口不支持 order
                    val result = SearchApi.search(keyword, page)
                    if (result != null) SearchApi.getVideosFromSearchResult(result, list, page == 1)
                } else {
                    val result = SearchApi.searchType(keyword, page, "video", orderAtRequest) as JSONArray?
                    SearchApi.getVideosFromTypeResult(result, list)
                }
                if (stale()) return@run // 已切换排序 / 关键词，这批结果作废
                markSortBlocked(false)

                if (page == 1) showEmptyView(false)
                // 本地过滤，都在后台线程、且先于去重：后面 loadedBvids 记的是真正上屏的条目，
                // 被滤掉的 bvid 不该占着名额把下一批里的同一条再挡掉。
                //  ①可选过滤（公开构建里原样返回）；
                //  ②推荐屏蔽词（反馈 #467）：按标题匹配，作用范围含搜索结果。
                val visible = RecommendFilter.withoutKeywords(
                    OptionalFeatures.filterBlockedAuthors(list),
                    BlockedKeywordStore.list()
                )
                if (RecommendPagePolicy.shouldSkipFilteredPage(list.size, visible.size, skippedPages)) {
                    // 整页都被本地过滤掉：这不是「没有结果」，**不能判到底**——判了之后用户再往下滑
                    // 就再也拉不动了，而下一页完全可能全是正常内容。直接拉下一页，跳页次数加一。
                    skippedPages++
                    CenterThreadPool.run { continueLoading(RecommendPagePolicy.nextPage(page)) }
                } else if (visible.isEmpty()) {
                    bottom = true
                } else {
                    skippedPages = 0
                    CenterThreadPool.runOnUiThread {
                        if (!isAdded || view == null) return@runOnUiThread
                        // 检查通过到这一段真正执行之间状态可能又变了，落地前再验一次
                        if (stale()) return@runOnUiThread
                        // 按 bvid 去重：同一批结果在翻页 / 风控回退之后会再回来一遍，
                        // 直接 addAll 就是列表里出现两条一模一样的视频（26.11.11 反馈 #148）。
                        // 去重与插入都在主线程做，loadedBvids 只会被主线程改，不用加锁。
                        val fresh = RecommendPagePolicy.filterNewCards(visible, loadedBvids)
                        if (fresh.isEmpty()) {
                            // 整页都是已经有的条目：再往下翻只会一直拉重复页，就地收尾
                            // （page == 1 时 bottom 的 setter 会顺手把空态显示出来）
                            bottom = true
                            return@runOnUiThread
                        }
                        // 26.10.04 批次 3（B5）：起点写成了 lastSize + 1，第 2 页起会多算 1 格，
                        // RecyclerView 直接抛 IndexOutOfBoundsException。正确起点就是插入前的 size。
                        val lastSize = videoCardList.size
                        videoCardList.addAll(fresh)
                        videoCardAdapter!!.notifyItemRangeInserted(lastSize, fresh.size)
                    }
                }
            } catch (e: Exception) {
                // 旧请求的失败同样不该动状态（风控链路比正常链路慢，
                // 最坏情况是新排序已经刷出来了、旧请求才抛异常——26.10.24 审查发现）
                if (stale()) return@run
                if (e is SearchApi.RiskControlException) markSortBlocked(true)
                e.printStackTrace()
                loadFail(e)
            }
            setRefreshing(false)
        }
    }

    override fun refreshInternal() {
        CenterThreadPool.runOnUiThread {
            if (!isAdded || view == null) return@runOnUiThread
            // 作废所有在途请求：下拉刷新时上一页/上一轮还没回来的响应，
            // 落地后会把内容和顺序搅乱（26.11.11 反馈 #148 里"刷新后重复"的一半来源）
            invalidateInFlightRequests()
            page = 1
            // 重置到底标志与去重集合，否则刷新后翻不动、或新结果被旧 bvid 挡掉
            bottom = false
            loadedBvids.clear()
            // 换关键词 / 换排序后重新计数，别让上一轮跳过的次数吃掉这一轮的额度
            skippedPages = 0
            if (this.videoCardAdapter == null)
                this.videoCardAdapter =
                    VideoCardAdapter(this.requireContext(), this.videoCardList, allowVideoBatch = true).also { attachBlockAuthor(it) }
            val size_old = this.videoCardList.size
            this.videoCardList.clear()
            if (size_old != 0) this.videoCardAdapter!!.notifyItemRangeRemoved(0, size_old)
            CenterThreadPool.run { continueLoading(page) }
        }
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
