package com.RobinNotBad.BiliClient.activity.message

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView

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
import com.RobinNotBad.BiliClient.ui.widget.SafeViewPager
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.view.RoundGeometry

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

    private lateinit var viewPager: ViewPager
    private val chatFragment: PrivateChatFragment?
        get() = if (::viewPager.isInitialized)
            (viewPager.adapter as? ViewPagerFragmentAdapter)?.getFragment(0) as? PrivateChatFragment
        else null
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
                // 发送结果可能早于 ViewPager 布局，也可能在宿主重建后交付。
                supportFragmentManager.setFragmentResult(PrivateChatFragment.SENT, Bundle())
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

        // 系统 / 粉丝团会话没有置顶 / 免打扰 / 主页接口，卡片页对它们没意义——只给 1 页，
        // 左滑自然切不动（与旧版「这些会话不响应左滑」口径一致）。真实用户会话才给第 1 页。
        val canShowCard = !isSystemSession && sessionType == PrivateMsgApi.SESSION_TYPE_USER
        val fragments = ArrayList<Fragment>().apply {
            add(PrivateChatFragment())
            if (canShowCard) add(PrivateUserCardFragment())
        }
        viewPager = findViewById(R.id.viewPager)
        (viewPager as? SafeViewPager)?.roundScrollingPages = true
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

        val refreshBtn = findViewById<View>(R.id.refresh_btn)
        refreshBtn.setOnClickListener {
            // 手动刷新只在消息页第 0 页有意义
            if (viewPager.currentItem == 0) chatFragment?.let { refreshViaHost(it) }
        }
        adaptRoundTopbar(refreshBtn)
    }

    /**
     * 圆屏下顶栏右上角落在圆外，将刷新按钮下沉到时钟下一行右侧弦内，标题同排靠左并限宽避让。
     */
    private fun adaptRoundTopbar(refreshBtn: View) {
        if (!RoundScreenCompat.isTopbarRoundEnabled(this)) return
        val top = findViewById<View>(R.id.top) ?: return
        val clock = top.findViewById<View>(R.id.timeText) ?: return
        val title = top.findViewById<TextView>(R.id.pageName) ?: return

        val btnLp = refreshBtn.layoutParams as? RelativeLayout.LayoutParams ?: return
        btnLp.removeRule(RelativeLayout.CENTER_VERTICAL)
        btnLp.removeRule(RelativeLayout.START_OF)
        btnLp.removeRule(RelativeLayout.LEFT_OF)
        btnLp.removeRule(RelativeLayout.BELOW)
        btnLp.addRule(RelativeLayout.BELOW, R.id.timeText)
        btnLp.addRule(RelativeLayout.ALIGN_PARENT_END)
        btnLp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
        val gap = ToolsUtil.dp2px(2f)
        btnLp.topMargin = gap
        val minSide = ToolsUtil.dp2px(4f)
        refreshBtn.layoutParams = btnLp

        val titleLp = title.layoutParams as? RelativeLayout.LayoutParams ?: return
        titleLp.removeRule(RelativeLayout.START_OF)
        titleLp.removeRule(RelativeLayout.LEFT_OF)
        titleLp.removeRule(RelativeLayout.CENTER_HORIZONTAL)
        titleLp.addRule(RelativeLayout.ALIGN_PARENT_START)
        titleLp.addRule(RelativeLayout.ALIGN_PARENT_LEFT)
        titleLp.marginEnd = 0
        title.layoutParams = titleLp

        fun syncChord() {
            if (screen_width <= 0 || screen_height <= 0 || top.height <= 0) return
            val rowTop = (clock.bottom + gap).coerceAtLeast(ToolsUtil.dp2px(19f)).toFloat()
            val chord = RoundGeometry.ellipseChordWidthPx(screen_width, screen_height, rowTop)
            val side = if (chord > 0) maxOf(minSide, (screen_width - chord) / 2) else minSide
            val bLp = refreshBtn.layoutParams as? RelativeLayout.LayoutParams ?: return
            var changed = false
            if (bLp.marginEnd != side || bLp.rightMargin != side) {
                bLp.marginEnd = side
                bLp.rightMargin = side
                refreshBtn.layoutParams = bLp
                changed = true
            }
            val tLp = title.layoutParams as? RelativeLayout.LayoutParams ?: return
            if (tLp.marginStart != side || tLp.leftMargin != side) {
                tLp.marginStart = side
                tLp.leftMargin = side
                title.layoutParams = tLp
                changed = true
            }
            val wantedTop = clock.bottom + ToolsUtil.dp2px(3f)
            if (tLp.topMargin != wantedTop && clock.bottom > 0) {
                tLp.topMargin = wantedTop
                title.layoutParams = tLp
                changed = true
            }
            val available = (refreshBtn.left - ToolsUtil.dp2px(4f) - title.left).coerceAtLeast(0)
            if (available > 0 && title.maxWidth != available) {
                title.maxWidth = available
            }
            if (changed) top.post { top.requestLayout() }
        }
        top.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncChord() }
        top.post { syncChord() }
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
