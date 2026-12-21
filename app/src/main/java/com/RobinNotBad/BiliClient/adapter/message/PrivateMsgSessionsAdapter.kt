package com.RobinNotBad.BiliClient.adapter.message

import com.RobinNotBad.BiliClient.util.UiText

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.message.PrivateMsgActivity
import com.RobinNotBad.BiliClient.model.PrivateMessage
import com.RobinNotBad.BiliClient.model.PrivateMsgSession
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.ui.widget.MarqueeTextView
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TimeUtil
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import org.json.JSONException
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle

class PrivateMsgSessionsAdapter(
    val context: Context,
    val sessionsList: ArrayList<PrivateMsgSession>,
    val userMap: HashMap<Long, UserInfo>?,
    /**
     * 选中回调（反馈 #133「把视频发给好友」）。
     *
     * 非 null 时这是「选好友」模式：点条目把选中结果交给调用方，而不是进会话页，
     * 长按也不做任何事（这里只是挑个人）。
     * 必须放在 [onOpenSession] 之前——它是尾随 lambda 的绑定位，挪到后面会让
     * 现有的 `PrivateMsgSessionsAdapter(ctx, list, map) { … }` 调用点静默绑错参数。
     */
    private val onSessionClick: ((PrivateMsgSession) -> Unit)? = null,
    /**
     * 打开会话页的回调（反馈 #166）。为 null 时退回 `context.startActivity`。
     * 传整条会话而不是 uid：系统会话（26.11.20）没有真实 mid，页面要用它自带的名字做标题。
     * 消息页传进来是为了拿到「发过私信」的结果，好把刚聊过的会话刷到最上面。
     * 必须放在 [sessionMenuHost] 之前——尾随 lambda 绑的是最后一个参数，插到后面会让
     * 现有 `PrivateMsgSessionsAdapter(ctx, list, map) { … }` 调用点静默绑错。
     */
    private val onOpenSession: ((PrivateMsgSession) -> Unit)? = null,
    /**
     * 长按菜单的宿主回调（可选功能；只有私有构建里菜单才会真的弹出来）。
     *
     * 为 null 时不给菜单：列表重拉、开页并接住返回结果这些能力都在宿主 Activity 上，
     * 没有宿主就别弹一个「点了没反应」的菜单。
     */
    private val sessionMenuHost: OptionalFeatures.ChatSessionMenuHost? = null
) : RecyclerView.Adapter<PrivateMsgSessionsAdapter.PrivateMsgSessionsHolder>() {

    private val badgeCornerRadius: Float = 6f * context.resources.displayMetrics.density

    companion object {
        private const val BADGE_TEXT_DARK = 0xFF1A1A1A.toInt()

        // 角标底色取当前主题的主色。写成 getter 而不是 val 快照：换主题时 ColorScheme 会重算色表，
        // 快照会一直留着旧色（26.11.19 那批主题化改动里同类问题踩过一次）。
        private val BADGE_BG_COLOR: Int get() = ColorScheme.PRIMARY

        /** 未读数文案：超过 99 显示 99+，避免角标在手表小头像上撑得过宽。 */
        internal fun formatUnreadCount(unread: Int): String =
            if (unread > 99) "99+" else unread.toString()

        /** 根据角标底色亮度挑深/浅文字色：B站粉等亮底用深字，蓝/紫等暗底用白字。 */
        private fun badgeTextColorFor(bgColor: Int): Int =
            if (ColorUtils.calculateLuminance(bgColor) >= 0.25) BADGE_TEXT_DARK else Color.WHITE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PrivateMsgSessionsHolder {
        // 反馈 #295：改用会话列表自己的布局（昵称右侧多一个时间）。
        // 共用 cell_user_list 仍留给关注/粉丝/搜索/分组四处，没动。
        val view = LayoutInflater.from(context).inflate(R.layout.cell_private_session, parent, false)
        // 玻璃质感：本 cell 是单层 FrameLayout + 写死的 bg_card_rounded（不透明 shape），
        // 不读 materialCardViewStyle，主题覆盖层够不着 → 建 holder 时换成玻璃面板（关闭时不动）。
        // 消息页「私信列表」与「选好友」页共用这个适配器，两处一并生效。
        GlassStyle.applyCardBackground(view)
        return PrivateMsgSessionsHolder(view)
    }

    override fun onBindViewHolder(holder: PrivateMsgSessionsHolder, position: Int) {
        if (position < 0 || position >= sessionsList.size)
            return
        val msgContent = sessionsList[position] ?: return

        try {
            if (msgContent.content != null)
                when (msgContent.contentType) {
                    PrivateMessage.TYPE_TEXT -> {
                        holder.contentText.text = msgContent.content.getString("content")
                    }
                    PrivateMessage.TYPE_PIC -> {
                        holder.contentText.text = UiText.of("[图片消息]")
                    }
                    PrivateMessage.TYPE_VIDEO, PrivateMessage.TYPE_PIC_CARD, PrivateMessage.TYPE_NOMAL_CARD -> {
                        holder.contentText.text = msgContent.content.getString("title")
                    }
                    PrivateMessage.TYPE_TEXT_WITH_VIDEO -> {
                        holder.contentText.text = msgContent.content.getString("reply_content")
                    }
                    PrivateMessage.TYPE_RETRACT -> {
                        holder.contentText.text = UiText.of("[撤回消息]")
                    }
                    else -> {
                        holder.contentText.text = ""
                    }
                }
            else
                holder.contentText.text = ""

            holder.contentText.ellipsize = TextUtils.TruncateAt.END

            // 会话时间（反馈 #295）：session_ts 是微秒，formatSessionMicros 内部换算成毫秒。
            // 拿不到时间戳就整块隐藏——显示成 1970 比不显示更糟。
            val timeLabel = TimeUtil.formatSessionMicros(msgContent.sessionTs)
            holder.timeText.text = timeLabel
            holder.timeText.visibility = if (timeLabel.isEmpty()) View.GONE else View.VISIBLE

            // 名字/头像的来源：系统会话（UP主小助手 / 系统通知 / 客服…）的 talker_id 是服务端合成的
            // id，查 user/cards 查不到，只能用会话自带的 account_info（26.11.20 放开系统会话时补的）
            val isSystem = msgContent.isSystem()
            // 粉丝团会话（26.11.23）：talker_id 是粉丝团 id，user/cards 查不到，
            // 名字头像都来自会话自带的 group_name / group_cover
            val isGroup = msgContent.isFanGroup()
            val user = if (isSystem || isGroup) null else userMap?.get(msgContent.talkerUid)
            val baseName = when {
                isSystem -> msgContent.accountName.ifEmpty { UiText.of("B站官方消息") }
                isGroup -> msgContent.groupName.ifEmpty { UiText.of("应援团") }
                user != null -> user.name
                // 普通会话但没查到用户信息：留空，别把上一条的名字留在复用的 View 上
                else -> ""
            }
            // 置顶态没有布尔字段，靠 top_ts 是否非零判断
            val displayName = buildString {
                if (msgContent.isTop()) append("[置顶] ")
                append(baseName)
                // 免打扰标记放在名字后面：手表上名字行是单行省略，标记在后才不至于把名字挤没
                if (msgContent.isDnd()) {
                    append(' ')
                    append(UiText.of("[免打扰]"))
                }
            }
            // 系统会话的未读记在 biz_msg_unread_count 里，只看 unread 的话永远显示 0 条未读
            val unread = msgContent.unreadTotal()
            holder.nameText.text = displayName
            // 名字跑马灯（反馈 #490）：名字从「和时间抢一行」改成独占一行后，长名字仍可能超出，
            // 这里按条目绑定时当前的开关再定一次——关掉就回落省略号，仍受全局「文字跑马灯」约束。
            holder.nameText.setMarqueeEnabled(
                SharedPreferencesUtil.getBoolean(
                    SharedPreferencesUtil.PRIVATE_MSG_NAME_MARQUEE, true
                )
            )
            // 未读消息数角标：压在头像右上角，受「私信未读标记」开关控制（默认开启）。
            val showBadge = unread > 0 && SharedPreferencesUtil.getBoolean(
                SharedPreferencesUtil.PRIVATE_MSG_UNREAD_BADGE_ENABLE, true
            )
            bindUnreadBadge(holder.badgeText, if (showBadge) unread else 0)

            val avatarUrl = when {
                isSystem -> msgContent.accountAvatar
                isGroup -> msgContent.groupCover
                else -> user?.avatar
            }
            if (avatarUrl.isNullOrEmpty()) {
                // 没有头像时也要把占位图塞回去：否则复用的 View 会继续显示上一条会话的头像
                holder.avatarView.setImageDrawable(GlideUtil.placeholderDrawable(holder.avatarView.context, R.mipmap.akari))
            } else {
                GlideUtil.with(holder.avatarView).asDrawable().load(GlideUtil.url(avatarUrl))
                    .apply(GlideUtil.thumbOptionsCover(holder.avatarView))
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .apply(GlideUtil.withPlaceholder(holder.avatarView.context, R.mipmap.akari))
                    .apply(RequestOptions.circleCropTransform())
                    .into(holder.avatarView)
            }

            holder.itemView.setOnClickListener {
                // 选好友模式：只把结果交回调用方，不进会话页（反馈 #133）
                val pick = onSessionClick
                if (pick != null) {
                    pick(msgContent)
                } else {
                    val open = onOpenSession
                    if (open != null) open(msgContent)
                    else {
                        val intent = Intent(context, PrivateMsgActivity::class.java)
                        intent.putExtra("uid", msgContent.talkerUid)
                        intent.putExtra(PrivateMsgActivity.EXTRA_MAX_SEQNO, msgContent.maxSeqno)
                        intent.putExtra(PrivateMsgActivity.EXTRA_SESSION_TYPE, msgContent.sessionType)
                        // 系统会话的标题只能用会话自带的账号名（没有真实 mid 可查）
                        if (isSystem) intent.putExtra(PrivateMsgActivity.EXTRA_SYSTEM_NAME, msgContent.accountName)
                        else if (isGroup) intent.putExtra(PrivateMsgActivity.EXTRA_SESSION_NAME, msgContent.groupName)
                        context.startActivity(intent)
                    }
                }
            }
            holder.itemView.setOnLongClickListener {
                // 选好友模式下不做长按处理：对「挑个人发消息」没有意义。
                // 长按动作本身是可选功能：门面为空（公开构建）时这里恒为 false，
                // 长按事件原样放回去，列表行为与没有该功能的版本一致。
                if (onSessionClick != null) false
                else OptionalFeatures.showChatSessionMenu(context, msgContent, sessionMenuHost)
            }
        } catch (err: JSONException) {
            Log.e("PrivateMsgUserAdapter", err.toString())
        }
    }

    /**
     * 绑定头像右上角的未读消息数角标。
     *
     * 底色在代码里画而不写成 drawable 资源：它要取当前主题的主色 ColorScheme.PRIMARY，
     * 文字色按底色亮度自动取深色或白色；圆角用 6dp 圆角方块，与消息页视觉样式一致。
     * 每次绑定新画一个 GradientDrawable：只在绑定时用、不在绘制路径上（同 ThemeTint 的做法）。
     */
    private fun bindUnreadBadge(badge: TextView, unread: Int) {
        if (unread <= 0) {
            // GONE 而不是 INVISIBLE：没有未读或开关关闭时不占位
            badge.visibility = View.GONE
            return
        }
        val bgColor = BADGE_BG_COLOR
        badge.text = formatUnreadCount(unread)
        badge.setTextColor(badgeTextColorFor(bgColor))
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = badgeCornerRadius
            setColor(bgColor)
        }
        badge.visibility = View.VISIBLE
    }

    override fun getItemCount(): Int {
        return sessionsList.size
    }

    /**
     * 追加一页会话（反馈 #166 上拉加载更多）。
     *
     * 只往后加、不重排已有条目：整表替换会把已显示的项全部重绑一次，滚动位置和图片都要重来一遍。
     * 排序交给调用方先对新页单独做完再调这里，跨页的全局顺序不会因此变化。
     */
    fun appendSessions(more: List<PrivateMsgSession>) {
        if (more.isEmpty()) return
        val start = sessionsList.size
        sessionsList.addAll(more)
        notifyItemRangeInserted(start, more.size)
    }

    class PrivateMsgSessionsHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        lateinit var avatarView: ImageView
        /** 名字用 MarqueeTextView（反馈 #490）：名字独占一行后长名字走跑马灯，见绑定处的 setMarqueeEnabled。 */
        lateinit var nameText: MarqueeTextView
        lateinit var contentText: TextView
        lateinit var timeText: TextView
        lateinit var badgeText: TextView

        init {
            avatarView = itemView.findViewById(R.id.userAvatar)
            nameText = itemView.findViewById(R.id.userName)
            contentText = itemView.findViewById(R.id.userDesc)
            timeText = itemView.findViewById(R.id.sessionTime)
            badgeText = itemView.findViewById(R.id.unreadBadge)
        }
    }
}
