package com.RobinNotBad.BiliClient.activity.message

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.user.info.UserInfoActivity
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions

/**
 * 私信聊天页 ViewPager 第 1 页：用户圆角卡片（26.12.12）。
 *
 * 头像居左，右侧名字大字 + 性别 + 简介（个性签名），下面三个操作：消息免打扰 / 置顶聊天 /
 * 举报（私有门面）。与视频详情页「左滑切评论」同一套 ViewPager 机制，手指跟手整页横移。
 *
 * 置顶 / 免打扰状态由宿主会话列表带进来；性别 / 简介现拉 `UserInfoApi.getUserInfo`
 * （保密 / 空则对应行隐藏）。改了状态通过 [onChanged] 让宿主往上传，返回会话列表时重拉。
 */
class PrivateUserCardFragment : Fragment() {

    interface Host {
        fun cardUid(): Long
        fun cardName(): String
        fun cardAvatar(): String
        fun cardTop(): Boolean
        fun cardDnd(): Boolean
        fun cardSessionType(): Int
        fun onCardChanged()
    }

    private fun host(): Host = requireActivity() as Host

    private var uid: Long = 0L
    private var name: String = ""
    private var avatar: String = ""
    private var sessionType: Int = PrivateMsgApi.SESSION_TYPE_USER
    private var isTop = false
    private var isDnd = false

    private lateinit var avatarView: ImageView
    private lateinit var nameView: TextView
    private lateinit var sexView: TextView
    private lateinit var signView: TextView
    private lateinit var dndBtn: TextView
    private lateinit var topBtn: TextView

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_private_user_card, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        uid = host().cardUid()
        name = host().cardName()
        avatar = host().cardAvatar()
        sessionType = host().cardSessionType()
        isTop = host().cardTop()
        isDnd = host().cardDnd()

        avatarView = view.findViewById(R.id.chat_user_avatar)
        nameView = view.findViewById(R.id.chat_user_name)
        sexView = view.findViewById(R.id.chat_user_sex)
        signView = view.findViewById(R.id.chat_user_sign)
        dndBtn = view.findViewById(R.id.chat_user_dnd)
        topBtn = view.findViewById(R.id.chat_user_top)
        val reportBtn = view.findViewById<TextView>(R.id.chat_user_report)
        val cardView = view.findViewById<View>(R.id.chat_user_card)

        nameView.text = name.ifEmpty { getString(R.string.text_private_session_card_name) }
        bindAvatar(avatar)
        repaintButtons()
        sexView.visibility = View.GONE
        signView.visibility = View.GONE

        if (uid > 0L) loadUserBrief()

        dndBtn.setOnClickListener { toggleDnd() }
        topBtn.setOnClickListener { toggleTop() }

        // 举报：私有门面。公开构建标签为 null，按钮保持 gone
        val reportLabel = OptionalFeatures.userReportLabel(requireContext())
        if (reportLabel != null) {
            reportBtn.text = reportLabel
            reportBtn.visibility = View.VISIBLE
            reportBtn.setOnClickListener { OptionalFeatures.userReport(requireContext(), uid) }
        }

