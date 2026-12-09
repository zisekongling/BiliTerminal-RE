package com.RobinNotBad.BiliClient.activity.search

import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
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
     * 只给自动跳页封顶用：一页被屏蔽词滤空不能判到底（下一页多半有内容），
     * 但若无条件一直往下拉，遇到服务端在某页码之后反复返回同一批被滤内容就会无限翻页。
     * 连跳 [FILTER_SKIP_MAX] 页仍全空，就当这批到头。
     */
    private var skippedPages = 0

    companion object {
        /** 自动跳页的封顶次数。 */
        private const val FILTER_SKIP_MAX = 3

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
        videoCardAdapter = VideoCardAdapter(requireContext(), videoCardList)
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
                // 推荐屏蔽词（反馈 #467）：搜索结果也在用户选定的作用范围内，按标题过滤。
                // 这一步放在后台线程、且先于去重：后面 loadedBvids 记的是真正上屏的条目，
                // 被屏蔽的 bvid 不该占着名额把下一批里的同一条再挡掉。
                val visible = RecommendFilter.withoutKeywords(list, BlockedKeywordStore.list())
                if (visible.isEmpty() && list.isNotEmpty() && skippedPages < FILTER_SKIP_MAX) {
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
                this.videoCardAdapter = VideoCardAdapter(this.requireContext(), this.videoCardList)
            val size_old = this.videoCardList.size
            this.videoCardList.clear()
            if (size_old != 0) this.videoCardAdapter!!.notifyItemRangeRemoved(0, size_old)
            CenterThreadPool.run { continueLoading(page) }
        }
    }
}