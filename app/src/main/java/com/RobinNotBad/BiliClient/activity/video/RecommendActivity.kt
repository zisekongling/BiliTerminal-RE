package com.RobinNotBad.BiliClient.activity.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshMainActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.AppRecommendApi
import com.RobinNotBad.BiliClient.api.FeedbackApi
import com.RobinNotBad.BiliClient.api.RecommendApi
import com.RobinNotBad.BiliClient.api.RecommendTasteApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardGrid
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomGridManager
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.RecommendBatchPolicy
import com.RobinNotBad.BiliClient.util.RecommendPagePolicy
import com.RobinNotBad.BiliClient.util.RecommendPagePolicy.FIRST_PAGE
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.recommend.BlockedKeywordStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendBatchStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendCursorPolicy
import com.RobinNotBad.BiliClient.util.recommend.RecommendDedupStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendFilter
import com.RobinNotBad.BiliClient.util.recommend.RecommendLockSessions
import com.RobinNotBad.BiliClient.util.recommend.RecommendLockStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendMixer
import com.RobinNotBad.BiliClient.util.recommend.RecommendPrefs
import com.RobinNotBad.BiliClient.util.recommend.RecommendRerank
import com.RobinNotBad.BiliClient.util.recommend.RecommendSource
import com.RobinNotBad.BiliClient.util.recommend.RecommendSourcePolicy
import com.RobinNotBad.BiliClient.util.recommend.RecommendTasteProfile
import com.RobinNotBad.BiliClient.util.recommend.RecommendTasteSignal
import com.RobinNotBad.BiliClient.util.recommend.RecommendTasteStore
import kotlin.random.Random

//推荐页面
//2023-07-13
//26.11.06 批次 3（task-16）：补上分页游标（ps + fresh_idx），
//否则「参数不变 → 服务端返回同一批」会让下拉加载更多变成重复追加。
//26.11.21（反馈 #248）：下拉刷新不再把 fresh_idx 归 1——同一进程里 uniq_id 不变，
//参数一样就返回同一批（实测 30/30 条 bvid 与顺序一致），刷新等于白刷。
//改成把游标往后跳一段（RecommendPagePolicy.refreshPage）；同时按 bvid +（UP、标题）双重判重。
//26.11.07：游标保留，但本页按**无底流**处理——不再判「到底」、不再置 bottom。
//原因：26.11.06 的到底判据拿「过滤掉广告/番剧卡之后的可用条数」跟「请求页大小」比，
//一页 20 条里只要有一张非 av 卡就判成到底；父类收到 bottom = true 后会弹
//「没有更多了」，并让滚动监听里的 !bottom 守卫永久拦住翻页。

class RecommendActivity : RefreshMainActivity() {

    private var videoCardList: MutableList<VideoCard>? = null
    private var videoCardAdapter: VideoCardAdapter? = null
    private var firstRefresh = true
    private lateinit var lockSession: RecommendLockSessions.Session
    private var recommendationLocked = false
    private var lockRestorePending = false
    private var lockWritePending = false
    private var lockClearPending = false
    private var lockActivation: RecommendLockStore.Activation? = null

    /**
     * 首屏第一批卡片真正上屏后，只报一次 [reportFullyDrawn]。
     *
     * 系统日志里 `Displayed` 是首帧（TTID），`Fully drawn` 才是「用户真看到内容」（TTFD）；
     * 两者的差就是「点开之后干等的那几秒」。量它才能证明启动优化到底有没有生效：
     * `adb shell am start -W` 的 TotalTime 对应 TTID，logcat 的 `Fully drawn` 对应这里。
     */
    private var fullyDrawnReported = false

    /**
     * 这一批数据落地后是否要回到列表顶部（控制台反馈 #349）。
     *
     * 刷新会把列表清空重填，而「回到上一批」卡片又占着第 0 项：只靠 notifyItem* 的范围通知，
     * RecyclerView 会沿用原来的锚点，滚动位置不保证落回顶部。所以刷新时置位，等这批数据
     * 真的上屏（且卡片已放回第 0 项）之后再显式 scrollToPosition(0)。
     * 翻页（加载更多）不置位，否则用户往下滑着滑着会被拽回顶部。
     */
    private var scrollToTopOnNextBatch = false
    private var freshType = RecommendPagePolicy.DEFAULT_FRESH_TYPE
    private val loadedBvids = mutableSetOf<String>()

    /** 「同 UP + 同标题」的二次判重键，见 [RecommendPagePolicy.titleKey]。 */
    private val loadedTitles = mutableSetOf<String>()

    /** 下一页要请求的页码（对应接口的 fresh_idx）；下拉刷新时归 1。 */
    private var nextPage = FIRST_PAGE

    /**
     * APP 推荐流（app.bilibili.com）的游标：接口是「上一批最后一条的 idx」，跟网页源的
     * fresh_idx 完全是两套东西，所以单独存一份。下拉刷新时归 [AppRecommendApi.CURSOR_START]。
     */
    @Volatile
    private var appCursor: String = AppRecommendApi.CURSOR_START

    /**
     * 当前列表最后几张卡片的 upMid（滑动窗口，最多 [RecommendRerank.RECENT_WINDOW] 个）。
     *
     * 只在开了「X 式重排」时有用：重排是**一批一批**做的，靠它把「上一批最后一个 UP」
     * 带到下一批的惩罚里，否则同一批末尾与下一批开头仍可能连着同一个 UP。
     */
    private val recentUpMids = ArrayDeque<Long>()

