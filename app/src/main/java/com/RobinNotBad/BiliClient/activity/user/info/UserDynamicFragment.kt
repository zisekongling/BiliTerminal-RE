package com.RobinNotBad.BiliClient.activity.user.info

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.View

import androidx.annotation.NonNull

import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.adapter.dynamic.DynamicHolder
import com.RobinNotBad.BiliClient.adapter.dynamic.UserDynamicAdapter
import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.Dynamic
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import java.util.concurrent.atomic.AtomicBoolean

class UserDynamicFragment : RefreshListFragment() {

    private var mid: Long = 0
    private var dynamicList: ArrayList<Dynamic> = ArrayList()
    private var adapter: UserDynamicAdapter? = null

    /** 翻页游标：工作线程读、UI 线程写，用 @Volatile 保证 32 位设备上不会读到撕裂的半截值。 */
    @Volatile
    private var offset: Long = 0

    /**
     * 视图重建世代：每次 [onViewCreated] 自增。
     *
     * <p>要它是因为「谁先回来谁说了算」并不成立：从详情页退回、旋转屏幕、被系统回收后重进，
     * [onViewCreated] 都会重来一遍，而上一轮启动的请求还在飞。没有世代标记时，旧请求回来会拿
     * 它的结果去改新一轮的状态（写 offset、setAdapter），表现为翻页丢内容或列表突然被顶回去。
     */
    @Volatile
    private var loadGeneration = 0

    /** 翻页是否在途：连拖两次列表会拿同一个 offset 发两次请求，同一批动态被插两遍。 */
    private val loadingMore = AtomicBoolean(false)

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

        // 列表换成一个新实例：这一轮的数据只进这个 list，上一轮在途的请求追加进的是它自己那个
        // （已经没人看），天然作废。offset 同时归零——列表都清空了还从旧游标接着拉，
        // 前面的动态就永远补不回来了。
        val list = ArrayList<Dynamic>()
        dynamicList = list
        offset = 0
        bottom = false
        val generation = ++loadGeneration
        loadingMore.set(false)
        setOnLoadMoreListener { continueLoading() }

        CenterThreadPool.run {
            try {
                val userInfo = UserInfoApi.getUserInfo(mid)
                if (userInfo == null) {
                    runOnUiThread {
                        MsgUtil.showMsg(UiText.of("用户不存在"))
                        // 这里用 activity? 而不是 requireActivity()：回调是 post 到主线程的，
                        // 真正执行时 Fragment 可能已经 onDetach，requireActivity() 会抛 ISE
                        activity?.finish()
                    }
                    return@run
                }
                Log.e("debug", "获取到用户信息")

                // 拉动态这段时间里视图可能已经被重建过一轮，旧的结果不许再写进新一轮的状态
                if (generation != loadGeneration) return@run

                try {
                    offset = DynamicApi.getDynamicList(list, offset, mid, null)
                    bottom = (offset == -1L)
                    Log.e("debug", "获取到用户动态")
                } catch (e: Exception) {
                    loadFail(e)
                }

                if (generation != loadGeneration) return@run
                if (isAdded) {
                    val newAdapter = UserDynamicAdapter(requireContext(), list, userInfo)
                    adapter = newAdapter
                    setAdapter(newAdapter)
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                // 首屏失败时 adapter 会一直是 null（本页没有重试入口），
                // 后续翻页回调必须容忍 adapter 为空，见 continueLoading()
                loadFail(e)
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
                    // 视图已经重建过一轮：这一页属于上一轮，丢掉（offset 不动，新一轮从头上拉）
                    if (generation != loadGeneration) return@runOnUiThread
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
                loadFail(e)
            } finally {
                loadingMore.set(false)
                // 成功、失败、以及上面 UI 回调里的提前放弃都不能卡住刷新态，
                // 否则下拉/翻页会永久转圈（协议：加载完必须 setRefreshing(false)）
                setRefreshing(false)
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