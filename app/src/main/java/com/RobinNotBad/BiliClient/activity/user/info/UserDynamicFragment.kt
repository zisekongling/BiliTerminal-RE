package com.RobinNotBad.BiliClient.activity.user.info

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.dynamic.DynamicHolder
import com.RobinNotBad.BiliClient.adapter.dynamic.UserDynamicAdapter
import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.Dynamic
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import java.util.concurrent.atomic.AtomicBoolean

class UserDynamicFragment : UserProfileListFragment() {

    private var mid: Long = 0
    private var dynamicList: ArrayList<Dynamic> = ArrayList()
    private var adapter: UserDynamicAdapter? = null

    /** 翻页游标：工作线程读、UI 线程写，用 @Volatile 保证 32 位设备上不会读到撕裂的半截值。 */
    @Volatile
    private var offset: Long = 0

    /**
     * 重拉第一页的世代：首屏、视图重建、下拉刷新都会自增。
     *
     * <p>要它是因为「谁先回来谁说了算」并不成立：从详情页退回、旋转屏幕、被系统回收后重进，
     * [onViewCreated] 都会重来一遍，而上一轮启动的请求还在飞。没有世代标记时，旧请求回来会拿
     * 它的结果去改新一轮的状态（写 offset、setAdapter），表现为翻页丢内容或列表突然被顶回去。
     */
    @Volatile
    private var loadGeneration = 0

    /** 翻页是否在途：连拖两次列表会拿同一个 offset 发两次请求，同一批动态被插两遍。 */
    private val loadingMore = AtomicBoolean(false)

    /** 是否已经发起过首屏请求：只有第一次拿不到用户信息才按「用户不存在」关页，重试时不能关。 */
    private var firstLoadTried = false

