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
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.view.ImageAutoLoadScrollListener

class RankingActivity : InstanceActivity() {

    override val appearancePageId: String = "home.ranking"

    private lateinit var recyclerView: RecyclerView
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var emptyTip: TextView
    private var videoCardList: ArrayList<VideoCard>? = null
    private var videoCardAdapter: VideoCardAdapter? = null
    private var firstRefresh = true
    private var refreshing = false

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_main_refresh)
        setMenuClick()
        Log.e("debug", "进入排行榜页")

        recyclerView = findViewById(R.id.recyclerView)
        ImageAutoLoadScrollListener.installIfEnabled(recyclerView)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setOnRefreshListener { loadRanking() }
        emptyTip = findViewById(R.id.emptyTip)

        val title = findViewById<TextView>(R.id.pageName)
        title.text = UiText.of("全站排行榜")

        loadRanking()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun loadRanking() {
        Log.e("debug", "刷新")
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
        CenterThreadPool.run { addRanking() }
    }

    private fun addRanking() {
        Log.e("debug", "加载排行榜")
        runOnUiThread { swipeRefreshLayout.setRefreshing(true) }
        try {
            val list = ArrayList<VideoCard>()
            RankingApi.getRanking(list, 0, "all")
            runOnUiThread {
                videoCardList!!.addAll(list)
                swipeRefreshLayout.setRefreshing(false)
                refreshing = false
                updateEmptyTip()
                if (firstRefresh) {
                    firstRefresh = false
                    videoCardAdapter = VideoCardAdapter(this, videoCardList!!)
                    recyclerView.adapter = videoCardAdapter
                } else {
                    videoCardAdapter!!.notifyItemRangeInserted(videoCardList!!.size - list.size, list.size)
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                // 失败时必须同时复位「转圈」和 refreshing：此前只弹了错误提示，下拉刷新的圈会一直转
                swipeRefreshLayout.setRefreshing(false)
                refreshing = false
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