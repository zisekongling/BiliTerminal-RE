package com.RobinNotBad.BiliClient.activity.live

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.message.ChooseFriendActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerChooseActivity
import com.RobinNotBad.BiliClient.adapter.user.UpListAdapter
import com.RobinNotBad.BiliClient.adapter.video.MediaEpisodeAdapter
import com.RobinNotBad.BiliClient.api.LiveApi
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.Bangumi
import com.RobinNotBad.BiliClient.model.LivePlayInfo
import com.RobinNotBad.BiliClient.model.LiveRoom
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.player.SilentPlayEntry
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.ui.widget.TopbarIsland
import com.RobinNotBad.BiliClient.util.AnimationUtils
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.ShareSheet
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.live.LiveStreamSelector
import com.RobinNotBad.BiliClient.util.view.ShareTexts
import com.RobinNotBad.BiliClient.util.view.TopbarActions
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.button.MaterialButton
import java.util.concurrent.TimeUnit

class LiveInfoActivity : BaseActivity() {
    private var room_id: Long = 0
    private var room: LiveRoom? = null
    private var desc_expand: Boolean = false
    private var tags_expand: Boolean = false

    private lateinit var host_list: RecyclerView
    private var selectedQn = 80 // 与 TerminalContext 首次请求一致
    private var qualityRequest = 0L
    private var selectedHost: Int = 0
    private var hostAdapter: MediaEpisodeAdapter? = null
    private var playInfo: LivePlayInfo? = null

