package com.RobinNotBad.BiliClient.activity.user.info

import android.os.Bundle
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.adapter.favorite.UserFavoriteFolderAdapter
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.model.FavoriteFolder
import com.RobinNotBad.BiliClient.util.CenterThreadPool

/**
 * 用户主页-收藏夹页：查看目标用户的公开收藏夹列表（私密收藏夹已在 API 层自动过滤）
 */
class UserFavoriteFragment : RefreshListFragment() {

    private var mid: Long = 0
    private var folderList: ArrayList<FavoriteFolder> = ArrayList()
    private var adapter: UserFavoriteFolderAdapter? = null

    companion object {
        fun newInstance(mid: Long): UserFavoriteFragment {
            val fragment = UserFavoriteFragment()
            val args = Bundle()
            args.putLong("mid", mid)
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (arguments != null) {
            mid = arguments!!.getLong("mid")
        }
    }

    override fun onViewCreated(@NonNull view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        folderList = ArrayList()
        // 注册下拉刷新：基类默认禁用且此前未注册，失败后只能退出重进；失败空态靠它重试
        setOnRefreshListener { loadFirstPage() }
        loadFirstPage()
    }

    /** 重拉第一页：首屏与下拉刷新都走这里。 */
    private fun loadFirstPage() {
        // 这一轮的数据只进这个 list，成功后才换上去：下拉刷新失败时上一批收藏夹还留在屏幕上
        val list = ArrayList<FavoriteFolder>()
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                // 接口第一页就报错时返回 null（不是空列表）：空列表是「真的没有公开收藏夹」，
                // null 是「没拉到」，两者不能都显示成「啥都木有~」
                val folders = FavoriteApi.getUserFavoriteFolders(mid)
                if (folders == null) {
                    loadFail()
                    runOnUiThread {
                        if (folderList.isEmpty()) {
                            showEmptyView(getString(R.string.text_space_video_empty_failed))
                        }
                    }
                    return@run
                }
                list.addAll(folders)
                if (isAdded) {
                    folderList = list
                    adapter = UserFavoriteFolderAdapter(requireContext(), mid, folderList)
                    setAdapter(adapter!!)
                    setRefreshing(false)
                    // 上一轮显示过失败空态的话要收起来，否则刷新成功后列表还是被空态盖着
                    if (folderList.isEmpty()) showEmptyView() else hideEmptyView()
                }
            } catch (e: Exception) {
                loadFail(e)
                runOnUiThread {
                    // 只有「数据没上屏」时才能换成失败空态：下拉刷新失败时上一批收藏夹还留着，
                    // 无条件 showEmptyView 会把 recyclerView 设成 GONE，一次网络抖动就让整页收藏夹消失。
                    if (folderList.isEmpty()) {
                        showEmptyView(getString(R.string.text_space_video_empty_failed))
                    }
                }
            }
        }
    }
}