        if (uid <= 0L) {
            dndBtn.isEnabled = false
            topBtn.isEnabled = false
            reportBtn.isEnabled = false
        } else {
            // 26.12.14：点卡片进这个人的主页。系统 / 粉丝团会话本来就拿不到这一页
            // （PrivateMsgActivity 只给真实用户会话加第 1 页），这里再按 uid 兜一次：
            // 拿不到 mid 时保持不可点，免得点下去只有水波纹、没有任何反应。
            // 只在 View 上挂 OnClickListener，不接管触摸事件，ViewPager 的左右滑不受影响。
            cardView.isClickable = true
            cardView.isFocusable = true
            cardView.setOnClickListener {
                startActivity(
                    Intent(requireContext(), UserInfoActivity::class.java)
                        .putExtra("mid", uid)
                )
            }
        }
    }

    private fun repaintButtons() {
        dndBtn.text = getString(
            if (isDnd) R.string.text_chat_user_dnd_off else R.string.text_chat_user_dnd_on
        )
        topBtn.text = getString(
            if (isTop) R.string.text_chat_user_top_off else R.string.text_chat_user_top_on
        )
    }

    private fun bindAvatar(url: String) {
        if (url.isEmpty()) {
            avatarView.setImageResource(R.mipmap.akari)
            return
        }
        GlideUtil.with(avatarView).asDrawable().load(GlideUtil.url(url))
            .apply(GlideUtil.thumbOptionsCover(avatarView))
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .apply(GlideUtil.withPlaceholder(requireContext(), R.mipmap.akari))
            .apply(RequestOptions.circleCropTransform())
            .into(avatarView)
    }

    /** 性别 + 简介现拉：一次 get_userInfo 拿齐签名与性别。失败只让那两行继续隐藏。 */
    private fun loadUserBrief() {
        CenterThreadPool.run {
            val user: UserInfo? = try {
                UserInfoApi.getUserInfo(uid)
            } catch (e: Exception) {
                Logu.w("PrivateUserCardFragment", "加载用户名片失败：" + e.message)
                null
            }
            if (user == null) return@run
            activity?.runOnUiThread {
                if (!isAdded || isDetached) return@runOnUiThread
                if (user.name.isNotEmpty()) {
                    name = user.name
                    nameView.text = name
                }
                if (user.avatar.isNotEmpty()) {
                    avatar = user.avatar
                    bindAvatar(avatar)
                }
                val sex = user.displaySex()
                if (sex.isNotEmpty()) {
                    sexView.text = getString(R.string.social_user_sex_format, sex)
                    sexView.visibility = View.VISIBLE
                }
                val sign = user.sign.orEmpty().trim()
                if (sign.isNotEmpty()) {
                    signView.text = sign
                    signView.visibility = View.VISIBLE
                }
            }
        }
    }

    /** 置顶 / 免打扰请求在路上的闸：两个按钮各自连点都会发重复请求，改完本地状态还可能互相覆盖。 */
    private var toggleBusy = false

    private fun toggleDnd() {
        if (toggleBusy) return
        toggleBusy = true
        val next = !isDnd
        val ownUid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        CenterThreadPool.run {
            try {
                val code = PrivateMsgApi.setMsgDnd(ownUid, uid, next)
                activity?.runOnUiThread {
                    toggleBusy = false
                    if (!isAdded || isDetached) return@runOnUiThread
                    if (code == 0) {
                        isDnd = next
                        repaintButtons()
                        host().onCardChanged()
                        MsgUtil.showMsg(getString(if (next) R.string.msg_chat_user_dnd_on else R.string.msg_chat_user_dnd_off))
                    } else showError(code)
                }
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    toggleBusy = false
                    if (isAdded) MsgUtil.err(e)
                }
            }
        }
    }

    private fun toggleTop() {
        if (toggleBusy) return
        toggleBusy = true
        val next = !isTop
        CenterThreadPool.run {
            try {
                val code = PrivateMsgApi.setSessionTop(uid, sessionType, next)
                activity?.runOnUiThread {
                    toggleBusy = false
                    if (!isAdded || isDetached) return@runOnUiThread
                    if (code == 0) {
                        isTop = next
                        repaintButtons()
                        host().onCardChanged()
                        MsgUtil.showMsg(getString(if (next) R.string.msg_chat_user_top_on else R.string.msg_chat_user_top_off))
                    } else showError(code)
                }
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    toggleBusy = false
                    if (isAdded) MsgUtil.err(e)
                }
            }
        }
    }

    private fun showError(code: Int) {
        val error = PrivateMsgApi.sessionErrorMsg(code)
        MsgUtil.showMsg(error.ifEmpty { getString(R.string.msg_chat_user_failed) })
    }
}
