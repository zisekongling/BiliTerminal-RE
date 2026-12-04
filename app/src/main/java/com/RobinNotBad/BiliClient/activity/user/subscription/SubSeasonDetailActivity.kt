package com.RobinNotBad.BiliClient.activity.user.subscription

import android.os.Bundle
import android.util.Log
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.SubscriptionApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.player.CollectionResumePolicy
import com.RobinNotBad.BiliClient.player.CollectionResumeStore
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.SubscriptionPillPolicy
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.subscriptionErrorText
import com.RobinNotBad.BiliClient.util.view.TopbarActions

/**
 * 订阅的合集详情：一个 season_id 下的视频列表。
 *
 * <p>为什么不是 CollectionInfoActivity：那个页面读的是「视频所属的 UP 主合集」
 * （ugc_season，从 aid 反查），而订阅的合集是独立的 season_id，
 * 只能走 [SubscriptionApi.getSeasonVideos]（x/space/fav/season/list）。
 *
 * <p>翻页判定优先用接口给的 info.media_count：到底了就不再发请求；
 * 接口没给总数（返回 0）时退化成「本页不满 20 条即到底」。
 *
 * <p>「上次看到」（反馈 #324）：这一页原来完全没有续播记忆，用户从订阅进去每次都要自己找
 * 上次那一集。现在与 UP 主合集详情页同一套口径——点开哪一集就记哪一集，重新进来时标题前标
 * 「[上次看到]」并滚到那一行。记录键带订阅专用的前缀（见 [CollectionResumeStore.keyForSubscription]），
 * 免得与 ugc_season.id 数值相同时互相读串。
 *
 * <p>顶栏订阅胶囊（反馈：我的订阅 → 点进合集，顶栏空着没有「已订阅」）：订阅列表里绝大多数
 * 条目是合集而不是收藏夹，用户点进来的其实是这一页——而这一页原来只有列表、没有任何订阅入口，
 * 与收藏夹页（media_id 那条路）不一致。现在两页同一套口径，见 [setupSubscribeBar]。
 */
class SubSeasonDetailActivity : RefreshListActivity() {

    private var adapter: VideoCardAdapter? = null
    private var videoList = ArrayList<VideoCard>()
    private var seasonId = 0L
    private var total = 0

    /** 顶栏的订阅胶囊；null 表示这一页不给入口（未登录或 seasonId 无效）。 */
    private var subToggle: TextView? = null

    /** 当前是否已订阅这个合集；查不到状态时为 false——显示「订阅」，点击时由服务端二次校验。 */
    private var isSubscribed = false

    /** 当前画着「[上次看到]」的那一条 aid；0 表示没有。用来判断回前台时目标有没有变。 */
    private var resumeAid = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        seasonId = intent.getLongExtra("seasonId", 0)
        val title = intent.getStringExtra("title").orEmpty()
        total = intent.getIntExtra("mediaCount", 0)
        setPageName(title.ifEmpty { getString(R.string.pagename_subscription_season) })

        if (seasonId == 0L) {
            showEmptyView()
            setRefreshing(false)
            return
        }

