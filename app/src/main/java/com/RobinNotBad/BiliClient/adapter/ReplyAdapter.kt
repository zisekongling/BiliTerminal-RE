package com.RobinNotBad.BiliClient.adapter

import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.RobinNotBad.BiliClient.ui.appearance.ThemeTint
import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import androidx.fragment.app.FragmentActivity
import com.RobinNotBad.BiliClient.activity.reply.replyCardColors
import com.RobinNotBad.BiliClient.activity.reply.ReplyCard
import com.RobinNotBad.BiliClient.activity.reply.ReplyCardExport
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.NonNull
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.button.MaterialButton
import com.RobinNotBad.BiliClient.activity.vote.VoteInfoActivity
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.ApiErrorText
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity
import com.RobinNotBad.BiliClient.activity.reply.ReplyInfoActivity
import com.RobinNotBad.BiliClient.activity.reply.WriteReplyActivity
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.api.ReplySectionMode
import com.RobinNotBad.BiliClient.api.VoteApi
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.EmoteAnimBinder
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CommentTimeJump
import com.RobinNotBad.BiliClient.util.CommentTimeStamps
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.ImagePreviewSizing
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.LongPressPrefs
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.ReplyPresence
import com.RobinNotBad.BiliClient.util.ReplyState
import com.RobinNotBad.BiliClient.util.ReplyStateStore
import com.RobinNotBad.BiliClient.util.ReplyTombstoneStore
import com.RobinNotBad.BiliClient.util.ReplyTapPolicy
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.TimeUtil
import com.RobinNotBad.BiliClient.ui.widget.RadiusBackgroundSpan
import com.RobinNotBad.BiliClient.ui.widget.ReplyActionRow
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import java.util.ArrayList
import java.util.HashSet
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * 评论区「UP」身份标签底色：**刻意写死红色、不跟主题**（产品要求：UP 身份在任何主题下都一眼可辨）。
 * 别当作漏改的硬编码去「顺手主题化」。
 */
private const val UP_BADGE_COLOR = 0xFFF44336.toInt()

/** 列表里的空态提示行的 viewType（另一项是 0=写评论行、1=评论行）。 */
private const val VIEW_TYPE_EMPTY_TIP = 2

