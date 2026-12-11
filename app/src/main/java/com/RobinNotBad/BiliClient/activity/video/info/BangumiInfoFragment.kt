package com.RobinNotBad.BiliClient.activity.video.info

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.dynamic.send.SendDynamicActivity
import com.RobinNotBad.BiliClient.activity.message.ChooseFriendActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerChooseActivity
import com.RobinNotBad.BiliClient.activity.video.BangumiCacheActivity
import com.RobinNotBad.BiliClient.activity.video.JumpToPlayerActivity
import com.RobinNotBad.BiliClient.adapter.video.EpisodeCardAdapter
import com.RobinNotBad.BiliClient.adapter.video.SeasonTabAdapter
import com.RobinNotBad.BiliClient.api.BangumiApi
import com.RobinNotBad.BiliClient.api.HistoryApi
import com.RobinNotBad.BiliClient.model.Bangumi
import com.RobinNotBad.BiliClient.model.RepostCard
import com.RobinNotBad.BiliClient.player.SilentPlayEntry
import com.RobinNotBad.BiliClient.service.download.BangumiCacheClearStore
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.BangumiLastWatched
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.ForwardTargets
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.ShareSheet
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.view.ShareTexts
import com.bumptech.glide.load.engine.DiskCacheStrategy
import org.json.JSONObject

class BangumiInfoFragment : Fragment() {
    private var mediaId: Long = 0

    /** 从历史列表进来时要定位的剧集 id（epid）；0 表示不定位，正常从第 1 集开始 */
    private var targetEpid: Long = 0

    /** 上面那一集的续播进度，单位秒（跟历史接口、VideoCard.progress 一致）；0 表示没有 */
    private var targetProgressSec: Int = 0

    /**
     * 自动定位（反馈 #516）的世代号：首屏发起一次，切季会让它作废。
     * 与 followFetchToken 分开记——用户点追番按钮不该把在途的定位结果一起作废。
     */
    private var autoLocateToken = 0

    /** 自动定位结果回来之前，用户是否已经手动点过集；点过就保留用户的选择，不抢 */
    private var userPickedEpisode = false

    /** 状态行里「上次看到 第 N 话」的 N；空串表示不显示（切季会清掉） */
    private var lastWatchedLabel = ""

    private var selectedSection = 0
    private var selectedEpisode = 0
    private var dialog: Dialog? = null
    private var rootView: View? = null
    private var episodeRecyclerView: RecyclerView? = null
    private var seasonTabsRecyclerView: RecyclerView? = null
    private var seasonTabAdapter: SeasonTabAdapter? = null
    private var episodeChoose: TextView? = null
    private var followButton: Button? = null

    /** 追番按钮的当前状态；点击时按「取反」发请求，成功后原地翻转 */
    private var followed = false

    /**
     * 追番状态查询的世代号：每次 setupFollowButton（首屏 + 每次切季）或用户点按钮都 +1，
     * 回到主线程时值变了说明这份响应已经过期，直接丢掉。
     * 否则慢到的旧响应会把用户刚改的状态覆盖回去（切季尤甚：两季的 season_id 不同，状态却写进同一个按钮）。
     */
    private var followFetchToken = 0
    private var bangumi: Bangumi? = null

    /** 当前展示的季；首屏是 info.season_id，页内切季后会变，播放上报必须用它 */
    private var currentSeasonId: Long = 0

    /** 当前展示的季类型（心跳上报的 sub_type）；info.type 只对首屏那一季有效 */
    private var currentSeasonType: Int = 0

    /**
     * 当前展示的季的分区列表。首屏是 `bangumi.sectionList`，切季后整体替换。
     * 所有按下标取剧集的地方都必须读它（而不是 bangumi.sectionList），否则切季后下标会错位。
     */
    private var sections: List<Bangumi.Section> = emptyList()

    /** 切季缓存：season_id → 该季数据（切走再切回不用重新请求） */
    private val seasonCache = HashMap<Long, BangumiApi.SeasonMeta>()

    /** 各季「上次离开时选中的集」记忆：(分区下标, 集下标)，切回来时恢复 */
    private val seasonSelection = HashMap<Long, IntArray>()

    /** 切季请求进行中：期间忽略重复点击，避免两个响应交错把页面切成半更新状态 */
    private var switchingSeason = false

    /**
     * 上一次弹分享面板时要分享的链接与标题。
     *
     * 只给「分享至消息」用：点条目 → 起选好友页 → 选中人回来，中间隔着一次 Activity 切换，
     * 回调里再去读 currentEpisode() 会把「他刚才分享的那一集」和「此刻选中的那一集」混成一件事
     * （切季重建、数据刷新都可能让下标变）。所以弹面板时就把目标存下来，发完即清。
     */
    private var pendingShareUrl: String = ""
    private var pendingShareTitle: String = ""

