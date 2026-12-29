package com.RobinNotBad.BiliClient.activity.user.favorite

import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.activity.dynamic.send.SendDynamicActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.SeriesApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.RepostCard
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.player.audio.AudioEntry
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource
import com.RobinNotBad.BiliClient.player.audio.toFavoriteAudioTrack
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CollectionDurationStore
import com.RobinNotBad.BiliClient.util.FavoriteAggregatePolicy
import com.RobinNotBad.BiliClient.util.ForwardTargets
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.ShareSheet
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.VirtualCollectionPrefs
import com.RobinNotBad.BiliClient.util.VirtualCollectionStart
import com.RobinNotBad.BiliClient.util.view.DragSelectTouch
import com.RobinNotBad.BiliClient.util.view.ShareTexts
import com.RobinNotBad.BiliClient.util.view.TopbarActions

class FavoriteVideoListActivity : RefreshListActivity(), OptionalFeatures.FavoriteSelectionHost {

    private var mid: Long = 0
    private var mediaId: Long = 0
    private var folderName: String = UiText.of("收藏夹")

    /**
     * 「分享至动态」卡片要的封面与创建者。
     *
     * <p>来源是进页面时额外取的一次 {@code x/v3/fav/folder/info}。取不到（未登录 / 接口异常 /
     * 字段缺失）就留空：发布页对空 cover / authorName 是隐藏对应行，面板和卡片本身照常可用。
     */
    private var folderCover: String = ""
    private var folderUpperName: String = ""
    private var folderUpperMid: Long = 0

    /** 别人的收藏夹：不能复制/移动/删除 */
    private var readOnly: Boolean = false

    /** 自己的收藏夹且拿得到 media_id：长按弹管理菜单 */
    private var writable: Boolean = false

    private var videoList: ArrayList<VideoCard> = ArrayList()
    private var videoCardAdapter: VideoCardAdapter? = null

    /**
     * 列表代数：每次「整份重拉」（首屏 / 切排序 / 换关键词 / 聚合）都 +1。
     *
     * <p>后台回包必须带上**发起时**的代数，回主线程时对不上就丢弃。否则「切了排序再切回来」
     * 这种操作里，先发出的那一页可能后到，把新口径的列表整份盖掉 / 追加进去，
     * 排序条与列表内容从此永久错位。
     *
     * <p>只在主线程读写（发起请求时取、回包时比），不需要 volatile。
     */
    private var listGeneration = 0

    /**
     * 跨夹「全部收藏」聚合模式。
     *
     * <p>从收藏夹列表页的「全部收藏」入口进来：只读、不排序、不分页，内容由
     * [loadAggregate] 把各收藏夹第一页取回来本地合并（服务端没有聚合接口）。
     */
    private var aggregateMode = false

    /**
     * 服务端搜索关键词（`x/v3/fav/resource/list` 的 `keyword` 参数）。
     *
     * <p>空串表示不搜索。实测关键词由服务端过滤（标题与 UP 名都参与匹配），
     * 所以不需要「只搜已加载内容」的降级口径。
     */
    private var searchKeyword: String = ""
    private var searchBar: TextView? = null

    /** 当前排序（x/v3/fav/resource/list 的 order 参数） */
    private var sortOrder: String = FavoriteApi.ORDER_FAV_TIME

    private var sortButton: TextView? = null

    /**
     * 长按菜单里的一项。
     *
     * 以前是 `Pair<String, () -> Unit>`，破坏性项只能靠显示文案反查（`it.first == "取消收藏"`）。
     * 文案一改（迁 strings.xml / 本地化）危险色就静默丢失，所以把身份与展示分开。
     */
    private class FavoriteAction(val text: String, val danger: Boolean, val action: () -> Unit)

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val intent = intent
        mid = intent.getLongExtra("mid", 0)
        mediaId = intent.getLongExtra("mediaId", 0)
        // 跨夹聚合模式：只读，排序/分页/写操作入口全都不出现
        aggregateMode = intent.getBooleanExtra("aggregate", false)
        folderName = intent.getStringExtra("name") ?: UiText.of("收藏夹")

        setPageName(folderName)

        videoList = ArrayList()

        // 自己的收藏夹也带 mediaId（排序/复制/移动/删除都要它）；
        // readOnly 由调用方显式指定，没指定时按「有 media_id 就是他人收藏夹」兜底
        readOnly = intent.getBooleanExtra("readOnly", mediaId > 0) || aggregateMode
        writable = !readOnly && mediaId > 0

