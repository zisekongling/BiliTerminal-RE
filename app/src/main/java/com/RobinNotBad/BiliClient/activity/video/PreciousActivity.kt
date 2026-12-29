package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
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
import com.RobinNotBad.BiliClient.util.view.ImageAutoLoadScrollListener
import java.util.concurrent.atomic.AtomicInteger

class PreciousActivity : InstanceActivity() {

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
        Log.e("debug", "进入入站必刷页")

        recyclerView = findViewById(R.id.recyclerView)
        ImageAutoLoadScrollListener.installIfEnabled(recyclerView)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setOnRefreshListener { loadPrecious(forceRefresh = true) }
        emptyTip = findViewById(R.id.emptyTip)

        val title = findViewById<TextView>(R.id.pageName)
        title.text = UiText.of("入站必刷")

        loadPrecious(forceRefresh = false)
    }

    private fun loadPrecious(forceRefresh: Boolean) {
        Log.e("debug", "刷新")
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
        CenterThreadPool.run { loadPreciousInBackground(token, allowCache) }
    }

    private fun loadPreciousInBackground(token: Int, allowCache: Boolean) {
        if (token != loadToken.get()) return
        if (allowCache) {
            val scope = FeedDiskCache.currentAccountScope()
            val quality = WeakNetworkMonitor.currentQuality(applicationContext)
            val entry = if (scope != null) {
                FeedDiskCache.default(applicationContext).read(FeedDiskCache.KEY_PRECIOUS, scope, quality)
            } else {
                null
            }
            if (entry != null && entry.items.isNotEmpty()) {
                val stopAfterCache = entry.decision == FeedCacheDecision.FRESH ||
                    quality == NetworkQuality.OFFLINE
                runOnUiThread {
                    if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                    applyItems(entry.items, replace = true)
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
        addPrecious(token = token, requestPage = 1, replace = true)
    }

    private fun addPrecious(token: Int, requestPage: Int, replace: Boolean) {
        if (token != loadToken.get()) return
        Log.e("debug", "加载下一页")
        runOnUiThread {
            if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
            swipeRefreshLayout.setRefreshing(true)
        }
        try {
            val requestScope = if (requestPage == 1) FeedDiskCache.currentAccountScope() else null
            val list = ArrayList<VideoCard>()
            RecommendApi.getPrecious(list, requestPage)
            if (requestPage == 1 && list.isNotEmpty() && requestScope != null &&
                FeedDiskCache.currentAccountScope() == requestScope
            ) {
                FeedDiskCache.default(applicationContext).write(FeedDiskCache.KEY_PRECIOUS, requestScope, list)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                if (replace) {
                    showingCached = false
                    page = requestPage + 1
                    if (list.isEmpty()) {
                        clearItems()
                    } else {
                        applyItems(list, replace = true)
                    }
                } else {
                    page = requestPage + 1
                    if (list.isNotEmpty()) {
                        applyItems(list, replace = false)
                    }
                }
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
                    CenterThreadPool.run { addPrecious(token = token, requestPage = nextPage, replace = false) }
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