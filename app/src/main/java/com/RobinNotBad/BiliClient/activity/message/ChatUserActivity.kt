package com.RobinNotBad.BiliClient.activity.message

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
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
 * 从私信聊天页左滑进入的「用户简略页」（26.12.12）。
 *
 * 一张长方形圆角的 MaterialCardView：头像 + 昵称 + 性别 + 简介（个性签名）。
 * 卡片下面三个操作：消息免打扰、置顶聊天、（私有构建才有）举报。
 *
 * 状态口径：
 * - 置顶 / 免打扰的当前值由会话列表经聊天页一路带进来（[EXTRA_TOP] / [EXTRA_DND]），
 *   不额外发请求；聊天页不是从会话列表进来时按 false 兜底。
 * - 头像 / 昵称优先用进页面时带的 [EXTRA_AVATAR] / [EXTRA_NAME]；性别和简介必须现拉，
 *   所以无论带没带都会后台走一次 `getUserInfo`（card + 公告 + 空间信息），失败时性别/简介
 *   两行隐藏、头像昵称退回传入值或占位，不打扰用户。
 * - 举报走 [OptionalFeatures.userReportLabel] 门面：公开构建返回 null，按钮保持 gone，
 *   公开包与引入前完全一致（红线：举报用户接口属私有实现，公开侧一行都不写）。
 *
 * 每次改动成功都 setResult(RESULT_OK) 让聊天页往上传一层，最终由会话列表重拉刷新。
 */
class ChatUserActivity : BaseActivity() {

    companion object {
        const val EXTRA_UID = "uid"
        const val EXTRA_NAME = "name"
        const val EXTRA_AVATAR = "avatar"
        const val EXTRA_TOP = "top"
        const val EXTRA_DND = "dnd"
        const val EXTRA_SESSION_TYPE = "session_type"

        /** 从聊天页打开本页；[name]/[avatar] 由调用方尽量带上，减少一次请求。 */
        fun intentFor(
            context: Context,
            uid: Long,
            name: String,
            avatar: String,
            top: Boolean,
            dnd: Boolean,
            sessionType: Int
        ): Intent = Intent(context, ChatUserActivity::class.java)
            .putExtra(EXTRA_UID, uid)
            .putExtra(EXTRA_NAME, name)
            .putExtra(EXTRA_AVATAR, avatar)
            .putExtra(EXTRA_TOP, top)
            .putExtra(EXTRA_DND, dnd)
            .putExtra(EXTRA_SESSION_TYPE, sessionType)
    }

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uid = intent.getLongExtra(EXTRA_UID, 0L)
        name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        avatar = intent.getStringExtra(EXTRA_AVATAR).orEmpty()
        readStateFromIntent()
        sessionType = intent.getIntExtra(EXTRA_SESSION_TYPE, PrivateMsgApi.SESSION_TYPE_USER)

        setContentView(R.layout.activity_chat_user)
        setPageName(name.ifEmpty { getString(R.string.text_chat_user_title) })

        avatarView = findViewById(R.id.chat_user_avatar)
        nameView = findViewById(R.id.chat_user_name)
        sexView = findViewById(R.id.chat_user_sex)
        signView = findViewById(R.id.chat_user_sign)
        dndBtn = findViewById(R.id.chat_user_dnd)
        topBtn = findViewById(R.id.chat_user_top)
        val reportBtn = findViewById<TextView>(R.id.chat_user_report)

        nameView.text = name.ifEmpty { getString(R.string.text_private_session_card_name) }
        bindAvatar(avatar)
        repaintButtons()
        // 性别 / 简介必须先隐藏：接口回来前不摆一个假的「保密 / 没有简介」
        sexView.visibility = View.GONE
        signView.visibility = View.GONE

        // 性别 + 简介必须现拉；头像昵称即使带进来了也一并让这次请求刷新成权威值
        if (uid > 0L) loadUserBrief()

        dndBtn.setOnClickListener { toggleDnd() }
        topBtn.setOnClickListener { toggleTop() }

        // 举报：私有门面。公开构建标签为 null，按钮保持 gone——公开包不显示这一项。
        val reportLabel = OptionalFeatures.userReportLabel(this)
        if (reportLabel != null) {
            reportBtn.text = reportLabel
            reportBtn.visibility = View.VISIBLE
            reportBtn.setOnClickListener { OptionalFeatures.userReport(this, uid) }
        }