    /** 正在请求时不再接受新的加载请求，避免快速滑动把同一页连请求两次。 */
    @Volatile
    private var loading = false

    /**
     * 刷新代数：刷新/重进页面时 +1，旧请求的回调发现代数不匹配就丢弃。
     *
     * 场景：下拉刷新时上一次「加载更多」还没回来，两者都会写列表；
     * 不判代数就会出现「刷新后的第 1 页」被「旧的第 N 页」追加在后面。
     */
    @Volatile
    private var loadGeneration = 0

    /**
     * 上一次刷新前那一批（「回到上一批」卡片的数据源，控制台反馈 #311）。
     *
     * 只留一份：换回去之后就清掉，卡片随之消失；下次下拉刷新会把「换回去那一批」存成新的上一批。
     * 落盘在 [RecommendBatchStore]，应用重启后仍然点得回来。
     */
    private var previousBatch: RecommendBatchStore.Snapshot? = null

    /**
     * 本页是否已产生新的「上一批」快照或已消费恢复行。
     * 为 true 后，冷启动异步读盘的迟到结果不得覆盖 [previousBatch] 或重新插回顶部卡片。
     */
    @Volatile
    private var previousBatchSettled = false

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockSession = RecommendLockStore.open(AccountManager.getCurrentMid())
        nextPage = RecommendPagePolicy.lastSessionWebPage(lockSession.owner)
        setMenuClick()

        setOnRefreshListener { refreshRecommend() }
        setOnLoadMoreListener { addRecommend() }
        // 空数据时可点击重试，而不是只能退出重进
        setOnEmptyRetry { if (recommendationLocked) addRecommend() else refreshRecommend() }

        setPageName(UiText.of("推荐"))

        // 「还原B站」档下本页是唯一的网格页（其余列表仍是横向卡）：列数按屏宽自适应，
        // 顶部「回到上一批」卡片靠 spanSizeLookup 占满整行。其它档位这里什么都不做。
        applyVideoCardGridStyle()

        recyclerView.setHasFixedSize(true)

        // 上一批存档不阻塞首屏推荐请求：热命中直接取，冷启动交后台读取，
        // 迟到结果仅在页面仍存活且未被本页刷新/恢复覆盖时补插顶部卡片。
        val coldLoadSeq = if (RecommendBatchStore.isCacheInitialized()) {
            previousBatch = RecommendBatchStore.peekCached()
            previousBatchSettled = true
            false
        } else {
            true
        }

        // 教程（推荐页引导 + 主题说明）改由 BaseActivity 按 Tutorials 注册表集中触发

        if (RecommendLockStore.hasSnapshot(this, lockSession)) {
            lockRestorePending = true
            RecommendLockStore.load(this, lockSession) { snapshot ->
                runOnUiThread {
                    if (!ownsRecommendationSession()) return@runOnUiThread
                    lockRestorePending = false
                    if (snapshot == null) refreshRecommend() else restoreLockedBatch(snapshot)
                }
            }
        } else {
            refreshRecommend()
        }

