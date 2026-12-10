package com.RobinNotBad.BiliClient.activity.search

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.adapter.LiveCardAdapter
import com.RobinNotBad.BiliClient.api.LiveApi
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.model.LiveRoom
import com.RobinNotBad.BiliClient.util.CenterThreadPool

import org.json.JSONArray
import org.json.JSONObject

class SearchLiveFragment : SearchFragment() {

    private var roomList = ArrayList<LiveRoom>()
    private var liveCardAdapter: LiveCardAdapter? = null

    companion object {
        fun newInstance(): SearchLiveFragment {
            return SearchLiveFragment()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @SuppressLint("SetTextI18n")
    override fun onViewCreated(@NonNull view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        roomList = ArrayList()
        liveCardAdapter = LiveCardAdapter(requireContext(), roomList)
        setAdapter(liveCardAdapter!!)

        setOnRefreshListener { refreshInternal() }
        setOnLoadMoreListener { page -> continueLoading(page) }
    }

    private fun continueLoading(page: Int) {
        CenterThreadPool.run {
            try {
                val result = SearchApi.searchType(keyword, page, "live")
                if (result != null) {
                    if (page == 1) showEmptyView(false)
                    var jsonArray: JSONArray? = null
                    if (result is JSONObject)
                        jsonArray = result.optJSONArray("live_room")
                    else if (result is JSONArray) jsonArray = result

                    val list: MutableList<LiveRoom> = ArrayList()
                    if (jsonArray != null) list.addAll(LiveApi.analyzeLiveRooms(jsonArray))
                    if (list.size == 0) bottom = true
                    else CenterThreadPool.runOnUiThread {
                        if (!isAdded || view == null) return@runOnUiThread
                        // 26.10.04 批次 3（B5）：起点 lastSize + 1 → lastSize（原写法第 2 页越界）
                        val lastSize = roomList.size
                        roomList.addAll(list)
                        liveCardAdapter!!.notifyItemRangeInserted(lastSize, list.size)
                    }
                } else bottom = true
            } catch (e: Exception) {
                // 原先这里只 report(e)：失败后页面一片空白，用户只能退出搜索页重来（反馈 #364）
                loadFail(e)
            }
            setRefreshing(false)
            // 失败态已经铺在那儿了，别再拿「啥都木有~」把它换掉
            if (!isLoadFailed() && bottom && roomList.isEmpty()) {
                showEmptyView(true)
            }
        }
    }

    override fun isListEmpty(): Boolean = roomList.isEmpty()

    override fun refreshInternal() {
        CenterThreadPool.runOnUiThread {
            if (!isAdded || view == null) return@runOnUiThread
            page = 1
            // 刷新必须复位 bottom，否则到底过一次后再下拉也翻不动
            bottom = false
            if (this.liveCardAdapter == null)
                this.liveCardAdapter = LiveCardAdapter(this.requireContext(), this.roomList)
            val size_old = this.roomList.size
            this.roomList.clear()
            if (size_old != 0) this.liveCardAdapter!!.notifyItemRangeRemoved(0, size_old)
            CenterThreadPool.run { continueLoading(page) }
        }
    }

}