    /**
     * 「分享至消息」选好友页的回传（26.11.24）。
     *
     * 与视频页那条路一致：只认 RESULT_OK + data，用户直接返回就当没选、不弹任何提示；
     * uid 拿不到也不发。区别只在于这里是 Activity（[ShareSheet.requestFriend] 只收 Fragment）。
     */
    private val chooseFriendLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val uid = data.getLongExtra(ChooseFriendActivity.EXTRA_UID, 0L)
            if (uid <= 0L) return@registerForActivityResult
            val url = ShareTexts.liveUrl(room_id)
            if (url.isEmpty()) {
                MsgUtil.showMsg(UiText.of(getString(R.string.msg_share_url_missing)))
                return@registerForActivityResult
            }
            // 昵称只用于「已发送给 xxx」的提示，拿不到留空不影响发送
            ShareSheet.sendLinkToFriend(
                this,
                uid,
                data.getStringExtra(ChooseFriendActivity.EXTRA_NAME).orEmpty(),
                shareTitle(),
                url
            )
        }

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        room_id = intent.getLongExtra("room_id", 0)
        if (room_id == 0L) {
            finish()
            return
        }

        asyncInflate(R.layout.activity_live_info) { layoutView, id ->
            val loading = findViewById<ImageView>(R.id.loading)
            val scrollView = findViewById<View>(R.id.scrollView)
            val cover = findViewById<ImageView>(R.id.img_cover)
            val title = findViewById<TextView>(R.id.text_title)
            val up_recyclerView = findViewById<RecyclerView>(R.id.up_recyclerView)
            val viewsCount = findViewById<TextView>(R.id.viewCount)
            val play = findViewById<MaterialButton>(R.id.play)
        val mutePlay = findViewById<MaterialButton>(R.id.mute_play)
            val durationText = findViewById<TextView>(R.id.durationText)
            val idText = findViewById<TextView>(R.id.idText)
            val tags = findViewById<TextView>(R.id.tags)
            val description = findViewById<TextView>(R.id.description)
            val areaText = findViewById<TextView>(R.id.areaText)
            val attentionText = findViewById<TextView>(R.id.attentionText)
            val liveStatusText = findViewById<TextView>(R.id.liveStatusText)
            host_list = findViewById(R.id.host_list)
            val quality_list = findViewById<RecyclerView>(R.id.quality_list)
            // 可选功能的入口槽：私有实现往这里挂自己的入口；没有私有实现时是空槽（高度 0），
            // 页面与本功能引入前完全一致
            val optionalEntry = findViewById<ViewGroup>(R.id.optional_entry)

            // 顶栏分享按钮先挂上：房间详情还没回来时点它也能用（此时只分享链接），
            // 不必等网络结果
            val share = findViewById<View>(R.id.btn_share)
            share.setOnClickListener { showSharePanel() }
            // 与收藏夹页一致：消费掉长按，避免长按分享误触顶栏「长按回菜单」。
            share.setOnLongClickListener { true }
            // 与专栏/收藏夹共用分享锚点：圆屏下先把分享放到时钟下一行右侧，
            // 再为标题留位，否则 XML 的时钟左侧锚点会把返回箭头与标题挤成白点（反馈 #924）。
            TopbarActions.layoutTopbar(this)
            setRound()
            // BaseActivity.asyncInflate 会先调 TopbarIsland.attach 再执行本回调；
            // 上面再次 setRound() 会把灵动岛胶囊的 topMargin 与 alpha 覆写回默认值，这里幂等补调恢复。
            TopbarIsland.attach(this)

            AnimationUtils.crossFade(loading, scrollView)
            TerminalContext.getInstance().getLiveInfoByRoomId(room_id).observe(this) { liveInfoResult ->
                liveInfoResult.onSuccess { liveInfo ->
                    room = liveInfo.liveRoom
                    // 房间数据到手后才谈得上挂可选入口（私有实现要用到 roomid / ruid）
                    OptionalFeatures.attachLiveInfoEntry(
                        this,
                        optionalEntry,
                        liveInfo.liveRoom.roomid,
                        liveInfo.liveRoom.uid,
                        liveInfo.liveRoom.area_parent_id,
                        liveInfo.liveRoom.area_id
                    )
                    val userInfo = liveInfo.userInfo
                    qualityRequest++
                    selectedQn = 80
                    playInfo = liveInfo.livePlayInfo

                    // 走 GlideUtil 门面：结果回来时 Activity 可能已销毁，此时回落 Application 级 manager，
                    // 不会在已销毁的 Activity 上起加载而抛 "destroyed activity"
                    GlideUtil.with(cover).asDrawable().load(GlideUtil.url_hq(room!!.user_cover)).apply(GlideUtil.withPlaceholder(cover.context, R.mipmap.placeholder))
                        .apply(GlideUtil.thumbOptions(cover))
                        .transition(GlideUtil.getTransitionOptions())
                        .apply(RequestOptions.bitmapTransform(RoundedCorners(ToolsUtil.dp2px(4f))).sizeMultiplier(0.85f).skipMemoryCache(true).dontAnimate())
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .into(cover)

                    cover.setOnClickListener { startActivity(Intent(it.context, ImageViewerActivity::class.java).putExtra("imageList", ArrayList(listOf(room!!.user_cover)))) }

                    title.text = StringUtil.removeHtml(room!!.title)

                    val upList = ArrayList<UserInfo>()
                    if (userInfo != null) {
                        val displayUserInfo = UserInfo(userInfo.mid, userInfo.name, userInfo.avatar, UiText.of("主播"), 0, 0, 6, false, "", 0, "", 0)
                        upList.add(displayUserInfo)
                    }
                    val upListAdapter = UpListAdapter(this, upList)
                    up_recyclerView.setHasFixedSize(true)
                    up_recyclerView.layoutManager = CustomLinearManager(this)
                    up_recyclerView.adapter = upListAdapter

                    viewsCount.text = StringUtil.toWan(room!!.online.toLong()) + UiText.of("人观看")
                    durationText.text = UiText.fmt(UiText.of("直播开始于%1\$s"), room!!.liveTime)

                    idText.text = "房间号: $room_id" + (if (room!!.short_id > 0) UiText.of(" (短号: ") + room!!.short_id + ")" else "")
                    tags.text = UiText.fmt(UiText.of("标签：%1\$s"), room!!.tags)

                    tags.setOnClickListener {
                        if (tags_expand) tags.maxLines = 1
                        else tags.maxLines = 233
                        tags_expand = !tags_expand
                    }

                    areaText.text = "分区: " + (if (room!!.area_parent_name != null) room!!.area_parent_name + " > " else "") + (room!!.area_name ?: "")
                    attentionText.text = UiText.of("关注数: ") + StringUtil.toWan(room!!.attention.toLong())

                    val statusStr: String
                    when (room!!.live_status) {
                        0 -> statusStr = "未开播"
                        1 -> statusStr = "直播中"
                        2 -> statusStr = "轮播中"
                        else -> statusStr = "未知"
                    }
                    liveStatusText.text = "直播状态: $statusStr"

                    StringUtil.setCopy(idText, tags, title)

                    description.text = StringUtil.removeHtml(StringUtil.htmlToString(room!!.description))
                    description.setOnClickListener {
                        if (desc_expand) description.maxLines = 3
                        else description.maxLines = 512
                        desc_expand = !desc_expand
                    }
                    // 「播放 | 静音播放」两颗按钮统一由 SilentPlayEntry 接线（外部播放器时静音按钮收起）
                    SilentPlayEntry.bind(play, mutePlay) { muted ->
                        val snapshot = playInfo
                        val route = selectedHost
                        val qn = selectedQn
                        CenterThreadPool.run {
                            try {
                                // 取流候选由纯函数摊平（util/live/LiveStreamSelector，带 JVM 单测）：
                                // 首选仍是"用户选中的那条 FLV 线路"，同时把完整候选表交给播放器
                                // （保证自动重试预算内能尝试等价 HLS），弱网或线路故障时播放器可以直接换。
                                val routes = LiveStreamSelector.routeCandidates(snapshot)
                                val primary = routes.getOrNull(route)
                                    ?: LiveStreamSelector.first(snapshot)
                                if (primary == null) {
                                    runOnUiThread { MsgUtil.showMsg(UiText.of("直播已结束")) }
                                    return@run
                                }
                                val play_url = primary.url

                                val playerData = PlayerData(PlayerData.TYPE_LIVE)
                                playerData.videoUrl = play_url
                                playerData.qn = qn
                                playerData.title = UiText.of("直播·") + room!!.title
                                playerData.aid = room_id
                                playerData.mid = SharedPreferencesUtil.getLong("mid", 0)
                                // 「静音播放」只静音这一次：直播的 PlayerData 也是新建的，得单独置位
                                playerData.muteOnStart = muted
                                playerData.liveUrlCandidates = ArrayList(
                                    LiveStreamSelector.orderedForFailover(snapshot, route)
                                        .map { it.url })

                                runOnUiThread {
                                    try {
                                        val player = PlayerApi.jumpToPlayer(playerData)
                                        if (player.component?.className == com.RobinNotBad.BiliClient.activity.player.PlayerActivity::class.java.name) {
                                            player.putExtra("live_route_profile", primary.profile.toTypedArray())
                                            player.putExtra("live_route_https", primary.url.startsWith("https://", true))
                                        }
                                        startActivity(player)
                                    } catch (e: ActivityNotFoundException) {
                                        MsgUtil.showMsg(UiText.of("没有找到播放器，请检查是否安装"))
                                    } catch (e: Exception) {
                                        MsgUtil.err(e)
                                    }
                                }
                            } catch (e: Exception) {
                                runOnUiThread { MsgUtil.err(e) }
                            }
                        }
                    }
                    play.setOnLongClickListener {
                        if (SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null") != "terminalPlayer")
                            MsgUtil.showMsgLong(UiText.of("若无法播放请更换为内置播放器"))
                        val intent = Intent()
                        intent.setClass(this, SettingPlayerChooseActivity::class.java)
                        startActivity(intent)
                        true
                    }
                    if (LiveStreamSelector.first(playInfo) == null) {
                        MsgUtil.showMsg(UiText.of("直播已结束"))
                        play.visibility = View.GONE
                        // 直播都结束了，静音播放也没有意义，一起收起
                        mutePlay.visibility = View.GONE
                    } else {
                        val qualityAdapter = MediaEpisodeAdapter()
                        val qualityList = ArrayList<Bangumi.Episode>()
                        qualityAdapter.setOnItemClickListener { index ->
                            val epoch = ++qualityRequest
                            val qn = qualityList[index].id.toInt()
                            play.isEnabled = false
                            mutePlay.isEnabled = false
                            CenterThreadPool.run {
                                try {
                                    val info = LiveApi.getRoomPlayInfo(room_id, qn)
                                    runOnUiThread {
                                        if (epoch != qualityRequest || isFinishing || isDestroyed) return@runOnUiThread
                                        playInfo = info
                                        selectedQn = qn
                                        refresh_host_list()
                                        play.isEnabled = true
                                        mutePlay.isEnabled = true
                                    }
                                } catch (e: Exception) {
                                    runOnUiThread {
                                        if (epoch != qualityRequest || isFinishing || isDestroyed) return@runOnUiThread
                                        qualityAdapter.selectedItemIndex = qualityList.indexOfFirst { it.id == selectedQn.toLong() }
                                        play.isEnabled = true
                                        mutePlay.isEnabled = true
                                        MsgUtil.err(e)
                                    }
                                }
                            }
                        }
                        for (entry in LiveApi.QualityMap.entries) {
                            val episode = Bangumi.Episode()
                            episode.id = entry.value.toLong()
                            episode.title = entry.key
                            qualityList.add(episode)
                        }
                        qualityAdapter.setData(qualityList)
                        quality_list.layoutManager = CustomLinearManager(this, LinearLayoutManager.HORIZONTAL, false)
                        quality_list.adapter = qualityAdapter
                        qualityAdapter.selectedItemIndex = 0

                        hostAdapter = MediaEpisodeAdapter()
                        hostAdapter!!.setOnItemClickListener { i -> selectedHost = i }
                        hostAdapter!!.setData(ArrayList())
                        host_list.layoutManager = CustomLinearManager(this, LinearLayoutManager.HORIZONTAL, false)
                        runOnUiThread { host_list.adapter = hostAdapter }
                        refresh_host_list()

                        runOnUiThread {
                            scrollView.isFocusable = true
                            scrollView.isFocusableInTouchMode = true
                            scrollView.requestFocus()
                        }
                    }
                    if (SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null") != "terminalPlayer")
                        MsgUtil.showMsgLong(UiText.of("直播可能只有内置播放器可以正常播放"))

                }.onFailure { e ->
                    runOnUiThread { MsgUtil.showMsg(UiText.of("直播不存在")) }
                    CenterThreadPool.runOnUIThreadAfter(1, TimeUnit.MINUTES) { MsgUtil.err(e) }
                    finish()
                }
            }
        }
    }

    /**
     * 顶栏「分享」面板（26.11.24）——四项：复制链接 / 其它app打开 / 分享直播间 / 分享至消息。
     *
     * 直播页**没有**「分享至动态」：直播间没法转发成动态，也没有对应的发送入口，
     * 按「没有实现依据的条目直接不显示」的老规矩省掉，不做占位项。
     */
    private fun showSharePanel() {
        val url = ShareTexts.liveUrl(room_id)
        if (url.isEmpty()) {
            // room_id 是异常值（<=0）时拼不出链接：只提示，不弹一个点了全失败的半空菜单
            MsgUtil.showMsg(UiText.of(getString(R.string.msg_share_url_missing)))
            return
        }
        ShareSheet.panel(this)
            .copyLink(url)
            .openInOtherApp(url)
            .shareText(R.string.share_live, ShareTexts.messageText(shareTitle(), url), url)
            .toMessage {
                val intent = Intent()
                intent.setClass(this, ChooseFriendActivity::class.java)
                chooseFriendLauncher.launch(intent)
            }
            .show()
    }

    /**
     * 分享文本里的直播标题。
     *
     * 与页面上显示的标题同一口径（[StringUtil.removeHtml] 去掉标题里的 HTML 标签 / 实体），
     * 免得分享出去的是「标题&lt;br&gt;」这种半成品。房间数据还没回来时返回空串，
     * 此时 [ShareTexts.messageText] 只发链接、不拼空行。
     */
    private fun shareTitle(): String {
        val liveRoom = room ?: return ""
        return StringUtil.removeHtml(liveRoom.title).orEmpty()
    }

    private fun refresh_host_list() {
        // 「路线N」= 候选表里的 FLV 线路（无 FLV 时退化为全部候选）；
        // 顺序与播放时用的候选顺序一致，selectedHost 就是这张表的下标。
        val routes = LiveStreamSelector.routeCandidates(playInfo)
        val hostList = ArrayList<Bangumi.Episode>()
        for (i in routes.indices) {
            val episode = Bangumi.Episode()
            episode.id = i.toLong()
            episode.title = UiText.of("路线") + (i + 1)
            hostList.add(episode)
        }
        hostAdapter!!.setData(hostList)
        selectedHost = 0
        hostAdapter!!.selectedItemIndex = 0
    }

}