    /**
     * 「分享至消息」选中好友后的回传：拿到 uid 就把这一集当文本私信发出去。
     *
     * 只认 RESULT_OK + data，用户直接返回就当没选，不弹任何提示（与视频页一致）。
     * 正文与失败兜底都交给 [ShareSheet.sendLinkToFriend]，各页面的「分享至消息」走同一条路。
     */
    private val chooseFriendLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val uid = data.getLongExtra(ChooseFriendActivity.EXTRA_UID, 0L)
            if (uid <= 0L) return@registerForActivityResult
            val url = pendingShareUrl
            val shareTitle = pendingShareTitle
            pendingShareUrl = ""
            pendingShareTitle = ""
            if (url.isEmpty()) return@registerForActivityResult
            // 昵称只用于「已发送给 xxx」，拿不到时留空也不影响发送
            ShareSheet.sendLinkToFriend(
                requireContext(),
                uid,
                data.getStringExtra(ChooseFriendActivity.EXTRA_NAME).orEmpty(),
                shareTitle,
                url
            )
        }

    /**
     * 「分享至动态」的回传。
     *
     * 只认 [Activity.RESULT_FIRST_USER]：番剧转发走发布页的通用卡片链路（[RepostCard]），
     * 发成功时发布页用这个码回传动态 id，并且**自己已经提示过「转发成功~」并关闭**，这里再弹一条就是重复。
     *
     * 刻意不认 RESULT_OK：那是普通发布链路的结果码，那条路要求调用方自己拿 "text" 再发一遍动态，
     * 番剧页没有这段逻辑，认错就会多发一条。
     */
    private val forwardToDynamicLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_FIRST_USER) return@registerForActivityResult
            // 动态 id 暂时不用回填：番剧页没有「刚发的这条动态」的展示位，也不需要刷新列表
        }

    companion object {
        @JvmStatic
        fun newInstance(mediaId: Long): BangumiInfoFragment = newInstance(mediaId, 0L, 0)

        /**
         * @param mediaId       番剧 media_id
         * @param epid          上次观看的剧集 id，0 表示不定位
         * @param progressSec   上次观看进度，单位秒（历史接口的单位），0 表示没有
         */
        @JvmStatic
        fun newInstance(mediaId: Long, epid: Long, progressSec: Int): BangumiInfoFragment {
            val args = Bundle()
            args.putLong("media_id", mediaId)
            args.putLong("epid", epid)
            args.putInt("progress_sec", progressSec)
            val fragment = BangumiInfoFragment()
            fragment.arguments = args
            return fragment
        }

        /** 状态无从得知时只说"选集"（与远端同口径） */
        private const val STATUS_TEXT_FALLBACK = "选集"

        /**
         * 选集标题行的状态文案（纯函数，便于单测）。
         *
         * 优先级对齐远端：当前季的 new_ep.desc → 详情的 new_ep.desc → 「已完结/连载中，共N话」→「选集」。
         * 季级的 desc 更贴近"这一季更新到哪了"；info 上的 desc 只描述主季，
         * 切到剧场版/OVA 时拿它显示会出现"剧场版显示连载中"这种错。
         */
        fun episodeStatusText(
            seasonDesc: String?,
            infoDesc: String?,
            isFinish: Int,
            mainEpCount: Int
        ): String {
            if (!seasonDesc.isNullOrEmpty()) return seasonDesc
            if (!infoDesc.isNullOrEmpty()) return infoDesc
            if (mainEpCount > 0) {
                return (if (isFinish == 1) "已完结" else "连载中") + "，共" + mainEpCount + "话"
            }
            return STATUS_TEXT_FALLBACK
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val arguments = arguments
        if (arguments != null) {
            mediaId = arguments.getLong("media_id")
            targetEpid = arguments.getLong("epid", 0L)
            targetProgressSec = arguments.getInt("progress_sec", 0)
        }
        rootView = inflater.inflate(R.layout.fragment_media_info, container, false)
        return rootView
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.visibility = View.GONE
        episodeRecyclerView = rootView!!.findViewById(R.id.rv_episode_list)

        // 兼容宿主把 epid/progress 直接塞进 Activity Intent 的用法（本类自己的 newInstance 走 arguments）
        val hostIntent = requireActivity().intent
        if (hostIntent != null) {
            if (targetEpid <= 0L) targetEpid = hostIntent.getLongExtra("epid", 0L)
            if (targetProgressSec <= 0) targetProgressSec = hostIntent.getIntExtra("progress_sec", 0)
        }

        CenterThreadPool
            .supplyAsyncWithLiveData {
                // 历史记录里的番剧卡片带的是 epid，传进来的 aid 其实是剧集 avid 而不是 media_id。
                // 直接拿 avid 当 media_id 请求，接口同样返回 code=0，但 season_id 是 0、标题为空，
                // 详情页会变成一个空壳，所以这里先用 epid 反查真正的 media_id，查不到再退回原值。
                var id = mediaId
                if (targetEpid > 0L) {
                    // getMdidFromEpid 的返回类型是装箱 Long，这里顺手挡一次 null，
                    // 免得以后有人改了那个方法让这里变成拆箱 NPE
                    val mdId = BangumiApi.getMdidFromEpid(targetEpid)
                    if (mdId != null && mdId > 0L) id = mdId
                }
                BangumiApi.getBangumi(id)
            }
            .observe(viewLifecycleOwner) { result ->
                result.onSuccess { bangumi ->
                    this.bangumi = bangumi
                    initView()
                }.onFailure { error -> MsgUtil.err(UiText.of("番剧详情："), error) }
            }
    }

    @SuppressLint("SetTextI18n")
    private fun initView() {
        val imageMediaCover = rootView!!.findViewById<ImageView>(R.id.image_media_cover)
        val playButton = rootView!!.findViewById<Button>(R.id.btn_play)
        val mutePlayButton = rootView!!.findViewById<Button>(R.id.btn_mute_play)
        val title = rootView!!.findViewById<TextView>(R.id.text_title)
        val subtitle = rootView!!.findViewById<TextView>(R.id.text_subtitle)
        val areaType = rootView!!.findViewById<TextView>(R.id.text_area_type)
        val rating = rootView!!.findViewById<TextView>(R.id.text_rating)
        val pubTime = rootView!!.findViewById<TextView>(R.id.text_pub_time)
        val stats = rootView!!.findViewById<TextView>(R.id.text_stats)
        val styles = rootView!!.findViewById<TextView>(R.id.text_styles)
        val evaluateHeader = rootView!!.findViewById<View>(R.id.layout_evaluate_header)
        val evaluateArrow = rootView!!.findViewById<ImageView>(R.id.icon_evaluate_arrow)
        val evaluate = rootView!!.findViewById<TextView>(R.id.text_evaluate)
        val staffHeader = rootView!!.findViewById<View>(R.id.layout_staff_header)
        val staffArrow = rootView!!.findViewById<ImageView>(R.id.icon_staff_arrow)
        val staff = rootView!!.findViewById<TextView>(R.id.text_staff)
        val record = rootView!!.findViewById<TextView>(R.id.text_record)
        seasonTabsRecyclerView = rootView!!.findViewById(R.id.rv_season_tabs)
        episodeChoose = rootView!!.findViewById(R.id.episode_choose)
        followButton = rootView!!.findViewById(R.id.btn_follow)
        val cacheButton = rootView!!.findViewById<Button>(R.id.btn_cache)
        // 分享入口和缓存并排（26.11.23 用户要求把原来那一整行缓存拆成两半）
        val shareButton = rootView!!.findViewById<Button>(R.id.btn_share)
        selectedSection = 0

        rootView!!.visibility = View.GONE

        // 走 GlideUtil 门面：宿主 Activity 已销毁/非主线程时回落 Application 级 manager，
        // 不再因 requireContext() 追到已销毁的 Activity 而抛 "destroyed activity"
        GlideUtil.with(imageMediaCover)
            .load(GlideUtil.url_hq(bangumi!!.info.cover_horizontal))
            .apply(GlideUtil.thumbOptions(imageMediaCover))
            .transition(GlideUtil.getTransitionOptions())
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .apply(GlideUtil.withPlaceholder(imageMediaCover.context, R.mipmap.placeholder))
            .into(imageMediaCover)
        imageMediaCover.setOnClickListener {
            startActivity(Intent(it.context, ImageViewerActivity::class.java).putExtra("imageList", ArrayList(listOf(bangumi!!.info.cover_horizontal))))
        }
        title.text = bangumi!!.info.title

        if (bangumi!!.info.subtitle != null && bangumi!!.info.subtitle!!.isNotEmpty()) {
            subtitle.text = bangumi!!.info.subtitle
            subtitle.visibility = View.VISIBLE
        } else {
            subtitle.visibility = View.GONE
        }

        val areaTypeText = (if (bangumi!!.info.area_name != null) bangumi!!.info.area_name else "") +
                (if (bangumi!!.info.type_name != null) " | " + bangumi!!.info.type_name else "")
        if (areaTypeText.trim().isNotEmpty()) {
            areaType.text = areaTypeText.trim()
            areaType.visibility = View.VISIBLE
        } else {
            areaType.visibility = View.GONE
        }

        if (bangumi!!.info.score > 0) {
            rating.text = String.format(UiText.of("评分：%.1f (%d人)"), bangumi!!.info.score, bangumi!!.info.count)
            rating.visibility = View.VISIBLE
        } else {
            rating.visibility = View.GONE
        }

        if (bangumi!!.info.publish != null && bangumi!!.info.publish!!.pub_time_show != null && bangumi!!.info.publish!!.pub_time_show!!.isNotEmpty()) {
            val status = if (bangumi!!.info.publish!!.is_finish == 1) UiText.of("已完结") else UiText.of("连载中")
            pubTime.text = bangumi!!.info.publish!!.pub_time_show + " " + status
            pubTime.visibility = View.VISIBLE
        } else {
            pubTime.visibility = View.GONE
        }

        if (bangumi!!.info.stat != null) {
            val statBuilder = StringBuilder()
            if (bangumi!!.info.stat!!.views > 0) {
                statBuilder.append(UiText.of("播放：")).append(StringUtil.toWan(bangumi!!.info.stat!!.views.toLong()))
            }
            if (bangumi!!.info.stat!!.favorites > 0) {
                if (statBuilder.isNotEmpty()) statBuilder.append(" ")
                statBuilder.append(UiText.of("收藏：")).append(StringUtil.toWan(bangumi!!.info.stat!!.favorites.toLong()))
            }
            if (bangumi!!.info.stat!!.series_follow > 0) {
                if (statBuilder.isNotEmpty()) statBuilder.append(" ")
                statBuilder.append(UiText.of("追番：")).append(StringUtil.toWan(bangumi!!.info.stat!!.series_follow.toLong()))
            }
            if (statBuilder.isNotEmpty()) {
                stats.text = statBuilder.toString()
                stats.visibility = View.VISIBLE
            } else {
                stats.visibility = View.GONE
            }
        } else {
            stats.visibility = View.GONE
        }

        if (bangumi!!.info.styles != null && bangumi!!.info.styles!!.isNotEmpty()) {
            val styleText = UiText.of("标签：") + bangumi!!.info.styles!!.joinToString(" ")
            styles.text = styleText
            styles.visibility = View.VISIBLE
        } else {
            styles.visibility = View.GONE
        }

        // Bangumi 评分：B 站没有这套口碑数据，由可选私有功能在页面上用代码补一行（公共布局不能改）。
        // 取不到 / 低于匹配阈值时整行隐藏，不占位、不报错；私有功能不在场时这里是空操作。
        val detailRoot = rootView
        if (detailRoot is ViewGroup) {
            OptionalFeatures.attachBangumiDetails(
                detailRoot,
                bangumi?.info?.title.orEmpty(),
                bangumi?.info?.season_id ?: 0L,
                mediaId
            )
        }

        if (bangumi!!.info.evaluate != null && bangumi!!.info.evaluate!!.trim().isNotEmpty()) {
            evaluate.text = bangumi!!.info.evaluate!!.trim()
            evaluateHeader.visibility = View.VISIBLE
            evaluate.visibility = View.GONE
            evaluateHeader.setOnClickListener {
                val isExpanded = evaluate.visibility == View.VISIBLE
                evaluate.visibility = if (isExpanded) View.GONE else View.VISIBLE
                evaluateArrow.animate().rotation(if (isExpanded) 0f else 180f).setDuration(200).start()
            }
        } else {
            evaluateHeader.visibility = View.GONE
            evaluate.visibility = View.GONE
        }

        if (bangumi!!.info.staff != null && bangumi!!.info.staff!!.trim().isNotEmpty()) {
            staff.text = bangumi!!.info.staff!!.trim()
            staffHeader.visibility = View.VISIBLE
            staff.visibility = View.GONE
            staffHeader.setOnClickListener {
                val isExpanded = staff.visibility == View.VISIBLE
                staff.visibility = if (isExpanded) View.GONE else View.VISIBLE
                staffArrow.animate().rotation(if (isExpanded) 0f else 180f).setDuration(200).start()
            }
        } else {
            staffHeader.visibility = View.GONE
            staff.visibility = View.GONE
        }

        if (bangumi!!.info.record != null && bangumi!!.info.record!!.trim().isNotEmpty()) {
            record.text = UiText.of("备案号：") + bangumi!!.info.record!!.trim()
            record.visibility = View.VISIBLE
        } else {
            record.visibility = View.GONE
        }

        val indexShow = rootView!!.findViewById<TextView>(R.id.indexShow)
        indexShow.text = bangumi!!.info.indexShow

        // 追番按钮要在"有没有剧集"的分支之前接线：还没开播的番（敬请期待）恰恰是最需要点追番的时候。
        // 首屏这一趟顺带取「上次观看的那一集」（同一个接口的同一份响应），调用方没指定 epid 时才自动定位
        setupFollowButton(autoLocate = true)

        // 首屏这一季就是 info 里那一季；把它的数据放进缓存，切走再切回时无需重新请求
        currentSeasonId = bangumi!!.info.season_id
        currentSeasonType = bangumi!!.info.type
        sections = bangumi!!.sectionList ?: emptyList()
        seasonCache[currentSeasonId] = BangumiApi.SeasonMeta().apply {
            sectionList = ArrayList(sections)
            seasonType = currentSeasonType
            statusDesc = bangumi!!.info.newEpDesc ?: ""
        }

        // 首个"有剧集"的季才是可用的起始季：番剧数据里第一项常常是空的 PV/预告季，
        // 直接用它会让选集区空白，而且后面按下标取剧集时必然越界
        val firstSection = firstSectionWithEpisodes()
        if (firstSection < 0) {
            // 还没上线的番剧：没有季可切也没有集可选，选集区只留一行状态文案
            episodeChoose!!.text = UiText.of("敬请期待")
            seasonTabsRecyclerView!!.visibility = View.GONE
            episodeRecyclerView!!.visibility = View.GONE
            playButton.visibility = View.GONE
            // 一集都没有的季也没什么可缓存，把入口一起藏掉，别留个点了只会提示的按钮；
            // 分享同理：没有剧集就没有「当前这一集」可分享（链接粒度是选集后的 ep 页）
            cacheButton.visibility = View.GONE
            shareButton.visibility = View.GONE
            val activity = requireActivity()
            if (activity is VideoInfoActivity) {
                activity.replyFragment?.setRefreshing(false)
            }
            // 这个分支是提前 return 的，必须自己收尾：否则宿主 activity_simple_viewpager.xml 的
            // 中央加载遮罩永远不会被收起，"敬请期待"的番剧会一直停在加载图上（还挡触摸）。
            onFinishLoad()
            return
        }

        selectedSection = firstSection
        selectedEpisode = 0
        // 从历史列表进来时带着上次观看的 epid：定位到就直接选中那一集；
        // 定位失败（换季/下架/数据异常）保持第 1 集，不崩也不白屏
        if (locateEpisodeByEpid(targetEpid)) {
            rememberLastWatched("")
            if (selectedSection != firstSection || selectedEpisode != 0) {
                MsgUtil.showMsg(UiText.fmt(UiText.of(getString(R.string.msg_bangumi_locate_last_watched)), currentEpisode()?.title ?: ""))
            }
        }

        setupSeasonTabs()

        episodeChoose!!.setOnClickListener { getEposideChooseDialog().show() }

        val adapter = EpisodeCardAdapter()

        adapter.setOnItemClickListener { index ->
            // 用户明确点了集：首屏那次自动定位的结果再回来也不能抢（反馈 #516）
            userPickedEpisode = true
            selectedEpisode = index
            refreshReplies()
        }

        adapter.setData(sections[selectedSection].episodeList)
        episodeRecyclerView!!.layoutManager = CustomLinearManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        episodeRecyclerView!!.adapter = adapter
        // setData 会把高亮重置到第 0 项；定位成功时要把高亮和滚动位置一起挪到目标集
        adapter.selectedItemIndex = selectedEpisode
        episodeRecyclerView!!.scrollToPosition(selectedEpisode)
        updateEpisodeStatusText()

        // 「播放 | 静音播放」两颗按钮统一由 SilentPlayEntry 接线（外部播放器时静音按钮收起）
        SilentPlayEntry.bind(playButton, mutePlayButton) { muted ->
            // 用安全取值代替 direct 下标：选中的季为空/下标越界时返回 null 而不是抛 IndexOutOfBoundsException
            val episode = currentEpisode() ?: return@bind
            startPlay(episode, muted)
        }
        playButton.setOnLongClickListener {
            val intent = Intent(it.context, SettingPlayerChooseActivity::class.java)
            startActivity(intent)
            true
        }
        // 缓存：点一下跳全屏缓存页（顶部选清晰度、下面按季折叠勾选），
        // 长按则强制清掉这部番的缓存状态（只清状态、不删文件）
        cacheButton.setOnClickListener { openCachePage() }
        cacheButton.setOnLongClickListener { forceClearCache() }
        shareButton.setOnClickListener { shareBangumi() }
        onFinishLoad()

        refreshReplies()
    }

    /**
     * 播放按钮的统一入口：先问可选私有功能要不要接管（会员集会打开「播放来源」面板让用户自己挑源），
     * 不接管时走原来的 B 站播放链路。
     */
    private fun startPlay(episode: Bangumi.Episode, muted: Boolean = false) {
        val title = bangumi?.info?.title.orEmpty()
        // 把这一集的真实集名（「第5话」）一起交给私有侧：它既要拿去显示标题，也要按集号
        // 对齐采集站的集列表——只传列表下标会在两边列表长度/顺序不一致时串集（26.11.05）
        if (title.isNotEmpty() &&
            OptionalFeatures.interceptBangumiPlay(
                requireContext(),
                title,
                selectedEpisode,
                episode.badge.orEmpty(),
                episode.title.orEmpty()
            )
        ) {
            return
        }
        playOnBili(episode, muted)
    }

    /** 原 B 站播放链路（保持既有的进度/上报语义不变）。 */
    private fun playOnBili(episode: Bangumi.Episode, muted: Boolean = false) {
        // 起播前不再无条件 clearMemory()：Glide 延迟回收时会抛 "Cannot recycle a resource while it is still acquired"
        val intent = Intent(requireContext(), JumpToPlayerActivity::class.java)
        // 必须带上 season_id 与季类型：番剧的观看进度要走心跳接口上报，
        // 只有 epid 而没有 sid/sub_type 时服务端不会把它记成番剧记录。
        // 用 currentSeasonId/currentSeasonType（页内切季后的那一季）而不是 info 上的值，
        // 否则从第二季点播放会上报成第一季的记录
        val data = episode.toPlayerData(currentSeasonId, currentSeasonType)
        // 历史来源的进度单位是秒，PlayerData.progress 要毫秒；
        // 只有当前这一集就是历史里记的那一集时才带，避免把别集的进度套到这一集上
        if (episode.id == targetEpid && targetProgressSec > 0) {
            data.progress = targetProgressSec * 1000
        }
        // 「静音播放」只静音这一次：标记跟着 PlayerData 一路到播放页
        SilentPlayEntry.requestMute(data, muted)
        intent.putExtra("data", data)
        startActivity(intent)
    }

    /**
     * 初始化季 tab：数据源是 `info.seasons`（同系列所有季，与官方客户端的选集 tab 同源）。
     *
     * 个别番剧的 seasons 里不含当前季，这时把当前季补成第一个 tab（标题「正片」）。
     * **只有 tab 数 > 1 才显示整行**（对齐 PiliPlus EpisodePanel 的规则）：
     * 只有一季的番剧给一行 tab 没有任何信息量，还白占手表屏首屏高度。
     */
    private fun setupSeasonTabs() {
        val tabs = ArrayList<Bangumi.Season>()
        bangumi?.info?.seasons?.let { tabs.addAll(it) }

        var currentIndex = tabs.indexOfFirst { it.season_id == currentSeasonId }
        if (currentIndex < 0) {
            val current = Bangumi.Season()
            current.season_id = currentSeasonId
            current.season_title = UiText.of("正片")
            current.seasonType = currentSeasonType
            current.statusDesc = bangumi?.info?.newEpDesc
            tabs.add(0, current)
            currentIndex = 0
        }

        // 当前季的元数据回填到 tab 上：切走再切回时要能看到这一季的状态文案与季类型
        tabs[currentIndex].let { tab ->
            if (tab.seasonType == 0) tab.seasonType = currentSeasonType
            if (tab.statusDesc.isNullOrEmpty()) tab.statusDesc = bangumi?.info?.newEpDesc
        }

        val recyclerView = seasonTabsRecyclerView ?: return
        if (tabs.size <= 1) {
            recyclerView.visibility = View.GONE
            return
        }

        val adapter = SeasonTabAdapter(tabs)
        adapter.selectedIndex = currentIndex
        adapter.setOnTabClickListener { switchSeason(it) }
        recyclerView.layoutManager = CustomLinearManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        recyclerView.adapter = adapter
        recyclerView.visibility = View.VISIBLE
        seasonTabAdapter = adapter
    }

    /**
     * 切季：缓存命中直接应用，否则后台拉取 `getSeasonDetail`（一次带回该季分区/季类型/状态文案）。
     *
     * 目标季**至少要有一个非空分区**才允许切换：空季一旦应用，会留下 tab 高亮/列表/选中下标
     * 半更新的状态，用户再点集卡片就会按下标越界崩溃。
     */
    private fun switchSeason(tabIndex: Int) {
        if (switchingSeason) return
        val adapter = seasonTabAdapter ?: return
        val target = adapter.getItem(tabIndex) ?: return
        if (target.season_id == currentSeasonId) return

        val cached = seasonCache[target.season_id]
        if (cached != null && cached.sectionList.isNotEmpty()) {
            applySeason(tabIndex, target, cached)
            return
        }

        switchingSeason = true
        CenterThreadPool.run {
            try {
                val meta = BangumiApi.getSeasonDetail(target.season_id)
                if (meta.sectionList.none { !it.episodeList.isNullOrEmpty() }) {
                    CenterThreadPool.runOnUiThread {
                        switchingSeason = false
                        if (isAdded) MsgUtil.showMsg(UiText.of("该季暂无内容"))
                    }
                    return@run
                }
                seasonCache[target.season_id] = meta
                CenterThreadPool.runOnUiThread {
                    switchingSeason = false
                    if (!isAdded) return@runOnUiThread
                    applySeason(tabIndex, target, meta)
                }
            } catch (e: Exception) {
                MsgUtil.err(UiText.of("番剧切季："), e)
                CenterThreadPool.runOnUiThread {
                    switchingSeason = false
                    if (isAdded) MsgUtil.showMsg(UiText.of("切换失败，请稍后重试"))
                }
            }
        }
    }

    /**
     * 应用切季结果（主线程）：记住离开那一季的选中位置 → 换掉分区列表 → 恢复目标季的选中位置。
     *
     * 选中位置优先级：上次离开这一季时记下的下标 → 首个非空分区的第 1 集。
     * 这里不做「上次看到第几集」的网络定位（那是另一个功能的口径），所以不会有额外请求。
     */
    private fun applySeason(tabIndex: Int, tab: Bangumi.Season, meta: BangumiApi.SeasonMeta) {
        seasonSelection[currentSeasonId] = intArrayOf(selectedSection, selectedEpisode)

        // 「上次看到 第 N 话」只属于定位到的那一季：切走后状态行不再带它，切回来也不恢复。
        // 首屏那次自动定位的结果如果在途，说的是上一季，一并作废。
        lastWatchedLabel = ""
        autoLocateToken++

        currentSeasonId = tab.season_id
        currentSeasonType = if (meta.seasonType != 0) meta.seasonType else (bangumi?.info?.type ?: 0)
        tab.seasonType = currentSeasonType
        tab.statusDesc = meta.statusDesc

        // 追番状态是"季级"的：currentSeasonId 一换就重画按钮、并按本季 season_id 重新校正。
        // 放在换分区之前，下面「空分区提前 return」时也不会把上一季的按钮状态留在屏幕上。
        setupFollowButton()

        sections = meta.sectionList

        // 越界兜底：服务端数据随时可能变，记忆里的下标不能直接信
        val remembered = seasonSelection[currentSeasonId] ?: IntArray(2)
        var sectionIndex = remembered[0].coerceIn(0, maxOf(sections.size - 1, 0))
        var section = sections.getOrNull(sectionIndex)
        if (section == null || section.episodeList.isNullOrEmpty()) {
            sectionIndex = firstSectionWithEpisodes()
            section = sections.getOrNull(sectionIndex)
        }
        if (section == null || section.episodeList.isNullOrEmpty()) {
            // 理论到不了（switchSeason 已经挡掉空季）；真出现就保持现状，不要把下标改坏
            return
        }
        // 记忆的分区已经变空、回落到别的分区时，集下标就不再适用了，从第 1 集开始
        var episodeIndex = if (remembered[0] == sectionIndex) remembered[1] else 0
        episodeIndex = episodeIndex.coerceIn(0, section.episodeList.size - 1)

        selectedSection = sectionIndex
        selectedEpisode = episodeIndex

        seasonTabAdapter?.selectedIndex = tabIndex

        val adapter = episodeRecyclerView?.adapter as? EpisodeCardAdapter
        adapter?.setData(section.episodeList)
        adapter?.selectedItemIndex = episodeIndex
        episodeRecyclerView?.scrollToPosition(episodeIndex)

        // 状态文案是"季级"的：切季后要换成这一季的 new_ep.desc（剧场版/OVA 与主季的更新状态不同）
        updateEpisodeStatusText()
        refreshReplies()
    }

    /**
     * 追番按钮：先用本地缓存点亮首帧，再异步用服务端状态校正。
     *
     * 缓存（{@code bangumi_follow_<season_id>}）只是为了让按钮别闪一下"追番"，
     * 真相以 {@code pgc/view/web/season/user/status} 为准；查询失败时保持缓存值不动。
     * 未登录不查询也不发请求（接口会返回 -101），直接提示。
     *
     * @param autoLocate 首屏进来时为 true：同一趟响应里的 result.progress 顺手用来定位
     *                   「上次观看的那一集」（反馈 #516）。切季时不传——切季只管追番状态。
     */
    @SuppressLint("SetTextI18n")
    private fun setupFollowButton(autoLocate: Boolean = false) {
        val button = followButton ?: return
        // 必须用当前展示的季：首屏调用时 currentSeasonId 还没赋值（:0），此时退回 info 上的主季；
        // 切季后 currentSeasonId 已是目标季，继续用 info 会拿主季的状态去点亮别的季的按钮
        val seasonId = currentSeasonId.takeIf { it > 0L } ?: (bangumi?.info?.season_id ?: 0L)
        if (seasonId <= 0L) {
            // season_id 都没有的壳数据（反查失败等情况）不该给一个点了会失败的按钮
            button.visibility = View.GONE
            return
        }

        val loggedIn = SharedPreferencesUtil.getLong("mid", 0) != 0L

        fun applyFollowed(value: Boolean) {
            followed = value
            button.text = if (value) UiText.of("已追番") else UiText.of("追番")
        }

        button.visibility = View.VISIBLE
        applyFollowed(SharedPreferencesUtil.getBoolean(BangumiApi.FOLLOW_KEY_PREFIX + seasonId, false))

        button.setOnClickListener {
            if (!loggedIn) {
                MsgUtil.showMsg(getString(R.string.uitext_bangumiinfofragment_003))
                return@setOnClickListener
            }
            val target = !followed
            // 用户已经明确表态，正在路上的状态查询（首屏/切季那次）不能再回写覆盖它
            followFetchToken++
            button.isEnabled = false
            CenterThreadPool.run {
                try {
                    val code = BangumiApi.setFollow(seasonId, target)
                    CenterThreadPool.runOnUiThread {
                        button.isEnabled = true
                        if (code == 0) {
                            // 缓存按发起请求时的季写，换季后也不能丢；
                            // 但按钮只在仍停在这一季时才翻转——切季在途时把上一季的结果画到本季上会误导用户
                            SharedPreferencesUtil.putBoolean(BangumiApi.FOLLOW_KEY_PREFIX + seasonId, target)
                            val shownSeasonId = currentSeasonId.takeIf { it > 0L } ?: (bangumi?.info?.season_id ?: 0L)
                            if (shownSeasonId == seasonId) applyFollowed(target)
                            MsgUtil.showMsg(if (target) UiText.of("已追番") else UiText.of("已取消追番"))
                        } else {
                            MsgUtil.showMsg(UiText.of("操作失败，请稍后重试"))
                        }
                    }
                } catch (e: Exception) {
                    // 失败不能翻转按钮状态，否则用户以为追上了、重进页面又变回来
                    CenterThreadPool.runOnUiThread {
                        button.isEnabled = true
                        MsgUtil.showMsg(UiText.of("操作失败，请稍后重试"))
                    }
                }
            }
        }

        if (!loggedIn) return

        val token = ++followFetchToken
        val locateToken = if (autoLocate) ++autoLocateToken else 0
        CenterThreadPool.run {
            try {
                // 追番状态与「上次看到哪一集」是同一个接口的同一份响应，合成一趟请求
                val status = BangumiApi.getUserStatus(seasonId)
                val remote = status != null && status.optInt("follow", 0) == 1
                CenterThreadPool.runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    // 期间切过季、或用户点过按钮：这份响应说的是旧季/旧状态，丢弃
                    if (token == followFetchToken) {
                        applyFollowed(remote)
                        SharedPreferencesUtil.putBoolean(BangumiApi.FOLLOW_KEY_PREFIX + seasonId, remote)
                    }
                    if (autoLocate && locateToken == autoLocateToken) {
                        try {
                            applyLastWatched(status, seasonId, locateToken)
                        } catch (ignored: Exception) {
                            // 自动定位只是锦上添花：任何意外都保持默认选集，不能把详情页带崩（反馈 #516）
                        }
                    }
                }
            } catch (ignored: Exception) {
                // 拉取失败就保持缓存值，不要把一个未知状态写成"未追番"；自动定位同样静默放弃
            }
        }
    }

    /**
     * 把「上次观看的那一集」落到界面上（主线程，反馈 #516）。
     *
     * 首选 user/status 的 result.progress.last_ep_id；接口正常返回但没有进度（没追番 / 字段缺失）时，
     * 再到后台翻观看记录找本季最近看过的那一集。任何一步失败都静默保持默认：不崩、不白屏、不弹错。
     */
    private fun applyLastWatched(status: JSONObject?, seasonId: Long, locateToken: Int) {
        // 调用方已指定 epid（历史来路）时行为完全不变；用户已经手动点过集就不抢
        if (!BangumiLastWatched.shouldApply(targetEpid, userPickedEpisode, located = true)) return
        val record = BangumiLastWatched.parse(status)
        if (record != null) {
            locateAndShow(record, seasonId)
            return
        }
        if (status == null) return // 接口本身报错：再翻观看记录只会再失败一次

        // 兜底只认本季的剧集，避免把别的番 / 别的季的观看记录当成这一季的进度。
        // 下标与分区列表都只在主线程读，收集完再交给后台。
        val epIds = HashSet<Long>()
        for (section in sections) {
            section.episodeList?.forEach { epIds.add(it.id) }
        }
        if (epIds.isEmpty()) return
        CenterThreadPool.run {
            val epid = HistoryApi.findLastWatchedEpid(epIds)
            CenterThreadPool.runOnUiThread {
                if (!isAdded || locateToken != autoLocateToken) return@runOnUiThread
                if (epid > 0L) {
                    try {
                        locateAndShow(BangumiLastWatched.Record(epid, ""), seasonId)
                    } catch (ignored: Exception) {
                        // 同上：兜底路径的意外也静默吞掉，保持默认选集
                    }
                }
            }
        }
    }

    /**
     * 定位到 record 那一集并同步界面（主线程）。
     *
     * 换季 / 下架 / 数据异常导致找不到那一集时静默保持默认；定位到的就是默认的第 1 集时也不动界面，
     * 只把「上次看到 第 N 话」记进状态行。
     */
    private fun locateAndShow(record: BangumiLastWatched.Record, seasonId: Long) {
        if (seasonId != currentSeasonId) return
        if (!BangumiLastWatched.shouldApply(targetEpid, userPickedEpisode, located = true)) return
        if (!locateEpisodeByEpid(record.epid)) return
        val defaultSection = firstSectionWithEpisodes()
        val episode = currentEpisode()
        rememberLastWatched(record.index)
        if (selectedSection != defaultSection || selectedEpisode != 0) {
            // setData 会把高亮重置到第 0 项，定位成功时要把列表数据、高亮和滚动位置一起挪到目标集
            val adapter = episodeRecyclerView?.adapter as? EpisodeCardAdapter
            adapter?.setData(sections[selectedSection].episodeList)
            adapter?.selectedItemIndex = selectedEpisode
            episodeRecyclerView?.scrollToPosition(selectedEpisode)
            MsgUtil.showMsg(UiText.fmt(UiText.of(getString(R.string.msg_bangumi_locate_last_watched)), episode?.title ?: ""))
            // 评论区跟着当前选中的集走，不同步的话高亮在第 5 集、评论还是第 1 集的
            refreshReplies()
        }
        updateEpisodeStatusText()
    }

    /**
     * 记下「上次看到」的那一集标签：属于当前季；优先用那一集自己的标题，标题为空才退回接口给的集号文案。
     * 标签是纯集号还是带字的标题，由 [BangumiLastWatched.statusStyle] 决定状态行用哪种文案。
     */
    private fun rememberLastWatched(recordIndex: String) {
        lastWatchedLabel = BangumiLastWatched.indexLabel(currentEpisode()?.title, recordIndex)
    }

    /** 当前季的分区列表里第一个真正含有剧集的分区下标；全都为空（或没有分区）时返回 -1。 */
    private fun firstSectionWithEpisodes(): Int {
        for (i in sections.indices) {
            if (!sections[i].episodeList.isNullOrEmpty()) return i
        }
        return -1
    }

    /**
     * 在当前季的分区里找 epid 对应的一集并选中。
     *
     * 只改 selectedSection / selectedEpisode 这两个下标，最终取集仍然走 currentEpisode()，
     * 这样即使数据里有空分区也不会选中一个取不出剧集的季（P19 修的越界崩溃就是这么来的）。
     * 找不到（epid 为 0、不在当前季里、或取出来是 null）时不动下标并返回 false，
     * 调用方保持第 1 集即可。
     */
    private fun locateEpisodeByEpid(epid: Long): Boolean {
        if (epid <= 0L) return false
        for (s in sections.indices) {
            val episodes = sections[s].episodeList ?: continue
            for (e in episodes.indices) {
                if (episodes[e].id != epid) continue
                if (s == selectedSection && e == selectedEpisode) return true
                selectedSection = s
                selectedEpisode = e
                // 能通过既有安全取值拿到这一集才算定位成功，否则让调用方退回第 1 集
                return currentEpisode() != null
            }
        }
        return false
    }

    /**
     * 当前选中的剧集；选中分区为空或下标越界时返回 null。
     * 所有需要按下标取剧集的地方都必须走这里，否则空分区数据会直接抛 IndexOutOfBoundsException。
     */
    private fun currentEpisode(): Bangumi.Episode? {
        if (selectedSection !in sections.indices) return null
        val episodes = sections[selectedSection].episodeList ?: return null
        if (selectedEpisode !in episodes.indices) return null
        return episodes[selectedEpisode]
    }

    /**
     * 选集标题行的状态文案：优先当前季的 new_ep.desc，其次详情上的 desc，最后按完结状态 + 正片集数拼。
     *
     * 两种情况会没有 desc：接口没下发（老番/预告），以及当前展示的是附加季（剧场版没有 new_ep）。
     */
    @SuppressLint("SetTextI18n")
    private fun updateEpisodeStatusText() {
        val seasonDesc = seasonCache[currentSeasonId]?.statusDesc
        // info 上的 desc 只描述主季；当前展示的不是主季时必须丢掉，否则剧场版会显示主季的"连载中"
        val infoDesc =
            if (currentSeasonId == bangumi?.info?.season_id) bangumi?.info?.newEpDesc else null
        val isFinish = bangumi?.info?.publish?.is_finish ?: 0
        // 正片集数：优先后端标成"正片"的分区，没有就退回第一个非空分区
        val mainSection = sections.firstOrNull { it.title == "正片" }
            ?: sections.firstOrNull { !it.episodeList.isNullOrEmpty() }
        val mainEpCount = mainSection?.episodeList?.size ?: 0

        val status = episodeStatusText(seasonDesc, infoDesc, isFinish, mainEpCount)
        val base = if (status == STATUS_TEXT_FALLBACK) STATUS_TEXT_FALLBACK else UiText.fmt("选集 · %1\$s", status)
        // 「上次看到」说的是上次看到哪一集，不是当前选中的那一集：用户手动点别的集时它不变；
        // 切到别的季、那一季没有定位记录时就不显示（applySeason 会把它清掉）。
        // 文案分两种（用户拍板）：纯集号套「第…话」；标签里带别的字（如「第5话」「PV」）就直接显示标签
        episodeChoose?.text = when (BangumiLastWatched.statusStyle(lastWatchedLabel)) {
            BangumiLastWatched.LastWatchedStyle.NONE -> base
            BangumiLastWatched.LastWatchedStyle.INDEX ->
                base + " · " + getString(R.string.text_bangumi_last_watched, lastWatchedLabel)
            BangumiLastWatched.LastWatchedStyle.TITLED ->
                base + " · " + getString(R.string.text_bangumi_last_watched_titled, lastWatchedLabel)
        }
    }

    /**
     * 把选中的集切到 (分区下标, 集下标)。
     *
     * 横滑列表只显示当前分区的剧集，所以跨分区选集必须连列表数据一起换，
     * 只改 selectedEpisode 会让高亮和列表内容对不上。
     */
    private fun selectEpisode(sectionIndex: Int, episodeIndex: Int) {
        if (sectionIndex !in sections.indices) return
        val episodes = sections[sectionIndex].episodeList ?: return
        if (episodes.isEmpty()) return

        // 用户明确选了集：首屏那次自动定位的结果再回来也不能抢（反馈 #516）
        userPickedEpisode = true
        selectedSection = sectionIndex
        selectedEpisode = episodeIndex.coerceIn(0, episodes.size - 1)

        val adapter = episodeRecyclerView?.adapter as? EpisodeCardAdapter
        adapter?.setData(episodes)
        adapter?.selectedItemIndex = selectedEpisode
        episodeRecyclerView?.scrollToPosition(selectedEpisode)
        refreshReplies()
    }

    /**
     * 选集弹窗：把**当前季全部分区**的剧集拍平列出（多分区时前缀【分区名】）。
     *
     * 只靠横滑列表选不到"花絮/PV/特别篇"这些不在正片分区里的集，而它们恰恰是会被特意去找的
     * （对齐远端 getEpisodeChooseDialog 的全量口径）。
     */
    private fun getEposideChooseDialog(): Dialog {
        val labels = ArrayList<String>()
        val positions = ArrayList<IntArray>()
        // 只有多个分区时才加前缀：单分区加前缀纯属噪音
        val multiSection = sections.size > 1

        for (s in sections.indices) {
            val episodes = sections[s].episodeList ?: continue
            for (e in episodes.indices) {
                val episode = episodes[e]
                val name = episode.title + "." + episode.title_long
                labels.add(
                    if (multiSection) UiText.fmt("【%1\$s】%2\$s", sections[s].title ?: "", name)
                    else name
                )
                positions.add(intArrayOf(s, e))
            }
        }

        // 双保险：数据刷新后仍可能落到空季上，空列表既不能建下标也不能建选择项
        if (labels.isEmpty()) {
            MsgUtil.showMsg(UiText.of("该季暂无剧集"))
            dialog = TerminalDialog.alert(requireContext(), message = UiText.of("该季暂无剧集"))
            return dialog!!
        }

        val checked = positions.indexOfFirst {
            it[0] == selectedSection && it[1] == selectedEpisode
        }.coerceAtLeast(0)

        dialog = TerminalDialog.singleChoice(
            context = requireContext(),
            title = UiText.of("选择剧集"),
            items = labels,
            checked = checked
        ) { _, which ->
            positions.getOrNull(which)?.let { selectEpisode(it[0], it[1]) }
            dialog?.dismiss()
        }

        return dialog!!
    }

    // ---------- 番剧缓存：交给独立的缓存页 ----------

    /**
     * 缓存入口：跳到全屏的 [BangumiCacheActivity]。
     *
     * 早先这里是「选季 → 选集 → 清晰度」三连弹窗，一季几十集全挤在一个弹窗里滚，
     * 手表上根本点不准；现在改成单独一页——顶部选清晰度，下面按季折叠、
     * 每季一行「全选本季」，展开后逐集勾选，跨季混选也支持。
     *
     * 季列表直接用详情页已经拿到的 info.seasons；当前季不在里面（单季番常见）就补一条，
     * 保证进页面至少有一季可选。剧集不在 Intent 里传——缓存页按需自己拉，省得把
     * Bangumi.Season / Episode 都改成 Parcelable。
     *
     * 长按走 [forceClearCache]（清缓存状态），两份入口共用 [cacheSeasons] 这份季列表——
     * 清的和看的必须是同一批季，不然「清完进去还是已下载」。
     */
    private fun openCachePage() {
        val info = bangumi?.info ?: return
        val tabSeasons = cacheSeasons()
        if (tabSeasons.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_bangumiinfofragment_034))
            return
        }

        val ids = LongArray(tabSeasons.size) { tabSeasons[it].season_id }
        val titles = ArrayList<String>(tabSeasons.size)
        val covers = ArrayList<String>(tabSeasons.size)
        for (season in tabSeasons) {
            titles.add(season.season_title.orEmpty())
            covers.add(season.cover.orEmpty())
        }

        startActivity(
            Intent(requireContext(), BangumiCacheActivity::class.java)
                .putExtra(BangumiCacheActivity.EXTRA_BANGUMI_TITLE, info.title.orEmpty())
                .putExtra(BangumiCacheActivity.EXTRA_BANGUMI_COVER, info.cover.orEmpty())
                .putExtra(BangumiCacheActivity.EXTRA_CURRENT_SEASON_ID, currentSeasonId)
                .putExtra(BangumiCacheActivity.EXTRA_CURRENT_SEASON_TYPE, currentSeasonType)
                .putExtra(BangumiCacheActivity.EXTRA_SEASON_IDS, ids)
                .putStringArrayListExtra(BangumiCacheActivity.EXTRA_SEASON_TITLES, titles)
                .putStringArrayListExtra(BangumiCacheActivity.EXTRA_SEASON_COVERS, covers)
        )
    }

    /**
     * 这部番要出现在缓存页里的季：直接用详情页已经拿到的 info.seasons；
     * 当前季不在里面（单季番常见）就补一条，保证进页面至少有一季可选。
     */
    private fun cacheSeasons(): ArrayList<Bangumi.Season> {
        val info = bangumi?.info ?: return ArrayList()
        val tabSeasons = ArrayList<Bangumi.Season>()
        info.seasons?.let { tabSeasons.addAll(it) }
        if (tabSeasons.none { it.season_id == currentSeasonId }) {
            tabSeasons.add(
                0,
                Bangumi.Season().apply {
                    season_id = currentSeasonId
                    season_title = info.title
                    cover = info.cover
                    seasonType = currentSeasonType
                }
            )
        }
        return tabSeasons
    }

    /**
     * 长按缓存按钮：强制清掉这部番**所有季**的「已下载」状态（26.11.17 用户要求）。
     *
     * 缓存页的「已下载」只看磁盘有没有成品，所以下过一次就再也勾不上；想重下（比如之前
     * 下的是低清晰度、或者文件下坏了）就得先在这儿解锁。清完的季在缓存页按「没下过」画，
     * 重新勾上再缓存即可——下载服务本来就是先写临时文件、成功后再覆盖成品。
     * **只清状态，不动磁盘上的任何文件。**
     *
     * @return 恒为 true：长按要吃掉这一下，别让它再退化成点击（跳缓存页）
     */
    private fun forceClearCache(): Boolean {
        val tabSeasons = cacheSeasons()
        if (tabSeasons.isEmpty()) {
            MsgUtil.showMsg(getString(R.string.uitext_bangumiinfofragment_034))
            return true
        }
        BangumiCacheClearStore.clear(tabSeasons.map { it.season_id })
        MsgUtil.showMsg(getString(R.string.uitext_bangumiinfofragment_038))
        return true
    }

    /**
     * 分享面板：五项（复制链接 / 其它app打开 / 分享视频 / 分享至动态 / 分享至消息），
     * 顺序与 PiliPlus 一致。
     *
     * 链接粒度是**当前选中的那一集**（没选就是第 1 集），即 bangumi/play/ep<epId>——用户拍板：
     * 手表屏小，分享一个「剧集总览」链接对面还得自己找集，直接给到集页才有意义。
     *
     * 「分享至动态」的类型按 [ForwardTargets.bangumiDynType] 从 info.type 映射；**映射不出来（-1）时
     * 这一项整项不显示**，不做点了没反应的占位项（用户拍板）。
     *
     * 番剧没有单一 UP 主，所以「分享视频」文本只有「剧名 集名 - 链接」，
     * 由 [ShareTexts.bangumiShareText] 拼（它会把与剧名重复的集名去掉）。
     */
    private fun shareBangumi() {
        val info = bangumi?.info ?: return
        val episode = currentEpisode() ?: return
        val url = ShareTexts.bangumiUrl(episode.id)
        if (url.isEmpty()) return
        // 集名优先 title_long（「第5话 标题」的完整形式），没有再退回 title
        val epTitle = episode.title_long?.takeIf { it.isNotBlank() } ?: episode.title
        // 横版封面优先：转发卡片是横向的，竖版 cover 塞进去会被裁掉大半
        val cover = info.cover_horizontal?.takeIf { it.isNotBlank() } ?: info.cover
        val dynType = ForwardTargets.bangumiDynType(info.type)
        pendingShareUrl = url
        pendingShareTitle = info.title.orEmpty()
        // 条目顺序由 [ShareSheet.Panel] 的链式调用顺序决定，别打乱；
        // show() 已由 Panel 代做，这里不要再套一层（26.11.15 漏 show 的教训）
        val panel = ShareSheet.panel(requireContext())
            .copyLink(url)
            .openInOtherApp(url)
            .shareText(R.string.share_video, ShareTexts.bangumiShareText(info.title, epTitle, episode.id), url)
        if (dynType > 0) {
            panel.toDynamic { relayToDynamic(dynType, episode.id, info.title.orEmpty(), epTitle, cover) }
        }
        panel.toMessage {
            chooseFriendLauncher.launch(Intent(requireContext(), ChooseFriendActivity::class.java))
        }.show()
    }

    /**
     * 「分享至动态」：把这一集包装成发布页认的 [RepostCard] 再起发送页。
     *
     * 用通用卡片链路而不是给番剧再造一条：发布页看到 RepostCard 会画引用卡、隐藏添加图片/定时/可见范围，
     * 并在页内直接调 relayGeneric 发布，成功后自己提示并回传 [Activity.RESULT_FIRST_USER]。
     *
     * 字段口径（与 PiliPlus 对齐）：
     * - rid = epId（番剧的动态 rid 就是集 id）
     * - title = 「剧名\n集名」——发布页按 htmlToString 后原样显示，换行即上下两行
     * - subtitle 不填：番剧没有「播放量」这类第二行信息要秀
     * - authorName 留空、authorMid 为 0：番剧没有单一 UP 主，转发正文里不会多出「//@某人」
     */
    private fun relayToDynamic(dynType: Int, epId: Long, title: String, epTitle: String, cover: String?) {
        val card = RepostCard(dynType, epId, "$title\n$epTitle")
        card.cover = cover
        card.authorName = ""
        card.authorMid = 0L
        // 发送页从 TerminalContext 取这张卡；它自己在 onDestroy 里会清回 null，
        // 所以这里只负责塞，不清
        TerminalContext.getInstance().setForwardContent(card)
        val intent = Intent()
        intent.setClass(requireContext(), SendDynamicActivity::class.java)
        forwardToDynamicLauncher.launch(intent)
    }

    private fun refreshReplies() {
        val episode = currentEpisode() ?: return
        val activity = activity
        if (activity is VideoInfoActivity) {
            activity.setCurrentAid(episode.aid)
        }
    }

    fun onFinishLoad() {
        try {
            val activity = requireActivity()
            if (activity is VideoInfoActivity) {
                activity.crossFade(view)
            }
        } catch (ignored: Exception) {
        }
    }
}
