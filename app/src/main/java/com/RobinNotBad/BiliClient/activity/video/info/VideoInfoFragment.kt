package com.RobinNotBad.BiliClient.activity.video.info

import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.ui.appearance.ThemeTint
import com.RobinNotBad.BiliClient.util.ShareSheet
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.view.ShareTexts

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.api.ReplySectionMode
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.base.BaseFragment
import com.RobinNotBad.BiliClient.activity.dynamic.send.SendDynamicActivity
import com.RobinNotBad.BiliClient.activity.message.ChooseFriendActivity
import com.RobinNotBad.BiliClient.activity.note.NoteActivity
import com.RobinNotBad.BiliClient.activity.search.SearchActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerChooseActivity
import com.RobinNotBad.BiliClient.activity.user.WatchLaterActivity
import com.RobinNotBad.BiliClient.activity.video.MultiPageActivity
import com.RobinNotBad.BiliClient.activity.video.MultiPageCacheActivity
import com.RobinNotBad.BiliClient.activity.video.MultiPageResumePolicy
import com.RobinNotBad.BiliClient.activity.video.QualityChooserActivity
import com.RobinNotBad.BiliClient.activity.video.collection.CollectionInfoActivity
import com.RobinNotBad.BiliClient.adapter.favorite.FavoritePickerOutcome
import com.RobinNotBad.BiliClient.adapter.user.UpListAdapter
import com.RobinNotBad.BiliClient.api.ApiErrorText
import com.RobinNotBad.BiliClient.api.BangumiApi
import com.RobinNotBad.BiliClient.api.CoinActionError
import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.api.EmoteApi
import com.RobinNotBad.BiliClient.api.HistoryApi
import com.RobinNotBad.BiliClient.api.LikeCoinFavApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.api.WatchLaterApi
import com.RobinNotBad.BiliClient.model.BgmInfo
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.PrivateMessage
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.player.CollectionResumeStore
import com.RobinNotBad.BiliClient.player.SilentPlayEntry
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.service.download.VideoCacheClearStore
import com.RobinNotBad.BiliClient.ui.widget.RadiusBackgroundSpan
import com.RobinNotBad.BiliClient.ui.widget.RotaryNestedScrollView
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.BangumiAutoJumpPolicy
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CacheMediaPolicy
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CoinAmountPolicy
import com.RobinNotBad.BiliClient.util.DetailEntryPrefs
import com.RobinNotBad.BiliClient.service.download.DownloadPathResolver
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.MusicEntryText
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.LandscapeContent
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.TimeUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import org.json.JSONArray
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class VideoInfoFragment : BaseFragment() {

    private val detailGeneration = NetWorkUtil.getAccountGeneration()
    private fun currentDetails() = detailGeneration == NetWorkUtil.getAccountGeneration()
    private fun refreshIfStale(): Boolean {
        if (currentDetails()) return false
        val host = activity
        if (host is VideoInfoActivity) host.refreshIfStale() else host?.recreate()
        return true
    }

    private var pendingFavoriteResult: ActivityResult? = null
    private val favLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.data != null && (result.resultCode == AddFavoriteActivity.RESULT_ADDED ||
                result.resultCode == AddFavoriteActivity.RESULT_DELETED ||
                result.data!!.getBooleanExtra(AddFavoriteActivity.EXTRA_UNCONFIRMED, false))) {
            // 重建期间结果可能先于详情数据到达，等 initView 之前再消费同一稿件结果。
            if (videoInfo == null) pendingFavoriteResult = result else applyFavoritePickerResult(result)
        }
    }

    private fun applyFavoritePickerResult(result: ActivityResult) {
        if (!currentDetails()) return
        val data = result.data ?: return
        val code = result.resultCode
        val confirmed = code == AddFavoriteActivity.RESULT_ADDED || code == AddFavoriteActivity.RESULT_DELETED
        val unconfirmed = data.getBooleanExtra(AddFavoriteActivity.EXTRA_UNCONFIRMED, false)
        if (!confirmed && !unconfirmed) return
        val info = videoInfo ?: return
        // 只接收当前稿件及账号的已确认结果，防止重建/切号的旧结果污染详情与 LRU。
        if (data.getLongExtra(AddFavoriteActivity.EXTRA_AID, 0) != info.aid ||
            data.getLongExtra(AddFavoriteActivity.EXTRA_ACCOUNT_MID, 0) != SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) ||
            data.getLongExtra(AddFavoriteActivity.EXTRA_ACCOUNT_GENERATION, -1) != NetWorkUtil.getAccountGeneration()) return
        if (confirmed && data.hasExtra(AddFavoriteActivity.EXTRA_INITIAL_FAVORITE)) {
            val outcome = FavoritePickerOutcome(data.getBooleanExtra(AddFavoriteActivity.EXTRA_INITIAL_FAVORITE, false),
                code == AddFavoriteActivity.RESULT_ADDED)
            outcome.applyTo(info.stats)
            if (!unconfirmed) TerminalContext.getInstance().refreshCachedVideo(info, detailGeneration)
            // view 重建时 initView 也会按已更新的 stats 渲染；这里仅操作当前仍存在的控件。
            view?.findViewById<ImageView>(R.id.btn_fav)?.let {
                ThemeTint.setToggleIcon(it, info.stats.favoured, R.drawable.icon_fav_1, R.drawable.icon_fav_0)
            }
            view?.findViewById<TextView>(R.id.fav_label)?.text = StringUtil.toWan(info.stats.favorite.toLong())
        }
        if (unconfirmed) TerminalContext.getInstance().invalidateCachedVideo(info.aid, info.bvid, detailGeneration)
    }

    private val writeDynamicLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val code = result.resultCode
        val data = result.data
        if (code == Activity.RESULT_OK && data != null) {
            val text = data.getStringExtra("text") ?: ""
            val picsJson = data.getStringExtra("pics")
            CenterThreadPool.run {
                try {
                    val atUids = HashMap<String, Long>()
                    val pattern = java.util.regex.Pattern.compile("@(\\S+)\\s")
                    val matcher = pattern.matcher(text)
                    while (matcher.find()) {
                        val matchedString = matcher.group(1)
                        val uid = DynamicApi.mentionAtFindUser(matchedString)
                        if (uid != -1L) {
                            atUids[matchedString!!] = uid
                        }
                    }
                    val emoteTexts = EmoteApi.getEmoteTexts(EmoteApi.BUSINESS_DYNAMIC)

                    // 转发界面本该隐藏"添加图片"（normalPublish=false），pics 正常不会回来。
                    // 万一回来了也不能静默丢掉——relayVideo 没有 pics 位，直接提示用户。
                    if (!picsJson.isNullOrEmpty()) {
                        CenterThreadPool.runOnUiThread { MsgUtil.showMsg(UiText.of("视频转发不支持带图，请去掉图片后重试")) }
                        return@run
                    }

                    // 带上原作者，服务端才能在动态里渲染出 "//@UP主:标题"
                    val author = videoInfo?.staff?.firstOrNull()
                    val dynId = DynamicApi.relayVideo(
                        text,
                        if (atUids.isEmpty()) null else atUids,
                        videoInfo!!.aid,
                        author?.name,
                        author?.mid ?: 0L,
                        videoInfo!!.title,
                        emoteTexts
                    )

                    if (dynId != -1L) MsgUtil.showMsg(UiText.of("转发成功~"))
                    else MsgUtil.showMsg(UiText.of("转发失败"))
                } catch (e: Exception) {
                    MsgUtil.err(e)
                }
            }
        }
    }

    /**
     * 选好友页的回传（反馈 #133）：拿到 uid 就把视频当文本私信发出去。
     *
     * 只认 RESULT_OK + data，用户直接返回就当没选，不弹任何提示。
     */
    private val chooseFriendLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val uid = data.getLongExtra(ChooseFriendActivity.EXTRA_UID, 0L)
        if (uid <= 0L) return@registerForActivityResult
        // 昵称只用于「已发送给 xxx」，拿不到时留空也不影响发送
        sendVideoToFriend(uid, data.getStringExtra(ChooseFriendActivity.EXTRA_NAME).orEmpty())
    }

    /**
     * 转发到动态：让发送页知道这是一次「转发视频」——显示视频预览卡、隐藏「添加图片」入口，
     * 否则 normalPublish 会判定为普通动态，用户选的图会被静默丢弃。
     * SendDynamicActivity.onDestroy 会把该上下文清回 null。
     */
    private fun relayToDynamic() {
        val info = videoInfo ?: return
        TerminalContext.getInstance().setForwardContent(info)
        val intent = Intent()
        intent.setClass(requireContext(), SendDynamicActivity::class.java)
        writeDynamicLauncher.launch(intent)
    }

    /** 转发到好友：先选人，选完由 [chooseFriendLauncher] 回传 uid 再发。 */
    private fun relayToFriend() {
        val intent = Intent()
        intent.setClass(requireContext(), ChooseFriendActivity::class.java)
        chooseFriendLauncher.launch(intent)
    }

    /**
     * 「所属番剧」入口（反馈 #515）：关掉「视频自动跳番剧详情」后，用户从这里手动去番剧详情页。
     *
     * 跳转调用与自动跳转**完全一样**（同一个 [TerminalContext.enterVideoDetailPage] +
     * [BangumiApi.getMdidFromEpid] + "media"），只有两点差别：
     * 1. 这里是用户自己点的，所以**不 finish 当前页**——从番剧页按返回键回到的是这个视频自己的详情页；
     * 2. 番剧 id 反查是网络请求，同样放 [CenterThreadPool]，不在主线程打接口。
     */
    private fun openBelongBangumi(epid: Long) {
        val context = context ?: return
        // 提示文案在主线程先取好：反查是网络请求，等它回来时这个 Fragment 可能已经不在了
        val unavailableTip = getString(R.string.text_belong_bangumi_unavailable)
        CenterThreadPool.run {
            val mdid = BangumiApi.getMdidFromEpid(epid)
            if (mdid <= 0) {
                // 番剧已下架 / 地区限制 / 需要大会员 / 网络不通时反查不到 media_id（getMdidFromEpid 失败返回 0，从不抛）：
                // 照样跳过去只会得到一个空壳番剧页、用户不知道发生了什么，所以停在原地给一句提示
                MsgUtil.showMsg(unavailableTip)
                return@run
            }
            TerminalContext.getInstance().enterVideoDetailPage(context, mdid, null, "media")
        }
    }

    /**
     * 把视频以「标题 + 链接」文本私信发给好友（反馈 #133）。
     *
     * 发文本而不是分享卡片：接口只接受 `msg_type` 1/2/5，卡片是 7（会被回 21035），
     * 见 [PrivateMsgApi.buildVideoShareText]。失败不静默——能拼出链接就先复制，
     * 用户至少还有一条能把视频发出去的路。
     */
    private fun sendVideoToFriend(uid: Long, name: String) {
        val info = videoInfo ?: return
        // 26.11.23：私信正文与失败兜底统一交给 ShareSheet，其它页面的「分享至消息」也走同一条路，
        // 免得每个页面各抄一遍「失败就复制链接」的兜底逻辑。
        //
        // 26.11.30 崩溃 #436/#420（`Fragment ... not attached to a context`，XTC Z8 / 26.11.23）：
        // 这里原先是 requireContext()。选好友页的回传走 registerForActivityResult，用户在选人页
        // 停留期间本页可能已被系统回收或 finish（手表内存紧张时尤其容易），回来时 fragment 已 detach，
        // requireContext() 直接抛 IllegalStateException。ShareSheet 只用 Context 取字符串、复制剪贴板，
        // 不碰窗口，所以回落到应用级 Context——用户点过「发送」这件事照样执行，只是提示走 Toast。
        val hostContext = context ?: BiliTerminal.context ?: return
        ShareSheet.sendLinkToFriend(
            hostContext,
            uid,
            name,
            info.title,
            ShareTexts.videoUrl(info.bvid)
        )
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        // 下载已在 downloadClick() 里无条件开始，这里只补一句非阻断提示：
        // 未授权时进度通知不可见，但下载与前台服务照常跑，不再回头阻断下载。
        if (!isGranted) {
            MsgUtil.showMsg(UiText.of("已开始下载；未授予通知权限，本次进度通知不可见"))
        }
    }

    private var videoInfo: VideoInfo? = null

    /** 后台取流后回到当前页面发布，点击播放和更新续播进度都在主线程访问。 */
    private var playerData: PlayerData? = null

    /**
     * 本次进页后是否真的起过播（反馈 #517）。
     *
     * 只在 [playClick] 走完所有早退分支、真正要起播之前置 true；刷新续播依据时据此判断
     * 「值不值得多打一次 playurl」——没播过就没什么可刷新的。
     */
    @Volatile
    private var playedInThisVisit = false

    /** 续播依据刷新是否正在跑（防重入：onResume 可能连着来两次）。 */
    private val resumeRefreshRunning = AtomicBoolean(false)

    /**
     * 取流预取失败的具体原因（反馈 #80）。
     *
     * 详情页的预取只是「顺带填好 playerData」，失败不该用报错弹窗打断阅读；
     * 真正点播放时再把这句原因提示出来。
     */
    private var playUrlError: String? = null
    private var aid: Long = 0
    private var bvid: String? = null
    private lateinit var description: TextView
    private lateinit var tagsText: TextView
    private lateinit var like: ImageView
    private lateinit var coin: ImageView
    private lateinit var fav: ImageView
    /**
     * 标题前那个胶囊的文字；null 表示这条视频没有可选功能给的标注（或还没查出来）。
     *
     * 详情页的标注是**后到**的（要额外查一次），所以不能在 `getTitleSpan()` 里现算，
     * 只能先渲染原样标题、拿到结果再重渲染一次。
     */
    private var badgeText: String? = null

    /** 标题 TextView 的字段引用：`getTitleSpan()` 的第一次渲染在 `initView` 里，之后胶囊到货还要再渲染一次。 */
    private var titleView: TextView? = null

    // 总结的请求、缓存与控件都属于本次详情视图/稿件，不能交给重建后的页面。
    private class SummaryBinding(
        val ui: VideoSummaryCardUi,
        val aid: Long,
        val cid: Long
    ) {
        var result: VideoInfoApi.ConclusionResult? = null
        var resultOwner: Long = 0L
    }
    private var summaryBinding: SummaryBinding? = null

    private var coinAdd = 0
    private var descExpand = false
    private var tagsExpand = false
    private var shakeAnimation: Animation? = null
    private var tripleActionRunnable: Runnable? = null
    private var isTripleInProgress = false

    // 点赞/投币/三连的"请求进行中"标志。这三个接口都不是幂等的（重复投币会重复扣币、
    // 重复点赞会撞 65006 把本地状态位改错），而按钮是可以被连点的，所以点击路径上必须互斥。
    // 标志由主线程（点击）写、由子线程（请求结束的 finally）写、由主线程读，
    // 跨线程可见性靠 @Volatile 保证；请求一结束就复位，用户不需要为下一次操作等待。
    @Volatile
    private var isLikeRequesting = false

    @Volatile
    private var isCoinRequesting = false

    @Volatile
    private var isTripleRequesting = false

    /** 标记当前 videoInfo.stats 是否已在本次会话通过 archive/relation 刷新过，避免 LRU 旧缓存误导投币弹窗。 */
    @Volatile
    private var statsFresh = false

    companion object {
        @JvmStatic
        fun newInstance(aid: Long, bvid: String?): VideoInfoFragment {
            val args = Bundle()
            args.putLong("aid", aid)
            args.putString("bvid", bvid)
            val fragment = VideoInfoFragment()
            fragment.arguments = args
            return fragment
        }

        /**
         * 进详情页时，要不要把这条观看记录上报给服务端。
         *
         * 详情页本身就是一次"打开观看"，必须登记，否则从没看过的视频永远进不了观看记录——
         * 用户实测过：点进详情页历史里什么都不多，只有真的播了才出现一条。
         *
         * 判据只有一条：**这次上报的目标是不是正在打开的这一个分P**。被 26.10.02 的
         * `if (progress > 0)` 挡掉登记，就是因为拿"有没有进度"当判据，而"没有进度"
         * 恰好分两种完全相反的语义：
         *
         * - cidHistory == cid：这个稿件服务端没有记录（getVideo 把 `last_play_cid == 0`
         *   归一化成 `cidHistory = cid`、`progress = 0`），报 0 只是登记，没有进度可覆盖；
         *   这个分P本来就有进度时同理，原样回写，幂等无害。
         * - cidHistory != cid：进度属于**别的分P**（多P视频：上次看第 3P，详情页预取第 1P），
         *   报 0 会把第 3P 的续播抹成 0，用户下次打开从头看。必须跳过。
         *
         * 抽成纯函数是为了能被 JVM 单测盯住：真机上很难复现"多P视频续播被清零"。
         */
        @JvmStatic
        fun shouldReportHistoryOnEnter(cidHistory: Long, cid: Long): Boolean =
            cid != 0L && cidHistory == cid
    }

    /**
     * 点投币先选数量，选完才发请求（反馈 #308）。
     *
     * 用户口径是「点击选择投币数量，左按钮 1 个、右按钮 2 个，点到其他地方后取消」，所以这里
     * 既不是「确认要不要投」也不是设置开关，而是**必选数量**：不选就不发请求。按钮形态由
     * [CoinAmountPolicy.options] 决定：
     *
     * - 两枚可选 → [TerminalDialog.choice]，左「投 1 枚」右「投 2 枚」，各带自己的回调；
     * - 只剩 1 枚（转载稿件，服务端 coin_limit 已是 1）→ 单按钮确认框，cancelText 传空串，
     *   TerminalDialog 就只加一个按钮；而单按钮本来就按 MATCH_PARENT 独占整行；
     * - 一枚也投不了 → 不弹窗，直接提示上限。
     *
     * 取消路径不用额外写：TerminalDialog 的 Sheet 默认 setCanceledOnTouchOutside(true)，
     * 点空白区或按返回键只会 dismiss，没有任何回调，自然走不到投币接口。
     */
    private fun showCoinAmountDialog() {
        if (refreshIfStale()) return
        // 请求进行中再点，弹窗没有意义（也防止弹窗期间从别的入口重复进）。
        if (isCoinRequesting) {
            MsgUtil.showMsg(UiText.of("正在处理中…"))
            return
        }
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L) {
            MsgUtil.showMsg(ApiErrorText.loginRequired())
            return
        }
        val info = videoInfo ?: return
        val ctx = activity ?: return
        // coin_label 是 initView 里的局部控件，投币成功要就地改它，只能先取出来传下去。
        val coinLabel = view?.findViewById<TextView>(R.id.coin_label) ?: return
        if (!statsFresh) {
            isCoinRequesting = true
            CenterThreadPool.run {
                try {
                    if (!currentDetails()) return@run
                    val statsResult = LikeCoinFavApi.getVideoStats(info)
                    if (!currentDetails()) return@run
                    isCoinRequesting = false
                    if (statsResult.code == 0) {
                        statsFresh = true
                        TerminalContext.getInstance().refreshCachedVideo(info, detailGeneration)
                        runOnUiThread {
                            if (!isAdded || !currentDetails()) return@runOnUiThread
                            renderRelationIcons(info)
                            openCoinAmountDialog(ctx, info, coinLabel)
                        }
                    } else {
                        runOnUiThread {
                            if (isAdded) MsgUtil.showMsg(UiText.of("暂时查不到这稿的投币状态，过一会儿再试"))
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (isAdded) MsgUtil.showMsg(UiText.of("暂时查不到这稿的投币状态，过一会儿再试"))
                    }
                } finally {
                    isCoinRequesting = false
                }
            }
            return
        }
        openCoinAmountDialog(ctx, info, coinLabel)
    }

    private fun openCoinAmountDialog(ctx: Context, info: VideoInfo, coinLabel: TextView) {
        val options = CoinAmountPolicy.options(info.stats.coin_limit, info.stats.coined)
        if (options.isEmpty()) {
            MsgUtil.showMsg(UiText.of("投币数量到达上限"))
            return
        }
        if (options.size == 1) {
            TerminalDialog.confirm(
                context = ctx,
                title = UiText.of("投币"),
                message = ctx.getString(R.string.text_coin_dialog_one),
                confirmText = UiText.of("投 1 枚硬币"),
                cancelText = "",
                confirmIsDanger = false,
                hint = ctx.getString(R.string.uitext_terminaldialog_001)
            ) { requestCoin(1, coinLabel) }.show()
        } else {
            TerminalDialog.choice(
                context = ctx,
                title = UiText.of("投币"),
                message = ctx.getString(R.string.text_coin_dialog_choose),
                primaryText = UiText.of("投 2 枚硬币"),
                secondaryText = UiText.of("投 1 枚硬币"),
                hint = ctx.getString(R.string.uitext_terminaldialog_001),
                onPrimary = { requestCoin(2, coinLabel) },
                onSecondary = { requestCoin(1, coinLabel) }
            ).show()
        }
    }

    /**
     * 真正发投币请求，数量由弹窗选定。
     *
     * [coinLabel] 是 initView 里的局部控件引用而不是字段，所以只能由调用方传进来。
     * 投币接口不幂等（连点会真的重复扣币），进入前再判一次 [isCoinRequesting]；
     * 复位统一放 finally，异常也要能继续下一次操作。
     */
    private fun requestCoin(count: Int, coinLabel: TextView) {
        if (refreshIfStale()) return
        if (isCoinRequesting) {
            MsgUtil.showMsg(UiText.of("正在处理中…"))
            return
        }
        isCoinRequesting = true
        CenterThreadPool.run {
            try {
                val info = videoInfo ?: return@run
                val result = LikeCoinFavApi.coin(info.aid, count, detailGeneration)
                if (!currentDetails()) return@run
                if (result == 0) {
                    coinAdd += count
                    info.stats.coined += count
                    // 服务端已把上限给出来了，本地计数别超过它（coin_limit 为 0 表示接口没给，跳过）。
                    if (info.stats.coin_limit > 0) {
                        info.stats.coined = info.stats.coined.coerceAtMost(info.stats.coin_limit)
                    }
                    info.stats.coin += count
                    statsFresh = true
                    TerminalContext.getInstance().refreshCachedVideo(info, detailGeneration)
                    runOnUiThread {
                        if (!isAdded || !currentDetails()) return@runOnUiThread
                        MsgUtil.showMsg(UiText.of("投币成功"))
                        coinLabel.text = StringUtil.toWan(info.stats.coin.toLong())
                        ThemeTint.setActiveIcon(coin, R.drawable.icon_coin_1)
                    }
                } else {
                    val msg = CoinActionError.coinMessage(result) ?: ApiErrorText.opFailed(result)
                    if (result == 34005) {
                        // 34005 说明远端已投满：就地记满本地计数并点亮图标，避免下次再弹投币窗
                        info.stats.coined = if (info.stats.coin_limit > 0) info.stats.coin_limit else CoinAmountPolicy.MAX_COIN
                        statsFresh = true
                        TerminalContext.getInstance().refreshCachedVideo(info, detailGeneration)
                        runOnUiThread {
                            if (!isAdded || !currentDetails()) return@runOnUiThread
                            ThemeTint.setActiveIcon(coin, R.drawable.icon_coin_1)
                            MsgUtil.showMsg(msg)
                        }
                    } else if (isAdded) {
                        MsgUtil.showMsg(msg)
                    }
                }
            } catch (e: Exception) {
                MsgUtil.err(e)
            } finally {
                isCoinRequesting = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bundle = arguments
        if (bundle == null) {
            MsgUtil.showMsg(UiText.of("视频详情页：数据为空"))
            return
        }
        aid = bundle.getLong("aid")
        bvid = bundle.getString("bvid")
    }

    override fun onResume() {
        super.onResume()
        refreshResumeBasisIfNeeded()
    }

    /**
     * 从播放页回到详情页后，重新拉一次第 1P 的 playurl，只更新续播依据（反馈 #517）。
     *
     * 为什么必须刷：playerData 只在进页时赋值一次，而 [playClick] 末尾会把 timeStamp 归零、
     * 播放器里又已经上报了新的观看记录。回到详情页时手里那份 cidHistory / lastPlayTimeMs
     * 还是进页时的旧值：旧记录若指向另一分P，续播分支会起播旧的那一P，而重拉后服务端
     * last_play_cid 已经是刚看的那一P —— 两边对不上，进度被 adoptLastPlayTime 归 0，
     * 表现为「退出详情页后历史位置播放失效」。
     *
     * 只在「本次进页后真的起过播」且是多P 时才刷；单P / 没播过一律不动，不新增请求。
     * 这里只读 playurl 的 last_play_*（两参 getVideo，不做按 cid 的兜底）：兜底只在真正起播时跑，
     * 否则每次打开多P 详情页都要多打一串请求。**不重复上报观看记录**。
     * 刷新失败（网络异常等）静默保留旧值，不弹提示、不崩。
     */
    private fun refreshResumeBasisIfNeeded() {
        if (!playedInThisVisit) return
        val info = videoInfo ?: return
        val current = playerData ?: return
        if (info.pagenames.size <= 1) return
        if (current.aid != info.aid) return
        // 防重入：同一时刻只跑一个刷新
        if (!resumeRefreshRunning.compareAndSet(false, true)) return

        CenterThreadPool.run {
            try {
                val fresh = info.toPlayerData(0)
                // 明确归零：getVideo 开头有「十分钟内不重拉」的缓存判据，刷新必须是真请求
                fresh.timeStamp = 0
                PlayerApi.getVideo(fresh, false)
                runOnUiThread {
                    val target = playerData
                    if (target === current && videoInfo === info && target.aid == fresh.aid) {
                        target.cidHistory = fresh.cidHistory
                        target.lastPlayTimeMs = fresh.lastPlayTimeMs
                        target.progress = fresh.progress
                    }
                }
            } catch (e: Exception) {
                // 静默保留旧值：刷新只是「让续播依据跟上」，失败不该打断用户
                Logu.e("VideoInfo", "刷新续播依据失败：" + e.message)
            } finally {
                resumeRefreshRunning.set(false)
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_video_info, container, false)
    }

    override fun onViewCreated(rootview: View, savedInstanceState: Bundle?) {
        super.onViewCreated(rootview, savedInstanceState)
        LandscapeContent.applyTo(rootview)
        val commentHint = rootview.findViewById<TextView>(R.id.comment_mode_hint)
        (activity as? VideoInfoActivity)?.commentMode?.observe(viewLifecycleOwner) { (oid, mode) ->
            val message = when {
                oid != aid -> null
                mode == ReplySectionMode.CURATED -> R.string.text_reply_mode_curated
                mode == ReplySectionMode.CLOSED_BY_UP -> R.string.text_reply_mode_up_closed
                mode == ReplySectionMode.CLOSED -> R.string.text_reply_mode_closed
                else -> null
            }
            if (message != null) commentHint.setText(message)
            commentHint.visibility = if (message == null) View.GONE else View.VISIBLE
        }


        TerminalContext.getInstance().getVideoInfoByAidOrBvId(aid, bvid).observe(viewLifecycleOwner) { videoInfoResult ->
            if ((activity as? VideoInfoActivity)?.refreshIfStale() == true || !currentDetails()) return@observe
            videoInfoResult.onSuccess { videoInfo ->
                if (lifecycle.currentState == Lifecycle.State.DESTROYED) return@onSuccess
                this.videoInfo = videoInfo

                if (videoInfo == null) {
                    val activity = activity
                    if (activity == null) return@onSuccess
                    activity.finish()
                    return@onSuccess
                }

                pendingFavoriteResult?.let {
                    pendingFavoriteResult = null
                    applyFavoritePickerResult(it)
                }
                initView(rootview)
            }.onFailure { }
        }
    }

    private fun renderRelationIcons(info: VideoInfo) {
        ThemeTint.setToggleIcon(coin, info.stats.coined > 0, R.drawable.icon_coin_1, R.drawable.icon_coin_0)
        ThemeTint.setToggleIcon(like, info.stats.liked, R.drawable.icon_like_1, R.drawable.icon_like_0)
        ThemeTint.setToggleIcon(fav, info.stats.favoured, R.drawable.icon_fav_1, R.drawable.icon_fav_0)
    }

    @SuppressLint("SetTextI18n")
    private fun initView(rootview: View) {
        val cover = rootview.findViewById<ImageView>(R.id.img_cover)
        val title = rootview.findViewById<TextView>(R.id.text_title)
        titleView = title
        description = rootview.findViewById(R.id.description)
        tagsText = rootview.findViewById(R.id.tags)
        val exclusiveTip = rootview.findViewById<MaterialCardView>(R.id.exclusiveTip)
        val upRecyclerView = rootview.findViewById<RecyclerView>(R.id.up_recyclerView)
        val exclusiveTipLabel = rootview.findViewById<TextView>(R.id.exclusiveTipLabel)
        val viewCount = rootview.findViewById<TextView>(R.id.viewCount)
        val timeText = rootview.findViewById<TextView>(R.id.timeText)
        val durationText = rootview.findViewById<TextView>(R.id.durationText)
        val play = rootview.findViewById<MaterialButton>(R.id.play)
        val addWatchlater = rootview.findViewById<MaterialButton>(R.id.addWatchlater)
        val download = rootview.findViewById<MaterialButton>(R.id.download)

        val relay = rootview.findViewById<MaterialButton>(R.id.relay)
        val note = rootview.findViewById<MaterialButton>(R.id.note)
        bindVideoSummary(rootview)
        val bvidText = rootview.findViewById<TextView>(R.id.bvidText)
        val danmakuCount = rootview.findViewById<TextView>(R.id.danmakuCount)
        like = rootview.findViewById(R.id.btn_like)
        coin = rootview.findViewById(R.id.btn_coin)
        fav = rootview.findViewById(R.id.btn_fav)
        val likeLabel = rootview.findViewById<TextView>(R.id.like_label)
        val coinLabel = rootview.findViewById<TextView>(R.id.coin_label)
        val favLabel = rootview.findViewById<TextView>(R.id.fav_label)
        val collectionCard = rootview.findViewById<MaterialCardView>(R.id.collection)
        val likeCoinFavCard = rootview.findViewById<MaterialCardView>(R.id.like_coin_fav)
        // 反馈 #112：动作区卡片外面那圈 1dp 描边取 ?attr/actionCardStroke，B站粉与经典终端主题下
        // 都是 #FF6699，有用户觉得扎眼。开关关掉时把描边宽度归零——底色与文字色都不动。
        // 描边是 XML 属性，只能在运行时改，所以这里必须有引用。
        if (!DetailEntryPrefs.isLikeCardRingEnabled()) likeCoinFavCard.strokeWidth = 0

        // 点赞/投币/收藏卡片改为「surface 底 + 主色 1dp 描边」：
        // 原布局用 ?attr/colorPrimary 亮粉打底，标签文字走主题近白色，对比度约 2.1:1（低于 AA 4.5:1）；
        // 此前只在经典终端主题下用代码改回暗底打补丁，其余 6 套主题仍然看不清，这里统一到布局里。

        rootview.visibility = View.GONE

        // 反馈 #515：自动跳番剧详情页由「设置 → 实验室 → 视频自动跳番剧详情」说了算。
        // 默认开 = 与现在完全一样；关掉后停在视频自己的详情页（评论、数据、播放都走这个视频本身），
        // 想去番剧时点详情页的「所属番剧」入口。判据在 util/BangumiAutoJumpPolicy.kt，别在这里写死。
        if (BangumiAutoJumpPolicy.shouldAutoJumpToBangumi(videoInfo!!.epid, BangumiAutoJumpPolicy.isEnabled())) {
            val context = rootview.context ?: return
            CenterThreadPool.run {
                TerminalContext.getInstance()
                    .enterVideoDetailPage(context, BangumiApi.getMdidFromEpid(videoInfo!!.epid), null, "media")
                val activity = activity ?: return@run
                activity.finish()
            }
            return
        }

        Glide.with(getAppContext()).asDrawable().load(GlideUtil.url_hq(videoInfo!!.cover)).apply(GlideUtil.withPlaceholder(getAppContext(), R.mipmap.placeholder))
            .apply(GlideUtil.thumbOptions(cover))
            .transition(GlideUtil.getTransitionOptions())
            .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(4f))).sizeMultiplier(0.85f).skipMemoryCache(true).dontAnimate())
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .into(cover)

        if (SharedPreferencesUtil.getBoolean("tags_enable", true)) {
            CenterThreadPool.run {
                try {
                    val tagsSpannable = getDescSpan(VideoInfoApi.getTags(videoInfo!!.aid))

                    runOnUiThread {
                        tagsText.movementMethod = LinkMovementMethod.getInstance()
                        tagsText.text = tagsSpannable.toString()
                        tagsText.setOnClickListener {
                            tagsExpand = !tagsExpand
                            if (tagsExpand) {
                                tagsText.maxLines = 233
                                tagsText.text = tagsSpannable
                            } else {
                                tagsText.maxLines = 1
                                tagsText.text = tagsSpannable.toString()
                            }
                        }
                    }
                } catch (e: Exception) {
                    MsgUtil.err(e)
                }
            }
        } else tagsText.visibility = View.GONE

        renderRelationIcons(videoInfo!!)

        val info = videoInfo ?: return
        playUrlError = null
        playerData = null
        CenterThreadPool.run {
            try {
                val data = info.toPlayerData(0)
                PlayerApi.getVideo(data, false)
                // 主线程拿到后会改写播放参数，登记历史需要的值在交接前取完。
                val report = shouldReportHistoryOnEnter(data.cidHistory, data.cid)
                val cid = data.cid
                val seconds = (data.progress / 1000).toLong()
                CenterThreadPool.runOnUiThread {
                    if (view === rootview && videoInfo === info) playerData = data
                }
                // 分 P 的登记规则照旧。弱网下上报耗时或失败都不再阻塞播放按钮。
                if (report) {
                    try {
                        HistoryApi.reportHistory(info.aid, cid, seconds)
                    } catch (e: Exception) {
                        Logu.w("VideoInfo", "登记观看记录失败 ${e.javaClass.simpleName}")
                    }
                }
            } catch (e: PlayerApi.NoPlayUrlException) {
                CenterThreadPool.runOnUiThread {
                    if (view === rootview && videoInfo === info) playUrlError = e.message
                }
                Logu.e("VideoInfo", "预取播放地址失败：" + e.message)
            } catch (e: Exception) {
                CenterThreadPool.runOnUiThread {
                    if (view === rootview && videoInfo === info) MsgUtil.err(e)
                }
            }
            // 注意：这里**不**收起加载遮罩。取流预取是弱网下最慢的一步，而 ViewPager 会
            // 把评论页一并建好（offscreenPageLimit = size），若等它才收起遮罩，用户切到评论
            // 就会看到"评论已出、加载图还盖在上面且挡触摸"。遮罩由 initView 末尾统一收起。
        }

        cover.requestFocus()
        cover.setOnClickListener {
            if (SharedPreferencesUtil.getBoolean("cover_play_enable", true)) playClick()
            else showCover()
        }
        cover.setOnLongClickListener {
            showCover()
            true
        }

        title.text = getTitleSpan()
        StringUtil.setCopy(title, videoInfo!!.title)
        loadOptionalBadge()

        if (videoInfo!!.argueMsg.isNotEmpty()) {
            exclusiveTipLabel.text = videoInfo!!.argueMsg
            exclusiveTip.visibility = View.VISIBLE
        }

        val adapter = UpListAdapter(requireContext(), videoInfo!!.staff)
        upRecyclerView.setHasFixedSize(true)
        upRecyclerView.layoutManager = CustomLinearManager(requireContext())
        upRecyclerView.adapter = adapter

        viewCount.text = StringUtil.toWan(videoInfo!!.stats.view.toLong())
        likeLabel.text = StringUtil.toWan(videoInfo!!.stats.like.toLong())
        coinLabel.text = StringUtil.toWan(videoInfo!!.stats.coin.toLong())
        favLabel.text = StringUtil.toWan(videoInfo!!.stats.favorite.toLong())

        danmakuCount.text = videoInfo!!.stats.danmaku.toString()
        bvidText.text = videoInfo!!.bvid
        loadMusicEntry(rootview)
        timeText.text = videoInfo!!.timeDesc
        durationText.text = videoInfo!!.duration

        description.text = videoInfo!!.description
        description.setOnClickListener {
            if (descExpand) description.maxLines = 3
            else description.maxLines = 512
            descExpand = !descExpand
        }
        StringUtil.setLink(description)
        StringUtil.setAtLink(videoInfo!!.descAts, description)
        StringUtil.setCopy(description)

        bvidText.setOnLongClickListener {
            val ctx = context
            if (ctx == null) {
                return@setOnLongClickListener true
            }
            StringUtil.copyText(ctx, videoInfo!!.bvid)
            MsgUtil.showMsg(UiText.of("BV号已复制"))
            true
        }

        // 「播放 | 静音播放」两颗按钮统一由 SilentPlayEntry 接线：静音按钮只在选定内置播放器时出现，
        // 选定外部播放器时收起，「播放」自然占满整行（GONE 的兄弟节点不参与 LinearLayout 权重分配）。
        SilentPlayEntry.bind(play, rootview.findViewById(R.id.mute_play)) { muted -> playClick(muted) }
        play.setOnLongClickListener {
            val intent = Intent()
            context?.let {
                intent.setClass(it, SettingPlayerChooseActivity::class.java)
                startActivity(intent)
            }
            true
        }

        rootview.findViewById<View>(R.id.layout_like).setOnClickListener {
            if (refreshIfStale()) return@setOnClickListener
            // 请求进行中时忽略重复点击：点赞接口不幂等，弱网下用户连点会在上一次返回前发出多个请求，
            // 后来的 "65006 已经点赞过了" 分支还会把本地状态位改掉，导致图标与实际状态不一致。
            // 复位必须放在 finally，否则任何一条异常路径都会让按钮永久失效。
            if (isLikeRequesting) {
                MsgUtil.showMsg(UiText.of("正在处理中…"))
                return@setOnClickListener
            }
            isLikeRequesting = true
            CenterThreadPool.run {
                try {
                    if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L) {
                        MsgUtil.showMsg(ApiErrorText.loginRequired())
                        return@run
                    }
                    val info = videoInfo ?: return@run
                    val result = LikeCoinFavApi.like(info.aid, if (info.stats.liked) 2 else 1, detailGeneration)
                    if (!currentDetails()) return@run
                    if (result == 0) {
                        info.stats.liked = !info.stats.liked
                        runOnUiThread {
                            if (!isAdded || !currentDetails()) return@runOnUiThread
                            MsgUtil.showMsg(if (info.stats.liked) UiText.of("点赞成功") else UiText.of("取消成功"))

                            if (info.stats.liked)
                                likeLabel.text = StringUtil.toWan((++info.stats.like).toLong())
                            else likeLabel.text = StringUtil.toWan((--info.stats.like).toLong())
                            ThemeTint.setToggleIcon(like, info.stats.liked, R.drawable.icon_like_1, R.drawable.icon_like_0)
                        }
                    } else if (isAdded) {
                        var msg = ApiErrorText.opFailedWithDetail(result)
                        when (result) {
                            -403 -> msg = UiText.of("当前请求触发B站风控")
                            65006 -> {
                                msg = UiText.of("已经点赞过了喵~")
                                info.stats.liked = true
                                runOnUiThread { if (isAdded && currentDetails()) ThemeTint.setActiveIcon(like, R.drawable.icon_like_1) }
                            }
                        }
                        MsgUtil.showMsg(msg)
                    }
                } catch (e: Exception) {
                    MsgUtil.err(e)
                } finally {
                    isLikeRequesting = false
                }
            }
        }

        rootview.findViewById<View>(R.id.layout_coin).setOnClickListener {
            showCoinAmountDialog()
        }

        rootview.findViewById<View>(R.id.layout_fav).setOnClickListener {
            if (refreshIfStale()) return@setOnClickListener
            if (isTripleInProgress || isTripleRequesting || isCoinRequesting) {
                MsgUtil.showMsg(UiText.of("正在处理中…"))
                return@setOnClickListener
            }
            val intent = Intent()
            intent.setClass(requireContext(), AddFavoriteActivity::class.java)
            intent.putExtra("aid", videoInfo!!.aid)
            intent.putExtra("bvid", videoInfo!!.bvid)
            intent.putExtra(AddFavoriteActivity.EXTRA_ACCOUNT_GENERATION, detailGeneration)
            favLauncher.launch(intent)
        }

        addWatchlater.setOnClickListener {
            CenterThreadPool.run {
                try {
                    val result = WatchLaterApi.add(videoInfo!!.aid)
                    if (result == 0) MsgUtil.showMsg(UiText.of("添加成功"))
                    else MsgUtil.showMsg(UiText.fmt(UiText.of("添加失败，错误码：%1\$s"), result))
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
        addWatchlater.setOnLongClickListener {
            val intent = Intent()
            intent.setClass(requireContext(), WatchLaterActivity::class.java)
            startActivity(intent)
            true
        }

        download.setOnClickListener { downloadClick() }
        // 26.12.10（K1）：长按不再删缓存文件——误触一次就把整部视频的缓存删掉，代价太大。
        // 现在只清「缓存状态」：给这部视频的所有页记上号（多 P 缓存页遇到记过的页当没下过、能重新勾），
        // 再把下载表里这部视频还挂着的排队 / 失败任务清掉；磁盘上的文件一个不动，
        // 要删文件请到缓存列表页（长按视频 → 删除视频，带二次确认）。
        download.setOnLongClickListener {
            val ctx = context ?: return@setOnLongClickListener true
            val info = videoInfo ?: return@setOnLongClickListener true
            CenterThreadPool.run {
                try {
                    // 记号先落：纯本地写，后面的任务行查询才可能抛
                    VideoCacheClearStore.clear(info.cids.toList())

                    // 番剧任务的 aid 可能与投稿视频撞号（epid / seasonId 非 0），别碰
                    val rows = DownloadService.getAll().orEmpty()
                        .filter { it.aid == info.aid && it.epid <= 0 && it.seasonId <= 0 }
                    var removed = 0
                    for (row in rows) {
                        // 正在下载的先 abandon 再删记录：abandon 是同步停止，pause 只置标志，
                        // worker 回来还会往已删的任务上写（与下载列表页的删除同口径）
                        if (row.state == "downloading" || DownloadService.getDownloadProgress(row.id) != null) {
                            DownloadService.abandonDownload(row.id)
                        }
                        // 只删任务记录与进程内进度，不删任何文件、不动文件夹记录
                        DownloadService.deleteSection(row.id)
                        DownloadService.removeDownloadProgress(row.id)
                        removed++
                    }

                    // 缓存页压在返回栈下面，onResume 不会因为状态变了而重扫，靠这个信号让它回去时重扫
                    CacheChangeSignal.markChanged()

                    MsgUtil.showMsgLong(ctx.getString(R.string.msg_video_cache_state_cleared, removed))
                } catch (e: Exception) {
                    MsgUtil.err(e)
                }
            }
            true
        }

        relay.setOnClickListener {
            // 26.11.23：转发面板对齐 PiliPlus 视频页的五项
            // （复制链接 / 其它app打开 / 分享视频 / 分享至动态 / 分享至消息）。
            // 条目顺序由 [ShareSheet.Panel] 的链式调用顺序决定，别打乱。
            // 26.11.15 的教训仍在：TerminalDialog.menu 只搭弹窗、显示要自己 show()，
            // ShareSheet.Panel.show() 已经代做了，这里不要再套一层。
            val info = videoInfo ?: return@setOnClickListener
            val url = ShareTexts.videoUrl(info.bvid)
            val upName = info.staff?.firstOrNull()?.name
            val panel = ShareSheet.panel(requireContext())
                .copyLink(url)
                .openInOtherApp(url)
                .shareText(R.string.share_video, ShareTexts.videoShareText(info.title, info.bvid, upName), url)
                .toDynamic { relayToDynamic() }
                .toMessage { relayToFriend() }
            // 反馈 #515：关掉「视频自动跳番剧详情」后，「所属番剧」入口挂在转发面板的最后一项。
            // 只在这个视频确实关联了番剧（epid 不是「不是番剧」的哨兵值）时才加，普通视频不显示。
            if (info.epid != BangumiAutoJumpPolicy.EPID_NONE) {
                panel.customItem(getString(R.string.text_belong_bangumi)) { openBelongBangumi(info.epid) }
            }
            panel.show()
        }
        relay.setOnLongClickListener {
            StringUtil.copyText(requireContext(), "https://www.bilibili.com/" + videoInfo!!.bvid)
            MsgUtil.showMsg(UiText.of("视频完整链接已复制"))
            true
        }

        note.setOnClickListener {
            // 笔记页的主体是**公开笔记列表**（免登录可看），未登录也能进；
            // 「我的笔记」那一行由笔记页自己按登录态决定显不显示。
            startActivity(
                Intent(requireContext(), NoteActivity::class.java)
                    .putExtra("aid", videoInfo!!.aid)
            )
        }

        // 可选私有功能的挂点：在动作区插一整行按钮（插在「笔记」之前）。
        // 公共构建里 OptionalFeatures 是空操作，这里连按钮都不会出现；私有构建才插入。
        // 不跟下面的未登录隐藏逻辑走：这个入口不依赖登录态。
        //
        // 26.11.07：做成开关（用户要求藏起来）——只有设置里「分享到其他设备」开关打开时才挂，
        // 否则连反射都不做（公开构建读到的这份配置永远不会被用到）。
        // 26.11.08：默认值翻成开（用户要求改回默认显示），开关仍在，关掉即不显示。
        if (DetailEntryPrefs.isShareRowEnabled()) {
            OptionalFeatures.attachDetailActionRow(
                rootview.findViewById(R.id.video_actions),
                note,
                videoInfo!!.bvid ?: "",
                videoInfo!!.aid,
                videoInfo!!.title ?: ""
            )
        }

        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L) {
            addWatchlater.visibility = View.GONE
            relay.visibility = View.GONE
            // 「视频总结」不再跟着一起隐藏：未登录时按钮照旧显示，点一下给「还没有登录喵~」，
            // 用户才知道这个功能存在、只是要登录（隐藏入口时用户会以为本应用没有这个功能）。
        }

        // 「笔记」只看设置开关，不再跟登录态挂钩：26.11.23 起笔记页的主体是
        // 免登录可看的公开笔记列表，未登录只是没有「我的笔记」那一行。
        if (!DetailEntryPrefs.isNoteEntryEnabled()) note.visibility = View.GONE

        if (videoInfo!!.collection != null) {
            val collectionTitle = rootview.findViewById<TextView>(R.id.collectionText)
            collectionTitle.text = String.format(UiText.of("合集 · %s"), videoInfo!!.collection!!.title)
            collectionCard.setOnClickListener {
                startActivity(Intent(requireContext(), CollectionInfoActivity::class.java)
                    .putExtra("fromVideo", videoInfo!!.aid))
            }
        } else {
            collectionCard.visibility = View.GONE
        }

        rootview.findViewById<View>(R.id.layout_like).setOnLongClickListener {
            if (refreshIfStale()) return@setOnLongClickListener true
            if (SharedPreferencesUtil.getBoolean("like_one_triple", true) &&
                SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0L) {

                if (shakeAnimation == null) {
                    shakeAnimation = AnimationUtils.loadAnimation(requireContext(), R.anim.shake)
                    shakeAnimation!!.repeatCount = Animation.INFINITE
                }

                like.startAnimation(shakeAnimation)
                coin.startAnimation(shakeAnimation)
                fav.startAnimation(shakeAnimation)

                isTripleInProgress = true
                tripleActionRunnable = Runnable {
                    like.clearAnimation()
                    coin.clearAnimation()
                    fav.clearAnimation()

                    // 三连 = 一键点赞 + 投币（都不幂等）。延迟任务在一次长按内只会触发一次，
                    // 但用户能在上一次请求返回前再次长按，所以这里仍要做进行中互斥；
                    // 注意不能复用 isTripleInProgress——它在长按按下时就已置 true，会把请求本身挡掉。
                    if (!isTripleRequesting) {
                        isTripleRequesting = true
                        CenterThreadPool.run {
                            try {
                                val info = videoInfo ?: return@run
                                val code = LikeCoinFavApi.triple(aid, info.stats, detailGeneration)
                                if (!currentDetails()) return@run
                                if (code == 0) {
                                    statsFresh = true
                                    TerminalContext.getInstance().refreshCachedVideo(info, detailGeneration)
                                    runOnUiThread {
                                        if (!isAdded || !currentDetails()) return@runOnUiThread
                                        renderRelationIcons(info)
                                        likeLabel.text = StringUtil.toWan(info.stats.like.toLong())
                                        coinLabel.text = StringUtil.toWan(info.stats.coin.toLong())
                                        favLabel.text = StringUtil.toWan(info.stats.favorite.toLong())
                                        MsgUtil.showMsg(UiText.of("三连成功"))
                                    }
                                } else if (isAdded) {
                                    MsgUtil.showMsg(CoinActionError.tripleMessage(code) ?: ApiErrorText.opFailed(code))
                                }
                            } catch (e: Exception) {
                                MsgUtil.err(UiText.of("三连失败"), e)
                            } finally {
                                isTripleRequesting = false
                            }
                        }
                    }
                }
                like.postDelayed(tripleActionRunnable, 2000)

                return@setOnLongClickListener true
            }
            return@setOnLongClickListener false
        }

        rootview.findViewById<View>(R.id.layout_like).setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP ||
                event.action == MotionEvent.ACTION_CANCEL) {
                cancelTripleAction()
            }
            false
        }

        // 本页内容装配完成即可收起中央加载遮罩——**不等**后台的取流预取（PlayerApi.getVideo）。
        // 弱网下取流可能耗时很久甚至超时重试，而 ViewPager 会把评论页一起创建好，
        // 遮罩是 ViewPager 的兄弟节点、盖在最上层，会把已经加载完的评论挡住并吃掉触摸。
        // 预取只负责填 playerData，没拿到时 playClick / startDownloadFlow 已有
        // "视频信息还在加载中"的兜底，不会崩也不会把上一个视频的数据交出去。
        onFinishLoad()
    }

    /**
     * 「背景音乐」入口：只有挂了 BGM 的稿件才显示这一行。
     *
     * 数据是 x/player/wbi/v2 响应里的 `bgm_info`（字段口径见公开接口快照
     * bilibili-API/docs/video/player.md）。这条查询与取流预取分开跑：预取慢的时候入口先出来，
     * 预取失败（付费/地区限制）也不影响它。
     *
     * 点击优先交给私有侧的音乐详情页；私有注入不在场时只给一句提示，不把用户甩去外部浏览器。
     */
    private fun loadMusicEntry(rootview: View) {
        val row = rootview.findViewById<View>(R.id.music_entry)
        val label = rootview.findViewById<TextView>(R.id.music_entry_text)
        val info = videoInfo ?: return
        // 多P 取第 1P 的 cid：bgm_info 是"这个稿件"的属性，官方页面同样按首P 请求
        val cid = info.cids?.firstOrNull() ?: 0L
        if (cid <= 0L) return
        val aid = info.aid
        CenterThreadPool.run {
            val bgm = try {
                PlayerApi.getBgmInfo(aid, cid)
            } catch (e: Exception) {
                Logu.e("VideoInfo", "取背景音乐信息失败：" + e.message)
                null
            }
            if (bgm == null || !bgm.isPresent) return@run
            runOnUiThread {
                if (!isAdded) return@runOnUiThread
                val name = MusicEntryText.songName(bgm.musicTitle)
                label.text = getString(R.string.uitext_videoinfofragment_036, name)
                label.contentDescription = getString(R.string.a11y_music_entry, name)
                row.setOnClickListener { openMusicDetail(bgm) }
                // 长按复制歌名：行上显示的是「发现《…》」，这里只把裸歌名送进剪贴板，
                // 方便直接粘到音乐 App 里搜。与同页 BV 号的长按复制一致——直接复制 + 一句提示，
                // 不走「长按复制」开关那个选段页面（那是给长文本用的）。
                row.setOnLongClickListener {
                    val ctx = context
                    if (ctx == null || name.isEmpty()) return@setOnLongClickListener true
                    StringUtil.copyText(ctx, name)
                    MsgUtil.showMsg(getString(R.string.msg_music_name_copied))
                    true
                }
                row.visibility = View.VISIBLE
            }
        }
    }

    private fun openMusicDetail(bgm: BgmInfo) {
        val ctx = context ?: return
        if (OptionalFeatures.openMusicDetail(ctx, bgm.musicId, bgm.musicTitle, bgm.jumpUrl)) return
        MsgUtil.showMsg(getString(R.string.uitext_videoinfofragment_037))
    }

    private fun cancelTripleAction() {
        if (isTripleInProgress) {
            isTripleInProgress = false
            if (tripleActionRunnable != null) {
                like.removeCallbacks(tripleActionRunnable!!)
            }
            like.clearAnimation()
            coin.clearAnimation()
            fav.clearAnimation()
        }
    }

    /**
     * #765：点击后立即显示加载状态，结果回来再展开并定位到总结。
     * 重复点击不再发请求；已有结果继续走本地缓存，卡片头负责收起。
     */
    private fun bindVideoSummary(root: View) {
        val info = videoInfo ?: return
        val cid = info.cids?.firstOrNull() ?: 0L
        val old = summaryBinding
        if (old != null && old.ui.scroll === root && old.aid == info.aid && old.cid == cid) return
        clearVideoSummary()
        val ui = VideoSummaryCardUi(root as RotaryNestedScrollView)
        val binding = SummaryBinding(ui, info.aid, cid)
        summaryBinding = binding
        ui.button.setOnClickListener {
            if (!isCurrentSummary(binding)) return@setOnClickListener
            val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
            if (mid == 0L) {
                MsgUtil.showMsg(getString(R.string.uitext_privatemsgactivity_006))
                return@setOnClickListener
            }
            if (binding.result != null && binding.resultOwner == mid) {
                showVideoSummary(binding, ui.interaction.newReveal(ui.scroll.scrollY))
                return@setOnClickListener
            }
            val request = ui.interaction.beginRequest(ui.scroll.scrollY) ?: return@setOnClickListener
            // 切号后不把上一账号的旧结果当作本次缓存。
            if (binding.result != null) {
                binding.result = null
                ui.hideSummary()
            }
            ui.setLoading(true)
            val upMid = info.staff?.firstOrNull()?.mid ?: 0L
            CenterThreadPool.run {
                val outcome: Result<VideoInfoApi.ConclusionResult> = try {
                    Result.success(VideoInfoApi.getVideoConclusion(binding.aid, info.bvid, binding.cid, upMid))
                } catch (e: Exception) {
                    Result.failure(e)
                }
                CenterThreadPool.runOnUiThread {
                    // 同一个视图/稿件/当前请求才可以消费结果，包括失败恢复按钮。
                    if (!isCurrentSummary(binding)) return@runOnUiThread
                    val reveal = ui.interaction.finishRequest(request) ?: return@runOnUiThread
                    ui.setLoading(false)
                    if (mid != SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)) return@runOnUiThread
                    outcome.onSuccess { result ->
                        when (result.kind) {
                            VideoInfoApi.ConclusionKind.OK -> {
                                binding.result = result
                                binding.resultOwner = mid
                                renderConclusion(binding, result)
                                showVideoSummary(binding, reveal)
                            }
                            VideoInfoApi.ConclusionKind.NO_SUMMARY ->
                                if (isSummaryForeground(binding)) MsgUtil.showMsg(getString(R.string.msg_video_conclusion_empty))
                            VideoInfoApi.ConclusionKind.REJECTED ->
                                if (isSummaryForeground(binding)) MsgUtil.showMsg(conclusionRejectedText(result))
                            VideoInfoApi.ConclusionKind.FAILED ->
                                if (isSummaryForeground(binding)) MsgUtil.showMsg(getString(R.string.msg_video_conclusion_failed))
                        }
                    }.onFailure { error ->
                        if (isSummaryForeground(binding)) MsgUtil.err(error)
                    }
                }
            }
        }
    }

    private fun isCurrentSummary(binding: SummaryBinding): Boolean =
        summaryBinding === binding && isAdded && view === binding.ui.scroll &&
            videoInfo?.aid == binding.aid && (videoInfo?.cids?.firstOrNull() ?: 0L) == binding.cid

    @Suppress("DEPRECATION")
    private fun isSummaryForeground(binding: SummaryBinding): Boolean {
        if (!isCurrentSummary(binding) || !binding.ui.scroll.isShown ||
            !binding.ui.scroll.hasWindowFocus()
        ) return false
        // 短视频详情还可能嵌在另一层 ViewPager 壳中；子页的 visibleHint 不代表外层也正在显示。
        var page: Fragment? = this
        while (page != null) {
            if (!page.isResumed || !page.userVisibleHint || page.isHidden) return false
            page = page.parentFragment
        }
        return true
    }

    private fun showVideoSummary(binding: SummaryBinding, reveal: VideoSummaryInteraction.Reveal) {
        binding.ui.showSummary()
        if (isSummaryForeground(binding)) {
            // 展开后的坐标要等布局完成；再次判活、判前台、判用户有没有继续操作。
            binding.ui.revealAfterLayout(reveal) { isSummaryForeground(binding) }
        }
    }

    private fun clearVideoSummary() {
        summaryBinding?.ui?.dispose()
        summaryBinding = null
    }

    override fun onPause() {
        summaryBinding?.ui?.interaction?.onUserInteraction()
        super.onPause()
    }

    @Suppress("DEPRECATION")
    override fun setUserVisibleHint(isVisibleToUser: Boolean) {
        if (!isVisibleToUser) summaryBinding?.ui?.interaction?.onUserInteraction()
        super.setUserVisibleHint(isVisibleToUser)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (hidden) summaryBinding?.ui?.interaction?.onUserInteraction()
        super.onHiddenChanged(hidden)
    }

    override fun onDestroyView() {
        clearVideoSummary()
        super.onDestroyView()
    }

    /**
     * 把接口结果画进卡片：上面是摘要正文，下面是章节列表（章节标题 + 该章的要点）。
     *
     * 章节为空时只留正文，不留一块空白——短视频经常只有摘要没有提纲（接口 result_type=1）。
     * 章节标题和每条要点都带时间戳、都可点，点了从那一秒起播。
     */
    private fun renderConclusion(binding: SummaryBinding, result: VideoInfoApi.ConclusionResult) {
        val ctx = context ?: return
        binding.ui.summaryText.text = result.text
        val container = binding.ui.sections
        container.removeAllViews()
        val inflater = LayoutInflater.from(ctx)
        for (section in result.sections) {
            val sectionView = inflater.inflate(R.layout.item_video_summary_section, container, false)
            val sectionTitle = sectionView.findViewById<TextView>(R.id.sectionTitle)
            sectionTitle.text = conclusionEntryText(section.timestamp, section.title)
            sectionTitle.setOnClickListener { playConclusionFrom(section.timestamp) }
            val points = sectionView.findViewById<LinearLayout>(R.id.sectionPoints)
            for (point in section.points) {
                val pointView = inflater.inflate(R.layout.item_video_summary_point, points, false) as TextView
                pointView.text = conclusionEntryText(point.timestamp, point.content)
                pointView.setOnClickListener { playConclusionFrom(point.timestamp) }
                points.addView(pointView)
            }
            container.addView(sectionView)
        }
    }

    /** 「时间 + 内容」一行；时间格式与播放器进度条一致（mm:ss / h:mm:ss）。 */
    private fun conclusionEntryText(seconds: Int, text: String): String {
        val time = TimeUtil.formatPlayPosition(seconds * 1000L)
        return if (text.isEmpty()) time else getString(R.string.msg_video_conclusion_entry, time, text)
    }

    /**
     * 从 AI 总结里的某个时间点起播。
     *
     * 位置走 PlayerData.seekToMs 而不是直接写 progress：PlayerApi.getVideo 取流后会拿服务端的
     * last_play_time 覆盖 progress（见 JumpToPlayerActivity.requestVideo 里那段注释），直接写会被盖掉。
     * 只取第 1P：请求接口用的就是 cids[0]，提纲里的秒数就是这一P 内的位置。
     */
    private fun playConclusionFrom(seconds: Int) {
        val info = videoInfo ?: return
        if (info.cids.isNullOrEmpty()) return
        val data = info.toPlayerData(0)
        if (seconds > 0) data.seekToMs = seconds * 1000
        data.timeStamp = 0
        PlayerApi.startGettingUrl(data)
    }

    /**
     * 「AI 摘要被接口拒绝」的文案（反馈 #127）。
     *
     * 风控（-352/-412）沿用本页点赞/投币那两句同款提示，用户认得；其余情况把服务端原始码带上，
     * 否则用户报障时说不清是哪一种拒绝。服务端偶尔会给一句中文原因（message），有就一起显示。
     */
    private fun conclusionRejectedText(result: VideoInfoApi.ConclusionResult): String = when {
        result.code == -352 || result.code == -412 -> UiText.of("当前请求触发B站风控")
        result.code == -101 -> ApiErrorText.loginRequired()
        result.message.isNotEmpty() -> UiText.fmt(
            UiText.of("获取视频摘要被拒绝：%1\$s（错误码 %2\$s）"),
            result.message,
            result.code
        )

        else -> UiText.fmt(UiText.of("获取视频摘要被拒绝（错误码 %1\$s）"), result.code)
    }

    /**
     * 标题前那个胶囊：**只放一个**。
     *
     * 「广告」优先于「充电专属 / 互动视频 / 全景视频 / 联合投稿」——它回答的是"进去会不会
     * 被喂广告"，比那四个都更影响"点不点播放"这个决定；手表屏一行也塞不下两个胶囊。
     * 文字由 [loadOptionalBadge] 异步填进来，没查到就是 null，走原来的那四个。
     */
    private fun getTitleSpan(): SpannableString {
        var string: String? = badgeText

        if (string == null && videoInfo!!.upowerExclusive) string = UiText.of("充电专属")
        else if (string == null && videoInfo!!.isSteinGate) string = UiText.of("互动视频")
        else if (string == null && videoInfo!!.is360) string = UiText.of("全景视频")
        else if (string == null && videoInfo!!.isCooperation) string = UiText.of("联合投稿")

        if (string == null) return SpannableString(videoInfo!!.title)

        val titleStr = SpannableString(" " + string + " " + videoInfo!!.title)
        val badgeBG = RadiusBackgroundSpan(0, resources.getDimension(R.dimen.card_round).toInt(), Color.WHITE, ColorScheme.PRIMARY)
        titleStr.setSpan(badgeBG, 0, string.length + 2, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        return titleStr
    }

    /**
     * 问一次可选功能：这条视频有没有要在标题前显示的标注。
     *
     * 公开构建里门面恒返回 null，于是什么都不做、标题保持原样。
     * 失败、没有标注、上游返回空——一律静默：详情页的首要任务是让人读到简介，
     * 不该为一个装饰性标记弹错。
     */
    private fun loadOptionalBadge() {
        val info = videoInfo ?: return
        val bvidOfVideo = info.bvid ?: ""
        if (bvidOfVideo.isEmpty()) return
        CenterThreadPool.run {
            val text = OptionalFeatures.videoBadge(bvidOfVideo, 0.0) ?: return@run
            CenterThreadPool.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                badgeText = text
                titleView?.text = getTitleSpan()
            }
        }
    }

    private fun getDescSpan(tags: String): SpannableStringBuilder {
        val tagStr = SpannableStringBuilder(UiText.of("标签："))
        for (str in tags.split("/").dropLastWhile { it.isEmpty() }.toTypedArray()) {
            val oldLen = tagStr.length
            tagStr.append(str).append("/")
            tagStr.setSpan(object : ClickableSpan() {
                override fun onClick(arg0: View) {
                    val intent = Intent(requireContext(), SearchActivity::class.java)
                    intent.putExtra("keyword", str)
                    requireContext().startActivity(intent)
                }

                override fun updateDrawState(ds: TextPaint) {
                    super.updateDrawState(ds)
                    ds.isUnderlineText = false
                    ds.color = ColorScheme.INFO
                }
            }, oldLen, tagStr.length - 1, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
        return tagStr
    }

    private fun playClick(muted: Boolean = false) {
        // Debug 包不弹「第一次点播放」的说明（见 BiliTerminal.isAutoPopupSuppressed）：
        // 既不弹窗也不吞掉这次点击，直接往下走正常起播。
        if (!BiliTerminal.isAutoPopupSuppressed() && SharedPreferencesUtil.getBoolean("first_play", true)) {
            SharedPreferencesUtil.putBoolean("first_play", false)

            if (SharedPreferencesUtil.getBoolean("cover_play_enable", true))
                TerminalDialog.alert(requireContext(), UiText.of("播放视频"), getString(R.string.tutorial_cover_play_enabled)).show()
            else
                TerminalDialog.alert(requireContext(), UiText.of("播放视频"), getString(R.string.tutorial_cover_play_disabled)).show()

            return
        }

        // 预取尚未结束时为空。再次核对稿件，避免交出上一条视频的地址。
        val data = playerData
        if (data == null || data.aid != videoInfo!!.aid) {
            // 预取失败过的情形要说出具体原因，而不是笼统的「还在加载中」（反馈 #80）
            MsgUtil.showMsg(UiText.of(playUrlError ?: "视频信息还在加载中"))
            return
        }

        // 「静音播放」只静音这一次：先写进 PlayerData 再起播。三条起播分支里有两支会新建对象
        // （下面的续播分支、以及分P 选择页），每个起播对象都要单独置位，不能只写全局标记。
        SilentPlayEntry.requestMute(data, muted)

        // 26.11.13：删掉原先这一行无条件的 `Glide.get(getAppContext()).clearMemory()`（起播前腾内存）。
        // 清空内存缓存会让 Glide 把「仍被请求占用」的资源也排队回收，线上 02 版（26110902）
        // 「Cannot recycle a resource while it is still acquired」占了崩溃的大头；
        // 26.11.09 之后的 460736b0 已按同样理由删掉另外三处，这是同类里最后两处之一。
        // Glide 内存缓存本身容量有限（按设备档位算，几 MB 量级），腾出来的那点内存不抵这条触发路径的风险。
        // #83：多P 视频「续到上次那个P」——服务端 last_play_cid 指向本稿件的某个分P、
        // 且 last_play_time > 0 时，直接把那一P 交给播放器起播：进度由 PlayerApi 按
        // last_play_cid 采纳（见 adoptLastPlayTime），不再让用户每次都重选一遍。
        // 没有观看记录、或上次看的就是 P1 时仍走原来的分P 选择页——别把"能选P"的入口吃掉。
        // 判据（含"cid 必须属于本稿件"）收敛在 MultiPageResumePolicy。
        val resumeIndex = MultiPageResumePolicy.resumePageIndex(
            videoInfo!!.cids, data.cidHistory, data.lastPlayTimeMs
        )

        // 记下「这个合集上次看的是哪一集」，供合集详情页进入时自动定位（反馈 #105 / #108）。
        // 位置选在这里：首播教程、数据未就绪等早退分支都已经 return 过了，没真起播就不该留记录；
        // 三条起播分支（直起、续到上次那P、进分P 选择页）也都在下面，一次覆盖。
        // seasonId 取 ugc_season.id（= Collection.id），不要拿 PlayerData.seasonId——那是番剧的季。
        videoInfo!!.collection?.let { collection ->
            // 拿不到 ugc_season.id 时 save 会写「最近一次」降级槽，不在这里拦掉
            CollectionResumeStore.save(collection.id.toLong(), videoInfo!!.aid)
            // 把 videoInfo 一起交给播放器：多P 时选集卡片靠它显示「进入合集」那一行，
            // 跳转页也靠它写合集续看记录（只有一P 的一集同样属于合集）。
            data.enterableInfo = videoInfo
        }

        // 本次进页后确实起播了：回到详情页时要重新拉一次续播依据（见 refreshResumeBasisIfNeeded）
        playedInThisVisit = true

        when {
            videoInfo!!.pagenames.size == 1 -> PlayerApi.startGettingUrl(data)
            resumeIndex > 0 -> {
                val resumeData = videoInfo!!.toPlayerData(resumeIndex)
                // 带上"有没有上次记录"的原值：播放器之外还要用它（当前没有消费方，但别丢信息）
                resumeData.lastPlayTimeMs = data.lastPlayTimeMs
                // 与 direct 分支同理：属于合集的这一集要让播放器能「进入合集」
                if (videoInfo!!.collection != null) resumeData.enterableInfo = videoInfo
                // timeStamp 归零：让 JumpToPlayerActivity 真正重拉一次 playurl，
                // 续播位置由服务端按这个分P 现算（缓存十分钟的旧进度不能用）
                resumeData.timeStamp = 0
                // 续播分支是新建的 PlayerData，静音标记要跟着这一支再置一次
                SilentPlayEntry.requestMute(resumeData, muted)
                PlayerApi.startGettingUrl(resumeData)
                MsgUtil.showMsg(getString(R.string.msg_player_resume_page, resumeIndex + 1))
            }
            else -> startActivity(Intent(requireContext(), MultiPageActivity::class.java).putExtra("data", data))
        }

        data.timeStamp = 0
    }

    private fun downloadClick() {
        // 判据是「目标目录真的能不能写」，不是「有没有 MANAGE_EXTERNAL_STORAGE」：
        // 默认下载目录按 API 分档、都免权限；写不进去时 resolve 会降级到应用专属目录，
        // 只有连降级目录都写不了（存储满/只读）才返回 null 挡下这次下载。
        // 手表 ROM 往往没有「所有文件访问」设置页（issue #42），按授权判会把下载永久挡死。
        if (FileUtil.resolveVideoDownloadDir(requireActivity()) == null) return

        // 通知权限只决定「进度通知看不看得见」，前台服务在未授权时照常运行，
        // 所以它绝不能当下载的前置条件——旧行为是拒绝一次就永远下不了（手表上也找不到恢复入口）。
        // 这里仍请求一次权限，但请求与下载**并行**：不等回调结果，立刻进入下载流程。
        DownloadNotificationGate.requestOnce(requireActivity(), notificationPermissionLauncher)
        startDownloadFlow()
    }

    private fun startDownloadFlow() {
        val video = videoInfo ?: return
        val singlePage = video.pagenames.size == 1
        val singleCid = video.cids.firstOrNull() ?: 0L

        // 反馈 #164：单 P 这里以前判「目录存不存在」。目录里只剩封面/一次失败的残留时也会说
        // 「已下载完成」，缓存页里却看不到这个视频——和 MultiPageActivity 的分 P 判定一起改成
        // 与缓存列表同一套判据（有成品才算已下载，正在下载才算排队，其余放行重下）。
        val downNames = if (singlePage) DownloadPathResolver.resolve(video.title, null, video.aid, singleCid)
            .list()?.toList() else null
        // 26.12.10（K1）：被详情页长按清过状态的页当「没下过」——磁盘上的成品一个没删，
        // 但用户已经明确要重下，这里必须放行，否则长按清状态就没有意义了
        val stateCleared = singlePage && VideoCacheClearStore.isCleared(singleCid)
        if (singlePage && !stateCleared &&
            (CacheMediaPolicy.isDownloading(downNames) || CacheMediaPolicy.isCachedFolder(downNames))
        ) {
            MsgUtil.showMsg(
                if (CacheMediaPolicy.isDownloading(downNames)) getString(R.string.msg_video_download_queued)
                else UiText.of("已下载完成")
            )
        } else {
            // 记号一次性：单 P 放行重下时就把记号撤掉（多 P 由缓存页入队后撤）。
            // 这里撤而不是等真正入队，是因为单 P 的入队在清晰度页里做、详情页够不着；
            // 代价是用户在清晰度页取消后，下一次点下载又会被「已下载完成」挡住（再长按一次即可）。
            if (stateCleared) VideoCacheClearStore.restore(listOf(singleCid))
            if (videoInfo!!.pagenames.size > 1) {
                // 26.12.05：多 P 的缓存入口改成番剧缓存页那套形态（清晰度只问一次、分 P 逐行勾、
                // 一次批量入队），不再进 MultiPageActivity 的「下载模式」挨个点。
                // 判据从 playerData 换成这份 VideoInfo：新页面要的是 title / pagenames / cids，
                // 详情接口回来就有；播放那条路径照旧走 playerData，一点即播。
                val info = videoInfo
                if (info == null || info.cids.isEmpty()) {
                    MsgUtil.showMsg(UiText.of("视频信息还在加载中"))
                    return
                }
                // VideoInfo 同时实现了 Parcelable 与 Serializable，putExtra 会因重载歧义报错，
                // 明确按 Parcelable 传（新页面按 getParcelableExtra 收）
                startActivity(
                    Intent(requireContext(), MultiPageCacheActivity::class.java)
                        .putExtra(MultiPageCacheActivity.EXTRA_VIDEO, info as android.os.Parcelable)
                )
            } else {
                startActivity(Intent(requireContext(), QualityChooserActivity::class.java)
                    .putExtra("page", 0)
                    .putExtra("aid", videoInfo!!.aid)
                    .putExtra("bvid", videoInfo!!.bvid)
                )
            }
        }
    }

    private fun showCover() {
        try {
            val intent = Intent()
            intent.setClass(requireContext(), ImageViewerActivity::class.java)
            val imageList = ArrayList<String>()
            imageList.add(videoInfo!!.cover)
            intent.putExtra("imageList", imageList)
            requireContext().startActivity(intent)
        } catch (ignored: Exception) {
        }
    }

    fun onFinishLoad() {
        try {
            val activity = activity
            if (activity is VideoInfoActivity) {
                activity.crossFade(view)
            } else {
                // 直接嵌在别的宿主里（例如短视频页右侧的详情页）时没有 VideoInfoActivity 的
                // crossFade 可调：initView 里为配合转场把根布局设成了 GONE，这里必须自己显示，
                // 否则整页只有背景色（26.10.21 真机踩过）。
                view?.apply {
                    alpha = 1f
                    visibility = View.VISIBLE
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onDestroy() {
        Logu.d("onDestroy")
        cancelTripleAction()
        super.onDestroy()
    }
}
