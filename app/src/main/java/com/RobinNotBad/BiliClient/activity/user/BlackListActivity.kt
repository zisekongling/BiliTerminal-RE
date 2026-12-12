package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.user.UserListAdapter
import com.RobinNotBad.BiliClient.api.FollowApi
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 黑名单页（26.12.12 新增，入口「我的 → 黑名单」）。
 *
 * <h3>这一页解决什么</h3>
 * 以前只有「拉黑」入口（私信会话设置、用户主页「更多」），**没有地方看自己拉黑了谁、也没法解除**——
 * 拉黑过一次就只能在网页版里翻。这一页把黑名单列出来，每行行尾一个「解除」。
 *
 * <h3>接口</h3>
 * 列表：`GET x/relation/blacks`（`pn` 从 1 开始、`ps` 上限 50），出处 bilibili-API 公开快照
 * `docs/user/relation.md`「查询黑名单明细」；解除：`POST x/relation/modify` 的 `act=6`
 * （同文档「操作用户关系」）。解除带 `re_src = 0`（不带该可选参数）——黑名单页不在快照的
 * `re_src` 取值表里，与其塞个对不上的值，不如不带。
 *
 * <h3>为什么复用 UserListAdapter</h3>
 * 黑名单的列表项和关注 / 粉丝是同一个「关系列表对象」（mid / uname / face / sign / attribute），
 * 行尾按钮也只需要一颗；[UserListAdapter] 的 `rowAction` 正是为这种「每行都有动作」的列表加的，
 * 不必再写一个几乎一样的适配器。
 */
class BlackListActivity : RefreshListActivity() {

    private val userList = ArrayList<UserInfo>()
    private var adapter: UserListAdapter? = null

    /** 正在解除的 mid：连点两下时后一下直接忽略。 */
    private val unblocking = HashSet<Long>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(UiText.of("黑名单"))
        emptyView?.text = getString(R.string.black_list_empty)

        setOnRefreshListener { loadPage(1, refresh = true) }
        setOnLoadMoreListener { page -> loadPage(page, refresh = false) }
        loadPage(1, refresh = true)
    }

    /**
     * 拉一页黑名单。
     *
     * @param refresh true = 第一页 / 下拉刷新（清空重来）；false = 翻下一页
     */
    private fun loadPage(page: Int, refresh: Boolean) {
        if (refresh) {
            // 下拉刷新时先把「已到底」放开，否则翻页监听会以为没数据了
            bottom = false
            setRefreshing(true)
        }
        CenterThreadPool.run {
            val batch = ArrayList<UserInfo>()
            var end = false
            var error: Exception? = null
            try {
                end = FollowApi.getBlackList(page, batch) == 1
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                onLoadComplete()
                setRefreshing(false)
                if (error != null) {
                    if (page <= 1) {
                        loadFail(error)
                        emptyView?.text = getString(R.string.black_list_empty)
                        showEmptyView()
                    } else {
                        // 后续页失败只是这一页没拿到，列表保持原样、提示一句即可
                        MsgUtil.err(getString(R.string.text_load_failed), error)
                    }
                    return@runOnUiThread
                }

                if (refresh) userList.clear()
                val start = userList.size
                userList.addAll(batch)
                bottom = end
                if (adapter == null) {
                    adapter = UserListAdapter(
                        this,
                        userList,
                        rowActionLabel = getString(R.string.black_list_unblock),
                        rowAction = { user -> confirmUnblock(user) }
                    )
                    setAdapter(adapter!!)
                } else if (start == 0) {
                    // 第一页（或刷新后）直接重画，后面的页只插新增部分
                    adapter?.notifyDataSetChanged()
                } else {
                    adapter?.notifyItemRangeInserted(start, batch.size)
                }
                if (userList.isEmpty()) {
                    emptyView?.text = getString(R.string.black_list_empty)
                    showEmptyView()
                } else {
                    hideEmptyView()
                }
            }
        }
    }

    /** 解除拉黑要确认一次：它会让对方重新能关注你 / 给你发私信。 */
    private fun confirmUnblock(user: UserInfo) {
        TerminalDialog.confirm(
            this,
            title = UiText.of("解除拉黑"),
            message = getString(R.string.black_list_unblock_confirm, user.name),
            confirmText = getString(R.string.black_list_unblock),
            confirmIsDanger = false
        ) { unblock(user) }.show()
    }

    /** 调 `x/relation/modify` 的 `act=6`；成功后把这一行从列表里去掉。 */
    private fun unblock(user: UserInfo) {
        if (!unblocking.add(user.mid)) return
        CenterThreadPool.run {
            var code = -1
            var error: Exception? = null
            try {
                code = UserInfoApi.relationModify(user.mid, UserInfoApi.RELATION_ACT_UNBLOCK)
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                unblocking.remove(user.mid)
                when {
                    error != null -> {
                        report(error)
                        MsgUtil.showMsg(UiText.of(getString(R.string.black_list_unblock_failed)))
                    }
                    code == 0 -> {
                        val index = userList.indexOfFirst { it.mid == user.mid }
                        if (index >= 0) {
                            userList.removeAt(index)
                            adapter?.notifyItemRemoved(index)
                        }
                        MsgUtil.showMsg(UiText.of(getString(R.string.black_list_unblocked, user.name)))
                        if (userList.isEmpty()) {
                            emptyView?.text = getString(R.string.black_list_empty)
                            showEmptyView()
                        }
                    }
                    else -> MsgUtil.showMsg(UiText.of(UserInfoApi.relationErrorMsg(code)))
                }
            }
        }
    }
}
