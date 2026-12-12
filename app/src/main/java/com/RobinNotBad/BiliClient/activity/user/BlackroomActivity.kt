package com.RobinNotBad.BiliClient.activity.user

import android.content.Intent
import android.os.Bundle
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshMainActivity
import com.RobinNotBad.BiliClient.adapter.BlockedUserAdapter
import com.RobinNotBad.BiliClient.api.BlackroomApi
import com.RobinNotBad.BiliClient.model.BlockedUser
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 社区小黑屋（封禁公示）列表（26.12.12 新增，主菜单入口）。
 *
 * <h3>这一页是什么</h3>
 * B 站网页版「小黑屋」在手表端没有入口，而它讲的是社区里真实发生的处罚（谁因为什么被
 * 封了几天），属于内容型栏目而不是个人数据。这一页拉 `GET x/credit/blocked/list`
 * （出处：bilibili-API 公开快照 `docs/blackroom/banlist.md`），每页最多 10 条，匿名可调；
 * 点一行进 [BlackroomDetailActivity] 看裁决正文。
 *
 * <h3>为什么用 RefreshMainActivity</h3>
 * 它是**一级菜单页**（经 `InstanceActivity`）：顶栏点击换成「打开菜单」、图标是朝下的箭头，
 * 与「热门 / 时间线 / 搜索」这些主菜单入口一致。这里不能用 [com.RobinNotBad.BiliClient.activity.base.RefreshListActivity]
 * ——那是二级页，而且它不是 `InstanceActivity` 的子类，`MenuActivity.btnNames` 的类型
 * （`Class<out InstanceActivity>`）直接不认它。
 *
 * <h3>翻页</h3>
 * 接口没有 `has_more`，靠「本页不满 10 条」或「一条都没解析出来」判到底，与
 * `FollowApi.getBlackList` 同一套口径（见 [BlackroomApi.getBlockedList]）。
 */
class BlackroomActivity : RefreshMainActivity() {

    private val blockedList = ArrayList<BlockedUser>()
    private var adapter: BlockedUserAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(getString(R.string.pagename_blackroom))
        emptyView?.text = getString(R.string.blackroom_empty)

        setOnRefreshListener { loadPage(1, refresh = true) }
        setOnLoadMoreListener { page -> loadPage(page, refresh = false) }
        loadPage(1, refresh = true)
    }

    /**
     * 拉一页公示。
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
            val batch = ArrayList<BlockedUser>()
            var end = false
            var error: Exception? = null
            try {
                end = BlackroomApi.getBlockedList(page, batch) == 1
            } catch (e: Exception) {
                error = e
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                setRefreshing(false)
                if (error != null) {
                    if (page <= 1) {
                        loadFail(error)
                        emptyView?.text = getString(R.string.blackroom_empty)
                        showEmptyView()
                    } else {
                        // 后续页失败只是这一页没拿到，列表保持原样、提示一句即可
                        MsgUtil.err(getString(R.string.text_load_failed), error)
                    }
                    return@runOnUiThread
                }

                if (refresh) blockedList.clear()
                val start = blockedList.size
                blockedList.addAll(batch)
                bottom = end
                if (adapter == null) {
                    adapter = BlockedUserAdapter(this, blockedList) { user ->
                        startActivity(
                            Intent(this, BlackroomDetailActivity::class.java)
                                .putExtra("id", user.id)
                                .putExtra("title", user.name)
                        )
                    }
                    setAdapter(adapter!!)
                } else if (start == 0) {
                    // 第一页（或刷新后）直接重画，后面的页只插新增部分
                    adapter?.notifyDataSetChanged()
                } else {
                    adapter?.notifyItemRangeInserted(start, batch.size)
                }
                if (blockedList.isEmpty()) {
                    emptyView?.text = getString(R.string.blackroom_empty)
                    showEmptyView()
                } else {
                    hideEmptyView()
                }
            }
        }
    }
}
