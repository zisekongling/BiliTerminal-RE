package com.RobinNotBad.BiliClient.activity.video.collection

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardHolder
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.SubscriptionApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.model.Collection
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.player.CollectionResumePolicy
import com.RobinNotBad.BiliClient.player.CollectionResumeStore
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.CacheMediaPolicy
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DurationText
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.ResumeMark
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.subscriptionErrorText
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.TopbarActions
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions

import java.io.File

class CollectionInfoActivity : RefreshListActivity() {

    private var fromAid = -1L
    private var loadedCollection: Collection? = null
    private var resumeAid = -1L
    private var cardAdapter: CardAdapter? = null
    private var sectionAdapter: SectionAdapter? = null
    /** 「下载全部（音频）」正在跑，防止连点把同一批重复入队。 */
    private var downloadingAllAudio = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        fromAid = intent.getLongExtra("fromVideo", -1)
        setPageName(UiText.of("合集详情"))
        // 失败后可点空态重试（失败结果不入缓存，重建即重新请求）
        setOnEmptyRetry { recreate() }

        TerminalContext.getInstance().getVideoInfoByAidOrBvId(fromAid, null).observe(this) { result ->
            result.onSuccess { videoInfo ->
                val collection = videoInfo.collection
                if (collection == null) {
                    // 视频不属于任何合集时 collection 为 null，此前直接 collection!! 会在这里崩溃
                    showEmptyView()
                    setRefreshing(false)
                    return@onSuccess
                }

                val adapter: RecyclerView.Adapter<RecyclerView.ViewHolder>
                // 定位目标 = 「上次在这个合集里看的那一集」，没有记录/记录失效时回落到入口视频。
                // 两个分支都要定位：以前只有 SectionAdapter 会滚，从「收藏的合集」那种
                // 只有 cards 的形态进来时永远停在顶部（反馈 #105 / #108）。
                if (collection.sections == null && collection.cards != null) {
                    cardAdapter = CardAdapter(this, collection, { resumeAid }, { confirmDownloadAllAudio() }, { startListenCollection() })
                    sectionAdapter = null
                    adapter = cardAdapter!!
                } else if (collection.sections != null) {
                    sectionAdapter = SectionAdapter(this, collection, recyclerView, { resumeAid }, { confirmDownloadAllAudio() }, { startListenCollection() })
                    cardAdapter = null
                    adapter = sectionAdapter!!
                } else {
                    finish()
                    return@onSuccess
                }

                loadedCollection = collection
                resumeAid = resolveResumeAid(collection, fromAid)
                hideEmptyView()
                setAdapter(adapter)
                // 定位放在 setAdapter 之后：scrollToPosition 只是登记「下次布局时滚到哪」，
                // 先于 setAdapter 调用虽然也能生效，但那就依赖布局时序了；数据就位再登记更稳。
                scrollToResumePosition()
                setRefreshing(false)
                setupSubscribeBar(collection)
            }.onFailure { error ->
                // 此前只写了 onSuccess：请求失败时既没有提示，setRefreshing(false) 也永不执行，
                // 页面会一直转圈。注意原代码还多读了 season_id / mid 两个 extra，
                // 但全库没有任何地方 putExtra 它们（唯一入口只传 fromVideo），属于死变量，已删除。
                showEmptyView()
                setRefreshing(false)
                MsgUtil.err(error)
            }
        }
    }

    /**
     * 回到合集页时，只有「上次看到的那一集」真的变了才重新定位。
     *
     * <p>观看动作发生在别的页面（详情页 / 分页 / 播放器内换集），观看记录因此可能已经变了；
     * 但用户自己滑到第 20 集、接个电话再回来时记录没变，不能也被拽回第 5 集。
     * 首次进入时数据还没回来，这里是 no-op，等 observer 回调里再定位。
     */
    override fun onResume() {
        super.onResume()
        val collection = loadedCollection ?: return
        val target = resolveResumeAid(collection, fromAid)
        if (target == resumeAid) return
        resumeAid = target
        // 「上次看到」标记画在列表项上，目标变了要重画那一行
        cardAdapter?.notifyDataSetChanged()
        sectionAdapter?.notifyDataSetChanged()
        scrollToResumePosition()
    }

    /** 把列表滚到「上次看到的那一集」；没有数据 / 记录失效 / 不在本合集时不动。 */
    private fun scrollToResumePosition() {
        val position = cardAdapter?.findCardPosition(resumeAid)
            ?: sectionAdapter?.findEpisodePosition(resumeAid)
            ?: -1
        if (position >= 0) recyclerView.layoutManager?.scrollToPosition(position)
    }

    /**
     * 进入合集页时该定位到哪一集。
     *
     * 判定逻辑全部在 [CollectionResumePolicy]（纯函数，有单测）：这里只负责把
     * 「本地记录」和「本合集现有的 aid」两样现实数据喂进去。
     * `ugc_season` 拿不到 id 时退到全局的「最近一次在无 id 合集里看到哪一集」。
     */
    private fun resolveResumeAid(collection: Collection, fromAid: Long): Long {
        val seasonId = collection.id.toLong()
        val memberAids = displayedAids(collection)
        if (seasonId <= 0) {
            return CollectionResumePolicy.resolveFallbackAid(
                fromAid = fromAid,
                lastPlayedAid = CollectionResumeStore.lastPlayed(),
                memberAids = memberAids
            )
        }
        return CollectionResumePolicy.resolveTargetAid(
            fromAid = fromAid,
            seasonId = seasonId,
            record = CollectionResumeStore.read(seasonId),
            memberAids = memberAids
        )
    }

    /**
     * 合集里**列表上真能看到**的全部 aid（按展示顺序）。
     *
     * 刻意不用 [Collection.toPlaylist]：它会剔掉 cid 缺失的条目（播放列表没有 cid 就没法取流），
     * 但这里只关心「这一集在不在列表上」——那些条目列表照样会画出来，用播放列表的筛选结果
     * 去判断会让它们上面的记录静默失效，功能看起来像没生效。
     */
    private fun displayedAids(collection: Collection): List<Long> {
        val aids = ArrayList<Long>()
        val sections = collection.sections
        if (sections != null) {
            for (section in sections) for (episode in section.episodes) aids.add(episode.aid)
        } else {
            collection.cards?.forEach { aids.add(it.aid) }
        }
        return aids
    }

    // ==================== 听合集（纯音频） ====================

    private fun startListenCollection() {
        val collection = loadedCollection ?: return
        val tracks = ArrayList<AudioTrack>()
        val sections = collection.sections
        if (sections != null) {
            for (sec in sections) {
                for (ep in sec.episodes) {
                    val arc = ep.arc
                    tracks.add(
                        AudioTrack(
                            aid = ep.aid,
                            bvid = arc.bvid ?: "",
                            title = arc.title ?: "",
                            cover = arc.cover ?: collection.cover ?: ""
                        )
                    )
                }
            }
        } else {
            collection.cards?.forEach { c ->
                tracks.add(
                    AudioTrack(
                        aid = c.aid,
                        bvid = c.bvid ?: "",
                        title = c.title ?: "",
                        artist = c.upName ?: "",
                        cover = c.cover ?: collection.cover ?: ""
                    )
                )
            }
        }
        if (tracks.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.collection_download_all_audio_empty))
            return
        }
        val source = AudioPlaylistSource.collection(
            seasonId = if (collection.id > 0) collection.id.toLong() else collection.title.hashCode().toLong(),
            title = collection.title ?: getString(R.string.pagename_audio_player)
        )
        AudioPlayerService.startQueue(
            context = this,
            tracks = tracks,
            startIndex = 0,
            source = source,
            tryResume = true,
            openPlayerUi = true
        )
    }

    // ==================== 下载全部（音频） ====================

    /**
     * 合集信息卡上的「下载全部（音频）」入口。
     *
     * 合集里每一集都是独立 aid（不是同一个视频的分P），所以这里就是「每一集各自按仅音频入队」，
     * 与清晰度页那颗「仅音频」走同一条 [PlayerApi.startDownloadingAudioOnly]。
     */
    private fun confirmDownloadAllAudio() {
        val collection = loadedCollection ?: return
        val aids = displayedAids(collection)
        if (aids.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.collection_download_all_audio_empty))
            return
        }
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.collection_download_all_audio),
            message = getString(R.string.collection_download_all_audio_confirm, aids.size),
            confirmIsDanger = false,
            onConfirm = { startBatchAudioDownload(aids) }
        ).show()
    }

    /**
     * 逐集解析 audioUrl 并入队。
     *
     * 串行而不是并发：每一集都要单独取一次详情 + dash 才能拿到 audioUrl，一串并发请求容易被限流；
     * 合集通常十几到几十集，串行慢一点但结果可预期。单集失败只计数，不中断整批。
     * 跳过判据与分P批量下载（MultiPageActivity）同一套：目录里已有成品，或已在下载队列里。
     */
    private fun startBatchAudioDownload(aids: List<Long>) {
        if (downloadingAllAudio) {
            MsgUtil.showMsg(getString(R.string.collection_download_all_audio_busy))
            return
        }
        val root = FileUtil.resolveVideoDownloadDir(this)
        if (root == null) {
            MsgUtil.showMsg(getString(R.string.collection_download_all_audio_no_dir))
            return
        }
        downloadingAllAudio = true
        CenterThreadPool.run {
            var queued = 0
            var skipped = 0
            var failed = 0
            for (aid in aids) {
                try {
                    val info = VideoInfoApi.getVideoInfo(aid)
                    if (info.cids == null || info.cids.isEmpty()) {
                        failed++
                        continue
                    }
                    val folder = File(root, FileUtil.stringToFile(info.title))
                    val names = folder.list()?.toList()
                    if (CacheMediaPolicy.isDownloading(names) || CacheMediaPolicy.isCachedFolder(names)) {
                        skipped++
                        continue
                    }
                    val playerData = info.toPlayerData(0)
                    PlayerApi.getVideo(playerData, true)
                    val qn = playerData.qnValueList?.firstOrNull() ?: -1
                    if (qn <= 0) {
                        failed++
                        continue
                    }
                    PlayerApi.getVideoDash(playerData)
                    val audioUrl = playerData.audioUrl
                    if (audioUrl.isNullOrEmpty()) {
                        failed++
                        continue
                    }
                    PlayerApi.startDownloadingAudioOnly(info, 0, qn, audioUrl)
                    queued++
                } catch (e: Exception) {
                    // 单集失败（风控 / 该集需要付费 / 网络）不该把整批停掉，也不该静默：计数后继续
                    failed++
                    Logu.e("CollectionInfoActivity", "合集音频批量下载失败，aid=" + aid + "：" + e.message)
                }
            }
            CenterThreadPool.runOnUiThread {
                downloadingAllAudio = false
                MsgUtil.showMsg(getString(R.string.collection_download_all_audio_result, queued, skipped, failed))
            }
        }
    }

    // ==================== 合集订阅 ====================

    private var subToggle: TextView? = null
    private var isSubscribed = false
    private var seasonId = 0L

    /**
     * 合集详情页的「订阅 / 已订阅」胶囊（顶栏，26.12.02 取代原先那条件整行的灰字）。
     *
     * <p>订阅的是**视频合集**（season_id = ugc_season.id），接口 x/v3/fav/season/fav；
     * 状态查 x/space/fav/season/list 的 info.fav_state。自己的合集、未登录、拿不到
     * season_id 时才是真的不给入口；**状态查询失败（返回码非 0 / 抛异常）不再隐藏胶囊**，
     * 退回「订阅」态并打日志——早先这里查不到就整颗藏掉，用户会以为这个合集根本没有订阅入口。
     *
     * <p>位置与显隐统一交给 TopbarActions：方屏贴时钟左边、圆屏在标题下方单独一行居中
     * （26.12.02 起），不占用灵动岛接管的时钟位置。
     */
    private fun setupSubscribeBar(collection: Collection) {
        seasonId = collection.id.toLong()
        if (seasonId <= 0) {
            Log.i("SubscribeBar", "不显示订阅入口：seasonId=$seasonId")
            return
        }
        val myMid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
        if (myMid == 0L) {
            Log.i("SubscribeBar", "不显示订阅入口：未登录")
            return
        }
        if (collection.mid == myMid) {
            Log.i("SubscribeBar", "不显示订阅入口：自己的合集 seasonId=$seasonId")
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
                    if (res.first == 0) {
                        isSubscribed = res.second == 1
                        updateSubToggle()
                    } else {
                        // 查不到状态时不再把入口整个藏掉：那样用户会以为这个合集根本没有订阅入口。
                        // 保留胶囊并退回「订阅」态，真实状态交给点击时服务端二次校验。
                        Log.w(
                            "SubscribeBar",
                            "合集订阅状态查询失败 code=${res.first} seasonId=$seasonId"
                        )
                        isSubscribed = false
                        updateSubToggle()
                    }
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
                            getString(if (subscribe) R.string.msg_sub_subscribed else R.string.msg_subscription_cancelled)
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

    class CardAdapter(
        private val context: Context,
        private val collection: Collection,
        /** 当前「上次看到」的那一集；每次绑定都重读，页面在前台时记录变了也能重画标记。 */
        private val resumeAidProvider: () -> Long,
        /** 信息卡里「下载全部（音频）」按钮的动作；为 null 时按钮不显示（订阅合集页复用同一布局）。 */
        private val onDownloadAllAudio: (() -> Unit)? = null,
        /** 信息卡里「听合集（纯音频）」按钮的动作；为 null 时按钮不显示。 */
        private val onListenCollection: (() -> Unit)? = null
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val data: List<VideoCard> = collection.cards!!

        override fun getItemViewType(position: Int): Int {
            return if (position == 0) -1 else 0
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == -1) {
                val view = LayoutInflater.from(context).inflate(R.layout.cell_collection_info, parent, false)
                CollectionInfoHolder(view)
            } else {
                val view = VideoCardLayouts.inflateCard(LayoutInflater.from(context), parent)
                VideoCardHolder(view)
            }
        }

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is VideoCardHolder) {
                var pos = position - 1
                val videoCard = data[pos]
                holder.itemView.setOnClickListener {
                    TerminalContext.getInstance().enterVideoDetailPage(context, videoCard.aid, videoCard.bvid)
                }
                holder.showVideoCard(videoCard, context)
                if (videoCard.aid == resumeAidProvider()) {
                    // 标记文案与拼法统一走 ResumeMark（订阅合集详情、缓存列表用的是同一份），
                    // 反馈 #324 要的就是「三处同一套规则、同一个标记样式」。
                    // 它内部仍是 Spannable 拼接：showVideoCard 可能给标题套了颜色 span，
                    // 一旦转成 String 再拼，颜色会整个丢掉。
                    holder.title.text = ResumeMark.withTitle(context, holder.title.text)
                }
            } else if (holder is CollectionInfoHolder) {
                holder.name.text = collection.title
                holder.desc.text = if (TextUtils.isEmpty(collection.intro)) UiText.of("这里没有简介哦") else collection.intro
                holder.playTimes.text = UiText.fmt(UiText.of("共%1\$s"), collection.view)
                // 用 View 级 RequestManager：页面销毁后网络回调里再刷图不会抛
                // IllegalArgumentException: You cannot start a load for a destroyed activity（反馈 #399）
                GlideUtil.with(holder.cover).asDrawable().load(GlideUtil.url_hq(collection.cover))
                    .apply(GlideUtil.thumbOptions(holder.cover))
                    .transition(GlideUtil.getTransitionOptions())
                    .apply(GlideUtil.withPlaceholder(holder.cover.context, R.mipmap.placeholder))
                    .format(DecodeFormat.PREFER_RGB_565)
                    .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(5f))).sizeMultiplier(0.85f).dontAnimate())
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .into(holder.cover)
                holder.cover.setOnClickListener {
                    context.startActivity(Intent(context, ImageViewerActivity::class.java).putExtra("imageList", ArrayList(listOf(collection.cover))))
                }
                StringUtil.setCopy(holder.name, holder.desc)
                StringUtil.setLink(holder.desc)
                bindDownloadAudio(holder)
            }
        }

        /**
         * 信息卡里那颗「下载全部（音频）」按钮：只有宿主页接管了动作才显示。
         *
         * 同一个 cell_collection_info 也被订阅合集页复用（那边不传回调），按钮在布局里默认 gone，
         * 这里再按回调有无兜一次，避免复用时露出一个点了没反应的按钮。
         */
        private fun bindDownloadAudio(holder: CollectionInfoHolder) {
            val listenAction = onListenCollection
            if (listenAction == null) {
                holder.listenCollection.visibility = View.GONE
            } else {
                holder.listenCollection.visibility = View.VISIBLE
                holder.listenCollection.setOnClickListener { listenAction() }
            }
            val action = onDownloadAllAudio
            if (action == null) {
                holder.downloadAudio.visibility = View.GONE
                return
            }
            holder.downloadAudio.visibility = View.VISIBLE
            holder.downloadAudio.setOnClickListener { action() }
        }

        override fun getItemCount(): Int {
            return data.size + 1
        }

        /**
         * 目标 aid 在 Adapter 里的 item 下标；-1 表示这集不在本合集里。
         *
         * position 0 是合集信息卡，数据从 1 开始——与 [onBindViewHolder] 里的 `position - 1` 对应。
         */
        fun findCardPosition(aid: Long): Int {
            val index = data.indexOfFirst { it.aid == aid }
            return if (index < 0) -1 else index + 1
        }

        class CollectionInfoHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val name: TextView = itemView.findViewById(R.id.name)
            val desc: TextView = itemView.findViewById(R.id.desc)
            val playTimes: TextView = itemView.findViewById(R.id.playTimes)
            val cover: ImageView = itemView.findViewById(R.id.img_cover)
            val listenCollection: TextView = itemView.findViewById(R.id.btn_listen_collection)
            val downloadAudio: TextView = itemView.findViewById(R.id.btn_download_audio)
        }
    }

    class SectionAdapter(
        private val context: Context,
        private val collection: Collection,
        private val recyclerView: RecyclerView,
        /** 当前「上次看到」的那一集；每次绑定都重读，页面在前台时记录变了也能重画标记。 */
        private val resumeAidProvider: () -> Long,
        /** 信息卡里「下载全部（音频）」按钮的动作；为 null 时按钮不显示（本页两个适配器共用）。 */
        private val onDownloadAllAudio: (() -> Unit)? = null,
        /** 信息卡里「听合集（纯音频）」按钮的动作；为 null 时按钮不显示。 */
        private val onListenCollection: (() -> Unit)? = null
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val data: List<Collection.Section> = collection.sections!!
        private val types = ArrayList<Int>()

        override fun getItemViewType(position: Int): Int {
            if (position == 0) return -1
            return getTypes()[position - 1]
        }

        private fun getTypes(): List<Int> {
            synchronized(this) {
                types.clear()
                for (section in data) {
                    types.add(1)
                    for (i in section.episodes.indices) {
                        types.add(0)
                    }
                }
                return types
            }
        }

        private fun getSectionPos(pos: Int): Int {
            val list = getTypes()
            var sectionPos = -1
            for (i in 0..pos) {
                if (list[i] == 1) sectionPos++
            }
            return sectionPos
        }

        private fun getEpisodePos(pos: Int): Int {
            val list = getTypes()
            var episodePos = -1
            for (i in pos downTo 0) {
                if (list[i] == 1) return episodePos
                episodePos++
            }
            return 1
        }

        /**
         * 目标 aid 在 Adapter 里的 item 下标；-1 表示这集不在本合集里。
         *
         * 必须与 [getTypes] 的排布同构（每节先占一个标题位，再逐集占位；position 0 是合集信息卡），
         * 所以 types 里的第 i 位对应 Adapter 的 `i + 1`。放在 Adapter 内部而不是调用侧手搓累加：
         * 排布规则一改这里跟着改，否则会静默滚到别的集上。
         */
        fun findEpisodePosition(aid: Long): Int {
            var index = 0
            for (section in data) {
                index++ // 节标题
                for (episode in section.episodes) {
                    if (episode.aid == aid) return index + 1
                    index++
                }
            }
            return -1
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return when (viewType) {
                -1 -> {
                    val view = LayoutInflater.from(context).inflate(R.layout.cell_collection_info, parent, false)
                    CollectionInfoHolder(view)
                }
                0 -> {
                    val view = VideoCardLayouts.inflateCard(LayoutInflater.from(context), parent)
                    VideoCardHolder(view)
                }
                else -> SectionHolder(TextView(context))
            }
        }

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is SectionHolder) {
                var pos = position - 1
                holder.item.text = data[getSectionPos(pos)].title
            } else if (holder is VideoCardHolder) {
                var pos = position - 1
                val videoInfo = data[getSectionPos(pos)].episodes[getEpisodePos(pos)].arc
                val videoCard = VideoCard(videoInfo.title, "", StringUtil.toWan(videoInfo.stats.view.toLong()), videoInfo.cover, videoInfo.aid, videoInfo.bvid)
                // 每集的 arc 已由详情解析器填好格式化时长；这里保持原有的隐藏 UP 主行为。
                videoCard.duration = DurationText.parse(videoInfo.duration)
                holder.itemView.setOnClickListener {
                    TerminalContext.getInstance().enterVideoDetailPage(context, videoCard.aid, videoCard.bvid)
                }
                holder.showVideoCard(videoCard, context)
                if (videoCard.aid == resumeAidProvider()) {
                    // 标记文案与拼法统一走 ResumeMark（订阅合集详情、缓存列表用的是同一份），
                    // 反馈 #324 要的就是「三处同一套规则、同一个标记样式」。
                    // 它内部仍是 Spannable 拼接：showVideoCard 可能给标题套了颜色 span，
                    // 一旦转成 String 再拼，颜色会整个丢掉。
                    holder.title.text = ResumeMark.withTitle(context, holder.title.text)
                }
            } else if (holder is CollectionInfoHolder) {
                holder.name.text = collection.title
                holder.desc.text = if (TextUtils.isEmpty(collection.intro)) UiText.of("这里没有简介哦") else collection.intro
                holder.playTimes.text = UiText.fmt(UiText.of("共%1\$s"), collection.view)
                // 用 View 级 RequestManager：页面销毁后网络回调里再刷图不会抛
                // IllegalArgumentException: You cannot start a load for a destroyed activity（反馈 #399）
                GlideUtil.with(holder.cover).asDrawable().load(GlideUtil.url_hq(collection.cover))
                    .apply(GlideUtil.thumbOptions(holder.cover))
                    .transition(GlideUtil.getTransitionOptions())
                    .apply(GlideUtil.withPlaceholder(holder.cover.context, R.mipmap.placeholder))
                    .format(DecodeFormat.PREFER_RGB_565)
                    .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(5f))).sizeMultiplier(0.85f).dontAnimate())
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .into(holder.cover)
                holder.cover.setOnClickListener {
                    context.startActivity(Intent(context, ImageViewerActivity::class.java).putExtra("imageList", ArrayList(listOf(collection.cover))))
                }
                bindDownloadAudio(holder)
            }
        }

        /**
         * 信息卡里那颗「下载全部（音频）」按钮：只有宿主页接管了动作才显示。
         *
         * 同一个 cell_collection_info 也被订阅合集页复用（那边不传回调），按钮在布局里默认 gone，
         * 这里再按回调有无兜一次，避免复用时露出一个点了没反应的按钮。
         */
        private fun bindDownloadAudio(holder: CollectionInfoHolder) {
            val listenAction = onListenCollection
            if (listenAction == null) {
                holder.listenCollection.visibility = View.GONE
            } else {
                holder.listenCollection.visibility = View.VISIBLE
                holder.listenCollection.setOnClickListener { listenAction() }
            }
            val action = onDownloadAllAudio
            if (action == null) {
                holder.downloadAudio.visibility = View.GONE
                return
            }
            holder.downloadAudio.visibility = View.VISIBLE
            holder.downloadAudio.setOnClickListener { action() }
        }

        override fun getItemCount(): Int {
            var count = 0
            for (section in data) {
                count++
                count += section.episodes.size
            }
            return ++count
        }

        class SectionHolder(itemView: TextView) : RecyclerView.ViewHolder(itemView) {
            val item: TextView = itemView

            init {
                item.left = 5
            }
        }

        class CollectionInfoHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val name: TextView = itemView.findViewById(R.id.name)
            val desc: TextView = itemView.findViewById(R.id.desc)
            val playTimes: TextView = itemView.findViewById(R.id.playTimes)
            val cover: ImageView = itemView.findViewById(R.id.img_cover)
            val listenCollection: TextView = itemView.findViewById(R.id.btn_listen_collection)
            val downloadAudio: TextView = itemView.findViewById(R.id.btn_download_audio)
        }
    }
}
