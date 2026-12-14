package com.RobinNotBad.BiliClient.activity.user.info

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.adapter.article.ArticleCardAdapter
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.ArticleCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool

class UserArticleFragment : RefreshListFragment() {

    private var mid: Long = 0
    private var articleList: ArrayList<ArticleCard> = ArrayList()
    private var adapter: ArticleCardAdapter? = null

    /**
     * 每次重拉第一页自增，迟到的旧响应直接丢弃。
     *
     * <p>下拉刷新会换掉 [articleList] 和 adapter，在途的翻页响应再 addAll + notifyItemRangeInserted
     * 就会把旧页混进新列表（插入位置也可能和 adapter 对不上）。主线程写、加载线程读，故 @Volatile。
     */
    @Volatile
    private var loadGeneration = 0

    companion object {
        fun newInstance(mid: Long): UserArticleFragment {
            val fragment = UserArticleFragment()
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

        articleList = ArrayList()
        setOnLoadMoreListener { page -> continueLoading(page) }
        // 注册下拉刷新：基类默认禁用且此前未注册，失败后只能退出重进；失败空态靠它重试
        setOnRefreshListener { loadFirstPage() }
        loadFirstPage()
    }

    /** 重拉第一页：首屏与下拉刷新都走这里。 */
    private fun loadFirstPage() {
        val generation = ++loadGeneration
        // 这一轮的数据只进这个 list，成功后才换上去：下拉刷新失败时上一批文章还留在屏幕上
        val list = ArrayList<ArticleCard>()
        page = 1
        bottom = false
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                val result = UserInfoApi.getUserArticles(mid, 1, list)
                runOnUiThread {
                    // 期间又下拉刷新过：这批是过期数据，丢掉（新请求会自己收尾）
                    if (generation != loadGeneration) return@runOnUiThread
                    setRefreshing(false)
                    if (result == -1) {
                        // 业务失败（接口没给 data）：与网络异常同口径，**不能**像成功那样清空并重设列表——
                        // 下拉刷新失败时上一批数据还在屏幕上，清掉等于「一次抖动整页消失」。
                        // 页码也留在第 1 页（loadFail 会 page--，见下面异常分支的说明）
                        loadFail()
                        page = 1
                        if (articleList.isEmpty()) {
                            showEmptyView(getString(R.string.text_space_video_empty_failed))
                        }
                        return@runOnUiThread
                    }
                    bottom = (result == 1)
                    articleList = list
                    val newAdapter = ArticleCardAdapter(requireContext(), articleList)
                    adapter = newAdapter
                    setAdapter(newAdapter)
                    // 上一轮显示过失败空态的话要收起来，否则刷新成功后列表还是被空态盖着
                    if (bottom && articleList.isEmpty()) showEmptyView() else hideEmptyView()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    // 旧请求的异常不要弹给用户
                    if (generation != loadGeneration) return@runOnUiThread
                    loadFail(e)
                    // 基类 loadFail 会 page--（它假设失败的是 goOnLoad 刚自增过的翻页请求）。
                    // 这里是「重拉第一页」，列表里留着的仍是第 1 页的内容，所以页码必须回到 1：
                    // 不然 page 变 0，之后触底时 goOnLoad 自增到 1，会把第 1 页整页**再追加一遍**。
                    page = 1
                    // 只有「数据没上屏」时才能换成失败空态：下拉刷新失败时数据还留着，
                    // 无条件 showEmptyView 会把 recyclerView 设成 GONE，一次网络抖动就让整页文章消失。
                    if (articleList.isEmpty()) showEmptyView(getString(R.string.text_space_video_empty_failed))
                }
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun continueLoading(page: Int) {
        val generation = loadGeneration
        CenterThreadPool.run {
            try {
                val list: MutableList<ArticleCard> = ArrayList()
                val result = UserInfoApi.getUserArticles(mid, page, list)
                if (result != -1) {
                    Log.e("debug", "下一页")
                    runOnUiThread {
                        // 期间下拉刷新过：这一页属于上一轮，丢掉（刷新会自己收尾）
                        if (generation != loadGeneration) return@runOnUiThread
                        // 数据先累加（adapter 持有的就是 articleList 这个实例）
                        articleList.addAll(list)
                        // 首屏加载失败时 adapter 从未被赋值；view 已销毁时也不该再碰 UI。
                        // 26.10.16 线上 NPE(#43–#49) 即此处 adapter!! 在 adapter 为 null 时抛出的无 message NPE。
                        if (isAdded && view != null) {
                            // ArticleCardAdapter 无头部，插入起点就是 sizeBefore
                            adapter?.notifyItemRangeInserted(
                                articleList.size - list.size,
                                list.size
                            )
                        }
                    }
                    if (result == 1) {
                        Log.e("debug", "到底了")
                        // 迟到的「到底了」不能把新一轮（已重置成第 1 页）的翻页掐掉
                        if (generation == loadGeneration) bottom = true
                    }
                }
            } catch (e: Exception) {
                // 旧请求的异常不要弹给用户，也不要回退页码（刷新已经把页码重置成 1）
                if (generation == loadGeneration) loadFail(e)
            } finally {
                // 成功、失败、以及上面 UI 回调里的提前放弃都不能卡住刷新态。
                // 期间下拉刷新过的话不能关：新一轮的刷新指示器还转着，关早了会让翻页在刷新途中插进来
                if (generation == loadGeneration) setRefreshing(false)
            }
        }
    }
}