package com.RobinNotBad.BiliClient.activity.search

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.adapter.user.UserListAdapter
import com.RobinNotBad.BiliClient.api.SearchApi
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.CenterThreadPool

import org.json.JSONArray

class SearchUserFragment : SearchFragment() {

    private val userInfoList = ArrayList<UserInfo>()
    private lateinit var userInfoAdapter: UserListAdapter

    companion object {
        fun newInstance(): SearchUserFragment {
            return SearchUserFragment()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }


    @SuppressLint("SetTextI18n")
    override fun onViewCreated(@NonNull view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        userInfoAdapter = UserListAdapter(requireContext(), userInfoList)
        setAdapter(userInfoAdapter)

        setOnRefreshListener { refreshInternal() }
        setOnLoadMoreListener { page -> continueLoading(page) }
    }

    private fun continueLoading(page: Int) {
        CenterThreadPool.run {
            // 同 SearchVideoFragment：发请求时抓一份"当时是谁的结果"（代次 + 关键词），
            // 网络慢的时候用户可能已经换了关键词，旧响应不该追加进新列表。
            val genAtRequest = loadGeneration
            val keywordAtRequest = keyword
            fun stale() = genAtRequest != loadGeneration || keywordAtRequest != keyword
            try {
                val result = SearchApi.searchType(keyword, page, "bili_user") as JSONArray?
                if (stale()) return@run // 已换关键词，这批结果作废
                if (result != null) {
                    if (page == 1) showEmptyView(false)
                    val list: MutableList<UserInfo> = ArrayList()
                    SearchApi.getUsersFromSearchResult(result, list)
                    if (list.isEmpty()) bottom = true
                    CenterThreadPool.runOnUiThread {
                        if (!isAdded || view == null) return@runOnUiThread
                        // 检查通过到这一段真正执行之间状态可能又变了，落地前再验一次
                        if (stale()) return@runOnUiThread
                        val lastSize = userInfoList.size
                        userInfoList.addAll(list)
                        userInfoAdapter.notifyItemRangeInserted(lastSize, userInfoList.size - lastSize)
                    }
                } else bottom = true
            } catch (e: Exception) {
                // 旧请求的失败同样不该动状态（见 SearchVideoFragment 同处注释）
                if (stale()) return@run
                loadFail(e)
            }
            setRefreshing(false)
        }
    }

    override fun isListEmpty(): Boolean = userInfoList.isEmpty()

    override fun refreshInternal() {
        page = 1
        // 刷新必须复位 bottom，否则到底过一次后再下拉也翻不动
        bottom = false
        CenterThreadPool.runOnUiThread {
            if (!isAdded || view == null) return@runOnUiThread
            // 作废所有在途请求：下拉刷新时上一轮还没回来的响应，落地后会把内容和顺序搅乱
            invalidateInFlightRequests()
            val sizeOld = this.userInfoList.size
            this.userInfoList.clear()
            if (sizeOld != 0) this.userInfoAdapter.notifyItemRangeRemoved(0, sizeOld)
            CenterThreadPool.run { continueLoading(page) }
        }
    }


}