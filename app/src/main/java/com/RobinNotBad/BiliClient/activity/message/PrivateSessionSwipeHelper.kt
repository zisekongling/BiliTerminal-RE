package com.RobinNotBad.BiliClient.activity.message

import android.content.Context
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.message.PrivateMsgSessionsAdapter
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.model.PrivateMsgSession
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions

/**
 * 私信会话「右滑显示用户卡片」手势（26.12.12，用户要求）。
 *
 * 只对**真实用户会话**生效：系统会话（UP主小助手等）与粉丝团会话的置顶 / 免打扰 / 主页接口
 * 都只支持用户会话（见 PrivateMsgSessionsAdapter.showSessionMenu 的同类判断），不给右滑。
 *
 * <h3>为什么用 ItemTouchHelper 而不是自己接 RecyclerView 的触摸</h3>
 * 消息页的 RecyclerView 嵌在 NestedScrollView 里，横向手势交给 ItemTouchHelper 最稳——
 * 它只吃横向滑动（[makeMovementFlags] 只给 [ItemTouchHelper.RIGHT]），竖向滚动不受影响。
 * `swipeThreshold` 设小一点（0.35），手表上短距离一划就能出卡片。
 *
 * <h3>卡片数据从哪来</h3>
 * 会话列表页已经把用户名片批量查好放进 userMap（头像 / 昵称 / 签名 / 粉丝 / 关注），
 * 这里直接读，**不另发请求**。查不到用户资料时退回会话自带的名字与占位头像。
 *
 * <h3>三个操作</h3>
 * - 免打扰 / 置顶：复用 [PrivateMsgApi.setMsgDnd] / [PrivateMsgApi.setSessionTop]（公开快照有写接口）；
 * - 举报：走 [OptionalFeatures.userReport] 门面——举报用户的接口结论来自逆向，按仓库红线属私有功能，
 *   公开构建里 [OptionalFeatures.userReportLabel] 返回 null，这一项不显示。
 *
 * 操作成功后回调 [onChanged] 让消息页按服务端状态重拉一次列表。
 */
