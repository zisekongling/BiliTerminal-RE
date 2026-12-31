package com.RobinNotBad.BiliClient.activity.video

import android.os.Handler
import android.os.Looper
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.AppRecommendApi
import com.RobinNotBad.BiliClient.api.RecommendApi
import com.RobinNotBad.BiliClient.api.ShortVideoFeedApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.ShortVideoItem
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.shortvideo.ShortVideoAuthorPolicy
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PerformanceManager
import com.RobinNotBad.BiliClient.util.RecommendPagePolicy
import com.RobinNotBad.BiliClient.util.VideoPreloadManager
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy
import com.RobinNotBad.BiliClient.util.recommend.BlockedKeywordStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendDedupStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendFilter
import com.RobinNotBad.BiliClient.util.recommend.RecommendMixer
import com.RobinNotBad.BiliClient.util.recommend.RecommendPrefs
import com.RobinNotBad.BiliClient.util.recommend.RecommendSource
import com.RobinNotBad.BiliClient.util.recommend.RecommendSourcePolicy
import com.RobinNotBad.BiliClient.util.shortvideo.ShortVideoPreloadGate
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 「推荐页视频」数据源（控制台反馈 #344）。
 *
 * 取的就是首页推荐流（`x/web-interface/wbi/index/top/feed/rcmd` 等），**跟随设置里的「推荐源」**：
 * WEB 走 [RecommendApi]、APP 走 [AppRecommendApi]（要 access_key，失败退回网页源）、
 * MIXED 两路都拉再按 [RecommendMixer.WEB_PER_APP] 交替合流——与推荐页同一套口径，
 * 所以短视频里刷到的内容就是自己推荐页里的内容。
 *
 * 取到卡片后与推荐页一样过一遍**本地过滤条件**（用户要求两边一致）：被滤掉的内容不该
 * 只在推荐页消失、到短视频里又冒出来；开启「推荐视频去重」时也与首页推荐共用同一份按账号
 * 持久化的 1000 条去重记录（[RecommendDedupStore]）。
 *
 * 与 [AuthorFeedSource] 的差别只在「内容从哪来」和「到底了怎么办」：
 * 推荐流没有尽头，所以 [supportsRelated] = false、[isExhausted] 恒为 false——
 * 播完最后一条时 Fragment 会走 [loadMore]，拉下一批接着播，不会弹「到底了」。
 *
 * 线程约定与 [VideoPreloadManager] / [AuthorFeedSource] 完全一致：
 * - 列表用写时复制；**追加数据 + 通知 UI + 预加载必须在同一个主线程 turn 里按序做完**；
 * - [resolvePlayable] 在后台线程调用（CenterThreadPool），可能发同步网络请求。
 *
 * 推荐页那边的取数写在 `activity/video/RecommendActivity` 的页面私有方法里（还带着重排、去重、
 * 「回到上一批」等页面状态），这里按同一口径独立实现一份，避免为了复用去改动推荐页；
 * **改取数口径时两处一起改**（[RecommendPagePolicy] 的分页语义、[RecommendMixer] 的配比、
 * [RecommendDedupStore] 的跨会话去重）。
 */
