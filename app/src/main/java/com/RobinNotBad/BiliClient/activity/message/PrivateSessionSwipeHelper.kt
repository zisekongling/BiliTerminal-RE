package com.RobinNotBad.BiliClient.activity.message

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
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
import kotlin.math.abs

/**
 * 私信会话「右滑显示用户卡片」手势（26.12.12，用户要求；同日修复「划不动」）。
 *
 * <h3>为什么不用 ItemTouchHelper</h3>
 * 会话列表嵌在 `SwipeRefreshLayout → RotaryNestedScrollView → RecyclerView` 里。
 * `ItemTouchHelper` 要先收到若干 ACTION_MOVE 才能判定 swipe，但外层 `NestedScrollView`
 * 常在手表那点斜向滑动里先按纵向滚动拦截掉事件，swipe 永远触发不了（用户反馈「划不动」）。
 * 这里改用项目里已验证可用的方案（同 `SwipePageLayout`）：在 [onInterceptTouchEvent] 判定为
 * 明确右滑的那一刻立刻 `requestDisallowInterceptTouchEvent(true)` 让父容器放行，
 * 事件直接被本 listener 消费弹出卡片——不跟手位移，也就不会有条目被划走要复位的问题。
 *
 * <h3>只真实用户会话生效</h3>
 * 系统会话 / 粉丝团会话的置顶 / 免打扰 / 主页接口都只支持用户会话，右滑直接忽略。
 *
 * <h3>卡片数据</h3>
 * 取消息页已有的 `userMap`（头像 / 昵称 / 签名 / 粉丝 / 关注），不额外发请求。
 *
 * <h3>三个操作</h3>
 * 免打扰 / 置顶复用 [PrivateMsgApi.setMsgDnd] / [PrivateMsgApi.setSessionTop]（公开快照有写接口）；
 * 举报走 [OptionalFeatures.userReport] 门面——举报用户接口结论来自逆向，属私有功能，
 * 公开构建里 [OptionalFeatures.userReportLabel] 返回 null，这一项不显示。
 */
class PrivateSessionSwipeHelper(
    private val context: Context,
    private val sessions: () -> List<PrivateMsgSession>,
    private val userOf: (Long) -> UserInfo?,
    private val onChanged: () -> Unit
) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    /** 挂到会话 RecyclerView；一个 listener 即可，lambda 读的是当前 sessionsList / userMap。 */
    fun attachTo(recyclerView: RecyclerView) {
        recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            private var downX = 0f
            private var downY = 0f
            private var decided = false

            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x
                        downY = e.y
                        decided = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (decided) return false
                        val dx = e.x - downX
                        val dy = e.y - downY
                        // 明确向右、且横向位移是纵向的 1.5 倍以上才算右滑（避免竖向滚动误判）。
                        // 阈值用 2×touchSlop，手表上短距离轻扫不触发，减少误触。
                        if (dx > touchSlop * 2 && abs(dx) > abs(dy) * 1.5f) {
                            decided = true
                            val child = rv.findChildViewUnder(e.x, e.y)
                            if (child == null) return false
                            val position = rv.getChildAdapterPosition(child)
                            if (position == RecyclerView.NO_POSITION) return false
                            val session = sessions().getOrNull(position) ?: return false
                            // 系统 / 粉丝团会话不响应；返回 false 把事件交还列表正常滚动
                            if (session.isSystem || session.isFanGroup) return false
                            // 关键：先让父容器（NestedScrollView / SwipeRefreshLayout）放行，
                            // 否则这一 MOVE 之后它们仍会拦截，卡片弹不出来。
                            rv.parent?.requestDisallowInterceptTouchEvent(true)
                            showUserCard(session)
                            // 消费这一串事件：避免松手时 item 的 OnClickListener 又打开会话页
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (decided) {
                            // 这一串手势已被我们消费：松手也吃掉，并放开父容器拦截，
                            // 否则父容器会一直保持 disallow 状态，后续竖向滚动失效。
                            rv.parent?.requestDisallowInterceptTouchEvent(false)
                            decided = false
                            return true
                        }
                    }
                }
                return false
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                // onInterceptTouchEvent 返回 true 后这一串事件已全部归我；onTouchEvent 只是通知，
                // 这里在 UP 时放开父容器拦截（SimpleOnItemTouchListener 的此方法是 Unit，不返回消费结果）。
                if (e.actionMasked == MotionEvent.ACTION_UP ||
                    e.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    rv.parent?.requestDisallowInterceptTouchEvent(false)
                    decided = false
                }
            }
        })
    }

    /**
     * 弹用户卡片 + 三个操作。
     *
     * 顺序：免打扰开关、置顶开关、（私有构建才有的）举报。举报文案来自门面，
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
                header.findViewById<TextView>(R.id.card_sign).text =
                    sign.ifEmpty { context.getString(R.string.text_private_session_card_no_sign) }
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