class PrivateSessionSwipeHelper(
    private val context: Context,
    private val sessions: () -> List<PrivateMsgSession>,
    private val userOf: (Long) -> UserInfo?,
    private val onChanged: () -> Unit
) {

    /** 挂到会话 RecyclerView；返回 ItemTouchHelper 供页面持有（通常不用）。 */
    fun attachTo(recyclerView: RecyclerView): ItemTouchHelper {
        val helper = ItemTouchHelper(callback)
        helper.attachToRecyclerView(recyclerView)
        return helper
    }

    private val callback = object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.RIGHT) {
        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder
        ): Boolean = false

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            val position = viewHolder.adapterPosition
            val session = if (position == RecyclerView.NO_POSITION) null
            else sessions().getOrNull(position)
            // 右滑只是「呼出卡片」，不是删除：ItemTouchHelper 默认会把条目划走并保持位移，
            // 这里通知重绑把它放回原位（否则那条会话会空着或错位，像被删了一样）。
            if (position != RecyclerView.NO_POSITION) {
                viewHolder.bindingAdapter?.notifyItemChanged(position)
            }
            if (session == null) return
            // 只真实用户会话：系统 / 粉丝团不响应右滑（getSwipeDirs 已拦，这里再保一层）
            if (session.isSystem || session.isFanGroup) return
            showUserCard(session)
        }

        override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 0.35f

        /**
         * 只有真实用户会话可划。返回 0 等于这一项不响应右滑——
         * 避免系统会话被划走半截又弹回、看着像卡住。
         */
        override fun getSwipeDirs(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder
        ): Int {
            val position = viewHolder.adapterPosition
            val session = if (position == RecyclerView.NO_POSITION) null
            else sessions().getOrNull(position)
            return if (session != null && !session.isSystem && !session.isFanGroup)
                ItemTouchHelper.RIGHT else 0
        }
    }

    /**
     * 弹用户卡片 + 三个操作。
     *
     * 条目顺序：免打扰开关、置顶开关、（私有构建才有的）举报。举报文案来自门面，
     * 公开构建返回 null 就不加这一项——公开包与引入前完全一致。
     */
    private fun showUserCard(session: PrivateMsgSession) {
        val user = userOf(session.talkerUid)
        val name = user?.name?.takeIf { it.isNotEmpty() }
            ?: session.sessionName().ifEmpty { context.getString(R.string.text_private_session_card_name) }

        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        labels.add(if (session.isDnd) UiText.of("取消免打扰") else UiText.of("消息免打扰"))
        actions.add { toggleDnd(session) }
        labels.add(if (session.isTop) UiText.of("取消置顶") else UiText.of("置顶聊天"))
        actions.add { toggleTop(session) }
        // 举报：私有门面。公开构建标签为 null，这一项不出现。
        val reportLabel = OptionalFeatures.userReportLabel(context)
        if (reportLabel != null) {
            labels.add(reportLabel)
            actions.add { OptionalFeatures.userReport(context, session.talkerUid) }
        }

        val avatarUrl = user?.avatar.orEmpty()
        val sign = user?.sign.orEmpty()
        val fans = user?.fans ?: 0
        val following = user?.following ?: 0
        TerminalDialog.menuWithHeader(
            context = context,
            title = name,
            headerLayout = R.layout.dialog_private_user_card,
            items = labels,
            onBindHeader = { header ->
                val avatar = header.findViewById<ImageView>(R.id.card_avatar)
                if (avatarUrl.isEmpty()) {
                    avatar.setImageResource(R.mipmap.akari)
                } else {
                    GlideUtil.with(avatar).asDrawable().load(GlideUtil.url(avatarUrl))
                        .apply(GlideUtil.thumbOptionsCover(avatar))
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .apply(GlideUtil.withPlaceholder(context, R.mipmap.akari))
                        .apply(RequestOptions.circleCropTransform())
                        .into(avatar)
                }
                header.findViewById<TextView>(R.id.card_name).text = name
                val signView = header.findViewById<TextView>(R.id.card_sign)
                signView.text = sign.ifEmpty { context.getString(R.string.text_private_session_card_no_sign) }
                header.findViewById<TextView>(R.id.card_counts).text =
                    context.getString(R.string.text_private_session_card_counts_fmt, fans, following)
            },
            onPick = { index -> actions.getOrNull(index)?.invoke() }
        ).show()
    }

    /** 免打扰：set_msg_dnd 用自己的 mid + 对方 mid；成功后回调整表重拉。 */
    private fun toggleDnd(session: PrivateMsgSession) {
        val dnd = !session.isDnd
        val ownUid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        CenterThreadPool.run {
            try {
                val code = PrivateMsgApi.setMsgDnd(ownUid, session.talkerUid, dnd)
                CenterThreadPool.runOnUiThread {
                    if (code == 0) {
                        MsgUtil.showMsg(
                            if (dnd) UiText.of("已开启免打扰") else UiText.of("已取消免打扰")
                        )
                        onChanged()
                    } else {
                        MsgUtil.showMsg(PrivateMsgApi.sessionErrorMsg(code))
                    }
                }
            } catch (e: Exception) {
                CenterThreadPool.runOnUiThread { MsgUtil.err(e) }
            }
        }
    }

    /** 置顶：set_top 带会话自己的 session_type；成功后回调整表重拉（顺序会变）。 */
    private fun toggleTop(session: PrivateMsgSession) {
        val top = !session.isTop
        CenterThreadPool.run {
            try {
                val code = PrivateMsgApi.setSessionTop(session.talkerUid, session.sessionType, top)
                CenterThreadPool.runOnUiThread {
                    val error = PrivateMsgApi.sessionErrorMsg(code)
                    if (error.isEmpty()) {
                        MsgUtil.showMsg(if (top) UiText.of("已置顶") else UiText.of("已取消置顶"))
                        onChanged()
                    } else {
                        MsgUtil.showMsg(error)
                    }
                }
            } catch (e: Exception) {
                CenterThreadPool.runOnUiThread { MsgUtil.err(e) }
            }
        }
    }
}
