package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import com.RobinNotBad.BiliClient.activity.base.RefreshMainActivity
import com.RobinNotBad.BiliClient.adapter.video.HotSearchAdapter
import com.RobinNotBad.BiliClient.api.HotSearchApi
import com.RobinNotBad.BiliClient.model.HotSearchCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import java.util.ArrayList

class HotSearchActivity : RefreshMainActivity() {

    override val appearancePageId: String = "home.hotsearch"

    private var adapter: HotSearchAdapter? = null
    private var hotList: ArrayList<HotSearchCard> = ArrayList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(UiText.of("热搜"))
        setMenuClick()
        setOnRefreshListener { loadHotSearch() }
        // 空数据时可点击重试
        setOnEmptyRetry { loadHotSearch() }
        loadHotSearch()
    }

    private fun loadHotSearch() {
        swipeRefreshLayout.isRefreshing = true
        CenterThreadPool.run {
            try {
                val newList = ArrayList<HotSearchCard>()
                if (HotSearchApi.getHotSearch(newList)) {
                    hotList = newList
                    runOnUiThread { applyResult() }
                } else {
                    runOnUiThread {
                        swipeRefreshLayout.isRefreshing = false
                        MsgUtil.showMsgLong(UiText.of("获取热搜失败，请稍后重试"))
                    }
                }
            } catch (e: Exception) {
                report(e)
                runOnUiThread {
                    swipeRefreshLayout.isRefreshing = false
                    MsgUtil.showMsgLong(UiText.of("网络异常，请稍后重试"))
                }
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun applyResult() {
        // 无内容时给出空态（一级页此前完全没有空态）
        if (hotList.isEmpty()) showEmptyView() else hideEmptyView()
        if (adapter == null) {
            adapter = HotSearchAdapter(this, hotList)
            recyclerView.adapter = adapter
        } else {
            adapter?.notifyDataSetChanged()
        }
        swipeRefreshLayout.isRefreshing = false
    }
}