        // uid 缺失时禁用三个操作，避免拿 0 去调接口
        if (uid <= 0L) {
            dndBtn.isEnabled = false
            topBtn.isEnabled = false
            reportBtn.isEnabled = false
        }
    }

    override fun onBackPressed() {
        super.onBackPressed()
        // 返回聊天页：整页向右滑出（与进入动画配对，26.12.12）
        overridePendingTransition(0, R.anim.anim_activity_out_right)
    }

    private fun readStateFromIntent() {
        isTop = intent.getBooleanExtra(EXTRA_TOP, false)
        isDnd = intent.getBooleanExtra(EXTRA_DND, false)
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
            .apply(GlideUtil.withPlaceholder(this, R.mipmap.akari))
            .apply(RequestOptions.circleCropTransform())
            .into(avatarView)
    }

    /**
     * 拉完整名片：`getUserInfo` 一次拿齐头像 / 昵称 / 签名（简介）/ 性别。
     *
     * 比 `getUsersInfo` 多两个请求（公告 + 空间信息），但性别只在 acc/info 里、简介只在 card 里，
     * 要同时显示这两项就没有更轻的公开接口。失败只让性别 / 简介两行继续隐藏。
     */
    private fun loadUserBrief() {
        CenterThreadPool.run {
            val user: UserInfo? = try {
                UserInfoApi.getUserInfo(uid)
            } catch (e: Exception) {
                Logu.w("ChatUserActivity", "加载用户名片失败：" + e.message)
                null
            }
            if (user == null) return@run
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (user.name.isNotEmpty()) {
                    name = user.name
                    nameView.text = name
                    setPageName(name)
                }
                if (user.avatar.isNotEmpty()) {
                    avatar = user.avatar
                    bindAvatar(avatar)
                }
                // 性别：保密 / 空串时 displaySex() 返回空，整行隐藏
                val sex = user.displaySex()
                if (sex.isNotEmpty()) {
                    sexView.text = getString(R.string.social_user_sex_format, sex)
                    sexView.visibility = View.VISIBLE
                }
                // 简介 = 个性签名；空串时隐藏，不摆假的「这个人很懒」
                val sign = user.sign.orEmpty().trim()
                if (sign.isNotEmpty()) {
                    signView.text = sign
                    signView.visibility = View.VISIBLE
                }
            }
        }
    }

    /** 免打扰：set_msg_dnd 用自己的 mid + 对方 mid；成功就翻本地状态并回传刷新。 */
    private fun toggleDnd() {
        val next = !isDnd
        val ownUid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        CenterThreadPool.run {
            try {
                val code = PrivateMsgApi.setMsgDnd(ownUid, uid, next)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (code == 0) {
                        isDnd = next
                        repaintButtons()
                        markChanged()
                        MsgUtil.showMsg(
                            getString(if (next) R.string.msg_chat_user_dnd_on else R.string.msg_chat_user_dnd_off)
                        )
                    } else {
                        showError(code)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { if (!isFinishing && !isDestroyed) MsgUtil.err(e) }
            }
        }
    }

    /** 置顶：set_top 带会话自己的 session_type；成功就翻本地状态并回传刷新。 */
    private fun toggleTop() {
        val next = !isTop
        CenterThreadPool.run {
            try {
                val code = PrivateMsgApi.setSessionTop(uid, sessionType, next)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (code == 0) {
                        isTop = next
                        repaintButtons()
                        markChanged()
                        MsgUtil.showMsg(
                            getString(if (next) R.string.msg_chat_user_top_on else R.string.msg_chat_user_top_off)
                        )
                    } else {
                        showError(code)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { if (!isFinishing && !isDestroyed) MsgUtil.err(e) }
            }
        }
    }

    private fun showError(code: Int) {
        val error = PrivateMsgApi.sessionErrorMsg(code)
        MsgUtil.showMsg(error.ifEmpty { getString(R.string.msg_chat_user_failed) })
    }

    /** 改过就回 RESULT_OK：聊天页收到后往上传，会话列表按服务端状态重拉。 */
    private fun markChanged() {
        setResult(RESULT_OK)
    }
}
