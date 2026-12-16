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
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.view.ImageAutoLoadScrollListener

class PreciousActivity : InstanceActivity() {

    override val appearancePageId: String = "home.precious"

    private lateinit var recyclerView: RecyclerView
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var emptyTip: TextView
    private var videoCardList: ArrayList<VideoCard>? = null
    private var videoCardAdapter: VideoCardAdapter? = null
    private var firstRefresh = true
    private var refreshing = false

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
        swipeRefreshLayout.setOnRefreshListener { loadPrecious() }
        emptyTip = findViewById(R.id.emptyTip)

        val title = findViewById<TextView>(R.id.pageName)
        title.text = UiText.of("入站必刷")

        loadPrecious()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun loadPrecious() {
        Log.e("debug", "刷新")
        page = 1
        if (firstRefresh) {
            recyclerView.layoutManager = CustomLinearManager(this)
            videoCardList = ArrayList()
        } else {
            val last = videoCardList!!.size
            videoCardList!!.clear()
            videoCardAdapter!!.notifyItemRangeRemoved(0, last)
        }
        swipeRefreshLayout.setRefreshing(true)

        refreshing = true
        CenterThreadPool.run { addPrecious() }
    }

    private fun addPrecious() {
        Log.e("debug", "加载下一页")
        runOnUiThread { swipeRefreshLayout.setRefreshing(true) }
        try {
            val list = ArrayList<VideoCard>()
            RecommendApi.getPrecious(list, page)
            page++
            runOnUiThread {
                videoCardList!!.addAll(list)
                swipeRefreshLayout.setRefreshing(false)
                refreshing = false
                updateEmptyTip()
                if (firstRefresh) {
                    firstRefresh = false
                    videoCardAdapter = VideoCardAdapter(this, videoCardList!!)
                    recyclerView.adapter = videoCardAdapter

                    recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                            super.onScrollStateChanged(recyclerView, newState)
                        }

                        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                            super.onScrolled(recyclerView, dx, dy)
                            val manager = recyclerView.layoutManager as LinearLayoutManager
                            val lastItemPosition = manager.findLastCompletelyVisibleItemPosition()
                            val itemCount = manager.itemCount
                            if (lastItemPosition >= (itemCount - 3) && dy > 0 && !refreshing) {
                                refreshing = true
                                CenterThreadPool.run { addPrecious() }
                            }
                        }
                    })
                } else {
                    videoCardAdapter!!.notifyItemRangeInserted(videoCardList!!.size - list.size, list.size)
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                // 失败时必须同时复位「转圈」和 refreshing 两个状态：
                // 此前只弹了错误提示，swipeRefreshLayout 会一直转，refreshing 也永远是 true，
                // 于是 onScrolled 里的 !refreshing 判定让「加载更多」被永久锁死。
                refreshing = false
                swipeRefreshLayout.setRefreshing(false)
                updateEmptyTip()
                MsgUtil.err(e)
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