        setOnEmptyRetry { loadFirstPage() }
        setOnRefreshListener { loadFirstPage() }
        setOnLoadMoreListener { continueLoading(it) }
        setupSubscribeBar()
        loadFirstPage()
    }

    /**
     * 从播放器退回来时重算「上次看到」。
     *
     * 不在 onCreate 里一次算完的原因：那一集是**离开这一页之后**才看的，记录在播放器里写；
     * 只有回到这里重算才对得上。目标没变就什么都不做——重算要读 SharedPreferences，
     * 值没变时重绑一遍只会让列表闪一下并丢掉滚动位置。
     */
    override fun onResume() {
        super.onResume()
        if (seasonId <= 0L || videoList.isEmpty()) return
        val target = resolveResumeAid()
        if (target == resumeAid) return
        resumeAid = target
        adapter?.resumeAid = target
        adapter?.notifyDataSetChanged()
        scrollToResumePosition()
    }

    /**
     * 顶栏的订阅胶囊，与收藏夹页（[com.RobinNotBad.BiliClient.activity.user.favorite.FavoriteVideoListActivity]）
     * 同一套口径。
     *
     * <p>显隐只由 [SubscriptionPillPolicy.shouldShowPill] 决定：未登录、seasonId 无效才不给入口。
     * **状态查不到不藏胶囊**（26.12.04 收藏夹页那轮的口径）——退回「订阅」态让用户点一下拿服务端
     * 提示，比顶栏空着好；位置与圆屏/方屏差异全部交给 [TopbarActions]。
     */
    private fun setupSubscribeBar() {
        val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
        if (!SubscriptionPillPolicy.shouldShowPill(seasonId, mid)) {
            Log.i("SubscribeBar", "不显示订阅入口：seasonId=$seasonId mid=$mid")
            return
        }

        subToggle = findViewById<TextView>(R.id.btn_sub).also { pill ->
            pill.text = getString(R.string.text_sub_toggle_loading)
            TopbarActions.showPill(this, pill) { onToggleSubscribe() }
        }

        CenterThreadPool.run {
            try {
                val res = SubscriptionApi.getSeasonFavState(seasonId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    isSubscribed = SubscriptionPillPolicy.isSubscribed(res.first, res.second)
                    if (res.first != 0) {
                        Log.w(
                            "SubscribeBar",
                            "合集订阅状态查询失败 code=${res.first} seasonId=$seasonId"
                        )
                    }
                    updateSubToggle()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    Log.w("SubscribeBar", "合集订阅状态查询异常 seasonId=$seasonId", e)
                    isSubscribed = false
                    updateSubToggle()
                }
            }
        }
    }

    private fun updateSubToggle() {
        TopbarActions.setSubscribed(this, subToggle, isSubscribed)
    }

    private fun onToggleSubscribe() {
        if (isSubscribed) {
            TerminalDialog.confirm(
                context = this,
                title = getString(R.string.pagename_dialog),
                message = getString(R.string.msg_sub_confirm_unsub_season),
                onConfirm = { doSubscribeAction(false) }
            ).show()
        } else {
            doSubscribeAction(true)
        }
    }

    /**
     * 订阅 / 取消订阅这个合集。
     *
     * <p>取消成功后**不关掉这一页**：用户可能只是想退订再接着看这个合集的视频，直接退出会把人
     * 踢回订阅列表，还会丢掉「上次看到」的滚动位置。订阅列表下次刷新时自然就不再有这一条。
     */
    private fun doSubscribeAction(subscribe: Boolean) {
        val toggle = subToggle ?: return
        toggle.isEnabled = false
        CenterThreadPool.run {
            try {
                val code = if (subscribe) {
                    SubscriptionApi.subscribeSeason(seasonId)
                } else {
                    SubscriptionApi.cancelSeasonSubscription(seasonId)
                }
                runOnUiThread {
                    toggle.isEnabled = true
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (code == 0) {
                        isSubscribed = subscribe
                        updateSubToggle()
                        MsgUtil.showMsg(
                            getString(
                                if (subscribe) R.string.msg_sub_subscribed
                                else R.string.msg_subscription_cancelled
                            )
                        )
                    } else {
                        MsgUtil.showMsg(subscriptionErrorText(code))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { toggle.isEnabled = true }
                report(e)
            }
        }
    }

    private fun loadFirstPage() {
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                val newList = ArrayList<VideoCard>()
                val code = fetch(1, newList)
                if (isFinishing || isDestroyed) return@run
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (code != 0) {
                        MsgUtil.showMsg(subscriptionErrorText(code))
                        showEmptyView()
                        setRefreshing(false)
                        return@runOnUiThread
                    }
                    page = 1
                    videoList = newList
                    bottom = isEnd(newList.size)
                    // 列表换了，标记也要跟着重算：旧 adapter 上的 resumeAid 属于旧列表
                    resumeAid = resolveResumeAid()
                    // 与收藏夹列表一致：换整份 list + 新 adapter，避免挂着的旧 list 被后台改写
                    val newAdapter = VideoCardAdapter(this@SubSeasonDetailActivity, videoList)
                    newAdapter.resumeAid = resumeAid
                    newAdapter.onItemClickListener = { _, card ->
                        // 点开就算「上次看到这一集」（与 UP 主合集详情页同一口径：那里点卡片时就记）。
                        // 记在这里而不是播放器里：播放器拿不到订阅的 season_id。
                        CollectionResumeStore.saveSubscription(seasonId, card.aid)
                        TerminalContext.getInstance().enterVideoDetailPage(this, card.aid, card.bvid, "video")
                    }
                    adapter = newAdapter
                    setAdapter(newAdapter)
                    scrollToResumePosition()
                    if (videoList.isEmpty()) showEmptyView() else hideEmptyView()
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                if (isFinishing || isDestroyed) return@run
                loadFail(e)
            }
        }
    }

    private fun continueLoading(page: Int) {
        CenterThreadPool.run {
            try {
                val added = ArrayList<VideoCard>()
                val code = fetch(page, added)
                if (isFinishing || isDestroyed) return@run
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (code != 0) {
                        this.page--
                        onLoadComplete()
                        setRefreshing(false)
                        MsgUtil.showMsg(subscriptionErrorText(code))
                        return@runOnUiThread
                    }
                    val lastSize = videoList.size
                    videoList.addAll(added)
                    bottom = isEnd(videoList.size)
                    if (added.isNotEmpty()) adapter?.notifyItemRangeInserted(lastSize, added.size)
                    onLoadComplete()
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                if (isFinishing || isDestroyed) return@run
                loadFail(e)
            }
        }
    }

    /** 拉一页，顺带把接口返回的总集数同步到 [total]。 */
    private fun fetch(page: Int, out: ArrayList<VideoCard>): Int {
        val result = SubscriptionApi.getSeasonVideos(seasonId, page, out)
        if (result.first == 0 && result.second > 0) total = result.second
        return result.first
    }

    /**
     * 该标（并滚到）哪一集。
     *
     * fromAid 传 0 而不是第一条：这个页面没有「入口视频」这种东西（从订阅列表点进来只知道
     * season_id），记录缺失或被校验否掉时就该什么都不标、不滚——随手滚到第一条会像是
     * 「刚看的」，比不滚更误导。
     */
    private fun resolveResumeAid(): Long = CollectionResumePolicy.resolveTargetAid(
        fromAid = 0L,
        seasonId = seasonId,
        record = CollectionResumeStore.readSubscription(seasonId),
        memberAids = videoList.map { it.aid }
    )

    /** 把「上次看到」那一行滚进视野；没有（或已不在列表里）就保持默认的顶部位置。 */
    private fun scrollToResumePosition() {
        val current = adapter ?: return
        val position = current.positionOfAid(current.resumeAid)
        if (position < 0) return
        recyclerView.layoutManager?.scrollToPosition(position)
    }

    /**
     * 是否到底。
     *
     * 有总数时按总数判断（接口可能把本页填满但总数已到）；没有总数时按「本页不满一页」判断。
     * 两个判据都可能偏一个：media_count 与 medias 偶尔不一致（失效视频被剔除），
     * 所以判到底宁可早一页也别晚一页——晚一页的表现是「没有更多了」之后还在发请求。
     */
    private fun isEnd(size: Int): Boolean {
        if (total > 0) return size >= total
        // 空列表必须判到底，否则滚动监听会一直触发翻页（0 % 20 == 0）
        return size == 0 || size % SubscriptionApi.PS != 0
    }
}