class RecommendPageFeedSource(
    private val source: RecommendSource = RecommendSourcePolicy.resolve(AppRecommendApi.hasCredential())
) : ShortVideoFeedSource {

    /** 推荐流是无底流：播完最后一条去拉下一批，而不是拉「相关推荐」。 */
    override val supportsRelated: Boolean = false

    override var onItemsLoaded: ((List<ShortVideoItem>) -> Unit)? = null
    override var onLoadError: ((String) -> Unit)? = null
    override var onRelatedLoaded: ((List<ShortVideoItem>) -> Unit)? = null

    private val allItems = CopyOnWriteArrayList<ShortVideoItem>()
    private val seenAids = HashSet<Long>()
    private val seenBvids = HashSet<String>()
    private val seenTitles = HashSet<String>()
    private val ownerMid = AccountManager.getCurrentMid()

    // 只在 isLoading 串行的后台取页里读写；从同进程上次网页页码接着拉，避免与首页推荐撞页
    private var nextPage = RecommendPagePolicy.lastSessionWebPage(ownerMid)
    private var appCursor = AppRecommendApi.CURSOR_START

    @Volatile
    private var isLoading = false
    @Volatile
    private var released = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentIndex = 0
    private var trimHighWater = 0
    private val preloadCount = shortPreloadCount()
    private val preloadGate = ShortVideoPreloadGate()

    // 与 VideoPreloadManager 同款：newKeySet 是 API 24，minSdk 21 用 newSetFromMap
    private val inFlightPreloads =
        Collections.newSetFromMap(ConcurrentHashMap<Int, Boolean>())

    // aid → 首 P cid 缓存。resolvePlayable / preload 都在后台线程调用，用并发容器
    private val cidCache = ConcurrentHashMap<Long, Long>()

    override fun getItemCount(): Int = allItems.size
    override fun getItem(index: Int): ShortVideoItem? = allItems.getOrNull(index)

    /** 推荐流没有尽头，永远不「到底」。 */
    override fun isExhausted(): Boolean = false

    override fun loadInitial() = fetchPage(notifyError = true)

    /**
     * 续批失败也走 [onLoadError]：列表非空时 Fragment 会忽略这条错误（只提示空列表），
     * 但列表为空时它就是「停在最后一条不动」的唯一可见线索，比静默失败好。
     */
    override fun loadMore() = fetchPage(notifyError = true)

    /** 推荐流不拉相关推荐，空实现（[supportsRelated] = false，调用方不会走这里）。 */
    override fun loadRelated(anchorAid: Long) = Unit

    private fun fetchPage(notifyError: Boolean) {
        if (isLoading || released) return
        isLoading = true
        CenterThreadPool.run {
            try {
                val items = fetchNextBatch()
                if (released) return@run
                if (items.isNotEmpty()) {
                    // 追加 + 通知 + 预加载同一主线程 turn，理由见 VideoPreloadManager.loadInitial
                    mainHandler.post {
                        if (released) return@post
                        allItems.addAll(items)
                        onItemsLoaded?.invoke(items)
                        if (preloadGate.canPreloadOnLoad()) preloadNext()
                    }
                }
            } catch (e: Exception) {
                Logu.e(TAG, "拉取推荐页视频失败：${e.message}")
                if (notifyError && !released) {
                    val msg = BiliTerminal.context?.getString(R.string.msg_sv_recommend_load_failed)
                        ?: "recommend feed load failed"
                    mainHandler.post { if (!released) onLoadError?.invoke(msg) }
                }
            } finally {
                isLoading = false
            }
        }
    }

    /**
     * 同步取下一批（后台线程）。
     *
     * 一页可能被本地过滤条件或跨会话去重整批滤空，这时**接着往下翻**而不是回空——
     * 回空会让 Fragment 停在最后一条不动，用户看到的是「卡住了」。最多连翻 [MAX_EMPTY_ATTEMPTS] 批；
     * 首屏全命中历史去重时兜底放行仅排除本会话重复的一批，避免白屏。
     */
    @Synchronized
    @Throws(IOException::class)
    private fun fetchNextBatch(): List<ShortVideoItem> {
        val dedupEnabled = RecommendPrefs.dedupEnabled()
        val history = if (dedupEnabled) {
            RecommendDedupStore.load(BiliTerminal.context, ownerMid)
        } else {
            RecommendDedupStore.History.EMPTY
        }
        var fallbackCards: List<VideoCard>? = null

        repeat(MAX_EMPTY_ATTEMPTS) {
            val cards = fetchCards()
            if (cards.isEmpty()) return@repeat
            val visible = filterBlocked(cards)
            val filtered = RecommendDedupStore.filterBatch(
                visible,
                seenBvids,
                seenTitles,
                history,
                dedupEnabled
            )
            val accepted = filterNewByAid(filtered.fresh)
            if (accepted.isNotEmpty()) {
                return commitAccepted(accepted, dedupEnabled)
            }
            if (fallbackCards == null) {
                val sessionOnly = filterNewByAid(filtered.sessionFresh)
                if (sessionOnly.isNotEmpty()) fallbackCards = sessionOnly
            }
        }
        if (allItems.isEmpty() && !fallbackCards.isNullOrEmpty()) {
            return commitAccepted(fallbackCards!!, dedupEnabled)
        }
        return emptyList()
    }

    private fun filterNewByAid(cards: List<VideoCard>): List<VideoCard> {
        if (cards.isEmpty()) return emptyList()
        val out = ArrayList<VideoCard>(cards.size)
        val batchAids = HashSet<Long>(cards.size)
        for (card in cards) {
            if (card.aid <= 0L) continue
            if (card.aid in seenAids || !batchAids.add(card.aid)) continue
            out.add(card)
        }
        return out
    }

    private fun commitAccepted(cards: List<VideoCard>, dedupEnabled: Boolean): List<ShortVideoItem> {
        val result = ArrayList<ShortVideoItem>(cards.size)
        for (card in cards) {
            seenAids.add(card.aid)
            card.bvid?.trim()?.takeIf { it.isNotEmpty() }?.let(seenBvids::add)
            RecommendPagePolicy.titleKey(card)?.takeIf { it.isNotEmpty() }?.let(seenTitles::add)
            // 推荐接口不返回 owner.face，头像留空（新版 UI 判空后不加载，见 ShortVideoNewUi）；
            // cid 也不返回，由 resolvePlayable 取流前经 VideoInfoApi 补齐
            result.add(ShortVideoAuthorPolicy.itemFromCard(card, card.upMid, ""))
        }
        if (dedupEnabled && cards.isNotEmpty()) {
            RecommendDedupStore.recordAsync(BiliTerminal.context, ownerMid, cards)
        }
        return result
    }

    /** 按「推荐源」设置拉一批卡片；APP 源失败退回网页源（与推荐页一致，空屏比降级更糟）。 */
    private fun fetchCards(): List<VideoCard> = when (source) {
        RecommendSource.APP -> fetchApp().ifEmpty { fetchWeb() }
        RecommendSource.WEB -> fetchWeb()
        RecommendSource.MIXED -> fetchMixed()
    }

    private fun fetchWeb(): List<VideoCard> {
        val list = ArrayList<VideoCard>()
        RecommendApi.getRecommend(
            list,
            RecommendPagePolicy.DEFAULT_FRESH_TYPE,
            nextPage,
            PerformanceManager.getPageSize()
        )
        val rawNext = RecommendPagePolicy.nextPage(nextPage)
        if (rawNext > RecommendPagePolicy.MAX_SESSION_PAGE) {
            RecommendApi.rotateUniqId()
            nextPage = RecommendPagePolicy.FIRST_PAGE
        } else {
            nextPage = rawNext
        }
        RecommendPagePolicy.rememberSessionWebPage(ownerMid, nextPage)
        return list
    }

    /** APP 源一批；失败只记日志并返回空，由调用方决定退回网页源还是报错。 */
    private fun fetchApp(): List<VideoCard> {
        val list = ArrayList<VideoCard>()
        val scene = if (appCursor == AppRecommendApi.CURSOR_START) {
            OptionalFeatures.APP_RECOMMEND_SCENE_INIT
        } else {
            OptionalFeatures.APP_RECOMMEND_SCENE_LOAD_MORE
        }
        return try {
            val next = AppRecommendApi.getRecommend(list, appCursor, scene)
            if (list.isNotEmpty()) {
                appCursor = next
            }
            list
        } catch (e: Exception) {
            Logu.w(TAG, "APP 推荐流拉取失败：${e.message}")
            emptyList()
        }
    }

    /** 混合源：两路并发各拉一批再交替合流；只有「网页报错且 APP 也空」才把异常抛出去。 */
    private fun fetchMixed(): List<VideoCard> {
        val appFuture = CenterThreadPool.supplyAsyncWithFuture { fetchApp() }
        var webError: Exception? = null
        val web: List<VideoCard>? = try {
            fetchWeb()
        } catch (e: Exception) {
            webError = e
            Logu.w(TAG, "混合源的网页一路拉取失败：${e.message}")
            null
        }
        val app = try {
            appFuture.get() ?: emptyList()
        } catch (e: Exception) {
            Logu.w(TAG, "混合源的 APP 一路等待异常：${e.message}")
            emptyList()
        }
        if (webError != null && app.isEmpty()) throw webError!!
        return RecommendMixer.mix(web, app)
    }

    /** 与推荐页同一个过滤口径：先可选过滤、再屏蔽词（名单每次现读，设置页改完即生效）。 */
    private fun filterBlocked(cards: List<VideoCard>): List<VideoCard> {
        val filtered = OptionalFeatures.filterBlockedAuthors(cards)
        val keywords = BlockedKeywordStore.list()
        return if (keywords.isEmpty()) filtered
        else RecommendFilter.withoutKeywords(filtered, keywords)
    }

    override fun onSwipeToIndex(index: Int) {
        currentIndex = index
        trimPlayedWindow()
        preloadGate.onSwipeToIndex()
        if (index >= allItems.size - 3) loadMore()
    }

    override fun onPlaybackStarted() {
        if (preloadGate.onPlaybackStarted()) preloadNext()
    }

    override fun preloadVideoUrl(index: Int) {
        if (index < 0 || index >= allItems.size) return
        if (!inFlightPreloads.add(index)) return
        CenterThreadPool.run {
            try {
                val item = allItems.getOrNull(index) ?: return@run
                if (item.videoUrl.isEmpty()) {
                    try {
                        resolvePlayable(item)
                    } catch (e: Exception) {
                        Logu.w(TAG, "预加载推荐视频失败 aid=${item.aid}: ${e.message}")
                    }
                }
            } finally {
                inFlightPreloads.remove(index)
            }
        }
    }

    private fun preloadNext() {
        val allowed = WeakNetworkPolicy.shortVideoPreloadCount(
            preloadCount, WeakNetworkMonitor.currentQuality(), WeakNetworkMonitor.isCellular(),
            WeakNetworkMonitor.recentMediaKbps()
        )
        for (i in 1..allowed) preloadVideoUrl(currentIndex + i)
    }

    override fun resolvePlayable(item: ShortVideoItem, qn: Int): ShortVideoItem? {
        if (released) return null
        if (ShortVideoFeedApi.canReuseVideoUrl(item)) return item
        var playable = item
        if (playable.cid <= 0) {
            val cid = resolveCid(item.aid) ?: return null
            playable = item.copy(cid = cid)
        }
        val ok = if (qn < 0) ShortVideoFeedApi.fetchVideoUrl(playable)
        else ShortVideoFeedApi.fetchVideoUrl(playable, qn)
        if (!ok || playable.videoUrl.isEmpty()) return null
        if (playable !== item) {
            // 可变字段写回原实例：列表里其他引用（预加载、瘦身）看到的也是已取流状态
            item.videoUrlCandidates = playable.videoUrlCandidates
            item.danmakuUrl = playable.danmakuUrl
            item.qnStrList = playable.qnStrList
            item.qnValueList = playable.qnValueList
            item.currentQuality = playable.currentQuality
            item.videoUrl = playable.videoUrl
            // 列表槽位换成带 cid 的副本，后续 bind / 弹幕 / 换清晰度都拿到完整条目
            mainHandler.post { replaceSlot(item.aid, playable) }
        }
        return playable
    }

    /** 首 P cid：缓存优先，未命中走视频详情接口；失败返回 null（调用方按取流失败处理）。 */
    private fun resolveCid(aid: Long): Long? {
        cidCache[aid]?.let { return it }
        return try {
            val info = VideoInfoApi.getVideoInfo(aid)
            val cid = info.cids.firstOrNull() ?: 0L
            if (cid > 0) {
                cidCache[aid] = cid
                cid
            } else null
        } catch (e: Exception) {
            Logu.w(TAG, "解析 cid 失败 aid=$aid: ${e.message}")
            null
        }
    }

    private fun replaceSlot(aid: Long, enriched: ShortVideoItem) {
        if (released) return
        for (i in allItems.indices) {
            val old = allItems[i]
            if (old.aid == aid && old.cid <= 0) {
                allItems[i] = enriched
                return
            }
        }
    }

    /** 与 VideoPreloadManager.trimPlayedWindow 同口径：只瘦字段不裁列表，绝对下标不变。 */
    private fun trimPlayedWindow() {
        val trimBefore = currentIndex - VideoPreloadManager.KEEP_BEHIND
        if (trimBefore <= trimHighWater) return
        for (i in trimHighWater until trimBefore) {
            if (i < allItems.size) VideoPreloadManager.trimPlayedItemFields(allItems[i])
        }
        trimHighWater = trimBefore.coerceAtMost(allItems.size)
    }

    override fun release() {
        released = true
        allItems.clear()
        inFlightPreloads.clear()
        cidCache.clear()
        trimHighWater = 0
    }

    companion object {
        private const val TAG = "RecommendPageFeedSource"

        /** 一整页都被屏蔽规则或历史去重滤空时，最多连续拉取的批次数（与首页推荐一致）。 */
        private const val MAX_EMPTY_ATTEMPTS = RecommendPagePolicy.MAX_DEDUP_SKIP_PAGES + 1
    }
}