        findViewById<ViewStub>(R.id.manageBarStub).inflate()
        findViewById<ViewStub>(R.id.multiEntryBarStub).inflate()
        if (!aggregateMode) {
            findViewById<ViewStub>(R.id.filterBarStub).inflate()
        }
        setupMultiEntryBar()
        // 多选（全选整夹 / 批量删除 / 移动 / 加队列 / 下载）是可选私有功能，是否接入由门面决定
        OptionalFeatures.favoriteSelectionAttach(this)
        // 分享入口与「分享至动态」要用的封面/作者；聚合模式（全部收藏）没有单条链接，两者都不参与
        setupShareButton()
        loadFolderInfo()
        if (aggregateMode) {
            loadAggregate()
        } else {
            setupTopbarAction()
            setupSearchBar()
            setOnLoadMoreListener { page -> continueLoading(page) }
            loadFirstPage()
        }
    }

    // ==================== 分享 ====================

    /**
     * 顶栏右侧「分享」入口。
     *
     * <p>只有「单个收藏夹 + 拿得到 media_id」时才成立：mediaId 是 medialist 外链的唯一成分，
     * 缺了就没有任何一项分享能落地，按钮保持隐藏（不显示没有依据的入口）。
     *
     * <p>activity_simple_refresh 被设置页/历史/下载/关注等大量列表页共用，所以布局里 btn_share
     * 默认 gone，由这里打开；落点交给 TopbarActions.layoutTopbar 统一算——标题的右边界让给最靠左
     * 的可见按钮，分享本身钉在时钟那一行，不跟着圆屏下挪到第二行的动作位走。
     *
     * <p>点击与长按都在按钮上消费掉：顶栏整行挂着 setTopbarExit 的点击和「长按回菜单」，
     * 不 return true 就会连页面一起关掉 / 被弹回主页。
     */
    private fun setupShareButton() {
        if (aggregateMode || mediaId <= 0) return
        val button = findViewById<TextView>(R.id.btn_share) ?: return
        button.visibility = View.VISIBLE
        button.setOnClickListener { showSharePanel() }
        button.setOnLongClickListener { true }
        TopbarActions.layoutTopbar(this)
        // 首次 onStart 时分享按钮还是 GONE，圆屏下标题按「没有分享」居中排；
        // 按钮亮起后要重走一次标题落位，否则居中标题会和右侧分享相互遮挡。
        setRound()
    }

    /**
     * 取收藏夹详情，填「分享至动态」卡片的封面与创建者。
     *
     * <p>x/v3/fav/folder/info 是额外一次轻量请求，只在会显示分享入口时才发；失败只记日志，
     * 面板照常弹，只是卡片少一行作者。回 UI 前校验页面是否已销毁。
     */
    private fun loadFolderInfo() {
        if (aggregateMode || mediaId <= 0) return
        CenterThreadPool.run {
            try {
                val folder = FavoriteApi.getFolderInfo(mediaId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    folderCover = folder?.cover ?: ""
                    folderUpperName = folder?.upperName ?: ""
                    folderUpperMid = folder?.upperMid ?: 0
                }
            } catch (e: Exception) {
                Log.e("debug", "收藏夹详情获取失败，分享卡片留空 mediaId=" + mediaId, e)
            }
        }
    }

    /**
     * 分享面板：四项，顺序固定——复制链接 / 其它app打开 / 分享收藏夹 / 分享至动态。
     *
     * <p>收藏夹没有私信卡片形态，所以**不调** toMessage（ShareSheet 里不调的条目就不显示，
     * 不做灰项占位）。链接为空时整块不弹，只提示一句，避免弹出四个都打不开的项。
     *
     * <p>「其它app打开」「分享收藏夹」在无可用目标时由 ShareSheet 自己复制链接兜底，这里不重复实现。
     */
    private fun showSharePanel() {
        val url = ShareTexts.favoriteUrl(mediaId)
        if (url.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.msg_share_url_missing))
            return
        }
        ShareSheet.panel(this)
            .copyLink(url)
            .openInOtherApp(url)
            .shareText(R.string.share_favorite, ShareTexts.favoriteShareText(folderName, mediaId), url)
            .toDynamic { shareToDynamic() }
            .show()
    }

    /**
     * 「分享至动态」：走本仓已有的通用卡片转发，发布由 SendDynamicActivity 的 RepostCard 分支完成。
     *
     * <p>收藏夹的卡片口径：dynType=4300（ForwardTargets.DYN_TYPE_FAV）、rid=mediaId（mlid）、
     * title=收藏夹名、cover=收藏夹封面、authorName/authorMid=创建者（没有就不填，发布页会隐藏作者行）。
     *
     * <p>发布页成功后 setResult(RESULT_FIRST_USER, ..., repost_dyn_id)，**刻意不是 RESULT_OK**
     * （那会被调用方当成「拿返回文本再发一条普通动态」），因此本页不接结果、也不需要 launcher。
     */
    private fun shareToDynamic() {
        val card = RepostCard(ForwardTargets.DYN_TYPE_FAV, mediaId, folderName)
        card.cover = folderCover
        card.authorName = folderUpperName
        card.authorMid = folderUpperMid
        TerminalContext.getInstance().setForwardContent(card)
        startActivity(Intent(this, SendDynamicActivity::class.java))
    }

    // ==================== 顶栏动作位 ====================

    /**
     * 打开顶栏动作位（可选功能挂点）。
     *
     * <p>公开构建里 [OptionalFeatures] 的挂点没有实现，调用即返回 false，本页顶栏与迁移前一致
     * （标题 / 时钟 / 分享）；有可选功能的构建由它自己往动作位里放控件并选落点。
     */
    private fun setupTopbarAction() {
        OptionalFeatures.attachFavoriteFolderTopbarAction(this, mediaId, readOnly)
    }

    private fun currentSortLabel(): String = when (sortOrder) {
        FavoriteApi.ORDER_VIEW -> getString(R.string.text_activitycreativecenter_08)
        FavoriteApi.ORDER_PUBTIME -> getString(R.string.text_activitysimplerefresh_02)
        else -> getString(R.string.text_activitysimplerefresh_03)
    }

    private fun showSortMenu() {
        val orders = listOf(
            FavoriteApi.ORDER_FAV_TIME,
            FavoriteApi.ORDER_VIEW,
            FavoriteApi.ORDER_PUBTIME
        )
        val labels = listOf(
            getString(R.string.text_activitysimplerefresh_03),
            getString(R.string.text_activitycreativecenter_08),
            getString(R.string.text_activitysimplerefresh_02)
        )
        val checked = orders.indexOf(sortOrder).coerceAtLeast(0)
        TerminalDialog.singleChoice(
            context = this,
            title = getString(R.string.fav_sort_dialog_title),
            items = labels,
            checked = checked
        ) { sheet, which ->
            sheet.dialog.dismiss()
            orders.getOrNull(which)?.let { switchSort(it) }
        }.show()
    }

    private fun switchSort(order: String) {
        if (order == sortOrder) return
        sortOrder = order
        updateSortColors()
        // 排序是服务端参数，必须从第一页重拉；重拉前先退出多选，避免勾选状态指向旧列表
        OptionalFeatures.favoriteSelectionOnListReset(this)
        // 列表马上要回到第一页，用户已经滚不回去了，紧凑工具行必须回到位
        expandAutoHideBars()
        page = 1
        bottom = false
        // 这里既不 clear 也不 notify：整份内容由 loadFirstPage 回包时换成**新的** list + 新的 adapter。
        loadFirstPage()
    }

    private fun updateSortColors() {
        val btn = sortButton ?: return
        btn.text = getString(R.string.fav_sort_chip_fmt, currentSortLabel())
        SegmentedBarStyle.applyItem(btn, true)
    }

    override fun onDestroy() {
        OptionalFeatures.favoriteSelectionOnDestroy(this)
        super.onDestroy()
    }

    // ==================== 可选私有功能的读写面 ====================

    override fun favoriteSelectionList(): MutableList<VideoCard> = videoList

    override fun favoriteSelectionAdapter(): VideoCardAdapter? = videoCardAdapter

    override fun favoriteSelectionFolderId(): Long = mediaId

    override fun favoriteSelectionUserId(): Long = mid

    override fun favoriteSelectionWritable(): Boolean = writable

    override fun favoriteSelectionRefreshEntryBar() = updateMultiEntryBar()

    override fun favoriteSelectionRemoveLoaded(aids: Set<Long>) {
        val removed = videoList.filter { aids.contains(it.aid) }
        if (removed.isEmpty()) return
        videoList.removeAll(removed)
        videoCardAdapter?.notifyDataSetChanged()
        if (videoList.isEmpty()) showEmptyView()
        updateMultiEntryBar()
    }

    private fun setupMultiEntryBar() {
        // 「听全部」与同排的「多选」由 XML 共用尺寸、ripple 和文字色角色；这里只挂载行为。
        // 旧实现临时 new TextView 并单独染成主题粉，正是反馈 #595 里一灰一粉的来源。
        val entryBar = findViewById<View>(R.id.multiEntryBar)
        if (entryBar != null && entryBar.background == null) {
            val bg = if (com.RobinNotBad.BiliClient.ui.appearance.UiStyle.isLiquid()) {
                androidx.appcompat.content.res.AppCompatResources
                    .getColorStateList(this, R.color.liquid_container).defaultColor
            } else {
                com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
                    .color(this, com.google.android.material.R.attr.colorSurfaceContainer)
            }
            entryBar.setBackgroundColor(bg)
        }
        val listenBtn = findViewById<TextView>(R.id.multiEntryListenAll) ?: return
        // 一键进入手表听歌页并按收藏夹独立断点续听（支持后台续拉分页）
        listenBtn.setOnClickListener { listenFavoriteCollection(startPosition = 0, tryResume = true) }
        updateMultiEntryBar()
    }

    private fun updateMultiEntryBar() {
        val entryBar = findViewById<View>(R.id.multiEntryBar)
        // 多选态下这条让位给 manageBar（是否处于多选由可选私有功能决定）
        val selecting = OptionalFeatures.favoriteSelectionActive(this)
        entryBar.visibility = if (selecting || videoList.isEmpty()) View.GONE else View.VISIBLE
        // 圆屏下这条通栏要收进圆内（方屏什么都不做）
        RoundBottomBar.inset(this, entryBar)
    }

    /** 多选条上的动作（全选整夹、批量删除/移动、加队列、下载）由可选私有功能接管。 */

    /**
     * 按当前排序（+服务端关键词）把一页结果拉进 [out]。
     *
     * <p>**只写调用方给的临时 list，绝不碰 [videoList]**：`VideoCardAdapter.getItemCount()` 就是
     * [videoList] 的 size，在后台线程往里 add/clear 会让 `getItemCount()` 抢在
     * `notifyItemRangeInserted` / `notifyDataSetChanged` 之前变化，主线程下一趟 layout 就抛
     * `IndexOutOfBoundsException: Inconsistency detected. Invalid view holder adapter position`
     * （线上崩溃；收藏夹管理页 #160、短视频信息流 #300 同源）。
     *
     * <p>v3 接口只认 media_id，没有 media_id 就没法取内容。
     */
    private fun fetchPage(page: Int, out: ArrayList<VideoCard>): Int =
        if (mediaId > 0) {
            FavoriteApi.getFolderVideosNew(
                mediaId,
                page,
                out,
                sortOrder,
                searchKeyword.takeIf { it.isNotEmpty() }
            )
        } else -1

    /**
     * 主线程：把整份内容换成**新的 list + 新的 adapter**。
     *
     * <p>「换 list 要换 adapter」是硬要求（见 docs/architecture-map.md 收藏夹列表页那条坑）：
     * adapter 构造时就攥着那份 list 的引用，而且开了 stable id（`getItemId` 直接按下标取卡片）。
     * 在旧实例上 clear/addAll 再 notifyDataSetChanged，等于让已有的 view holder 拿着旧位置
     * 去对一份已经被改过的数据，口径一错就是 Inconsistency。
     */
    private fun showList(items: List<VideoCard>) {
        // 合集条目的总时长先吃缓存再建 adapter：卡片第一次绑定就是对的，不用先画个空角标再刷
        applyCachedCollectionDurations(items)
        videoList = ArrayList(items)
        videoCardAdapter = VideoCardAdapter(this, videoList).also {
            bindAdapter(it)
        }
        setAdapter(videoCardAdapter!!)
        fillCollectionCardDurations(videoList)
        updateMultiEntryBar()
    }

    /**
     * 收藏夹里的「视频合集」条目（type=21）没有总时长：接口只给合集 id 和里面的视频数，
     * 总时长得逐页求和。这里先把 [CollectionDurationStore] 里缓存的填上（纯内存查表）。
     *
     * <p>之所以在卡片上求、而不是给合集卡片单开一种样式：卡片角标本来就按
     * {@code card.duration} 画，填上总和即可，样式与普通视频卡完全一致。
     */
    private fun applyCachedCollectionDurations(cards: List<VideoCard>) {
        for (card in cards) {
            if (card.favType != FAV_TYPE_COLLECTION || card.duration > 0) continue
            val cached = CollectionDurationStore.peek(card.aid)
            if (cached > 0) card.duration = cached
        }
    }

    /**
     * 后台串行求合集条目的总时长，求到一个刷一行。
     *
     * <p>串行而非并发：一屏十几张合集卡并发请求既有风控风险，也会瞬间打满请求数；
     * 同一个 season 的重复求由 [CollectionDurationStore.loadOrFetch] 自己拦掉。
     * 开关关着直接跳过——卡片上不显示时长，这些请求就毫无意义。
     */
    private fun fillCollectionCardDurations(cards: List<VideoCard>) {
        if (cards.isEmpty()) return
        if (!SharedPreferencesUtil.getBoolean(SettingsKeys.SHOW_VIDEO_DURATION, SettingsKeys.SHOW_VIDEO_DURATION_DEFAULT)) return
        val pending = cards.filter { it.favType == FAV_TYPE_COLLECTION && it.duration <= 0 }
        if (pending.isEmpty()) return
        CenterThreadPool.run {
            for (card in pending) {
                // 合集条目的 aid 就是 season_id（见 FavoriteApi.fetchFolderMedias 里对 id 的注释）
                val seconds = CollectionDurationStore.loadOrFetch(card.aid) {
                    SeriesApi.getSeasonTotalDurationSeconds(card.aid)
                }
                if (seconds <= 0) continue
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    card.duration = seconds
                    // 列表可能已经翻页 / 重拉过，按对象身份重新定位
                    val index = videoList.indexOfFirst { it === card }
                    if (index >= 0) videoCardAdapter?.notifyItemChanged(index)
                }
            }
        }
    }

    private companion object {
        /** 收藏夹内容类型里的「视频合集」（x/v3/fav/resource/list 的 type=21，见 [VideoCard.favType]）。 */
        const val FAV_TYPE_COLLECTION = 21
    }

    private fun loadFirstPage() {
        // 代数在**发起时**自增：回包时对不上，说明中途又重拉过一次，这份结果已经过期
        val generation = ++listGeneration
        CenterThreadPool.run {
            try {
                val loaded = ArrayList<VideoCard>()
                val result = fetchPage(page, loaded)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (generation != listGeneration) return@runOnUiThread
                    if (result == -1) {
                        loadFail()
                        return@runOnUiThread
                    }
                    if (result == 1) bottom = true
                    // 整份替换：新 list + 新 adapter（绝不在旧 list 上原地改）
                    showList(loaded)
                    if (loaded.isEmpty()) {
                        // 「搜索无结果」和「收藏夹本来就是空的」是两种状态，别让用户以为内容被清空了
                        emptyView?.text =
                            if (searchKeyword.isNotEmpty()) getString(R.string.fav_port_search_empty)
                            else getString(R.string.text_list_empty)
                        showEmptyView()
                    } else {
                        hideEmptyView()
                    }
                // 首屏就绪后交给可选私有功能（它可能消费 intent 里的一次性标记）
                    OptionalFeatures.favoriteSelectionOnFirstPage(this, loaded.isNotEmpty())
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                runOnUiThread { if (!isFinishing && !isDestroyed) loadFail(e) }
            }
        }
    }

    private fun bindAdapter(adapter: VideoCardAdapter) {
        // 点击行为由两个独立开关决定（设置 → 高级与实验 → 功能开关）：
        // 「虚拟合集」只负责组合集，「收藏夹视频点击即播」负责点卡片是不是直接播；
        // 两个都关时回到默认行为——进视频详情页。
        // 开关在**点击时**读，不在绑定适配器时缓存一次：否则本页开着去设置里改完回来不生效。
        adapter.onItemClickListener = click@ { position, videoCard ->
            if (videoCard.favType == FavoriteApi.FAV_TYPE_AUDIO &&
                !OptionalFeatures.favoriteSelectionActive(this)
            ) {
                AudioEntry.open(this, videoCard.aid)
                return@click
            }
            when (VirtualCollectionPrefs.favoriteClickAction(
                selectionMode = OptionalFeatures.favoriteSelectionActive(this),
                collectionEnabled = VirtualCollectionPrefs.collectionEnabled(),
                clickPlayEnabled = VirtualCollectionPrefs.clickPlayEnabled()
            )) {
                // 多选模式下点击 = 勾选/取消勾选
                VirtualCollectionPrefs.ClickAction.SELECT -> OptionalFeatures.favoriteSelectionToggle(this, position)
                VirtualCollectionPrefs.ClickAction.PLAY_COLLECTION ->
                    playFavoriteVirtualCollection(position, videoCard.aid, mediaId, folderName)
                VirtualCollectionPrefs.ClickAction.PLAY_SINGLE -> playSingleFavoriteVideo(videoCard)
                // 功能二关闭（默认）：进视频详情页，想整夹连播走长按菜单
                VirtualCollectionPrefs.ClickAction.OPEN_DETAIL ->
                    TerminalContext.getInstance().enterVideoDetailPage(this, videoCard.aid, videoCard.bvid, "video")
            }
        }

        adapter.setOnLongClickListener { position ->
            // 交给可选私有功能处理；它不接手时走本页的管理/只读菜单。
            if (OptionalFeatures.favoriteSelectionActive(this)) {
                OptionalFeatures.favoriteSelectionToggle(this, position)
                true
            } else {
                onItemLongClick(position)
            }
        }
        // 把新 adapter 交给可选私有功能；公开构建下这里什么都不做
        OptionalFeatures.favoriteSelectionBindAdapter(this, adapter)
    }

    /**
     * 功能一开着、但点卡片不会连播时，长按菜单补一个「以虚拟合集连播」入口。
     *
     * 功能二开着时点击本身就是整夹连播，菜单里再给一项只是重复；功能一关着时连播本身就不该提供。
     */
    private fun shouldOfferCollectionPlay(): Boolean =
        VirtualCollectionPrefs.collectionEnabled() && !VirtualCollectionPrefs.clickPlayEnabled()

    private fun onItemLongClick(position: Int): Boolean {
        // 自己的收藏夹：长按弹管理菜单（详情/复制/移动/多选/取消收藏）
        if (writable) {
            showManageMenu(position)
            return true
        }
        // 别人的收藏夹（只读）：写操作一概不给，但**看信息是只读的**，所以只弹「视频详情」。
        // 之前这里直接 return false，长按回落成"快速缓存"，用户在这个页面连详情页都进不去
        // （点击又会被虚拟合集连播接管）。
        if (readOnly) {
            showReadOnlyMenu(position)
            return true
        }
        // 兜底：拿不到 media_id 时按只读处理（v3 接口下正常不会走到这里，
        // 老 x/space/fav/arc 链路已随接口迁移整体移除）
        showReadOnlyMenu(position)
        return true
    }

    /** 别人收藏夹（只读）的长按菜单：视频详情 +（功能一开着时）以虚拟合集连播。 */
    private fun showReadOnlyMenu(position: Int) {
        val card = videoList.getOrNull(position) ?: return
        val actions = ArrayList<FavoriteAction>()
        val isAudio = card.favType == FavoriteApi.FAV_TYPE_AUDIO
        if (isAudio) {
            actions.add(FavoriteAction(UiText.of("播放音频"), false) {
                AudioEntry.open(this, card.aid)
            })
        } else {
            actions.add(FavoriteAction(UiText.of("视频详情"), false) {
                TerminalContext.getInstance().enterVideoDetailPage(this, card.aid, card.bvid, "video")
            })
        }
        if (!isAudio && shouldOfferCollectionPlay()) {
            actions.add(FavoriteAction(UiText.of("以虚拟合集连播"), false) {
                playFavoriteVirtualCollection(position, card.aid, mediaId, folderName)
            })
        }
        actions.add(FavoriteAction(getString(R.string.audio_entry_listen_from_here), false) {
            listenFavoriteCollection(startPosition = position, tryResume = false)
        })
        actions.add(FavoriteAction(getString(R.string.audio_entry_listen_all_resume), false) {
            listenFavoriteCollection(startPosition = 0, tryResume = true)
        })
        TerminalDialog.menu(
            context = this,
            title = card.title,
            items = actions.map { it.text }
        ) { which -> actions[which].action() }.show()
    }

    private fun showManageMenu(position: Int) {
        val card = videoList.getOrNull(position) ?: return
        val actions = ArrayList<FavoriteAction>()
        val isAudio = card.favType == FavoriteApi.FAV_TYPE_AUDIO
        // 默认点击在虚拟合档下是「整个收藏夹连播」，用户想去某一条的详情页时没有入口，
        // 只能关掉虚拟合集开关——所以这里补一个直达详情页的项。
        // 放第一位：它是唯一「看信息」而非「改收藏夹结构」的动作。
        if (isAudio) {
            actions.add(FavoriteAction(UiText.of("播放音频"), false) {
                AudioEntry.open(this, card.aid)
            })
        } else {
            actions.add(FavoriteAction(UiText.of("视频详情"), false) {
                TerminalContext.getInstance().enterVideoDetailPage(this, card.aid, card.bvid, "video")
            })
        }
        // 功能二关闭（默认）时点击不连播，这里补第二个播放入口：整夹连播。
        // 功能二开着时点击本身就是连播，不必重复给。
        if (!isAudio && shouldOfferCollectionPlay()) {
            actions.add(FavoriteAction(UiText.of("以虚拟合集连播"), false) {
                playFavoriteVirtualCollection(position, card.aid, mediaId, folderName)
            })
        }
        actions.add(FavoriteAction(getString(R.string.audio_entry_listen_from_here), false) {
            listenFavoriteCollection(startPosition = position, tryResume = false)
        })
        actions.add(FavoriteAction(getString(R.string.audio_entry_listen_all_resume), false) {
            listenFavoriteCollection(startPosition = 0, tryResume = true)
        })
        actions.add(FavoriteAction(UiText.of("复制到…"), false) { showTargetFolderPicker(card, false) })
        actions.add(FavoriteAction(UiText.of("移动到…"), false) { showTargetFolderPicker(card, true) })
        // 多选入口只由可选私有功能提供；公开构建下这里是空的，菜单只剩单条操作
        val selectionLabel = OptionalFeatures.favoriteSelectionMenuLabel(this)
        if (writable && selectionLabel != null) {
            actions.add(FavoriteAction(selectionLabel, false) {
                OptionalFeatures.favoriteSelectionMenuEnter(this)
            })
        }
        // 「取消收藏」是破坏性操作，用 danger 标出危险色（不再按显示文案找出它）
        actions.add(FavoriteAction(UiText.of("取消收藏"), true) { confirmRemoveFavorite(card) })
        TerminalDialog.menu(
            context = this,
            title = card.title,
            items = actions.map { it.text },
            danger = actions.indices.filter { actions[it].danger }.toSet()
        ) { which -> actions[which].action() }.show()
    }

    /** 拉自己的收藏夹列表让用户选目标（排除当前这个） */
    private fun showTargetFolderPicker(card: VideoCard, move: Boolean) {
        CenterThreadPool.run {
            try {
                val targets = FavoriteApi.getFavoriteFolders(mid).filter { it.mediaId > 0 && it.mediaId != mediaId }
                runOnUiThread {
                    if (targets.isEmpty()) {
                        MsgUtil.showMsg(UiText.of("没有别的收藏夹可以放喵~"))
                        return@runOnUiThread
                    }
                    TerminalDialog.menu(
                        context = this@FavoriteVideoListActivity,
                        title = if (move) UiText.of("移动到…") else UiText.of("复制到…"),
                        items = targets.map { it.name }
                    ) { which -> transfer(card, targets[which].mediaId, move) }.show()
                }
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    private fun transfer(card: VideoCard, targetMediaId: Long, move: Boolean) {
        CenterThreadPool.run {
            try {
                val code = if (move) FavoriteApi.moveResources(mediaId, targetMediaId, listOf(card))
                else FavoriteApi.copyResources(mediaId, targetMediaId, listOf(card))
                runOnUiThread {
                    if (code == 0) {
                        MsgUtil.showMsg(if (move) UiText.of("已移动") else UiText.of("已复制"))
                        if (move) removeItem(card)
                    } else {
                        MsgUtil.showMsg(FavoriteApi.resourceErrorMsg(code))
                    }
                }
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    private fun confirmRemoveFavorite(card: VideoCard) {
        TerminalDialog.confirm(
            context = this,
            title = UiText.of("取消收藏"),
            message = UiText.fmt("确定把《%1\$s》从收藏夹里去掉吗？", card.title),
            confirmText = UiText.of("取消收藏")
        ) {
            CenterThreadPool.run {
                try {
                    // 带上 favType：收藏夹里可能有音频/视频合集，写死 2 会把它们的 id 当成 avid 发出去
                    val code = FavoriteApi.deleteFavorite(card.aid, card.favType, mediaId)
                    runOnUiThread {
                        if (code == 0) {
                            MsgUtil.showMsg(UiText.of("已取消收藏"))
                            removeItem(card)
                        } else {
                            MsgUtil.showMsg(UiText.fmt("取消失败，错误码：%1\$s", code))
                        }
                    }
                } catch (e: Exception) {
                    report(e)
                }
            }
        }.show()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun removeItem(card: VideoCard) {
        // 按 aid 反查而不是 indexOf：列表可能已经刷新过，对象相等性不可靠，aid 才是这条稿件的身份
        val index = videoList.indexOfFirst { it.aid == card.aid }
        if (index < 0) return
        videoList.removeAt(index)
        videoCardAdapter?.notifyItemRemoved(index)
        videoCardAdapter?.notifyItemRangeChanged(index, videoList.size - index)
        if (videoList.isEmpty()) showEmptyView()
        updateMultiEntryBar()
    }

    private fun continueLoading(page: Int) {
        // 发起时的代数：请求期间整份重拉过（切排序 / 换关键词 / 重新拉首屏）就说明这一页属于旧口径
        val generation = listGeneration
        CenterThreadPool.run {
            try {
                val loaded = ArrayList<VideoCard>()
                val result = fetchPage(page, loaded)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (generation != listGeneration) {
                        // 整份内容已经换过（showList 换的是新 list），这一页丢掉；顺手复位翻页占用
                        setRefreshing(false)
                        return@runOnUiThread
                    }
                    if (result != -1) {
                        Log.e("debug", "下一页")
                        // 追加与通知必须在同一个主线程 turn 里做完：中间留一个 layout 的空档，
                        // getItemCount() 就领先于 adapter 的可见条数了（见 docs/agents/pitfalls.md）
                        val lastSize = videoList.size
                        // 缓存的总时长在插入前填好，卡片第一次绑定就是对的
                        applyCachedCollectionDurations(loaded)
                        videoList.addAll(loaded)
                        videoCardAdapter?.notifyItemRangeInserted(lastSize, loaded.size)
                        updateMultiEntryBar()
                        if (result == 1) {
                            Log.e("debug", "到底了")
                            bottom = true
                        }
                        fillCollectionCardDurations(loaded)
                    }
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                runOnUiThread { if (!isFinishing && !isDestroyed) loadFail(e) }
            }
        }
    }

    /**
     * 只播这一条视频（功能二「点卡片直接播放」开着、功能一「虚拟合集」关着）。
     *
     * <p>播放列表用 `VideoInfo` 自己的分P：多P 视频会带上它的各分P，和详情页点播放的效果一致；
     * 不组成收藏夹合集，所以不带 `virtualCollection` 标记。
     *
     * <p>`enterableInfo` 仍要带过去：这条要是多P 或属于某个真实合集，播放器的选集卡片上
     * 才会有「进入分P / 进入合集」那一行（否则播放器拿不到它的 videoInfo）。
     */
    private fun playSingleFavoriteVideo(card: VideoCard) {
        if (card.favType == FavoriteApi.FAV_TYPE_AUDIO) {
            AudioEntry.open(this, card.aid)
            return
        }
        CenterThreadPool.run {
            try {
                val videoInfo = VideoInfoApi.getVideoInfo(card.aid)
                if (videoInfo == null || videoInfo.cids.isEmpty()) {
                    runOnUiThread { MsgUtil.showMsg(UiText.of("获取视频信息失败")) }
                    return@run
                }
                val playerData = videoInfo.toPlayerData(0)
                playerData.enterableInfo = videoInfo
                runOnUiThread {
                    try {
                        PlayerApi.startGettingUrl(playerData)
                    } catch (e: Exception) {
                        MsgUtil.err(e)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { MsgUtil.err(e) }
            }
        }
    }

    /**
     * 以手表听歌模式播放当前收藏夹（保留两层虚拟合集树、按收藏夹独立断点续听、后台自动续拉剩余分页）。
     */
    private fun listenFavoriteCollection(startPosition: Int, tryResume: Boolean) {
        if (videoList.isEmpty()) {
            MsgUtil.showMsg(UiText.of("收藏夹为空"))
            return
        }
        val tracks = videoList.map { it.toFavoriteAudioTrack() }
        val source = AudioPlaylistSource.favorite(
            mediaId = if (mediaId > 0L) mediaId else folderName.hashCode().toLong(),
            title = folderName,
            order = sortOrder,
            keyword = searchKeyword,
            nextPage = (page + 1).coerceAtLeast(2),
            hasMore = !bottom && !aggregateMode && mediaId > 0L
        )
        AudioPlayerService.startQueue(
            context = this,
            tracks = tracks,
            startIndex = startPosition.coerceIn(0, tracks.lastIndex),
            source = source,
            tryResume = tryResume,
            openPlayerUi = true
        )
    }

    /**
     * 播放收藏夹虚拟合集：将收藏夹内的所有视频组成合集，传入播放器实现连续播放
     * @param startPosition 点击的视频在列表中的位置
     * @param startAid 点击的视频aid（作为起始播放位置）
     * @param folderId 收藏夹ID
     * @param folderName 收藏夹名称
     */
    private fun playFavoriteVirtualCollection(startPosition: Int, startAid: Long, folderId: Long, folderName: String) {
        if (videoList.isEmpty()) {
            MsgUtil.showMsg(UiText.of("收藏夹为空"))
            return
        }

        // 后台线程只读快照：主线程翻页 / 换排序会改这份 list，直接迭代它可能踩
        // ConcurrentModificationException，也拿不到一份前后一致的列表
        val snapshot = ArrayList(videoList)

        // 在后台线程获取起始视频的cid
        CenterThreadPool.run {
            try {
                // 构建合集的pagenames和cids
                val pagenames = ArrayList<String>()
                val cids = ArrayList<Long>()
                var firstCid: Long = 0

                for (v in snapshot) {
                    pagenames.add(v.title)
                    cids.add(v.aid) // 使用aid作为标识，实际播放时会重新获取cid
                }

                // 起播项：点击位置是权威值。原先只按 aid 反查（`v.aid == startAid`），
                // 接口没给 id（每条 aid 都是 0）或列表里 aid 重复时会一直停在第 0 条，
                // 表现就是"点哪条都播第一条"（反馈 #104）。定不下来时明说，不猜第 0 条。
                val startPageIndex = VirtualCollectionStart.resolveOnline(startPosition, startAid, cids)
                if (startPageIndex < 0) {
                    runOnUiThread {
                        MsgUtil.showMsg(getString(R.string.uitext_locallistactivity_034))
                    }
                    return@run
                }

                // 起播这条的 aid 必须与 startPageIndex 取自同一处，
                // 否则会"选集高亮在第 3 条、实际播的是第 1 条"
                val firstAid = snapshot[startPageIndex].aid
                val videoInfo = VideoInfoApi.getVideoInfo(firstAid)
                if (videoInfo != null && videoInfo.cids.isNotEmpty()) {
                    firstCid = videoInfo.cids[0]
                }

                if (firstCid <= 0) {
                    runOnUiThread { MsgUtil.showMsg(UiText.of("获取视频信息失败")) }
                    return@run
                }

                // 构建PlayerData
                val playerData = PlayerData(PlayerData.TYPE_VIDEO)
                playerData.title = UiText.fmt("%1\$s（虚拟合集）", folderName)
                playerData.aid = firstAid
                playerData.cid = firstCid
                playerData.pagenames = pagenames
                playerData.cids = cids
                playerData.currentPageIndex = startPageIndex
                // 标记"cids 里装的是 aid 不是 cid"：播放器切集时必须靠这个标志走对分支，
                // 否则会把 aid 当 cid（或反过来）去取流
                playerData.virtualCollection = true

                // **点开一条不等于进入它的"文件夹"**（26.10.16 用户明确要求改成手动）：
                // 这里只起播收藏夹这条列表。若这一条是多P 视频或属于某个真实合集，
                // 播放器的选集卡片上会多出一行「进入分P / 进入合集」，由用户点了才换列表。
                // 自动进入会在你只想顺着收藏夹听的时候，突然被换成一门 105 讲课程的分P 列表，
                // 收藏夹里后面的条目全被跳过——所以不做。
                //
                // 但"这一条能不能进得去"得让播放器知道：起播这条不走播放器的 switchToOnlinePage，
                // 它拿不到 videoInfo。上面这次请求已经拿到了，顺手带过去（省掉播放器再请求一次）。
                playerData.enterableInfo = videoInfo
                // 连播「按 UP 主投稿」要的是**这条视频的作者**，不是登录账号的 mid（见 PlayerData#uploaderMid）。
                // 这条起播路径不走 VideoInfo.toPlayerData（列表是自己拼的），所以要单独补；
                // 上面的请求已经把 videoInfo 拿在手里，不补的话播放器为点连播还得再查一次。
                playerData.uploaderMid = videoInfo?.uploaderMid() ?: 0L

                // 在主线程启动播放
                runOnUiThread {
                    try {
                        PlayerApi.startGettingUrl(playerData)
                    } catch (e: Exception) {
                        MsgUtil.err(e)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { MsgUtil.err(e) }
            }
        }
    }

    // ==================== 收藏夹内搜索（服务端 keyword） ====================

    /**
     * 搜索入口：复用公共布局里的 `filterBar`。
     *
     * <p>收藏夹页本来不用 filterBar（它是「稍后再看」页三个筛选项专用的），这里把它显示出来、
     * 把自带的三个筛选项隐藏，再程序化加一个占满整行的搜索项。不新增 res/layout：
     * 写权限里没有布局目录，而且手表屏幕上多占一行就少一条视频。
     *
     * <p>搜索走服务端：`x/v3/fav/resource/list` 的 `keyword` 参数（实测标题与 UP 名都参与匹配、
     * 可与 order 同时生效、分页正常），换关键词时从第一页重拉，不是本地过滤。
     */
    private fun setupSearchBar() {
        val filterBar = findViewById<LinearLayout>(R.id.filterBar) ?: return
        filterBar.visibility = View.VISIBLE
        // 方案 A：搜索与排序合成一行紧凑胶囊，省下独立 sortBar 的一整行表盘高度
        SegmentedBarStyle.applyTrack(filterBar)
        // filterBar 自带三项是「稍后再看」的筛选项，收藏夹页没有对应的数据含义，必须藏掉
        findViewById<View>(R.id.filterAll)?.visibility = View.GONE
        findViewById<View>(R.id.filterUnfinished)?.visibility = View.GONE
        findViewById<View>(R.id.clearWatched)?.visibility = View.GONE

        val density = resources.displayMetrics.density
        val padV = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4f, resources.displayMetrics).toInt()
        val padH = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 6f, resources.displayMetrics).toInt()
        val gapPx = (4f * density).toInt()
        val barMinH = (32f * density).toInt()

        val searchBtn = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f).apply {
                marginEnd = gapPx
            }
            gravity = Gravity.CENTER
            minHeight = barMinH
            setPadding(padH, padV, padH, padV)
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = SegmentedBarStyle.itemBackground(context, false)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            isSingleLine = true
            setOnClickListener { promptSearch() }
        }
        val sortBtn = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.CENTER
            minHeight = barMinH
            setPadding(padH, padV, padH, padV)
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = SegmentedBarStyle.itemBackground(context, true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            isSingleLine = true
            setOnClickListener { showSortMenu() }
        }
        searchBar = searchBtn
        sortButton = sortBtn
        filterBar.addView(searchBtn)
        filterBar.addView(sortBtn)
        // 单行紧凑工具条参与「列表一滚动就收起」
        setupAutoHideBars(filterBar)
        updateSearchBar()
        updateSortColors()
        if (com.RobinNotBad.BiliClient.util.view.WatchChrome.isTight(this)) {
            val compactPadV = (2f * density).toInt()
            listOf(searchBtn, sortBtn).forEach {
                it.minHeight = 0
                it.minimumHeight = 0
                it.includeFontPadding = false
                it.setLineSpacing(0f, 1f)
                it.setPadding(padH, compactPadV, padH, compactPadV)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.fitSingleLine(it)
                com.RobinNotBad.BiliClient.util.view.WatchChrome.trimCompactHeight(it)
            }
        }
    }

    private fun updateSearchBar() {
        val bar = searchBar ?: return
        bar.text =
            if (searchKeyword.isEmpty()) getString(R.string.fav_search_short)
            else getString(R.string.fav_port_search_active, searchKeyword)
        // 有关键词 = 正在生效的筛选，按选中胶囊的样子画；无关键词 = 次级透明按钮
        SegmentedBarStyle.applyItem(bar, searchKeyword.isNotEmpty())
    }

    private fun promptSearch() {
        if (searchKeyword.isEmpty()) showSearchInput() else showSearchMenu()
    }

    private fun showSearchInput() {
        TerminalDialog.input(
            context = this,
            title = getString(R.string.fav_port_search_dialog_title),
            hint = getString(R.string.fav_port_search_hint),
            initialText = searchKeyword,
            confirmText = getString(R.string.fav_port_search_confirm),
            cancelText = getString(R.string.fav_port_search_cancel)
        ) { keyword -> applyKeyword(keyword) }.show()
    }

    /**
     * 已有关键词时的菜单：修改 / 清除。
     *
     * <p>清除不能靠「输入框留空点确定」——[TerminalDialog.input] 对空文本既不回调也不关窗。
     */
    private fun showSearchMenu() {
        TerminalDialog.menu(
            context = this,
            title = getString(R.string.fav_port_search_current, searchKeyword),
            items = listOf(
                getString(R.string.fav_port_search_edit),
                getString(R.string.fav_port_search_clear)
            )
        ) { which ->
            if (which == 0) showSearchInput() else applyKeyword("")
        }.show()
    }

    private fun applyKeyword(keyword: String) {
        val normalized = keyword.trim()
        if (normalized == searchKeyword) return
        searchKeyword = normalized
        updateSearchBar()
        // 搜索是服务端参数，必须从第一页重拉；重拉前退出多选，避免勾选状态指向旧结果
        OptionalFeatures.favoriteSelectionOnListReset(this)
        expandAutoHideBars()
        page = 1
        bottom = false
        // 同 switchSort：不原地 clear，整份内容由 loadFirstPage 回包时换新 list + 新 adapter
        loadFirstPage()
    }

    // ==================== 跨夹「全部收藏」聚合（只读） ====================

    /**
     * 加载跨夹聚合列表。
     *
     * <p>服务端没有聚合接口：`type=1`（文档里的「全部收藏夹」）在未登录 / 看别人收藏夹时
     * 返回 `11010`，所以按「每个夹取第一页 → 本地合并」实现。夹数上限
     * [FavoriteAggregatePolicy.DEFAULT_MAX_FOLDERS]、条数上限
     * [FavoriteAggregatePolicy.DEFAULT_MAX_ITEMS]，合并/去重/排序规则都在该策略类里
     * （纯函数，带 JVM 单测）。只读：不提供复制/移动/删除。
     */
    private fun loadAggregate() {
        findViewById<View>(R.id.sortBar)?.visibility = View.GONE
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                val folders = FavoriteApi.getFavoriteFolders(mid)
                val pages = ArrayList<FavoriteAggregatePolicy.FolderPage>()
                var loaded = 0
                for (folder in folders) {
                    if (loaded >= FavoriteAggregatePolicy.DEFAULT_MAX_FOLDERS) break
                    if (folder.mediaId <= 0) {
                        pages.add(
                            FavoriteAggregatePolicy.FolderPage(folder.mediaId, folder.name, emptyList(), failed = true)
                        )
                        continue
                    }
                    loaded++
                    try {
                        val result = FavoriteApi.fetchFolderMedias(folder.mediaId, 1, FavoriteApi.ORDER_FAV_TIME, null)
                        pages.add(
                            FavoriteAggregatePolicy.FolderPage(
                                folder.mediaId,
                                folder.name,
                                result.items,
                                failed = result.code < 0
                            )
                        )
                    } catch (e: Exception) {
                        // 单个夹失败不影响整体：记一笔，最后在汇总提示里告诉用户有几个没读到
                        Log.e("debug", "聚合收藏夹失败 mediaId=" + folder.mediaId, e)
                        pages.add(
                            FavoriteAggregatePolicy.FolderPage(folder.mediaId, folder.name, emptyList(), failed = true)
                        )
                    }
                }
                val merged = FavoriteAggregatePolicy.merge(pages)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    // 聚合也是「整份替换」：换新 list + 新 adapter，并让之前排队的请求一律作废
                    listGeneration++
                    val cards = merged.items.map { it.card }
                    showList(cards)
                    if (cards.isEmpty()) {
                        emptyView?.text = getString(R.string.fav_port_aggregate_empty)
                        showEmptyView()
                    } else {
                        hideEmptyView()
                        MsgUtil.showMsg(
                            getString(
                                R.string.fav_port_aggregate_summary,
                                merged.items.size,
                                merged.folderCount,
                                merged.failedFolderCount
                            )
                        )
                    }
                    // 聚合只取各夹第一页，没有「更多」可加载
                    bottom = true
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                // 这里还在后台线程：loadFail 会碰 SwipeRefreshLayout 和 Toast，必须回主线程再调
                runOnUiThread { if (!isFinishing && !isDestroyed) loadFail(e) }
            }
        }
    }

}