@SuppressLint("ClickableViewAccessibility")
class ReplyAdapter(
    val context: Context,
    val replyList: ArrayList<Reply>,
    val oid: Long,
    val up_mid: Long,
    val root: Long,
    val type: Int,
    var sort: Int,
    val replyType: Int
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    // 换集后已解绑的旧行即使收到排队中的点击，也不能再打开旧 oid 的编辑器。
    private val writeRoute = ReplyComposerRoute(oid, root)

    internal fun retireWriteTarget() {
        writeRoute.retire()
    }

    var isDetail: Boolean = false
    var isManager: Boolean = false
    var count: Long = -1
    var listener: OnItemClickListener? = null

    /**
     * 评论列表为空时要显示的一句提示；null 表示不显示空态行。
     *
     * <p>空态做成列表里的一行（[R.layout.cell_empty_tip]）而不是盖住整页的浮层：以前走的是
     * RefreshListFragment.showEmptyView()，它把整个 RecyclerView 设成 GONE，于是作为第 0 项的
     * 「写评论」行跟着消失——0 条评论的稿件上既看不到「共 0 条评论」，也点不到写评论（26.12.12 修复）。
     * 缓存页早先踩过同一个坑，同样是改成列表行的，见 cell_empty_tip 的文件头注释。
     */
    var emptyMessage: CharSequence? = null

    /** 当前评论主题状态；楼中楼（isDetail）保持 UNKNOWN，不显示主题提示。 */
    var sectionMode: ReplySectionMode = ReplySectionMode.UNKNOWN
    /** 精选/筛选评论时输入框要显示的提示；null 表示不显示。 */
    var inputHint: CharSequence? = null

    /**
     * 评论里的时间戳点了要往哪走（宿主页面注入：视频详情页注入成"从该秒起播"）。
     * 没注入时正文原样展示，行为与从前一致——评论区也用在动态、消息等拿不到视频时长的场景。
     */
    var onSeekToTime: ((Int) -> Unit)? = null
    /** 视频总时长（秒），用于校验时间戳没越界；<=0 时不做时间戳识别。 */
    var videoDurationSec: Int = 0

    // 「评论操作居中」决定操作行要不要整体居中（见 ReplyActionRow）。构造时读一次，
    // 与其它设置项一致——改完要重新进页面才生效，不在列表滚动中来回改约束。
    private val roundMode = RoundScreenCompat.isReplyRoundEnabled(context)

    private val roundSmallPx = context.resources.getDimension(R.dimen.round_small).toInt()
    private val likeDrawable0 = StringUtil.getDrawable(context, R.drawable.icon_reply_like0)
    // 已赞图标原写死 #fb6789；与同一行「已赞」数字（ColorScheme.LIKE_COLOR）同色
    private val likeDrawable1 = ThemeTint.tinted(context, R.drawable.icon_reply_like1, ColorScheme.LIKE_COLOR)

    // 仅主线程读写，直到回调处理完才允许下一次操作。
    private val likingRpids = HashSet<Long>()

    fun setOnSortSwitchListener(listener: OnItemClickListener) {
        this.listener = listener
    }

    /**
     * 当前登录账号。跨页状态按账号隔离——切号后不能把上一个账号的点赞状态套到新列表上。
     */
    private fun currentAccount(): Long = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)

    private fun requestReaction(reply: Reply, like: Boolean) {
        val account = currentAccount()
        if (account == 0L) {
            MsgUtil.showMsg(ApiErrorText.loginRequired())
            return
        }
        val id = reply.rpid
        if (!likingRpids.add(id)) {
            MsgUtil.showMsg(UiText.of("正在处理中"))
            return
        }
        val target = if (like) !reply.liked else !reply.disliked
        CenterThreadPool.run {
            val code = try {
                when {
                    currentAccount() != account -> null
                    like -> ReplyApi.likeReply(oid, id, replyType, target)
                    else -> ReplyApi.dislikeReply(oid, id, replyType, target)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
            (context as Activity).runOnUiThread {
                try {
                    if (currentAccount() != account) return@runOnUiThread
                    if (code != 0) {
                        val fallback = when {
                            !like -> UiText.of("操作失败")
                            target -> UiText.of("点赞失败")
                            else -> UiText.of("取消失败")
                        }
                        MsgUtil.showMsg(code?.let { ReplyApi.actionErrorMsg(it) }.orEmpty().ifEmpty { fallback })
                        return@runOnUiThread
                    }
                    // 刷新可能替换对象，滚动也可能复用原行。由各页面的状态监听器按评论编号重绑。
                    val current = replyList.firstOrNull { it.rpid == id } ?: reply
                    ReplyStateStore.instance.confirmReaction(account, replyType, oid, current, like, target)
                        ?: return@runOnUiThread
                    MsgUtil.showMsg(when {
                        like && target -> UiText.of("点赞成功")
                        like -> UiText.of("取消成功")
                        target -> UiText.of("已点踩")
                        else -> UiText.of("已取消")
                    })
                } finally {
                    likingRpids.remove(id)
                }
            }
        }
    }

    // 主评论列表（非详情页）的排序名。0/1 位置写「未知排序」是因为主列表走服务端排序的 2/3 两档。
    // 四项都走 UiText：这组值只用于展示（判据是 sort 的整数），所以能安全迁移。
    private val sortNames = arrayOf(
        UiText.of("未知排序"), UiText.of("未知排序"), UiText.of("时间排序"), UiText.of("热度排序")
    )

    /**
     * 排序按钮上的文案。
     *
     * 详情页（楼中楼）用 [Reply.SORT_TIME]/[Reply.SORT_LIKE] 这两档本地排序，
     * 主列表用服务端的 2/3 两档，取值不一样必须分开取名——否则详情页永远显示「未知排序」。
     */
    private fun sortLabel(): String =
        if (isDetail) (if (sort == Reply.SORT_TIME) UiText.of("时间排序") else UiText.of("热度排序"))
        else sortNames.getOrElse(sort) { UiText.of("未知排序") }

    /**
     * 评论条目变化（点赞/点踩/译文/跨页状态同步）一律 `notifyItemChanged` 原地重绑。
     * 默认 `DefaultItemAnimator` 会另建一个 ViewHolder 做交叉淡入，手表屏小、评论卡片高，
     * 淡入期间能看到两条相同评论叠在一起；开着「圆屏列表」时本效果又会给旧/新两行写入
     * 同一套缩放与透明度、行距补偿还会多算一行，叠加成屏幕抽搐（反馈 #928）。
     * 关掉 change 动画后复用原 holder 直接落新状态，与视频卡/下载列表的处理一致。
     */
    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    @NonNull
    override fun onCreateViewHolder(@NonNull parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            val view = LayoutInflater.from(this.context).inflate(R.layout.cell_reply_action, parent, false)
            return WriteReply(view)
        } else if (viewType == VIEW_TYPE_EMPTY_TIP) {
            val view = LayoutInflater.from(this.context).inflate(R.layout.cell_empty_tip, parent, false)
            return EmptyTipHolder(view)
        } else {
            val view = LayoutInflater.from(this.context).inflate(R.layout.cell_reply_list, parent, false)
            // 圆屏时把点赞/点踩/翻译/删除/回复连成一组居中；方屏原样不动
            ReplyActionRow.applyIfNeeded(view, roundMode)
            return ReplyHolder(view)
        }
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(@NonNull holder: RecyclerView.ViewHolder, @SuppressLint("RecyclerView") position: Int) {
        if (holder is EmptyTipHolder) {
            holder.text.text = emptyMessage
            return
        }
        if (holder is WriteReply) {
            val writeReply = holder as WriteReply
            // 评论区关闭（平台关闭当前视频评论或 UP 主关闭评论区）时禁用写评论入口
            val closed = sectionMode.isClosed()
            writeReply.write_reply.isEnabled = !closed
            writeReply.write_reply.alpha = if (closed) 0.5f else 1f
            // 精选/筛选评论时在输入入口下方展示服务端提示（如「评论被up主精选后，对所有人可见」）
            val curatedHint = if (!isDetail && sectionMode == ReplySectionMode.CURATED) inputHint else null
            if (curatedHint.isNullOrBlank()) {
                writeReply.mode_hint.visibility = View.GONE
            } else {
                writeReply.mode_hint.text = curatedHint
                writeReply.mode_hint.visibility = View.VISIBLE
            }
            writeReply.write_reply.setOnClickListener {
                if (sectionMode.isClosed()) return@setOnClickListener
                val address = writeRoute.header() ?: return@setOnClickListener
                val intent = Intent()
                intent.setClass(context, WriteReplyActivity::class.java)
                intent.putExtra("oid", address.oid)
                intent.putExtra("rpid", address.root)
                intent.putExtra("parent", address.parent)
                intent.putExtra("parentSender", "")
                intent.putExtra("replyType", replyType)
                if (!curatedHint.isNullOrBlank()) {
                    intent.putExtra(WriteReplyActivity.EXTRA_INPUT_HINT, curatedHint.toString())
                }
                context.startActivity(intent)
            }
            if (isDetail) {
                // 评论详情页也要能排序。服务端的楼中楼接口（/x/v2/reply/reply）没有 sort 参数，
                // 传了也不生效，所以这里的排序完全在客户端做（Reply.sortReplies），
                // 点一下即时重排、不重新请求，见 ReplyInfoActivity.setOnSortSwitch。
                writeReply.sort.visibility = View.VISIBLE
                writeReply.count_label.visibility = View.GONE
                writeReply.sort.text = sortLabel()
                writeReply.sort.setOnClickListener {
                    listener?.onItemClick(0)
                    writeReply.sort.text = sortLabel()
                }
            } else {
                writeReply.sort.text = sortLabel()
                writeReply.sort.setOnClickListener {
                    listener?.onItemClick(0)
                    writeReply.sort.text = sortLabel()
                }
                writeReply.count_label.text = UiText.fmt(UiText.of("共%1\$s条评论"), count)
            }
        }
        if (holder is ReplyHolder) {
            val realPosition: Int
            if (isDetail) {
                realPosition = if (position != 0) position - 1 else 0
            } else {
                realPosition = position - 1
            }
            if (realPosition < 0 || realPosition >= replyList.size)
                return

            val replyHolder = holder as ReplyHolder
            val reply = replyList[realPosition]
            if (reply == null || reply.sender == null)
                return

            val account = currentAccount()
            if (ReplyStateStore.instance.applyTo(reply, account, replyType, oid)) {
                // 已在别处被删：这条不该再显示。删除是低频操作，就地摘掉并整表刷新即可；
                // 用 itemView.post 挪到下一帧做（runOnUiThread 在主线程是立即执行，
                // 在 layout 过程中改数据会触发 RecyclerView 的 computing-a-layout 异常）。
                replyHolder.itemView.post {
                    val index = replyList.indexOf(reply)
                    if (index >= 0) {
                        replyList.removeAt(index)
                        notifyDataSetChanged()
                    }
                }
                return
            }

            if (GlideUtil.url(reply.sender!!.avatar) != replyHolder.lastAvatarUrl) {
                replyHolder.lastAvatarUrl = GlideUtil.url(reply.sender!!.avatar)
                GlideUtil.with(replyHolder.replyAvatar).asDrawable().load(GlideUtil.url(reply.sender!!.avatar))
                        .apply(GlideUtil.thumbOptionsCover(replyHolder.replyAvatar))
                        .transition(GlideUtil.getTransitionOptions())
                        // 占位图走 withPlaceholder：直接传资源 id 会让 Glide 每次 bind 现解一遍
                        // 256×256 位图，长列表在低内存设备上会 OOM（控制台崩溃 #401）。
                        .apply(GlideUtil.withPlaceholder(replyHolder.replyAvatar.context, R.mipmap.akari))
                        .apply(RequestOptions.circleCropTransform())
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .into(replyHolder.replyAvatar)
            }

            val sender = reply.sender!!
            val name_str = SpannableStringBuilder()

            if (!TextUtils.isEmpty(sender.vip_nickname_color)
                    && !SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.NO_VIP_COLOR, false))
                replyHolder.userName.setTextColor(Color.parseColor(sender.vip_nickname_color))

            if (sender.mid == up_mid) {
                name_str.append(" UP ")
                name_str.append(reply.sender!!.name)
                name_str.setSpan(
                        RadiusBackgroundSpan(2, roundSmallPx,
                                Color.WHITE, UP_BADGE_COLOR),
                        0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                name_str.setSpan(RelativeSizeSpan(0.8f), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else
                name_str.append(sender.name)
            var last_length = name_str.length
            name_str.append(" ").append(sender.level.toString())
            if (sender.is_senior_member == 1)
                name_str.append("+")
            name_str.setSpan(StringUtil.getLevelBadge(context, sender), last_length + 1, name_str.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

            if (!TextUtils.isEmpty(sender.medal_name)) {
                last_length = name_str.length
                name_str.append("  ").append(sender.medal_name).append("Lv").append(sender.medal_level.toString())
                        .append(" ")
                name_str.setSpan(
                        RadiusBackgroundSpan(2, roundSmallPx,
                                Color.WHITE, ColorScheme.withPrimaryAlpha(140)),
                        last_length + 1, name_str.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                name_str.setSpan(RelativeSizeSpan(0.8f), last_length + 1, name_str.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            replyHolder.userName.text = name_str

            if (SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.REPLY_MARQUEE_NAME, true)) {
                replyHolder.userName.setSingleLine(true)
                replyHolder.userName.maxLines = 1
            } else {
                replyHolder.userName.setSingleLine(false)
                replyHolder.userName.maxLines = 3
            }

            // 评论里的时间戳（01:23 / 1:02:03，半角全角冒号都认）点了从那一刻起播（C5/C6）：
            // 宿主页面注入回调、且拿得到视频时长时才做识别；否则原样展示，退回旧行为。
            val seekHandler = onSeekToTime
            replyHolder.message.text = if (seekHandler != null && videoDurationSec > 0) {
                CommentTimeStamps.linkify(reply.message, videoDurationSec, seekHandler)
            } else {
                reply.message
            }
            // 反馈 #987：留档补显的幽灵条目整体降透明度，与正常服务端条目在视觉上区分开。
            // holder 会被复用，普通条目必须复位回 1，否则划两下整页都变灰。
            val isTombstone = reply.presenceStatus != null
            replyHolder.itemView.alpha = if (isTombstone) 0.6f else 1f
            // 表情里如果有动图（26.11.28，#212），这一步把动画接上；没有就只是停掉上一批（列表复用）
            EmoteAnimBinder.bind(replyHolder.message)
            val panelEnabled = LongPressPrefs.isEnabled()
            // 长按正文：开关打开时弹「操作面板」，「复制」就在面板里（见 [showManageMenu]），
            // 长按不再直接把用户丢进复制界面；开关关闭时才退回旧行为。
            // 之前这里是「可管理才挂监听、不可管理交给 setCopy」——两条路各弹各的，
            // 所以在自己的评论上长按，用户分不清到底会复制还是弹菜单。
            if (panelEnabled) {
                replyHolder.message.setOnLongClickListener {
                    showManageMenu(reply)
                    true
                }
            } else {
                bindLegacyCopyLongPress(replyHolder.message, reply.message)
            }
            // 整张卡片也要能长按，且**详情页同样要挂**。原来只有正文挂了长按，按在昵称/时间/留白
            // 上时事件落到 itemView 的点击监听，抬手被当成「打开评论详情」——用户看到的就是
            // 「长按自己的评论反而进了详情页」。26.11.12 补了整卡长按，但条件写成「非详情页」，
            // 于是评论详情页里同一手势在正文上弹面板、在昵称/时间/留白上毫无反应，仍是两套行为。
            if (panelEnabled) {
                replyHolder.itemView.setOnLongClickListener {
                    showManageMenu(reply)
                    true
                }
            } else {
                bindLegacyCopyLongPress(replyHolder.itemView, reply.message)
            }
            replyHolder.message.setOnTouchListener(StringUtil.ClickableSpanTouchListener.getInstance())

            // 译文与「文A」按钮的绑定：必须放在 message 赋值之后（同一条评论的译文挂在原文下面）。
            // 楼中楼子评论走的是 childReplies 里的独立 TextView，不经过这个 holder，所以这里只覆盖主评论。
            // 反馈 #987：留档幽灵条目在公开列表不存在，隐藏翻译入口避免发出必然失败的请求。
            if (isTombstone) {
                replyHolder.item_reply_translate.visibility = View.GONE
                replyHolder.replyTranslation.visibility = View.GONE
                replyHolder.item_reply_translate.setOnClickListener(null)
            } else {
                bindTranslation(reply, replyHolder)
            }

            replyHolder.likeCount.text = StringUtil.toWan(reply.likeCount.toLong())

            if (reply.liked) {
                replyHolder.likeCount.setTextColor(ColorScheme.LIKE_COLOR)
                replyHolder.likeCount.setCompoundDrawablesWithIntrinsicBounds(
                        likeDrawable1, null, null, null)
            } else {
                // 「未点赞」的文字色跟主题走，不再写死纯白：浅色主题下纯白会看不见
                replyHolder.likeCount.setTextColor(ColorScheme.TEXT_PRIMARY)
                replyHolder.likeCount.setCompoundDrawablesWithIntrinsicBounds(
                        likeDrawable0, null, null, null)
            }

            // 已踩状态：icon_dislike 是单色矢量，用同一套高亮色即可，不必再配一个图标资源。
            // 这一步原来完全没做，所以「我踩过的评论」重进页面后看起来像没操作过。
            if (reply.disliked) {
                replyHolder.dislikeBtn.setColorFilter(ColorScheme.LIKE_COLOR)
            } else {
                replyHolder.dislikeBtn.clearColorFilter()
            }

            if (reply.childCount != 0 && !(realPosition == 0 && isDetail)) {
                replyHolder.childReplyCard.visibility = View.VISIBLE
                replyHolder.childCount.setTextColor(ColorScheme.PRIMARY)

                if (reply.upReplied)
                    replyHolder.childCount.text = UiText.fmt(UiText.of("UP主在内 共%1\$s条回复"), reply.childCount)
                else
                    replyHolder.childCount.text = UiText.fmt(UiText.of("共%1\$s条回复"), reply.childCount)

                if (reply.childMsgList != null && replyHolder.childReplies != null) {
                    val childCount = reply.childMsgList!!.size
                    val existingViewCount = replyHolder.childReplies!!.childCount
                    // rpid -> 昵称：楼中楼里被回复的那条可能是楼里任意一层，用 child.parent 反查
                    // 就知道「回复 @谁」（用户反馈 #176：看不出回复的是同一楼里的哪一条）
                    val childNames = HashMap<Long, String>()
                    for (c in reply.childMsgList!!) {
                        if (c == null) continue
                        val sender = c.sender ?: continue
                        childNames[c.rpid] = sender.name
                    }
                    // 已删除的楼中楼会被跳过，视图下标不能直接用 i，
                    // 否则跳过后同一行会被下一条覆盖、GONE 收尾也会藏错行
                    var renderIndex = 0

                    for (i in 0 until childCount) {
                        val child = reply.childMsgList!![i]
                        if (child == null || child.sender == null)
                            continue
                        // 楼中楼同样可能已在详情页被赞/踩/删，状态一并从共享存储取；
                        // 已删除的子评论直接跳过（后面的 GONE 收尾循环会把它对应的 TextView 藏掉）
                        if (ReplyStateStore.instance.applyTo(child, account, replyType, oid))
                            continue

                        val childMsg = SpannableStringBuilder()
                        if (child.sender!!.mid == up_mid) {
                            childMsg.append(" UP ")
                            childMsg.append(child.sender!!.name)
                            childMsg.setSpan(RadiusBackgroundSpan(2,
                                    roundSmallPx, Color.WHITE,
                                    UP_BADGE_COLOR), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            childMsg.setSpan(RelativeSizeSpan(0.8f), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        } else
                            childMsg.append(child.sender!!.name)

                        // child.parent 指向被回复那条的 rpid。等于这条一级评论（或未填）时就是「直接回楼主」，
                        // 不必标注；指向楼里另一条子评论时补「回复 @某某」，否则这一行只剩
                        // 「昵称：正文」，看不出在对楼里哪位说话（反馈 #176）。那条没加载到就不标。
                        if (child.parent != 0L && child.parent != reply.rpid) {
                            val repliedName = childNames[child.parent]
                            if (repliedName != null && repliedName != child.sender!!.name)
                                childMsg.append(" 回复 @").append(repliedName)
                        }
                        childMsg.append("：").append(child.message)

                        val textView: TextView
                        if (renderIndex < existingViewCount) {
                            textView = replyHolder.childReplies!!.getChildAt(renderIndex) as TextView
                            textView.visibility = View.VISIBLE
                        } else {
                            @SuppressLint("InflateParams")
                            val newTextView = LayoutInflater.from(context)
                                    .inflate(R.layout.cell_reply_child, null) as TextView
                            replyHolder.childReplies!!.addView(newTextView)
                            textView = newTextView
                        }
                        // 楼中楼里的时间戳同样可点（宿主注入回调时）；与正文同一套校验
                        textView.text = if (seekHandler != null && videoDurationSec > 0) {
                            CommentTimeStamps.linkify(childMsg, videoDurationSec, seekHandler)
                        } else {
                            childMsg
                        }
                        // 点某一条楼中楼也要能进楼层页看全部回复（#236）
                        textView.setOnClickListener { onReplyBodyTap(reply) }
                        // 楼中楼 TextView 没有 LinkMovementMethod，链接靠这个监听器补发点击（同正文用法）；
                        // 没按在链接上时它把事件原样放行，所以上面那条整行点击照旧生效。
                        textView.setOnTouchListener(StringUtil.ClickableSpanTouchListener.getInstance())
                        // 楼中楼嵌在可点击的 childReplyCard 里，自身原先没有长按监听：
                        // 长按抬手会被父卡片当成点击、直接进详情页。这里补上同一入口；
                        // 开关关掉时清掉监听，恢复旧行为（长按不动作）。
                        if (panelEnabled) {
                            textView.setOnLongClickListener {
                                showManageMenu(child)
                                true
                            }
                        } else {
                            bindLegacyCopyLongPress(textView, child.message)
                        }
                        renderIndex++
                    }

                    for (i in renderIndex until existingViewCount) {
                        replyHolder.childReplies!!.getChildAt(i).visibility = View.GONE
                    }
                }
            } else
                replyHolder.childReplyCard.visibility = View.GONE

            if (reply.upLiked)
                replyHolder.upLiked.visibility = View.VISIBLE
            else
                replyHolder.upLiked.visibility = View.GONE

            replyHolder.pubDate.text = reply.pubTime

            if (reply.pictureList != null && !reply.pictureList!!.isEmpty()) {
                replyHolder.imageCard.visibility = View.VISIBLE
                replyHolder.imageCount.visibility = View.VISIBLE

                val firstImageUrl = GlideUtil.url(reply.pictureList!![0])
                if (firstImageUrl != replyHolder.lastImageUrl) {
                    replyHolder.lastImageUrl = firstImageUrl
                    // 26.12.12（用户口径「默认不再强制压扁，而是按原比例预览」）：开时按图片自身
                    // 宽高比完整显示——等比解码框 + FIT_CENTER + 按真实比例钉高度；关掉则走原来的
                    // 缩略图参数（回退开关，见 SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL）。
                    val originalRatio = SharedPreferencesUtil.getBoolean(
                        SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL,
                        SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL_DEFAULT
                    )
                    if (originalRatio) {
                        ImagePreviewSizing.useOriginalRatio(replyHolder.imageCard)
                    }
                    val request = GlideUtil.with(replyHolder.imageCard).asDrawable()
                            .load(firstImageUrl)
                            .apply(
                                if (originalRatio) GlideUtil.previewOptions(replyHolder.imageCard)
                                else GlideUtil.thumbOptions(replyHolder.imageCard)
                            )
                            .transition(GlideUtil.getTransitionOptions())
                            .apply(GlideUtil.withPlaceholder(replyHolder.imageCard.context, R.mipmap.placeholder))
                            // 这里 RGB_565、动态卡片那处 ARGB_8888：两处是各自的历史口径，本轮不统一
                            // （回复卡片是单图缩略图，省一半内存；动态卡片带圆角遮罩，565 会把半透明边缘啃掉）
                            .format(DecodeFormat.PREFER_RGB_565)
                            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    if (originalRatio) {
                        // 位图到手才知道真实比例：按它把控件高度钉死，父布局的测量上限就截不到了
                        request.listener(ImagePreviewSizing.ratioListener(replyHolder.imageCard))
                    }
                    request.into(replyHolder.imageCard)
                }

                replyHolder.imageCount.text = UiText.fmt(UiText.of("共%1\$s张图片"), reply.pictureList!!.size)
                replyHolder.imageCard.setOnClickListener {
                    val intent = Intent()
                    intent.setClass(context, ImageViewerActivity::class.java)
                    intent.putExtra("imageList", reply.pictureList)
                    context.startActivity(intent)
                }
            } else {
                replyHolder.imageCount.visibility = View.GONE
                replyHolder.imageCard.visibility = View.GONE
            }

            replyHolder.childReplyCard.setOnClickListener { startReplyInfoActivity(reply) }
            // 楼中楼卡片本身也要拦长按：卡片只有 click，按在子回复之间的留白上抬手会被
            // 当成点击、直接进评论详情页。与正文同一个入口；开关关闭时也要挂复制/吞掉，
            // 不能置 null，否则又回到「长按变成点击」的老毛病。
            if (panelEnabled) {
                replyHolder.childReplyCard.setOnLongClickListener {
                    showManageMenu(reply)
                    true
                }
            } else {
                bindLegacyCopyLongPress(replyHolder.childReplyCard, reply.message)
            }
            if (!isDetail) {
                replyHolder.itemView.setOnClickListener { onReplyBodyTap(reply) }
                replyHolder.message.setOnClickListener {
                    if (reply.voteId > 0) {
                        // 点击投票标签，展示投票信息
                        showVoteDialog(reply.voteId, replyHolder.message)
                    } else {
                        onReplyBodyTap(reply)
                    }
                }
            } else {
                // 详情页里正文原先完全没有监听：点一条有楼中楼的评论毫无反应，只能去点
                // 「共 x 条回复」那一小块卡片。这里补上同一个入口（#236）。
                replyHolder.message.setOnClickListener {
                    if (reply.voteId > 0) {
                        showVoteDialog(reply.voteId, replyHolder.message)
                    } else {
                        onReplyBodyTap(reply)
                    }
                }
            }

            replyHolder.replyAvatar.setOnClickListener {
                BiliTerminal.jumpToUser(context, reply.sender!!.mid)
            }

            replyHolder.likeCount.isEnabled = !isTombstone
            replyHolder.likeCount.alpha = if (isTombstone) 0.5f else 1f
            replyHolder.dislikeBtn.isEnabled = !isTombstone
            replyHolder.dislikeBtn.alpha = if (isTombstone) 0.5f else 1f
            replyHolder.likeCount.setOnClickListener {
                if (isTombstone) return@setOnClickListener
                requestReaction(reply, like = true)
            }
            replyHolder.dislikeBtn.setOnClickListener {
                if (isTombstone) return@setOnClickListener
                requestReaction(reply, like = false)
            }

            if (isTombstone || canManage(reply)) {
                replyHolder.item_reply_delete.visibility = View.VISIBLE
                // 点一下、长按，都弹同一个操作菜单（弹窗在 300x300 表盘上也能点得到）。
                replyHolder.item_reply_delete.setOnClickListener { showManageMenu(reply) }
                replyHolder.item_reply_delete.setOnLongClickListener {
                    showManageMenu(reply)
                    true
                }
            } else
                replyHolder.item_reply_delete.visibility = View.GONE

            // 评论区关闭时（或留档幽灵条目）同样禁用每条评论的「回复」入口，避免发出必然失败的请求
            val closed = sectionMode.isClosed()
            val replyDisabled = closed || isTombstone
            replyHolder.replyBtn.isEnabled = !replyDisabled
            replyHolder.replyBtn.alpha = if (replyDisabled) 0.5f else 1f
            replyHolder.replyBtn.setOnClickListener {
                if (sectionMode.isClosed() || isTombstone) return@setOnClickListener
                val noParent = isDetail && realPosition == 0
                val address = writeRoute.row(isDetail, noParent, reply.rpid) ?: return@setOnClickListener
                val intent = Intent()
                intent.setClass(context, WriteReplyActivity::class.java)
                intent.putExtra("oid", address.oid)
                intent.putExtra("rpid", address.root)
                intent.putExtra("parent", address.parent)
                intent.putExtra("replyType", replyType)
                intent.putExtra("pos", realPosition)
                if (root != 0L && !noParent) {
                    intent.putExtra("parentSender", reply.sender!!.name)
                    // 回复谁就该 @ 谁：带上对方 mid，写评论页才提交得出真提及
                    intent.putExtra("parentSenderMid", reply.sender!!.mid)
                } else
                    intent.putExtra("parentSender", "")
                context.startActivity(intent)
            }
        }
    }

    /**
     * 这条评论当前用户能不能操作（置顶 / 删除）。
     *
     * <p>评论区的管理员（视频 UP 主 / 合作稿 staff）能管所有评论；普通用户只能管自己发的。
     * 集中成一个判断，是因为「操作按钮要不要显示」和「长按正文弹不弹菜单」必须用同一套标准，
     * 否则会出现「按钮看得见但长按没反应」这种自相矛盾的状态。
     */
    private fun canManage(reply: Reply): Boolean {
        return isManager || reply.sender?.mid == SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
    }

    /**
     * 「长按打开操作面板」开关关闭时的长按：退回旧行为，直接打开复制界面。
     *
     * <p>**无论复制功能开没开，都必须挂上监听、并且始终返回 true。** 评论卡片（`itemView`）
     * 与楼中楼卡片（`childReplyCard`）本身只有点击监听，长按没人接时抬手会被当成一次点击、
     * 直接进评论详情页——`StringUtil.setCopy` 在 `copy_enable` 关闭时根本不挂监听，
     * 于是「面板开关关 + 复制开关关」时长按必然变成「进详情页」，而同一行末尾的删除键
     * 长按照样能弹面板，两种表现自相矛盾（这就是用户反馈的那条症状的复现路径）。
     *
     * <p>正文、整条卡片、楼中楼卡片、每条楼中楼文字全部走这一个入口，
     * 长按落在哪里结果都一样，不会出现「按正文出面板、按留白进详情页」。
     */
    private fun bindLegacyCopyLongPress(view: View, content: CharSequence?) {
        val text = content?.toString().orEmpty()
        view.setOnLongClickListener {
            if (StringUtil.isCopyEnabled() && text.isNotEmpty())
                StringUtil.openCopyPage(context, text)
            // 复制关掉 / 正文为空时什么都不做，但仍要消费掉这次长按，别让它变成一次点击
            true
        }
    }

    /**
     * 操作面板里的一项。
     *
     * [kind] 是本项的身份、[danger] 是「要不要用危险色」——两者都不能从 [label] 反推：
     * 展示文案会跟着翻译/措辞改动，拿它当判据（原先的 `first == "复制文字"` / `startsWith("删除")`）
     * 会在文案一改时静默失配，表现是「只有一项时不直接复制」「删除项不再是红色」。
     *
     * [EXTRA] 给可选私有功能（能在公开构建里缺席的项）用：它既不是「复制」，也不该被当成
     * 破坏性操作染色，所以单独一个身份，别去复用 [COPY] —— 那会让「只剩一项就直连」的捷径误判。
     */
    private class ManageAction(
        val kind: Kind,
        val label: String,
        val danger: Boolean,
        val run: () -> Unit
    ) {
        enum class Kind { COPY, IMAGE, TOP, UNTOP, DELETE, EXTRA }
    }

    /**
     * 评论操作面板（长按正文、点击/长按末列操作按钮，都走这里）。
     *
     * <p>「复制」从「注册一个长按监听」改成面板里的一项：长按正文时用户先看到有哪些操作，
     * 而不是被直接送进复制界面——那正是「和长按复制冲突」的观感来源。
     *
     * <p>置顶项只在 [isManager] 为 true（视频 UP 主 / 合作稿 staff）时出现。
     * 服务端对置顶的硬性要求是「本评论区的一级评论」（错误码 12030）且一个区只有一个
     * 置顶位（12029），最终以服务端判定为准；这里不展示必然失败的入口只是为了少打扰，
     * 评论区管理员（非 UP）的场景留给以后，判定逻辑与权限完全分开。
     *
     * <p>「举报评论」是**可选私有功能**：实现与入口文案都在私有构建里，公共侧只有一条
     * [OptionalFeatures.replyReportLabel] 门面。私有注入不在场时本项根本不出现，
     * 公开构建的行为与引入私有功能之前完全一致。
     */
    private fun videoForCard(reply: Reply) = ReplyCard.videoFor(
        replyType == ReplyApi.REPLY_TYPE_VIDEO && !reply.isDynamic, oid, reply.oid,
        (context as? VideoInfoActivity)?.cardVideo ?: (context as? ReplyInfoActivity)?.cardVideo()
    )

    private fun replyCountForCard(reply: Reply): ReplyCard.ReplyCount? {
        if (reply.root < 0L) return null
        val root = if (reply.root == 0L) reply else replyList.firstOrNull {
            it.rpid == reply.root && it.root == 0L && it.oid == reply.oid
        } ?: return null
        val count = root.childCount.takeIf { it >= 0 } ?: return null
        return ReplyCard.ReplyCount(count, entireThread = reply.root > 0L)
    }

    private fun showManageMenu(reply: Reply) {
        val actions = ArrayList<ManageAction>()
        // 复制项受 copy_enable 约束，正文为空时也不列（点了只会看到一个空界面）。
        // reply.message 在 Java 侧是 CharSequence，复制界面只收 String，这里统一转一次。
        val content = reply.message?.toString().orEmpty()
        if (LongPressPrefs.shouldOfferCopy(StringUtil.isCopyEnabled(), content))
            actions.add(ManageAction(ManageAction.Kind.COPY,
                context.getString(R.string.uitext_dynamicholder_013), false) {
                StringUtil.openCopyPage(context, content)
            })
        // 反馈 #987：留档补显的幽灵条目只允许「复制 / 重新检测状态 / 删除本机留档」。
        // 不给它们出「生成卡片 / 置顶 / 删除评论 / 举报」：评论本体可能仍被服务端持有
        // （审核中/仅自己可见）或已被删除，走服务端接口只会报错或让本机留档与真实状态错乱。
        if (reply.presenceStatus != null) {
            actions.add(ManageAction(ManageAction.Kind.EXTRA, UiText.of("重新检测评论状态"), false) {
                recheckReplyPresence(reply)
            })
            actions.add(ManageAction(ManageAction.Kind.DELETE, UiText.of("删除本机留档"), true) {
                confirmRemoveTombstone(reply)
            })
        } else {
            val body = (if (reply.isTop) content.removePrefix(ReplyApi.TOP_TIP) else content).trim()
            if (context is FragmentActivity && (body.isNotEmpty() || !reply.pictureList.isNullOrEmpty())) {
                actions.add(ManageAction(ManageAction.Kind.IMAGE, context.getString(R.string.reply_card_action), false) {
                    val date = if (reply.ctime > 0) java.text.SimpleDateFormat("yyyy 年 M 月 d 日", java.util.Locale.CHINA)
                        .format(java.util.Date(reply.ctime * 1000L)) else ""
                    ReplyCardExport.preview(context, ReplyCard(
                        reply.sender?.name.orEmpty().ifBlank { context.getString(R.string.reply_card_anonymous) },
                        date, reply.likeCount, body, reply.sender?.avatar, videoForCard(reply),
                        replyCardColors(context),
                        reply.emoteList.orEmpty().mapNotNull {
                            val name = it.name?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                            val url = it.url?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                            ReplyCard.Emote(name, url, it.size)
                        },
                        reply.pictureList.orEmpty().toList(),
                        videoForCard(reply)?.takeIf { reply.oid == it.aid && reply.rpid > 0 && reply.root >= 0 }
                            ?.let { video ->
                                com.RobinNotBad.BiliClient.util.DeepLinkRoute.Target.VideoComment(
                                    video.aid, if (reply.root > 0) reply.root else reply.rpid, reply.rpid)
                            },
                        replies = replyCountForCard(reply)
                    ))
                })
            }
            // 置顶只对一级评论有意义：服务端对楼中楼置顶会回 12030。楼中楼现在也能长按进面板，
            // 必须在这里挡住，否则会给出一个点了必然失败的入口。
            if (isManager && reply.root == 0L) {
                actions.add(
                    if (reply.isTop)
                        ManageAction(ManageAction.Kind.UNTOP, UiText.of("取消置顶"), false) { setReplyTop(reply, false) }
                    else
                        ManageAction(ManageAction.Kind.TOP, UiText.of("置顶评论"), false) { setReplyTop(reply, true) }
                )
            }

            // 「删除评论」的门槛必须在这里再判一次：本方法原来只被管理按钮调用（按钮本身就
            // 只在 canManage 时可见），现在别人的评论长按也会进来，漏判就会给出一个必然失败的删除项。
            if (canManage(reply)) actions.add(ManageAction(ManageAction.Kind.DELETE, UiText.of("删除评论"), true) {
                confirmDeleteReply(reply)
            })

            // 可选私有功能项：只对「不是自己、也管不了」的评论出现——自己的评论举报自己没意义，
            // 管理员的处置手段是删除而不是举报。
            // **不按登录态隐藏**：藏起来会让面板只剩「复制文字」一项，从而命中下面那条
            // 「只剩复制就直接复制」的捷径，观感上像是功能不存在。
            // 文案由私有侧给：null = 私有注入不在场（公开构建），本项不出现。
            val reportLabel = if (canManage(reply)) null else OptionalFeatures.replyReportLabel(context)
            if (reportLabel != null)
                actions.add(ManageAction(ManageAction.Kind.EXTRA, reportLabel, false) {
                    OptionalFeatures.replyReport(context, oid, replyType, reply.rpid)
                })
        }

        if (actions.isEmpty()) {
            MsgUtil.showMsg(UiText.of("没有可操作的项"))
            return
        }

        // 只剩「复制文字」一项时，不必弹一个只有单选项的菜单——直接进复制界面。
        // 动态那条 `DynamicHolder.showManageMenu` 也在用同一套判据。
        if (actions.size == 1 && actions[0].kind == ManageAction.Kind.COPY) {
            actions[0].run()
            return
        }

        // 所有破坏性操作都用危险色标出来
        val dangerIndices = actions.mapIndexedNotNull { index, action -> if (action.danger) index else null }.toSet()
        TerminalDialog.menu(
            context = context,
            items = actions.map { it.label },
            danger = dangerIndices
        ) { which -> actions[which].run() }.show()
    }

    /**
     * 置顶 / 取消置顶一条评论。
     *
     * <p>两个容易踩的点：
     * ① 服务端一个评论区只有一个置顶位（再置顶别的会回 12029），而 [Reply.isTop] 是逐条布尔，
     * 所以置顶成功后必须把本地其它条目的标记一起清掉，否则列表里会同时出现两条「[置顶]」；
     * ② `[置顶]` 前缀是构造 [Reply] 时拼进显示文本的，只改布尔值界面不会变，
     * 因此统一走 [Reply.setTopFlag] 让它同步增删前缀，再 notify 重新绑定。
     */
    private fun setReplyTop(reply: Reply, top: Boolean) {
        CenterThreadPool.run {
            try {
                val code = ReplyApi.topReply(oid, reply.rpid, replyType, top)
                (context as Activity).runOnUiThread {
                    if (code == 0) {
                        if (top) Reply.clearTopFlags(replyList)
                        reply.setTopFlag(top)
                        notifyItemRangeChanged(0, itemCount)
                        MsgUtil.showMsg(if (top) UiText.of("置顶成功~") else UiText.of("已取消置顶"))
                    } else {
                        MsgUtil.showMsg(ReplyApi.actionErrorMsg(code).ifEmpty { ApiErrorText.opFailedBrief(code) })
                    }
                }
            } catch (e: Exception) {
                (context as Activity).runOnUiThread { MsgUtil.err(e) }
            }
        }
    }

    /**
     * 手动复检一条留档评论的可见性（反馈 #987，长按面板「重新检测评论状态」）。
     *
     * 结果三种落点：
     * - NORMAL → 撤销留档并摘掉幽灵条目（评论已公开可见，由服务端条目接管）；
     * - UNKNOWN → **保留原有留档不动**（网络抖动/风控不能抹掉用户已确认的留档记录）；
     * - 其它有明确结论的状态 → 更新留档与角标，正文内容不动。
     *
     * 网络请求在后台线程，列表改动统一回主线程（与 [deleteReply] 同一套约定）。
     */
    private fun recheckReplyPresence(reply: Reply) {
        val activity = context as? Activity ?: return
        val account = currentAccount()
        MsgUtil.showMsg(UiText.of("正在检测评论状态…"))
        CenterThreadPool.run {
            val status = ReplyApi.checkReplyPresence(oid, reply.rpid, replyType)
            val nowMs = System.currentTimeMillis()
            if (status == ReplyPresence.NORMAL) {
                ReplyTombstoneStore.remove(account, oid, replyType, reply.rpid)
            } else if (status != ReplyPresence.UNKNOWN) {
                ReplyTombstoneStore.updateStatus(
                    account, oid, replyType, reply.rpid, status, nowMs
                )
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val index = replyList.indexOfFirst { it.rpid == reply.rpid && it.presenceStatus != null }
                if (index >= 0) {
                    if (status == ReplyPresence.NORMAL) {
                        // 复活：摘掉幽灵条目，服务端条目（或下次刷新）接管
                        replyList.removeAt(index)
                        notifyDataSetChanged()
                    } else if (status != ReplyPresence.UNKNOWN) {
                        val item = replyList[index]
                        item.presenceStatus = status
                        val postMs = item.ctime * 1000L
                        val timeLabel = if (postMs > 0L && nowMs - postMs >= 60_000L) {
                            TimeUtil.formatDateTime(postMs, Locale.SIMPLIFIED_CHINESE)
                        } else {
                            UiText.of("刚刚")
                        }
                        item.pubTime = timeLabel + UiText.of(" · ") + ReplyPresence.statusText(status)
                        notifyDataSetChanged()
                    }
                }
                val suffix = if (status == ReplyPresence.UNKNOWN) UiText.of("（已保留原有留档）") else ""
                MsgUtil.showMsgLong(
                    ReplyPresence.statusText(status) + suffix + UiText.of("\n") + ReplyPresence.statusDetail(status)
                )
            }
        }
    }

    private fun confirmRemoveTombstone(reply: Reply) {
        TerminalDialog.confirm(
            context = context,
            title = UiText.of("删除本机留档"),
            message = UiText.of("这条评论的留档记录会从本机删除，评论区不再补显它。确定吗？"),
            confirmText = UiText.of("删除"),
            confirmIsDanger = true,
            onConfirm = { removeTombstone(reply) }
        ).show()
    }

    private fun removeTombstone(reply: Reply) {
        ReplyTombstoneStore.remove(currentAccount(), oid, replyType, reply.rpid)
        val index = replyList.indexOfFirst { it.presenceStatus != null && it.rpid == reply.rpid }
        if (index >= 0) {
            replyList.removeAt(index)
            notifyDataSetChanged()
        }
        MsgUtil.showMsg(UiText.of("已删除本机留档"))
    }

    private fun confirmDeleteReply(reply: Reply) {
        TerminalDialog.confirm(
            context = context,
            title = UiText.of("删除评论"),
            message = UiText.of("删除后无法恢复，确定删除这条评论吗？"),
            confirmText = UiText.of("删除"),
            onConfirm = { deleteReply(reply) }
        ).show()
    }

    private fun deleteReply(reply: Reply) {
        CenterThreadPool.run {
            try {
                val result = ReplyApi.deleteReply(oid, reply.rpid, replyType)
                (context as Activity).runOnUiThread {
                    if (result == 0) {
                        // 同步给其它还开着的评论页：这条评论在别处也不该再出现。
                        // 放在移列表之前写，是因为列表里可能已经找不到它（期间刷新过），
                        // 但状态仍然要广播出去。
                        // 注意：markDeleted 会同步通知本页监听器，监听器可能已经把这行移掉了，
                        // 所以「是不是详情页根评论」要在广播前先记下来。
                        val indexBefore = replyList.indexOf(reply)
                        ReplyStateStore.instance.markDeleted(
                            currentAccount(), replyType, oid, reply.rpid, reply.root
                        )
                        // 数据改动必须和 notify 一样在主线程执行：原来 removeAt 在后台线程做、
                        // notify 在主线程做，主线程读到的可能还是旧列表，会删错行甚至下标越界崩溃。
                        // 位置现取现用（列表可能在弹窗打开期间被刷新过），不再用绑定时捕获的下标。
                        val index = replyList.indexOf(reply)
                        if (index >= 0 && index < replyList.size) {
                            replyList.removeAt(index)
                            // adapter 第 0 位是"写评论"头部（详情页里是根评论占第 0 位），
                            // 列表项下标换算成 adapter 下标要 +1
                            val adapterPosition = if (isDetail && index == 0) 0 else index + 1
                            notifyItemRemoved(adapterPosition)
                            notifyItemRangeChanged(adapterPosition, replyList.size + 1 - adapterPosition)
                        }
                        MsgUtil.showMsg(UiText.of("删除成功~"))
                        if (indexBefore == 0 && isDetail) {
                            (context as Activity).finish()
                        }
                    } else {
                        val msg = when (result) {
                            -404 -> UiText.of("没有这条评论！")
                            -403 -> UiText.of("权限不足！")
                            else -> ApiErrorText.opFailedWithDetail(result)
                        }
                        MsgUtil.showMsg(msg)
                    }
                }
            } catch (e: Exception) {
                (context as Activity).runOnUiThread { MsgUtil.err(e) }
            }
        }
    }

    /**
     * 把一条评论的译文状态刷到它当前的 holder 上（列表绑定与点击后的即时反馈都走这里）。
     *
     * <p>为什么每次绑定都要重设点击监听：RecyclerView 的 holder 是复用的，同一条评论在不同时刻
     * 可能落在不同 holder 上，而监听闭包捕获的是「reply + 当时那个 holder」。不重设的话，
     * 列表滚动后点「文A」可能改到别的评论，或者把译文刷到已经回收给其他评论的行上。
     *
     * <p>为什么用色滤而不是再配一个高亮图标：icon_translate 是单色矢量，
     * [PorterDuff.Mode.SRC_IN] 能直接把整套 path 染成主题点赞色，和点踩高亮
     *（dislikeBtn.setColorFilter）是同一套做法，少一个资源文件。译文显示中染色 =「再点一下收起」；
     * 不显示时清掉色滤、回到矢量原色。
     *
     * <p>请求在途时禁用点击并把 alpha 压到 0.35，避免用户在响应回来之前连点、重复发翻译请求。
     */
    private fun bindTranslation(reply: Reply, holder: ReplyHolder) {
        if (!OptionalFeatures.replyTranslateEnabled()) {
            holder.item_reply_translate.visibility = View.GONE
            holder.replyTranslation.visibility = View.GONE
            holder.item_reply_translate.setOnClickListener(null)
            return
        }
        holder.item_reply_translate.visibility = View.VISIBLE
        holder.replyTranslation.text = reply.translatedMessage
        holder.replyTranslation.visibility =
            if (reply.translationShown && reply.hasTranslation()) View.VISIBLE else View.GONE
        holder.item_reply_translate.isEnabled = !reply.translationLoading
        holder.item_reply_translate.alpha = if (reply.translationLoading) 0.35f else 0.7f
        if (reply.translationShown && reply.hasTranslation()) {
            holder.item_reply_translate.colorFilter =
                PorterDuffColorFilter(ColorScheme.LIKE_COLOR, PorterDuff.Mode.SRC_IN)
        } else {
            holder.item_reply_translate.colorFilter = null
        }
        holder.item_reply_translate.setOnClickListener { toggleTranslation(reply, holder) }
    }

    /**
     * 点「文A」：已经有译文就纯本地切换显示/隐藏；没有译文才发一次 gRPC 翻译请求。
     *
     * <p>请求放在 [CenterThreadPool] 的后台协程里跑——[OptionalFeatures.translateReply] 是同步阻塞的
     * 网络调用，放主线程会 ANR。回主线程后不直接改 holder，而是走 [notifyReplyChanged] 重绑整行：
     * 网络往返期间列表可能滚动、holder 已被回收给别的评论，直接写 holder 会把译文串到别人身上。
     *
     * <p>「没拿到译文」和「请求失败」要分开提示：接口对不可译/已是目标语言的评论返回 null 或空串，
     * 这不是故障，提示「暂无译文」比「失败」更准确，也就不会让用户反复重试。
     */
    private fun toggleTranslation(reply: Reply, holder: ReplyHolder) {
        if (reply.translationLoading) return
        if (reply.hasTranslation()) {
            reply.toggleTranslationShown()
            bindTranslation(reply, holder)
            return
        }
        // 只有列表里真实存在的评论才值得发请求；列表刚被清空/刷新过时这条可能已经不在了
        val index = replyList.indexOf(reply)
        if (index < 0) return

        reply.translationLoading = true
        bindTranslation(reply, holder)

        CenterThreadPool.run {
            try {
                val text = OptionalFeatures.translateReply(type, oid, reply.rpid, reply.message?.toString().orEmpty(), reply.isTop)
                CenterThreadPool.runOnUiThread {
                    reply.translationLoading = false
                    if (text.isNullOrEmpty())
                        OptionalFeatures.translateNoneText(context)?.let { MsgUtil.showMsg(it) }
                    else
                        reply.applyTranslation(text)
                    notifyReplyChanged(reply)
                }
            } catch (e: Exception) {
                CenterThreadPool.runOnUiThread {
                    reply.translationLoading = false
                    // 只弹一次「翻译失败」：MsgUtil.err 对 IOException 会再弹一次「网络错误」，
                    // 用户看到两个先后出现的 toast，且服务端业务错误（如 12002）被误报成网络问题。
                    // 取消只恢复按钮；失败只记录异常类型，异常消息可能包含用户文本或完整响应。
                    if (e !is CancellationException) {
                        OptionalFeatures.translateFailedText(context)?.let { MsgUtil.showMsg(it) }
                        Logu.e("ReplyAdapter>toggleTranslation", e.javaClass.name)
                    }
                    notifyReplyChanged(reply)
                }
            }
        }
    }

    /**
     * 只刷新一条评论对应的 adapter 位置。
     *
     * <p>位置映射必须和 [deleteReply] 里的 adapterPosition 规则一致，否则会刷错行：
     * 主列表第 0 位是「写评论」头部，所以 reply 下标要 +1；
     * 详情页第 0 位就是根评论本身（replyList 下标 0），只有它之后的才 +1。
     */
    private fun notifyReplyChanged(reply: Reply) {
        val index = replyList.indexOf(reply)
        if (index < 0) return
        notifyItemChanged(if (isDetail && index == 0) 0 else index + 1)
    }

    /**
     * 收到别的页面的状态变化：把变化应用到本适配器持有的那条评论上。
     *
     * <p>只处理「本适配器的账号 + 评论区类型 + oid」这一份数据，其它一律忽略——
     * 全进程共用一个存储，不按维度过滤会把别的视频的评论状态套到当前列表上。
     *
     * <p>查找顺序：先顶层，再逐个父评论的楼中楼。子评论被删时同时把父评论的
     * `childCount` 减掉，否则「共 N 条回复」会比实际多一条。
     *
     * @return true 表示找到了对应评论并已刷新（找不到说明这条不在本页，由调用方忽略）
     */
    fun applyState(state: ReplyState): Boolean {
        if (state.account != currentAccount()) return false
        if (state.type != replyType || state.oid != oid) return false

        val index = replyList.indexOfFirst { it.rpid == state.rpid }
        if (index >= 0) {
            if (state.deleted) {
                val adapterPosition = if (isDetail && index == 0) 0 else index + 1
                replyList.removeAt(index)
                notifyItemRemoved(adapterPosition)
                val changedCount = (itemCount - adapterPosition).coerceAtLeast(0)
                if (changedCount > 0) notifyItemRangeChanged(adapterPosition, changedCount)
                return true
            }
            val reply = replyList[index]
            reply.liked = state.liked
            reply.disliked = state.disliked
            reply.likeCount = state.likeCount
            notifyItemChanged(if (isDetail && index == 0) 0 else index + 1)
            return true
        }

        for (parent in replyList) {
            val children = parent.childMsgList
            if (children == null || children.isEmpty()) continue
            val childIndex = children.indexOfFirst { it.rpid == state.rpid }
            if (childIndex < 0) continue
            if (state.deleted) {
                children.removeAt(childIndex)
                parent.childCount = (parent.childCount - 1).coerceAtLeast(0)
            } else {
                val child = children[childIndex]
                child.liked = state.liked
                child.disliked = state.disliked
                child.likeCount = state.likeCount
            }
            notifyReplyChanged(parent)
            return true
        }
        return false
    }

    override fun onViewRecycled(@NonNull holder: RecyclerView.ViewHolder) {
        if (holder is ReplyHolder) {
            val replyHolder = holder as ReplyHolder
            replyHolder.lastAvatarUrl = null
            replyHolder.lastImageUrl = null
            // 原比例预览会给首图钉死高度（ImagePreviewSizing.applyPreviewHeight）；
            // 不还原的话，复用这条 holder 的下一条评论会顶着上一条图的高度。
            val cardParams = replyHolder.imageCard.layoutParams
            if (cardParams != null && cardParams.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                cardParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                replyHolder.imageCard.layoutParams = cardParams
            }
        }
        super.onViewRecycled(holder)
    }

    /**
     * 点评论正文 / 楼中楼的去向，规则收在 ReplyTapPolicy 里（#236）：
     * 有楼中楼进楼层页、楼层页里点没有子回复的给提示、同一条评论不叠第二层。
     */
    private fun onReplyBodyTap(reply: Reply) {
        val currentFloorRpid = (context as? ReplyInfoActivity)?.rootRpid() ?: 0L
        val sameRpid = currentFloorRpid != 0L && currentFloorRpid == reply.rpid
        when (ReplyTapPolicy.forBodyTap(reply.childCount, isDetail, sameRpid)) {
            ReplyTapPolicy.TapResult.OPEN_FLOOR -> startReplyInfoActivity(reply)
            ReplyTapPolicy.TapResult.TOAST_NO_CHILD ->
                MsgUtil.showMsg(context.getString(R.string.msg_reply_no_child))
            ReplyTapPolicy.TapResult.IGNORE -> Unit
        }
    }

    fun startReplyInfoActivity(reply: Reply?) {
        if (reply == null)
            return
        // 反馈 #987：留档幽灵条目在公开列表里并不存在，进楼层页只会拉到一个必然失败的
        // 楼中楼请求。点它时给出状态说明并停留原地，状态详情与复检入口在长按面板里。
        if (reply.presenceStatus != null) {
            MsgUtil.showMsgLong(
                ReplyPresence.statusText(reply.presenceStatus) + UiText.of("\n") + ReplyPresence.statusDetail(reply.presenceStatus)
            )
            return
        }
        // 同一条评论的楼层页已经开着就别再叠一层，否则返回要按好几下（#236）
        val currentFloorRpid = (context as? ReplyInfoActivity)?.rootRpid() ?: 0L
        if (currentFloorRpid != 0L && currentFloorRpid == reply.rpid)
            return
        val rpid = reply.rpid
        val oid = reply.oid
        val intent = Intent()
        intent.setClass(context, ReplyInfoActivity::class.java)
        intent.putExtra("rpid", rpid)
        intent.putExtra("oid", oid)
        intent.putExtra("type", replyType)
        intent.putExtra("up_mid", up_mid)
        intent.putExtra("is_manager", isManager)
        videoForCard(reply)?.let {
            intent.putExtra("reply_card_title", it.title)
            intent.putExtra("reply_card_cover", it.cover)
        }
        // 评论里的时间戳：本页有视频上下文（时长 + 起播回调都在）才能把"有时长"带进楼层页。
        // 楼层页据此自己按 aid 取一次视频信息、接上"从该秒起播"；没有上下文的场景
        // （动态、消息、番剧的评论区）不传，楼层页行为与从前完全一致。
        if (videoDurationSec > 0 && onSeekToTime != null) {
            intent.putExtra(CommentTimeJump.EXTRA_VIDEO_DURATION, videoDurationSec)
        }
        context.startActivity(intent)
    }

    /**
     * 跳转到投票详情页
     */
    private fun showVoteDialog(voteId: Long, anchor: View) {
        val intent = Intent(context, VoteInfoActivity::class.java)
        intent.putExtra(VoteInfoActivity.EXTRA_VOTE_ID, voteId)
        context.startActivity(intent)
    }

    /**
     * 列表为空时是否要显示空态行。
     *
     * 详情页（楼中楼）不加：那里的第 1 项本身就是被点开的根评论，不会为空；
     * 也避免和详情页「position 1 是写评论行」的下标规则打架。
     */
    private fun hasEmptyRow(): Boolean = !isDetail && replyList.isEmpty() && emptyMessage != null

    override fun getItemCount(): Int {
        // 第 0 项永远是「写评论」行；空列表时在它下面补一行空态提示
        return replyList.size + 1 + if (hasEmptyRow()) 1 else 0
    }

    override fun getItemViewType(position: Int): Int {
        if (isDetail && position == 1) {
            return 0
        } else if (!isDetail && position == 0) {
            return 0
        }
        // 空态行恒在最后一项（写评论行是第 0 项，评论占 1..size）
        if (hasEmptyRow() && position == replyList.size + 1) {
            return VIEW_TYPE_EMPTY_TIP
        }
        return 1
    }

    /** 空态提示行，复用缓存页那套 cell_empty_tip（一行文字，随列表一起滚动）。 */
    class EmptyTipHolder(@NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val text: TextView = itemView.findViewById(R.id.text)
    }

    class ReplyHolder(@NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val replyAvatar: ImageView = itemView.findViewById(R.id.replyAvatar)
        val dislikeBtn: ImageView = itemView.findViewById(R.id.dislikeBtn)
        val childReplies: LinearLayout = itemView.findViewById(R.id.repliesList)
        val message: TextView = itemView.findViewById(R.id.replyText)
        val userName: TextView = itemView.findViewById(R.id.replyUsername)
        val pubDate: TextView = itemView.findViewById(R.id.replyPubDate)
        val childCount: TextView = itemView.findViewById(R.id.repliesControl)
        val likeCount: TextView = itemView.findViewById(R.id.likes)
        val replyBtn: TextView = itemView.findViewById(R.id.replyBtn)
        val upLiked: TextView = itemView.findViewById(R.id.upLiked)
        val imageCount: TextView = itemView.findViewById(R.id.imageCount)
        val item_reply_delete: TextView = itemView.findViewById(R.id.item_reply_delete)
        val item_reply_translate: ImageView = itemView.findViewById(R.id.item_reply_translate)
        val replyTranslation: TextView = itemView.findViewById(R.id.replyTranslation)
        val childReplyCard: LinearLayout = itemView.findViewById(R.id.repliesCard)
        val imageCard: ImageView = itemView.findViewById(R.id.imageCard)
        var lastAvatarUrl: String? = null
        var lastImageUrl: String? = null

        init {
            // 玻璃质感：楼中楼预览框与「UP主觉得很赞」标签原是写死 #dd262626 的 shape，换成玻璃面板（只在建 holder 时做一次）
            if (GlassStyle.isEnabled()) {
                childReplyCard.background = GlassStyle.panelBackground(itemView.context)
                upLiked.background = GlassStyle.panelBackground(itemView.context)
            }
        }
    }

    class WriteReply(@NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val write_reply: MaterialButton = itemView.findViewById(R.id.write_reply)
        val sort: MaterialButton = itemView.findViewById(R.id.sort)
        val count_label: TextView = itemView.findViewById(R.id.count_label)
        val mode_hint: TextView = itemView.findViewById(R.id.mode_hint)
    }
}
