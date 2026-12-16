package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.os.Bundle
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.TimelineAdapter
import com.RobinNotBad.BiliClient.api.TimelineApi
import com.RobinNotBad.BiliClient.model.Timeline
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil

class TimelineActivity : InstanceActivity() {

    override val appearancePageId: String = "home.timeline"
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: View

    private var dayInfoList: MutableList<Timeline.DayInfo>? = null
    private var adapter: TimelineAdapter? = null
    private var types = "1"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_refresh)

        setPageName(UiText.of("时间线"))
        setMenuClick()
        findViewById<View>(R.id.pageName).setOnClickListener { menuClick.run() }

        emptyView = findViewById(R.id.emptyTip)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setEnabled(true)
        swipeRefreshLayout.setRefreshing(true)
        recyclerView = findViewById(R.id.recyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this)

        dayInfoList = ArrayList()

        swipeRefreshLayout.setOnRefreshListener {
            dayInfoList!!.clear()
            loadTimeline()
        }

        loadTimeline()
    }

    private fun loadTimeline() {
        swipeRefreshLayout.setRefreshing(true)
        CenterThreadPool.run {
            try {
                val result = TimelineApi.getTimeline(types, 7, 7)
                runOnUiThread {
                    dayInfoList!!.addAll(result)
                    if (adapter == null) {
                        adapter = TimelineAdapter(this@TimelineActivity, dayInfoList!!)
                        recyclerView.adapter = adapter
                    } else {
                        adapter!!.notifyDataSetChanged()
                    }
                    swipeRefreshLayout.setRefreshing(false)
                    if (dayInfoList!!.isEmpty()) {
                        recyclerView.visibility = View.GONE
                        emptyView.visibility = View.VISIBLE
                    } else {
                        recyclerView.visibility = View.VISIBLE
                        emptyView.visibility = View.GONE
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    swipeRefreshLayout.setRefreshing(false)
                    report(e)
                    MsgUtil.showMsgLong(getString(R.string.text_load_failed))
                }
            }
        }
    }
}