    companion object {
        fun newInstance(mid: Long): UserDynamicFragment {
            val fragment = UserDynamicFragment()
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

        // 视图重建：上一轮的列表、游标和 adapter 都不再有人看，先清掉
        // （失败空态要按「数据没上屏」判断，不能拿上一轮留下的数据当有数据）
        dynamicList = ArrayList()
        adapter = null
        offset = 0
        bottom = false
        setOnLoadMoreListener { continueLoading() }
        // 注册下拉刷新：基类默认禁用且此前未注册，失败后只能退出重进；失败空态靠它重试
        setOnRefreshListener { loadFirstPage() }
        // 主页会预建全部页签；只有本页真正可见时才发首屏请求，避免与其它页签同秒并发。
        armInitialLoad { loadFirstPage() }
    }

    /**
     * 重拉第一页：首屏与下拉刷新都走这里。
     *
     * <p>这一轮的数据只进一个新 list，成功后才连同游标和 adapter 一起换上去：上一轮在途的翻页请求
     * 追加进的是它自己那个（已经没人看），天然作废；下拉刷新失败时上一批动态也还留在屏幕上。
     */
    private fun loadFirstPage() {
        val generation = ++loadGeneration
        // 第一次进页面拿不到用户信息按「用户不存在」关页（原有行为）；之后都是用户自己下拉重试，
        // 再拿不到（多半是风控）只能当加载失败，不然一次抖动就把页面关了
        val firstTry = !firstLoadTried
        firstLoadTried = true
        loadingMore.set(false)
        val list = ArrayList<Dynamic>()
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                val userInfo = UserInfoApi.getUserInfo(mid)
                if (userInfo == null) {
                    runOnUiThread {
                        if (generation != loadGeneration) return@runOnUiThread
                        if (firstTry) {
                            MsgUtil.showMsg(UiText.of("用户不存在"))
                            // 这里用 activity? 而不是 requireActivity()：回调是 post 到主线程的，
                            // 真正执行时 Fragment 可能已经 onDetach，requireActivity() 会抛 ISE
                            activity?.finish()
                        } else {
                            // 重试时拿不到（多半是风控）不能把页面关掉，按加载失败处理
                            loadFail()
                            if (dynamicList.isEmpty()) {
                                showEmptyView(getString(R.string.text_space_video_empty_failed))
                            }
                        }
                    }
                    return@run
                }
                Log.e("debug", "获取到用户信息")

                // 拉动态这段时间里视图可能已经被重建过一轮，旧的结果不许再写进新一轮的状态
                if (generation != loadGeneration) return@run

                var nextOffset = -1L
                var failed = false
                try {
                    nextOffset = DynamicApi.getDynamicList(list, 0, mid, null)
                    Log.e("debug", "获取到用户动态")
                } catch (e: Exception) {
                    failed = true
                    // 旧请求的异常不要弹给用户
                    if (generation == loadGeneration) loadFail(e)
                }

                if (generation != loadGeneration) return@run
                runOnUiThread {
                    // 回调是 post 到主线程的，真正执行时可能已经又刷新过一轮
                    if (generation != loadGeneration) return@runOnUiThread
                    if (failed) {
                        // 只有「数据没上屏」时才能换成失败空态：下拉刷新失败时数据还留着，
                        // 无条件 showEmptyView 会把 recyclerView 设成 GONE，一次网络抖动就让整页动态消失。
                        if (dynamicList.isEmpty()) {
                            showEmptyView(getString(R.string.text_space_video_empty_failed))
                        }
                        return@runOnUiThread
                    }
                    dynamicList = list
                    offset = nextOffset
                    bottom = (nextOffset == -1L)
                    val newAdapter = UserDynamicAdapter(requireContext(), list, userInfo)
                    adapter = newAdapter
                    setAdapter(newAdapter)
                    setRefreshing(false)
                    // 上一轮显示过失败空态的话要收起来，否则刷新成功后列表还是被空态盖着
                    hideEmptyView()
                }
            } catch (e: Exception) {
                // 首屏失败时 adapter 会一直是 null，后续翻页回调必须容忍 adapter 为空，见 continueLoading()
                if (generation == loadGeneration) loadFail(e)
                runOnUiThread {
                    if (generation != loadGeneration) return@runOnUiThread
                    if (dynamicList.isEmpty()) {
                        showEmptyView(getString(R.string.text_space_video_empty_failed))
                    }
                }
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun continueLoading() {
        // 连拖两次列表会并发两次翻页、拿同一个 offset，同一批动态被插两遍；这里只放行一个
        if (!loadingMore.compareAndSet(false, true)) return
        val generation = loadGeneration
        // 固定住这一轮追加到哪个 list：onViewCreated 可能在中途把 dynamicList 换掉
        val target = dynamicList
        CenterThreadPool.run {
            try {
                val list: MutableList<Dynamic> = ArrayList()
                val nextOffset = DynamicApi.getDynamicList(list, offset, mid, null)
                runOnUiThread {
                    // 视图已经重建过一轮、或下拉刷新已经把列表换成了新实例：这一页属于上一轮，丢掉
                    // （offset 不动，新一轮从头上拉）。插入位置是按 target 算的，target 不是 adapter
                    // 持有的那个实例时 notifyItemRangeInserted 会越界
                    if (generation != loadGeneration || target !== dynamicList) return@runOnUiThread
                    // 数据在主线程累加：adapter 持有的就是 dynamicList 这一个实例，
                    // 所以即使下面不通知 UI，数据也不会丢。
                    target.addAll(list)
                    offset = nextOffset
                    bottom = (offset == -1L)
                    // 26.10.16 线上 NPE(#43–#49，无 message) 就出在这句 adapter!! 上：
                    // 首屏加载失败时 onViewCreated 的 catch 只调了 loadFail()（已把刷新态复位）、
                    // adapter 从未被赋值，用户再拖动列表就会触发翻页，回调里 adapter!! 直接抛 NPE。
                    // 另外 view 已销毁时也不要再碰 UI（防止对已解绑的 RecyclerView 发通知）。
                    if (isAdded && view != null) {
                        adapter?.notifyItemRangeInserted(
                            // 第 0 位是用户信息头（UserDynamicAdapter.getItemViewType 把它算成
                            // cell_user_info，getItemCount 是 size + 1），所以插入位置要 +1
                            target.size - list.size + 1,
                            list.size
                        )
                    }
                }
            } catch (e: Exception) {
                // 旧请求的异常不要弹给用户，也不要回退页码（期间下拉刷新过的话，新一轮自己会收尾）
                if (generation == loadGeneration) loadFail(e)
            } finally {
                // 过期翻页不能替新一轮放行：新一轮的翻页可能正在途，放行会让两次翻页拿同一个 offset
                if (generation == loadGeneration) loadingMore.set(false)
                // 成功、失败、以及上面 UI 回调里的提前放弃都不能卡住刷新态，
                // 否则下拉/翻页会永久转圈（协议：加载完必须 setRefreshing(false)）。
                // 期间下拉刷新过的话不能关：新一轮的刷新指示器还转着，关早了会让翻页在刷新途中插进来
                if (generation == loadGeneration) setRefreshing(false)
            }
        }
    }

    fun onDynamicRemove(position: Int) {
        try {
            // 首屏失败时 adapter 可能为 null；位置也可能是旧的（动态已被删除）→ 保持原有吞异常行为
            adapter?.let { DynamicHolder.removeDynamicFromList(dynamicList, position, it) }
        } catch (ignored: Throwable) {
        }
    }
}
