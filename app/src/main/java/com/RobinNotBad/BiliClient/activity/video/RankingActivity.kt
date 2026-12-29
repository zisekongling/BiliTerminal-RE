package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.RankingApi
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

class RankingActivity : InstanceActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var emptyTip: TextView
    private var videoCardList: ArrayList<VideoCard>? = null
    private var videoCardAdapter: VideoCardAdapter? = null
    private var initialized = false
    private var refreshing = false
    private val loadToken = AtomicInteger(0)

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_main_refresh)
        setMenuClick()
        Log.e("debug", "进入排行榜页")

        recyclerView = findViewById(R.id.recyclerView)
        ImageAutoLoadScrollListener.installIfEnabled(recyclerView)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setOnRefreshListener { loadRanking(forceRefresh = true) }
        emptyTip = findViewById(R.id.emptyTip)

        val title = findViewById<TextView>(R.id.pageName)
        title.text = UiText.of("全站排行榜")

        loadRanking(forceRefresh = false)
    }

    private fun loadRanking(forceRefresh: Boolean) {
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
        CenterThreadPool.run { loadRankingInBackground(token, allowCache) }
    }

    private fun loadRankingInBackground(token: Int, allowCache: Boolean) {
        if (token != loadToken.get()) return
        if (allowCache) {
            val scope = FeedDiskCache.currentAccountScope()
            val quality = WeakNetworkMonitor.currentQuality(applicationContext)
            val entry = if (scope != null) {
                FeedDiskCache.default(applicationContext).read(FeedDiskCache.KEY_RANKING_ALL, scope, quality)
            } else {
                null
            }
            if (entry != null && entry.items.isNotEmpty()) {
                val stopAfterCache = entry.decision == FeedCacheDecision.FRESH ||
                    quality == NetworkQuality.OFFLINE
                runOnUiThread {
                    if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                    applyItems(entry.items)
                    updateEmptyTip()
                    if (stopAfterCache) {
                        refreshing = false
                        swipeRefreshLayout.setRefreshing(false)
                    }
                }
                if (stopAfterCache) return
            }
        }
        addRanking(token)
    }

    private fun addRanking(token: Int) {
        if (token != loadToken.get()) return
        Log.e("debug", "加载排行榜")
        runOnUiThread {
            if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
            swipeRefreshLayout.setRefreshing(true)
        }
        try {
            val requestScope = FeedDiskCache.currentAccountScope()
            val list = ArrayList<VideoCard>()
            RankingApi.getRanking(list, 0, "all")
            if (list.isNotEmpty() && requestScope != null &&
                FeedDiskCache.currentAccountScope() == requestScope
            ) {
                FeedDiskCache.default(applicationContext).write(FeedDiskCache.KEY_RANKING_ALL, requestScope, list)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                if (list.isEmpty()) {
                    clearItems()
                } else {
                    applyItems(list)
                }
                swipeRefreshLayout.setRefreshing(false)
                refreshing = false
                updateEmptyTip()
            }
        } catch (e: Exception) {
            runOnUiThread {
                if (isFinishing || isDestroyed || token != loadToken.get()) return@runOnUiThread
                // 失败时保留当前已展示的缓存或旧数据，同时复位「转圈」和 refreshing。
                swipeRefreshLayout.setRefreshing(false)
                refreshing = false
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

    private fun applyItems(items: List<VideoCard>) {
        val list = videoCardList ?: return
        val adapter = videoCardAdapter
        if (adapter == null) {
            list.clear()
            list.addAll(items)
            videoCardAdapter = VideoCardAdapter(this, list, allowVideoBatch = true)
            recyclerView.adapter = videoCardAdapter
        } else {
            val oldSize = list.size
            if (oldSize > 0) {
                list.clear()
                adapter.notifyItemRangeRemoved(0, oldSize)
            }
            if (items.isNotEmpty()) {
                list.addAll(items)
                adapter.notifyItemRangeInserted(0, items.size)
            }
        }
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