        if (coldLoadSeq) {
            RecommendBatchStore.loadAsync(this) { loaded ->
                runOnUiThread { applyColdLoadedBatch(loaded) }
            }
        }
    }

    /**
     * 按「还原B站」档把本页换成网格布局（26.12.10）。
     *
     * 只在 [CardStyle.isBili] 时动手：其它档位保持父类给的线性/横屏网格，与改动前完全一致。
     * 单列（手表这类窄屏）时**不换管理器**——线性列表和单列网格的排版不差，少一层替换更稳。
     *
     * 注意 GridLayoutManager 是 LinearLayoutManager 的子类，父类滚动监听里
     * `layoutManager as LinearLayoutManager` 的强转因此仍然安全。
     */
    private fun applyVideoCardGridStyle() {
        if (!CardStyle.isBili()) return
        val spanCount = VideoCardGrid.spanCount(screenWidthDp())
        if (spanCount <= 1) return
        val gridManager = CustomGridManager(this, spanCount)
        gridManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                // 顶部「回到上一批」卡片横跨整行，其余每张卡占一格。
                // 首屏刷新是异步的，查 span 时适配器可能还没建，此时按「没有顶部卡片」算。
                val adapter = videoCardAdapter
                return if (adapter != null && adapter.isTopRowPosition(position)) spanCount else 1
            }
        }
        recyclerView.layoutManager = gridManager
    }

    /**
     * 当前屏宽（dp）。
     *
     * 分屏/多窗口下 `screenWidthDp` 可能偏大，取不到（<= 0）时回落到实际像素 ÷ density。
     */
    private fun screenWidthDp(): Int {
        val fromConfig = resources.configuration.screenWidthDp
        if (fromConfig > 0) return fromConfig
        val density = resources.displayMetrics.density
        return if (density > 0) (resources.displayMetrics.widthPixels / density).toInt() else 0
    }

    // 26.10.04 批次 3（B5）：本页早已改用 notifyItemRangeRemoved/Inserted，
    // 原来的 @SuppressLint("NotifyDataSetChanged") 与两处 Log.e("debug") 都是残留，已清掉。
    private fun refreshRecommend() {
        if (!ownsRecommendationSession()) return
        if (lockRestorePending || recommendationLocked) {
            setRefreshing(false)
            if (recommendationLocked) MsgUtil.showMsg(getString(R.string.recommend_unlock_before_refresh))
            return
        }
        // 必须在游标重置、列表清空之前拍快照：清完再存只能存到空列表。
        rememberPreviousBatch()
        // 顶部卡片要在清空列表之前收起：它占着下标 0，先留着的会让后面的
        // notifyItemRangeRemoved 整体错一位，删掉的是最后一张卡片而不是范围。
        videoCardAdapter?.hideTopRow()
        freshType = RecommendPagePolicy.DEFAULT_FRESH_TYPE
        // 26.11.21（#248）：刷新要换一批，就不能退回第 1 页——接口对相同参数返回同一批，
        // 刷新退回 1 等于把刚才那批再拿一遍。往后跳一段随机步数，翻深后回绕并轮换 uniq_id。
        val plan = RecommendPagePolicy.planRefreshPage(
            nextPage,
            Random.nextInt(1, RecommendPagePolicy.REFRESH_STEP_MAX + 1)
        )
        if (plan.rotated) RecommendApi.rotateUniqId()
        nextPage = plan.nextPage
        RecommendPagePolicy.rememberSessionWebPage(lockSession.owner, nextPage)
        // 只清当前列表已上屏集合；跨刷新/跨会话的 1000 条去重记忆保留在 RecommendDedupStore 中
        loadedBvids.clear()
        loadedTitles.clear()
        // APP 源从首页重新开始：它退回游标 0 才叫「换一批」，接着往下翻只会接上刚才那批
        appCursor = AppRecommendApi.CURSOR_START
        recentUpMids.clear()
        // 兜底：本页不判到底，但父类的 bottom 可能是上一版本/别处留下的
        bottom = false
        ++loadGeneration
        // 上一轮请求即使还在飞，也已经被代数判据作废了；这里必须清掉 loading，
        // 否则刷新会被当成「正在加载」直接丢掉，转圈再也停不下来
        loading = false
        // 列表实例必须复用：VideoCardAdapter 持有的是同一个 list 引用，换实例会让 adapter 指向旧数据
        if (videoCardList == null) videoCardList = ArrayList()
        val last = videoCardList!!.size
        if (last > 0) {
            videoCardList!!.clear()
            videoCardAdapter?.notifyItemRangeRemoved(0, last)
        }
        // 列表清空后立刻把卡片放回去：刷新失败时页面是空的，这时更需要「回到上一批」。
        syncRestoreRow()

        // 刷新后必须停在顶部（反馈 #349）：由 addRecommend 在这批数据真正上屏后消费
        scrollToTopOnNextBatch = true
        addRecommend(OptionalFeatures.APP_RECOMMEND_SCENE_REFRESH)
    }

    private fun toggleRecommendationLock() {
        if (!ownsRecommendationSession() || lockWritePending) return
        if (recommendationLocked) {
            lockWritePending = true
            lockClearPending = true
            RecommendLockStore.clear(this, lockSession) { cleared ->
                runOnUiThread {
                    lockWritePending = false
                    lockClearPending = false
                    if (!ownsRecommendationSession()) return@runOnUiThread
                    if (cleared) {
                        recommendationLocked = false
                        lockActivation = null
                        syncRestoreRow()
                    } else {
                        persistLockedBatch()
                        MsgUtil.showMsg(getString(R.string.recommend_unlock_storage_failed))
                    }
                }
            }
            return
        }
        val snapshot = buildLockedSnapshot()
        if (snapshot == null || snapshot.cards.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.recommend_lock_empty))
            return
        }
        recommendationLocked = true
        lockWritePending = true
        syncRestoreRow()
        val activation = RecommendLockStore.Activation()
        lockActivation = activation
        RecommendLockStore.save(this, lockSession, snapshot, activation) { saved ->
            runOnUiThread {
                lockWritePending = false
                if (!ownsRecommendationSession()) return@runOnUiThread
                if (!saved) {
                    recommendationLocked = false
                    lockActivation = null
                    syncRestoreRow()
                    MsgUtil.showMsg(getString(R.string.recommend_lock_storage_failed))
                }
            }
        }
    }

    private fun buildLockedSnapshot(): RecommendBatchStore.Snapshot? {
        val cards = videoCardList ?: return null
        return RecommendBatchStore.Snapshot(
            ArrayList(cards), nextPage, appCursor, freshType, System.currentTimeMillis()
        )
    }

    private fun persistLockedBatch() {
        if (!ownsRecommendationSession() || !recommendationLocked || lockClearPending) return
        buildLockedSnapshot()?.let { RecommendLockStore.update(this, lockSession, it, lockActivation) }
    }

    private fun restoreLockedBatch(snapshot: RecommendBatchStore.Snapshot) {
        recommendationLocked = true
        videoCardList = ArrayList(snapshot.cards)
        nextPage = snapshot.nextPage
        RecommendPagePolicy.rememberSessionWebPage(lockSession.owner, nextPage)
        appCursor = snapshot.appCursor
        freshType = snapshot.freshType
        snapshot.cards.forEach { card ->
            card.bvid?.takeIf { it.isNotEmpty() }?.let(loadedBvids::add)
            RecommendPagePolicy.titleKey(card)?.takeIf { it.isNotEmpty() }?.let(loadedTitles::add)
        }
        rememberRecentUpMids()
        installVideoCardAdapter()
        hideEmptyView()
        setRefreshing(false)
        reportFullyDrawnOnce()
    }

    private fun hasCurrentRecommendationSession(): Boolean =
        AccountManager.isCurrentAccount(lockSession.owner) && RecommendLockStore.isCurrent(lockSession)

    private fun ownsRecommendationSession(): Boolean =
        !isFinishing && !isDestroyed && hasCurrentRecommendationSession()

    override fun onResume() {
        super.onResume()
        if (!hasCurrentRecommendationSession()) {
            recyclerView.visibility = android.view.View.INVISIBLE
            recreate()
        } else {
            syncRestoreRow()
        }
    }

    override fun onStop() {
        super.onStop()
        // 退出/切后台时把当前正在看的批次异步落盘（反馈 #502 追评 #599）：
        // 此前只在下拉刷新时才写盘，用户没手动刷新直接退出，下次重进点「回到上一批」会回到
        // 很久以前的旧快照。这里刻意不改内存里的 previousBatch——若只是暂时点进视频详情页再返回，
        // 当前页面还活着，顶部「回到上一批」仍指向下拉刷新前的那批；只有销毁重建时才从盘读回这里存的批。
        if (!hasCurrentRecommendationSession()) return
        // 锁定批每次变化就写盘；旧页面退出不再二次覆盖新页面的数据。
        if (!recommendationLocked) buildCurrentSnapshot()?.let { RecommendBatchStore.persistAsync(this, it) }
    }

    /**
     * 按当前列表与游标构建一份可落盘的快照；列表为空（未加载完或刷新失败）返回 null。
     */
    private fun buildCurrentSnapshot(): RecommendBatchStore.Snapshot? {
        val cards = videoCardList ?: return null
        // 当前列表为空说明上次刷新没成功：这时存档还是好的，覆盖它等于把用户唯一回得去的那批删掉
        if (!RecommendBatchPolicy.shouldRemember(cards.size)) return null
        return RecommendBatchStore.Snapshot(
            cards = ArrayList(RecommendBatchPolicy.fit(cards)),
            nextPage = nextPage,
            appCursor = appCursor,
            freshType = freshType,
            savedAt = System.currentTimeMillis()
        )
    }

    /**
     * 把「即将被刷新掉的那一批」存成上一批（控制台反馈 #311）。
     *
     * 存的不只是卡片，还有翻页游标（nextPage / appCursor / freshType）：只存卡片的话，
     * 换回去之后一往下翻就会拿到「存档之后又刷过的那几页」，内容直接重复。
     */
    private fun rememberPreviousBatch() {
        val snapshot = buildCurrentSnapshot() ?: return
        previousBatch = snapshot
        previousBatchSettled = true
        RecommendBatchStore.persistAsync(this, snapshot)
    }

    /**
     * 接收后台冷读返回的上一批存档；若页面已销毁、用户已刷新出新快照或已消费恢复行，则丢弃迟到结果。
     * 补插顶部恢复行时保住当前首张可见卡片及其像素偏移。
     */
    private fun applyColdLoadedBatch(loaded: RecommendBatchStore.Snapshot?) {
        if (isFinishing || isDestroyed || previousBatchSettled || previousBatch != null) return
        if (loaded == null || loaded.cards.isEmpty()) return
        // 后台回调贴到主线程后，另一页可能已清空或覆盖这份记录，不能再把旧入口加回来。
        if (RecommendBatchStore.peekCached() !== loaded) return
        previousBatch = loaded
        val adapter = videoCardAdapter ?: return
        val hadTopRow = adapter.isTopRowPosition(0)
        val lm = recyclerView.layoutManager as? LinearLayoutManager
        val firstPos = lm?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        val topOffset = if (firstPos != RecyclerView.NO_POSITION) {
            lm?.findViewByPosition(firstPos)?.let { lm.getDecoratedTop(it) - lm.paddingTop } ?: 0
        } else 0
        syncRestoreRow()
        if (!hadTopRow && adapter.isTopRowPosition(0) && !scrollToTopOnNextBatch && firstPos != RecyclerView.NO_POSITION) {
            lm?.scrollToPositionWithOffset(firstPos + 1, topOffset)
        }
    }

    /** 让顶部卡片与 [previousBatch] 保持一致：有存档就显示，没有就收起。 */
    private fun syncRestoreRow() {
        val adapter = videoCardAdapter ?: return
        val hidden = SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.RECOMMEND_RESTORE_HIDE, false)
        if (hidden && !recommendationLocked) {
            adapter.hideTopRow()
            return
        }
        val canRestore = !hidden && previousBatch?.cards?.isNotEmpty() == true
        adapter.showTopRow(
            VideoCardAdapter.TopRowSpec(
                title = getString(when {
                    canRestore -> R.string.recommend_restore_title
                    recommendationLocked -> R.string.recommend_locked_title
                    else -> R.string.recommend_unlocked_title
                }),
                canRestore = canRestore,
                locked = recommendationLocked,
                onClick = { restorePreviousBatch() },
                onToggleLock = { toggleRecommendationLock() }
            )
        )
    }

    /**
     * 把列表换回上一批（点顶部卡片）。
     *
     * 换回去本身也是一次「换批」：要作废在飞的请求（[loadGeneration]），否则刷新回来的那一批
     * 会追加到恢复后的列表后面，用户看到的是两批混在一起。
     */
    private fun restorePreviousBatch() {
        if (!ownsRecommendationSession()) return
        if (recommendationLocked || lockRestorePending) {
            if (recommendationLocked) MsgUtil.showMsg(getString(R.string.recommend_unlock_before_refresh))
            return
        }
        val snapshot = previousBatch ?: return
        val list = videoCardList ?: return
        val adapter = videoCardAdapter ?: return
        // 只留一份：换回去之后再点就没有可回的地方了，下次下拉刷新会把这一批存成新的上一批
        previousBatch = null
        previousBatchSettled = true
        RecommendBatchStore.clear(this)
        // 先收起卡片，后面两步 notify 用的就是纯卡片下标
        adapter.hideTopRow()
        // 在飞的刷新会被下面的代数作废，回顶标志也一并清掉，别漏给后面的翻页
        scrollToTopOnNextBatch = false
        ++loadGeneration
        loading = false
        bottom = false
        nextPage = snapshot.nextPage
        RecommendPagePolicy.rememberSessionWebPage(lockSession.owner, nextPage)
        appCursor = snapshot.appCursor
        freshType = snapshot.freshType
        val last = list.size
        if (last > 0) {
            list.clear()
            adapter.notifyItemRangeRemoved(0, last)
        }
        list.addAll(snapshot.cards)
        adapter.notifyItemRangeInserted(0, snapshot.cards.size)
        // 判重集合按刚上屏的这批重建：不重建的话，换回去之后往下翻会把存档里的卡片再追加一遍
        loadedBvids.clear()
        loadedTitles.clear()
        for (card in snapshot.cards) {
            val bvid = card.bvid
            if (!bvid.isNullOrEmpty()) loadedBvids.add(bvid)
            val titleKey = RecommendPagePolicy.titleKey(card)
            if (!titleKey.isNullOrEmpty()) loadedTitles.add(titleKey)
        }
        rememberRecentUpMids()
        syncRestoreRow()
        hideEmptyView()
        recyclerView.scrollToPosition(0)
        setRefreshing(false)
    }

    /**
     * 首屏内容上屏后报一次 fully drawn（只报一次，后续翻页不再报）。
     *
     * 必须 post 到下一帧：notifyItemRangeInserted 只是把 View 标记为脏，这一帧还没画出来，
     * 立刻调会把时间戳读早一帧。
     */
    private fun reportFullyDrawnOnce() {
        if (fullyDrawnReported) return
        if (videoCardList.isNullOrEmpty()) return
        fullyDrawnReported = true
        recyclerView.post { reportFullyDrawn() }
    }

    private fun installVideoCardAdapter() {
        val cards = videoCardList ?: return
        firstRefresh = false
        val adapter = VideoCardAdapter(this, cards, allowVideoBatch = true)
        adapter.gridCard = CardStyle.isBili()
        adapter.onReduceRecommend = ::reduceRecommend
        if (OptionalFeatures.hasBlockAuthor()) adapter.onBlockAuthor = ::blockAuthor
        videoCardAdapter = adapter
        setAdapter(adapter)
        syncRestoreRow()
    }

    private fun addRecommend(appScene: Int = if (firstRefresh) OptionalFeatures.APP_RECOMMEND_SCENE_INIT else OptionalFeatures.APP_RECOMMEND_SCENE_LOAD_MORE) {
        if (!ownsRecommendationSession() || loading || lockRestorePending) return
        if (videoCardList == null) videoCardList = ArrayList()
        loading = true
        val generation = loadGeneration
        val requestAccountGeneration = NetWorkUtil.getAccountGeneration()
        val ownerMid = lockSession.owner
        val startPage = nextPage
        val startAppCursor = appCursor
        val startFreshType = freshType
        val pageSize = PerformanceManager.getPageSize()
        // 来源、重排与去重开关在请求前各取一次：设置变更立即在下一次请求生效，不让单批混用规则
        val source = RecommendSourcePolicy.resolve(AppRecommendApi.hasCredential())
        val rerank = RecommendPrefs.rerankEnabled()
        val dedupEnabled = RecommendPrefs.dedupEnabled()
        // 「上一批最后几张的 UP」与当前列表已上屏集合必须在后台请求前拍快照
        val recent = ArrayList<Long>(recentUpMids)
        val sessionBvids = HashSet<String>(loadedBvids)
        val sessionTitles = HashSet<String>(loadedTitles)
        val listIsEmpty = videoCardList.isNullOrEmpty()
        CenterThreadPool.run {
            try {
                val history = if (dedupEnabled) {
                    RecommendDedupStore.load(applicationContext, ownerMid)
                } else {
                    RecommendDedupStore.History.EMPTY
                }
                var curPage = startPage
                var curAppCursor = startAppCursor
                var curFreshType = startFreshType
                var chosen: List<VideoCard> = emptyList()
                var fallbackCandidate: List<VideoCard>? = null

                val preFetchedTaste = if (rerank) tasteSignal() else null
                for (attempt in 0..RecommendPagePolicy.MAX_DEDUP_SKIP_PAGES) {
                    if (generation != loadGeneration) return@run
                    if (requestAccountGeneration != NetWorkUtil.getAccountGeneration()) break
                    val batch = fetchBatch(source, curFreshType, curPage, pageSize, curAppCursor, appScene)
                    val rawNextPage = RecommendPagePolicy.nextPage(curPage)
                    if (rawNextPage > RecommendPagePolicy.MAX_SESSION_PAGE) {
                        RecommendApi.rotateUniqId()
                        curPage = RecommendPagePolicy.FIRST_PAGE
                    } else {
                        curPage = rawNextPage
                    }
                    curFreshType = if (curFreshType == 3) 4 else 3
                    if (batch.nextAppCursor != null) {
                        curAppCursor = batch.nextAppCursor
                    }
                    if (batch.cards.isEmpty()) break
                    val processed = postProcess(batch.cards, rerank, recent, preFetchedTaste)
                    val filtered = RecommendDedupStore.filterBatch(
                        processed,
                        sessionBvids,
                        sessionTitles,
                        history,
                        dedupEnabled
                    )
                    if (filtered.fresh.isNotEmpty()) {
                        chosen = filtered.fresh
                        break
                    }
                    if (fallbackCandidate == null && filtered.sessionFresh.isNotEmpty()) {
                        fallbackCandidate = filtered.sessionFresh
                    }
                }
                if (chosen.isEmpty() && listIsEmpty && fallbackCandidate != null) {
                    // 首屏/刷新连翻多批仍全命中历史去重时兜底放行，避免把用户卡在白屏
                    chosen = fallbackCandidate
                }

                val finalPage = curPage
                val finalFreshType = curFreshType
                val finalAppCursor = curAppCursor
                val finalCandidates = chosen
                runOnUiThread {
                    if (!ownsRecommendationSession() || generation != loadGeneration) return@runOnUiThread
                    if (requestAccountGeneration != NetWorkUtil.getAccountGeneration()) {
                        // 切号或刷新凭据后不接旧回包；同账号仍可正常发起一次新加载。
                        loading = false
                        setRefreshing(false)
                        return@runOnUiThread
                    }
                    // 游标无条件前进：即使这一轮全是已出现过的卡片，下一页也要换一批，
                    // 否则会永远卡在同一个 fresh_idx 上反复拿到同一批内容。
                    nextPage = finalPage
                    freshType = finalFreshType
                    appCursor = finalAppCursor
                    RecommendPagePolicy.rememberSessionWebPage(ownerMid, nextPage)
                    // 最终按当前列表集合登记并去重：无论是否开启跨刷新去重，同一列表内不出现重复卡
                    val newItems = RecommendPagePolicy.filterNewCards(finalCandidates, loadedBvids, loadedTitles)
                    if (newItems.isEmpty()) {
                        // 去重后没有新内容：这一轮大概率是回绕到旧内容了。
                        // 26.11.07 起**不**把它当成「到底」——游标已经在上面前进过，
                        // 下次滑到底会自动请求下一批，既不会卡死也不会弹「没有更多了」。
                        loading = false
                        setRefreshing(false)
                        // 这一批没内容可上屏：别把这个标志漏给后面的翻页，否则翻页会被拽回顶部
                        scrollToTopOnNextBatch = false
                        // 首屏就拉不到内容时给出空态，否则用户只看到"转圈消失 + 一片空白"
                        if (videoCardList!!.isEmpty() && !recommendationLocked) showEmptyView()
                        persistLockedBatch()
                        return@runOnUiThread
                    }
                    if (dedupEnabled) {
                        RecommendDedupStore.recordAsync(applicationContext, ownerMid, newItems)
                    }
                    hideEmptyView()
                    videoCardList!!.addAll(newItems)
                    if (firstRefresh) {
                        installVideoCardAdapter()
                    } else {
                        // 必须走适配器的换算：顶部卡片占了第 0 项，直接传卡片下标会整体错一位（反馈 #349）
                        videoCardAdapter!!.notifyCardsInserted(videoCardList!!.size - newItems.size, newItems.size)
                    }
                    // 首次加载时适配器是这一刻才建出来的：卡片得在这之后才放得上去
                    syncRestoreRow()
                    if (scrollToTopOnNextBatch) {
                        // 放在 syncRestoreRow 之后：顶部卡片先回到第 0 项，再滚到它，位置才是最终位置
                        scrollToTopOnNextBatch = false
                        recyclerView.scrollToPosition(0)
                    }
                    rememberRecentUpMids()
                    persistLockedBatch()
                    // 这里刻意不判「到底」：接口深翻（fresh_idx≈120）仍是满页、没有空页信号，
                    // 而推荐流本来就没有尽头，置 bottom = true 只会永久掐断翻页并弹「没有更多了」。
                    loading = false
                    setRefreshing(false)
                    reportFullyDrawnOnce()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!ownsRecommendationSession() || generation != loadGeneration) return@runOnUiThread
                    if (requestAccountGeneration != NetWorkUtil.getAccountGeneration()) {
                        // 切号或刷新凭据后不接旧回包；同账号仍可正常发起一次新加载。
                        loading = false
                        setRefreshing(false)
                        return@runOnUiThread
                    }
                    loading = false
                    scrollToTopOnNextBatch = false
                    loadFail(e)
                }
            }
        }
    }

    /**
     * 按「推荐源」设置拉一批候选。
     *
     * WEB 走网页推荐（[RecommendApi]）；APP 走 app.bilibili.com 的推荐流（[AppRecommendApi]，
     * 需要 access_key）；MIXED 两路都拉再按 [RecommendMixer.WEB_PER_APP]（2 网页 : 1 APP）交替混合。
     *
     * 没有 access_key 的降级不在这一层做：[RecommendSourcePolicy.resolve] 已经把 APP/BOTH 统一
     * 判成 WEB，所以这里可以当「凭据一定在」来写。
     *
     * APP 源失败（凭据过期、风控、接口改版）不报错而是退回网页源——用户选了 APP 源却看到一块
     * 空白比看到网页推荐更糟，而推荐页本身没有「失败」的语义，只有「有没有内容」。
     */
    /** 单批请求结果：工作线程只带回候选游标，不直接写回共享字段 [appCursor]。 */
    private data class FetchBatchResult(
        val cards: List<VideoCard>,
        val nextAppCursor: String?
    )

    private fun fetchBatch(
        source: RecommendSource,
        freshType: Int,
        page: Int,
        pageSize: Int,
        requestAppCursor: String,
        appScene: Int
    ): FetchBatchResult = when (source) {
        RecommendSource.MIXED -> fetchMixed(freshType, page, pageSize, requestAppCursor, appScene)
        RecommendSource.APP -> {
            val app = fetchApp(requestAppCursor, appScene)
            if (app.cards.isNotEmpty()) {
                app
            } else {
                // 整页被过滤时 APP 源也可能给出可前进的下一游标：即使本批回退网页源，
                // 也要把候选带回调用方，否则游标原地不动，后续请求只会反复拉同一批。
                FetchBatchResult(fetchWeb(freshType, page, pageSize), app.nextAppCursor)
            }
        }
        RecommendSource.WEB -> FetchBatchResult(fetchWeb(freshType, page, pageSize), null)
    }

    private fun fetchWeb(freshType: Int, page: Int, pageSize: Int): List<VideoCard> {
        val list = ArrayList<VideoCard>()
        RecommendApi.getRecommend(list, freshType, page, pageSize)
        return list
    }

    /** APP 源一批；失败只记日志并返回空与 null 候选游标，由调用方决定退回网页源还是报错。 */
    private fun fetchApp(requestAppCursor: String, appScene: Int): FetchBatchResult {
        val list = ArrayList<VideoCard>()
        return try {
            val nextCursor = AppRecommendApi.getRecommend(list, requestAppCursor, appScene)
            // 回调返回非空 out 不代表游标有效，空/原样返回也可能是失败后的兜底。
            // 只有确实前进到另一个有效游标才采纳，避免原地打转或回退到起始位。
            val nextCandidate = RecommendCursorPolicy.advanceCandidate(
                requestAppCursor, nextCursor, AppRecommendApi.CURSOR_START
            )
            // 成功但未前进时不推进游标，避免旧回包把已生效游标回退/污染。
            FetchBatchResult(list, nextCandidate)
        } catch (e: Exception) {
            Logu.w("APP 推荐流拉取失败：" + e)
            FetchBatchResult(emptyList(), null)
        }
    }

    /**
     * 混合源：两路并发各拉一批再交替合流。
     *
     * 只有「网页源报错 **且** APP 源也没内容」才把异常抛出去，让页面走既有的 loadFail
     * （提示、重试都是现成的）；任何一路有内容就照常出列表——推荐流少一半也比空屏好。
     */
    private fun fetchMixed(
        freshType: Int,
        page: Int,
        pageSize: Int,
        requestAppCursor: String,
        appScene: Int
    ): FetchBatchResult {
        val appFuture = CenterThreadPool.supplyAsyncWithFuture { fetchApp(requestAppCursor, appScene) }
        var webError: Exception? = null
        val web: List<VideoCard>? = try {
            fetchWeb(freshType, page, pageSize)
        } catch (e: Exception) {
            webError = e
            Logu.w("混合源的网页一路拉取失败：" + e)
            null
        }
        val app = try {
            appFuture.get() ?: FetchBatchResult(emptyList(), null)
        } catch (e: Exception) {
            Logu.w("混合源的 APP 一路等待异常：" + e)
            FetchBatchResult(emptyList(), null)
        }
        if (webError != null && app.cards.isEmpty()) throw webError!!
        return FetchBatchResult(RecommendMixer.mix(web, app.cards), app.nextAppCursor)
    }

    /**
     * 混完之后的统一后处理：可选过滤 → 屏蔽词 → X 式重排（后两步各自关着时跳过）。
     *
     * <p>顺序不能乱：可选过滤放在最前，被它筛掉的稿件才不会因为「常看」拿到加分又被顶回前面
     * （先加分再过滤等于白算一遍）。屏蔽词紧跟在它后面、排在重排之前，日志里的条数才与实际
     * 生效的过滤对得上，用户反馈「怎么少了 N 条」时能对账。
     *
     * <p>公开构建里可选过滤原样返回，这一层等价于不存在。重排内部还会用画像里的 watchedBvids
     * 剔掉已看过的稿件。
     */
    private fun postProcess(
        cards: List<VideoCard>,
        rerank: Boolean,
        recent: List<Long>,
        preFetchedTaste: RecommendTasteSignal? = null
    ): List<VideoCard> {
        val filtered = OptionalFeatures.filterBlockedAuthors(cards)
        // 名单每次现读：设置页加完词就生效，不必让推荐页重进（SP 读一次是内存操作，不是 IO）
        val keywords = BlockedKeywordStore.list()
        val visible = if (keywords.isEmpty()) filtered
        else RecommendFilter.withoutKeywords(filtered, keywords)
        if (visible.size != filtered.size) {
            // 只留一条 debug 日志：屏蔽词是本机行为、界面上看不出来，
            // 排查「怎么这一屏少了几条」时这是唯一的对账线索
            Logu.d("recommend", "关键词屏蔽 " + (filtered.size - visible.size) + " 条")
        }
        if (!rerank || visible.isEmpty()) return visible
        return RecommendRerank.rerank(visible, preFetchedTaste ?: tasteSignal(), recent)
    }

    /**
     * 取画像信号；快照过期（或从没建过）就现场拉一次历史重建。
     *
     * 未登录时 [RecommendTasteApi] 返回空列表，结果就是「没有画像分，只做先验 + 多样性」，
     * 比直接放弃重排温和。构建失败不打扰用户（他只是开了个开关），只留一条日志。
     */
    private fun tasteSignal(): RecommendTasteSignal {
        val now = System.currentTimeMillis()
        if (!RecommendTasteStore.hasFreshSnapshot(now)) {
            try {
                val watched = HashSet<String>()
                val entries = RecommendTasteApi.fetchTasteEntries(watched)
                if (entries.isNotEmpty()) {
                    RecommendTasteStore.save(RecommendTasteProfile.build(entries), watched, now)
                }
            } catch (e: Exception) {
                Logu.w("推荐画像构建失败，本批只做先验与多样性：" + e)
            }
        }
        return RecommendTasteStore.signal(now)
    }

    /** 把当前列表末尾几张卡片的 upMid 记进滑动窗口（重排跨批次去重用）。 */
    private fun rememberRecentUpMids() {
        val list = videoCardList ?: return
        recentUpMids.clear()
        var from = list.size - RecommendRerank.RECENT_WINDOW
        if (from < 0) from = 0
        for (i in from until list.size) {
            val upMid = list[i].upMid
            if (upMid != 0L) recentUpMids.addLast(upMid)
        }
    }

    /**
     * 长按菜单里的按作者过滤动作成功后：把该作者**已经显示出来**的卡片从本页移除（一批里可能有好几张）。
     *
     * <p>从后往前删：删掉后面的不影响前面的下标，逐张 [VideoCardAdapter.notifyCardRemoved] 都指向
     * 当时正确的位置；不用 notifyDataSetChanged 是为了保住卡片的插入/删除动画与滚动位置。
     */
    private fun blockAuthor(card: VideoCard) {
        val list = videoCardList ?: return
        val upMid = card.upMid
        if (upMid == 0L) return
        for (i in list.indices.reversed()) {
            if (list[i].upMid == upMid) {
                list.removeAt(i)
                videoCardAdapter?.notifyCardRemoved(i)
            }
        }
        rememberRecentUpMids()
        persistLockedBatch()
    }

    /**
     * 长按菜单里的「减少推荐（不感兴趣）」：调 [FeedbackApi.dislike]，成功后把这条从本页列表移除。
     *
     * <p>用 [FeedbackApi.REASON_CONTENT]（对内容不感兴趣）。参数里 aid 与 trackId/upMid 都来自
     * [RecommendApi]（网页源）或 [AppRecommendApi]（APP 源）填好的卡片。
     *
     * <p>服务端就算回了 code=0，卡片也可能已经被下拉刷新换掉了：所以移除前按「对象仍在列表里」
     * 重新取下标（[MutableList.indexOf] 对同一实例生效），取不到（-1）就只提示成功、不动列表，
     * 绝不按旧下标调 notifyItemRemoved 硬删。
     */
    private fun reduceRecommend(card: VideoCard) {
        CenterThreadPool.run {
            try {
                val optionalCode = OptionalFeatures.optionalRecommendDislike(
                    card.aid,
                    card.upMid,
                    card.bvid ?: "",
                    card.trackId ?: ""
                )
                val code = if (optionalCode != OptionalFeatures.OPTIONAL_DISLIKE_UNHANDLED) {
                    optionalCode
                } else {
                    FeedbackApi.dislike(card.aid, card.upMid, card.trackId, FeedbackApi.REASON_CONTENT)
                }
                CenterThreadPool.runOnUiThread {
                    if (code == 0) {
                        val list = videoCardList
                        if (list != null) {
                            val index = list.indexOf(card)
                            if (index in 0 until list.size) {
                                list.removeAt(index)
                                videoCardAdapter?.notifyCardRemoved(index)
                                persistLockedBatch()
                            }
                        }
                        MsgUtil.showMsg(getString(R.string.msg_video_card_menu_reduce_ok))
                    } else {
                        MsgUtil.showMsg(getString(R.string.msg_video_card_menu_reduce_failed, code.toString()))
                    }
                }
            } catch (e: Exception) {
                CenterThreadPool.runOnUiThread { MsgUtil.err(e) }
            }
        }
    }
}
