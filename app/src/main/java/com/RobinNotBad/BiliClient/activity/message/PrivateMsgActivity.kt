package com.RobinNotBad.BiliClient.activity.message

import android.content.Intent
import android.os.Bundle
import android.util.Log

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.viewpager.widget.ViewPager
import androidx.fragment.app.Fragment

import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.reply.WriteReplyActivity
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

import java.util.ArrayList

/**
 * 私信聊天页（26.12.12）：经典 ViewPager 两页——第 0 页消息列表、第 1 页用户圆角卡片。
 *
 * 与视频详情页「左滑切评论」完全同一套机制：手指跟手整页横移、松手吸附，不再用自定义
 * 手势（此前 SwipePageLayout 跟手会和消息列表竖滚抢手势导致乱抖）。顶栏不随页滑动，
 * 标题随当前页切换（对齐视频详情页）。
 *
 * 会话参数（uid / sessionType / 标题 / 置顶免打扰状态）由消息页带进来；消息逻辑在
 * [PrivateChatFragment]、卡片逻辑在 [PrivateUserCardFragment]，本类只做宿主与结果回传。
 */
class PrivateMsgActivity : BaseActivity(),
    PrivateChatFragment.Host, PrivateUserCardFragment.Host {

    companion object {
        const val EXTRA_SYSTEM_NAME = "system_name"
        const val EXTRA_MAX_SEQNO = "max_seqno"
        const val EXTRA_SESSION_NAME = "session_name"
        const val EXTRA_SESSION_TYPE = "session_type"
        const val EXTRA_TOP = "top"
        const val EXTRA_DND = "dnd"
    }

    override val appearancePageId: String = "message.private"

    private lateinit var viewPager: ViewPager
    private var chatFragment: PrivateChatFragment? = null
    private var mainTitle = ""

    var uid: Long = 0
    var maxSeqno: Long = 0
    var sessionType: Int = PrivateMsgApi.SESSION_TYPE_USER
    private var isTop = false
    private var isDnd = false
    private var isSystemSession = false
    private var sessionName = ""

    /** 写完私信返回：发出去就重拉消息列表并把 RESULT_OK 往上传一层（#166）。 */
    private val writeMsgLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                setResult(RESULT_OK)
                chatFragment?.refreshAfterSend()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_private_msg)

        val intent = intent
        uid = intent.getLongExtra("uid", 0L)
        maxSeqno = intent.getLongExtra(EXTRA_MAX_SEQNO, 0)
        sessionType = intent.getIntExtra(EXTRA_SESSION_TYPE, PrivateMsgApi.SESSION_TYPE_USER)
        isTop = intent.getBooleanExtra(EXTRA_TOP, false)
        isDnd = intent.getBooleanExtra(EXTRA_DND, false)

        val systemName = intent.getStringExtra(EXTRA_SYSTEM_NAME).orEmpty()
        isSystemSession = systemName.isNotEmpty()
        sessionName = systemName.ifEmpty { intent.getStringExtra(EXTRA_SESSION_NAME).orEmpty() }
        mainTitle = sessionName.ifEmpty { getString(R.string.pagename_private_message) }
        // 没带 uid 的入口（旧版本手拼 Intent / 外部跳转）直接退出：uid=0 拿去请求是一串必失败的接口
        if (uid <= 0L && !isSystemSession) {
            Log.w("私信", "缺少 uid，退出会话页")
            finish()
            return
        }

        // 反馈 #121：进会话的拦截提示（系统 / 粉丝团不弹；debug 自动提示 suppression 也不弹）
        if (!isSystemSession && sessionType == PrivateMsgApi.SESSION_TYPE_USER
            && !BiliTerminal.isAutoPopupSuppressed()
            && SharedPreferencesUtil.getBoolean(SettingsKeys.PRIVATE_MSG_INTERCEPT_TIP_ENABLE, true)
        ) {
            MsgUtil.showMsg(UiText.of("私信有可能被拦截\n尽量不要用终端发私信喵"))
        }

        chatFragment = PrivateChatFragment()
        // 系统 / 粉丝团会话没有置顶 / 免打扰 / 主页接口，卡片页对它们没意义——只给 1 页，
        // 左滑自然切不动（与旧版「这些会话不响应左滑」口径一致）。真实用户会话才给第 1 页。
        val canShowCard = !isSystemSession && sessionType == PrivateMsgApi.SESSION_TYPE_USER
        val fragments = ArrayList<Fragment>().apply {
            add(chatFragment!!)
            if (canShowCard) add(PrivateUserCardFragment())
        }
        viewPager = findViewById(R.id.viewPager)
        viewPager.offscreenPageLimit = fragments.size
        viewPager.adapter = ViewPagerFragmentAdapter(supportFragmentManager, fragments)
        // 标题随页切换：第 0 页会话名，第 1 页「用户信息」——与视频详情页切评论一致
        viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrolled(p: Int, o: Float, x: Int) {}
            override fun onPageSelected(position: Int) {
                setPageName(if (position == 0) mainTitle else getString(R.string.text_chat_user_title))
            }
            override fun onPageScrollStateChanged(state: Int) {}
        })
        // 标题在这里设一次就够（前面的 setPageName 会与监听器里的重复设置打架）
        setPageName(mainTitle)

        findViewById<android.view.View>(R.id.refresh_btn).setOnClickListener {
            // 手动刷新只在消息页第 0 页有意义
            if (viewPager.currentItem == 0) chatFragment?.let { refreshViaHost(it) }
        }
    }

    /** 手动刷新：借 Fragment 的公开方法重拉（含空会话 / 提示）。 */
    private fun refreshViaHost(fragment: PrivateChatFragment) {
        // Fragment 暴露的刷新入口；无新消息也提示一句
        fragment.refreshManually()
    }

    // ==================== PrivateChatFragment.Host ====================

    override fun privateMsgUid(): Long = uid
    override fun privateMsgSessionType(): Int = sessionType
    override fun privateMsgMaxSeqno(): Long = maxSeqno
    override fun isSystemSession(): Boolean = isSystemSession
    override fun onSentMessage() { setResult(RESULT_OK) }
    override fun onAcked() {
        if (!isFinishing && !isDestroyed) setResult(RESULT_FIRST_USER)
    }
    override fun openWriteReply() {
        writeMsgLauncher.launch(
            Intent(this, WriteReplyActivity::class.java)
                .putExtra(WriteReplyActivity.EXTRA_PRIVATE_UID, uid)
        )
    }

    // ==================== PrivateUserCardFragment.Host ====================

    override fun cardUid(): Long = uid
    override fun cardName(): String =
        sessionName.ifEmpty { chatFragment?.firstPeerName(uid).orEmpty() }
    override fun cardAvatar(): String = ""
    override fun cardTop(): Boolean = isTop
    override fun cardDnd(): Boolean = isDnd
    override fun cardSessionType(): Int = sessionType
    override fun onCardChanged() { setResult(RESULT_OK) }
}
