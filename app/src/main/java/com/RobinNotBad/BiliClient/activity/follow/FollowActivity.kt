package com.RobinNotBad.BiliClient.activity.follow

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshMainActivity
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「关注」页（反馈 #513）：关注 UP 直接投稿的视频。
 *
 * 与「动态」并存、互不影响：动态页是混排的动态流，本页只要视频投稿——
 * 过滤口径在 [com.RobinNotBad.BiliClient.api.FollowFeedPolicy]，接口复用动态流（type=video），
 * 顺序与游标都沿用动态流的，翻页判据也在 FollowFeedPolicy 里。
 *
 * 列表用全应用统一的 [VideoCardAdapter]：点击进视频详情 / 播放、长按弹操作菜单，
 * 行为与推荐、热门等视频列表完全一致，本页不覆盖任何点击回调。
 */
class FollowActivity : RefreshMainActivity() {

    override val appearancePageId: String = "home.follow"

    companion object {
        /** 一整页都被过滤掉（广告等）时最多替用户连翻几页，超过就停手，避免空转。 */
        private const val MAX_EMPTY_PAGES = 3
    }

    /** adapter 持有的是这个引用本身，刷新 / 追加都在它上面改 */
    private val videoList = ArrayList<VideoCard>()
    private var videoAdapter: VideoCardAdapter? = null

    /** 动态流游标；空串表示第一页（请求时不带 offset）。 */
    private var cursor: String = ""

    /** 请求代际：每发一次请求 +1，回来时对不上说明期间又刷过，这份结果直接丢掉。 */
    private var requestSerial = 0

    /** 连续拿到整页空结果（但接口说还有下一页）的次数。 */
    private var emptyStreak = 0

    /** 当前停在「请先登录」空态；从登录页回来时靠它决定要不要自动重载。 */
    private var notLogin = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setMenuClick()
        setPageName(getString(R.string.pagename_follow))
        recyclerView.setHasFixedSize(true)

        setOnRefreshListener { refresh() }
        setOnLoadMoreListener { loadPage(false) }
        setOnEmptyRetry { refresh() }

        refresh()
    }

    override fun onResume() {
        super.onResume()
        // 之前停在「请先登录」，用户去登录完回来：自动恢复，不用手动下拉
        if (notLogin && isLoggedIn()) refresh()
    }

    private fun isLoggedIn(): Boolean =
        SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) != 0L

    /** 下拉刷新：游标回到第一页，旧内容先清掉。 */
    @SuppressLint("NotifyDataSetChanged")
    private fun refresh() {
        // 从登录页回来（onResume）走这条路时没人把转圈亮起来，这里统一点亮，并顺带挡住上滑加载
        setRefreshing(true)
        cursor = ""
        bottom = false
        emptyStreak = 0
        if (videoList.isNotEmpty()) {
            videoList.clear()
            videoAdapter?.notifyDataSetChanged()
        }
        loadPage(true)
    }

    /** 拉一页。[refresh] 为 true 时这一页回来要整表重绘。 */
    private fun loadPage(refresh: Boolean) {
        if (!ensureLoggedIn()) return

        val serial = ++requestSerial
        val requestCursor = cursor
        CenterThreadPool.run {
            try {
                val list = ArrayList<VideoCard>()
                val next = DynamicApi.getFollowVideoList(list, requestCursor)
                runOnUiThread { onPageLoaded(serial, list, next, refresh) }
            } catch (e: Exception) {
                runOnUiThread {
                    if (serial != requestSerial || isFinishing) return@runOnUiThread
                    loadFail(e)
                    // 列表还是空的就把「点我重试」亮出来，不然用户只看到一条 toast
                    if (videoList.isEmpty()) showRetryEmpty()
                }
            }
        }
    }

    private fun onPageLoaded(serial: Int, list: List<VideoCard>, next: String?, refresh: Boolean) {
        if (serial != requestSerial || isFinishing) return

        cursor = next ?: ""
        bottom = next == null

        val start = videoList.size
        videoList.addAll(list)
        val adapter = videoAdapter
        if (adapter == null) {
            videoAdapter = VideoCardAdapter(this, videoList)
            setAdapter(videoAdapter!!)
        } else if (refresh) {
            adapter.notifyDataSetChanged()
        } else if (list.isNotEmpty()) {
            adapter.notifyItemRangeInserted(start, list.size)
        }

        if (videoList.isEmpty()) showRetryEmpty() else hideEmptyView()

        if (list.isEmpty() && next != null) {
            // 这一页全被过滤掉了但后面还有：替用户接着翻。列表空着时滚不动，
            // 触发不了上滑加载，不接着翻的话页面会一直停在「啥都木有」。
            if (emptyStreak < MAX_EMPTY_PAGES) {
                emptyStreak++
                loadPage(false)
                return
            }
            // 连翻几页都是空的：先当到底处理，留给用户下拉刷新
            bottom = true
        } else {
            emptyStreak = 0
        }
        setRefreshing(false)
    }

    /**
     * 没登录就不请求（动态流会直接回 -101）：把列表清掉，给一个点一下就能去登录的空态。
     *
     * @return true 可以继续请求；false 已经处理完空态
     */
    @SuppressLint("NotifyDataSetChanged")
    private fun ensureLoggedIn(): Boolean {
        if (isLoggedIn()) {
            notLogin = false
            return true
        }
        requestSerial++ // 作废还在路上的请求，免得它回来把空态盖掉
        notLogin = true
        bottom = true
        if (videoList.isNotEmpty()) {
            videoList.clear()
            videoAdapter?.notifyDataSetChanged()
        }
        showLoginEmpty()
        setRefreshing(false)
        return false
    }

    /** 空态：点一下重试。 */
    private fun showRetryEmpty() {
        setOnEmptyRetry { refresh() }
        showEmptyView()
    }

    /** 空态：还没有登录，点一下去登录页。 */
    private fun showLoginEmpty() {
        emptyView?.let { view ->
            view.text = getString(R.string.text_follow_need_login)
            view.isClickable = true
            view.setOnClickListener { startActivity(Intent(this, LoginActivity::class.java)) }
        }
        showEmptyView()
    }
}
