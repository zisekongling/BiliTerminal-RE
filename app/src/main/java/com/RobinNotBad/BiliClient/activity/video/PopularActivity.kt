package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.RecommendApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FeedDiskCache
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.FeedCacheDecision
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import com.RobinNotBad.BiliClient.util.recommend.BlockedKeywordStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendFilter
import com.RobinNotBad.BiliClient.util.view.ImageAutoLoadScrollListener
import java.util.concurrent.atomic.AtomicInteger

class PopularActivity : InstanceActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var emptyTip: TextView
    private var videoCardList: ArrayList<VideoCard>? = null
    private var videoCardAdapter: VideoCardAdapter? = null
    private var initialized = false
    private var scrollListenerAdded = false
    private var refreshing = false
    private var showingCached = false
    private val loadToken = AtomicInteger(0)

    private var page = 1

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_main_refresh)
        setMenuClick()

        recyclerView = findViewById(R.id.recyclerView)
        ImageAutoLoadScrollListener.installIfEnabled(recyclerView)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setOnRefreshListener { loadPopular(forceRefresh = true) }
        emptyTip = findViewById(R.id.emptyTip)

        val title = findViewById<TextView>(R.id.pageName)
        title.text = UiText.of("热门")

        loadPopular(forceRefresh = false)
    }

    // 26.10.04 批次 3（B5）：本页早已改用 notifyItemRangeRemoved/Inserted，
    // 原来的 @SuppressLint("NotifyDataSetChanged") 是残留，已清掉。
    private fun loadPopular(forceRefresh: Boolean) {
        val token = loadToken.incrementAndGet()
        if (!initialized) {
            recyclerView.layoutManager = CustomLinearManager(this)
            videoCardList = ArrayList()
            initialized = true
        }
        // 不提前清空已有列表：若在线刷新失败，保留当前屏幕上的缓存或旧数据，避免清屏变白。
        swipeRefreshLayout.setRefreshing(true)
        refreshing = true

        val allowCache = !forceRefresh && videoCardList!!.isEmpty()
        CenterThreadPool.run { loadPopularInBackground(token, allowCache) }
    }

    private fun loadPopularInBackground(token: Int, allowCache: Boolean) {
        if (token != loadToken.get()) return
        if (allowCache) {
            val scope = FeedDiskCache.currentAccountScope()
            val quality = WeakNetworkMonitor.currentQuality(applicationContext)
            val entry = if (scope != null) {
                FeedDiskCache.default(applicationContext).read(FeedDiskCache.KEY_POPULAR, scope, quality)
            } else {
                null
            }
            if (entry != null) {
                // 缓存里保存的是未过滤原始列表，读取展示时再过一遍屏蔽词，避免改词后被旧缓存绕过。
                val cachedVisible = RecommendFilter.withoutKeywords(entry.items, BlockedKeywordStore.list())
                if (cachedVisible.isNotEmpty()) {
                    val stopAfterCache = entry.decision == FeedCacheDecision.FRESH ||
                        quality == NetworkQuality.OFFLINE
                    runOnUiThread {
                        if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                        applyItems(cachedVisible, replace = true)
                        showingCached = true
                        // 仅展示缓存时保持 page = 1，待真正网络刷新替换列表后再推进到 2。
                        page = 1
                        updateEmptyTip()
                        if (stopAfterCache) {
                            refreshing = false
                            swipeRefreshLayout.setRefreshing(false)
                        }
                    }
                    if (stopAfterCache) return
                }
            }
        }
        addPopular(token = token, requestPage = 1, replace = true)
    }

    private fun addPopular(token: Int, requestPage: Int, replace: Boolean) {
        if (token != loadToken.get()) return
        runOnUiThread {
            if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
            swipeRefreshLayout.setRefreshing(true)
        }
        try {
            val requestScope = if (requestPage == 1) FeedDiskCache.currentAccountScope() else null
            val list = ArrayList<VideoCard>()
            RecommendApi.getPopular(list, requestPage)
            // 写入未经过屏蔽词过滤的原始列表，并在写前复核当前账号作用域防止请求途中切号串号。
            if (requestPage == 1 && list.isNotEmpty() && requestScope != null &&
                FeedDiskCache.currentAccountScope() == requestScope
            ) {
                FeedDiskCache.default(applicationContext).write(FeedDiskCache.KEY_POPULAR, requestScope, list)
            }
            // 推荐屏蔽词（反馈 #467）：热门列表也在用户选定的作用范围内，按标题过滤。
            // 必须放在 addAll **之前**：下面 notifyItemRangeInserted 的起点是「插入后的总数 - 本页条数」，
            // 用未过滤的条数算会让范围比实际多出被滤掉的那几条，列表尾部直接空出几行。
            val visible = RecommendFilter.withoutKeywords(list, BlockedKeywordStore.list())
            runOnUiThread {
                if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                if (replace) {
                    showingCached = false
                    page = requestPage + 1
                    if (visible.isEmpty()) {
                        clearItems()
                    } else {
                        applyItems(visible, replace = true)
                    }
                } else {
                    page = requestPage + 1
                    if (visible.isNotEmpty()) {
                        applyItems(visible, replace = false)
                    }
                }
                // 整页都被滤掉时同样要复位转圈与 refreshing，避免 onScrolled 把「加载更多」永久锁死。
                swipeRefreshLayout.setRefreshing(false)
                refreshing = false
                updateEmptyTip()
            }
        } catch (e: Exception) {
            runOnUiThread {
                if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                // 失败时保留当前已展示的缓存或旧数据，同时复位「转圈」和 refreshing 两个状态。
                refreshing = false
                swipeRefreshLayout.setRefreshing(false)
                updateEmptyTip()
                MsgUtil.err(e)
            }
        }
    }

    private fun clearItems() {
        val list = videoCardList ?: return
        val oldSize = list.size
        if (oldSize > 0) {
            list.clear()
            videoCardAdapter?.notifyItemRangeRemoved(0, oldSize)
        }
    }

    private fun applyItems(items: List<VideoCard>, replace: Boolean) {
        val list = videoCardList ?: return
        val adapter = videoCardAdapter
        if (adapter == null) {
            list.clear()
            list.addAll(items)
            videoCardAdapter = VideoCardAdapter(this, list, allowVideoBatch = true)
            recyclerView.adapter = videoCardAdapter
            ensureScrollListener()
        } else if (replace) {
            val oldSize = list.size
            if (oldSize > 0) {
                list.clear()
                adapter.notifyItemRangeRemoved(0, oldSize)
            }
            if (items.isNotEmpty()) {
                list.addAll(items)
                adapter.notifyItemRangeInserted(0, items.size)
            }
        } else if (items.isNotEmpty()) {
            val start = list.size
            list.addAll(items)
            adapter.notifyItemRangeInserted(start, items.size)
        }
    }

    private fun ensureScrollListener() {
        if (scrollListenerAdded) return
        scrollListenerAdded = true
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                val manager = recyclerView.layoutManager as? LinearLayoutManager ?: return
                val lastItemPosition = manager.findLastCompletelyVisibleItemPosition()
                val itemCount = manager.itemCount
                if (lastItemPosition >= (itemCount - 3) && dy > 0 && !refreshing && !showingCached) {
                    val token = loadToken.get()
                    val nextPage = page
                    refreshing = true
                    CenterThreadPool.run { addPopular(token = token, requestPage = nextPage, replace = false) }
                }
            }
        })
    }

    /**
     * 列表空了就把布局里的空态（「啥都木有~」）亮出来，有数据就收回去。
     *
     * 只切 emptyTip 的可见性、不把 recyclerView 藏起来：本页没有空态点击重试，
     * 下拉刷新是唯一的重试入口，藏掉列表会让 SwipeRefreshLayout 没有可滑动的子视图。
     */
    private fun updateEmptyTip() {
        emptyTip.visibility = if (videoCardList!!.isEmpty()) View.VISIBLE else View.GONE
    }
}