package com.RobinNotBad.BiliClient.activity.message

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.NonNull
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.message.PrivateMsgAdapter
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.model.PrivateMessage
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.RoundGeometry

import org.json.JSONArray
import org.json.JSONObject


/**
 * 私信聊天页 ViewPager 第 0 页：消息列表 + 写私信按钮（26.12.12 从 PrivateMsgActivity 拆出）。
 *
 * 宿主 [PrivateMsgActivity] 负责顶栏 / 会话参数（uid / sessionType）/ ViewPager；本页只管消息。
 * 所有请求与状态仍留在本 Fragment，切到用户卡片页时它不会被销毁（ViewPager offscreen 常驻），
 * 从卡片页右滑回来消息与滚动位置都还在。
 */
class PrivateChatFragment : Fragment() {

    /** 宿主提供会话参数与「发过消息 / 已读」的结果回传。 */
    interface Host {
        fun privateMsgUid(): Long
        fun privateMsgSessionType(): Int
        fun privateMsgMaxSeqno(): Long
        fun isSystemSession(): Boolean
        fun onSentMessage()
        fun onAcked()
        fun openWriteReply()
    }

    private fun host(): Host = requireActivity() as Host

    companion object { internal const val SENT = "private_chat_sent" }

    private var hasOlder = false
    private val list = ArrayList<PrivateMessage>()
    private var emoteArray = JSONArray()
    private var refreshing = false
    // 在途时收到的多次刷新合并为下一次，true 表示其中有手动刷新。
    private var pendingManual: Boolean? = null
    private lateinit var msgView: RecyclerView
    private lateinit var writeMsgBtn: View
    private var adapter: PrivateMsgAdapter? = null

    private var isLoadingMore = false
    private val showWriteBtnRunnable = Runnable {
        if (!isAdded || !::writeMsgBtn.isInitialized) return@Runnable
        writeMsgBtn.startAnimation(getViewAnimation(writeMsgBtn, true, true))
        writeMsgBtn.postDelayed({ animVisible = true }, 200)
    }
    private var animVisible = true

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_private_chat, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        msgView = view.findViewById(R.id.msg_view)
        writeMsgBtn = view.findViewById(R.id.write_msg_btn)

        val lp0 = writeMsgBtn.layoutParams as? ViewGroup.MarginLayoutParams
        val baseSideMargin = lp0?.marginStart ?: ToolsUtil.dp2px(6f)
        val baseBottomMargin = lp0?.bottomMargin ?: ToolsUtil.dp2px(4f)
        val roundMode = RoundScreenCompat.isRoundModeEnabled(requireContext())

        fun syncBottomPadding() {
            if (roundMode && writeMsgBtn.visibility == View.VISIBLE && writeMsgBtn.height > 0) {
                val base = activity as? BaseActivity
                val screenW = base?.screen_width ?: 0
                val screenH = base?.screen_height ?: 0
                val lp = writeMsgBtn.layoutParams as? ViewGroup.MarginLayoutParams
                if (screenW > 0 && screenH > 0 && lp != null) {
                    val targetBottom = maxOf(baseBottomMargin, ToolsUtil.dp2px(6f))
                    val midFromBottom = targetBottom + writeMsgBtn.height / 2f
                    val chord = RoundGeometry.ellipseChordWidthPx(screenW, screenH, midFromBottom)
                    val targetSide = if (chord > 0) maxOf(baseSideMargin, (screenW - chord) / 2) else baseSideMargin
                    if (lp.marginStart != targetSide || lp.marginEnd != targetSide || lp.bottomMargin != targetBottom) {
                        lp.marginStart = targetSide
                        lp.marginEnd = targetSide
                        lp.leftMargin = targetSide
                        lp.rightMargin = targetSide
                        lp.bottomMargin = targetBottom
                        writeMsgBtn.layoutParams = lp
                        writeMsgBtn.post { writeMsgBtn.requestLayout() }
                    }
                }
            }
            val lp = writeMsgBtn.layoutParams as? ViewGroup.MarginLayoutParams
            val hasButton = writeMsgBtn.visibility == View.VISIBLE
            com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay.setFloatingBottomOverlay(msgView, hasButton)
            val needed = if (hasButton) {
                writeMsgBtn.height + (lp?.bottomMargin ?: 0)
            } else {
                0
            }
            if (msgView.paddingBottom != needed) {
                msgView.setPadding(msgView.paddingLeft, msgView.paddingTop, msgView.paddingRight, needed)
            }
        }
        writeMsgBtn.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncBottomPadding() }
        writeMsgBtn.post { syncBottomPadding() }

        if (host().isSystemSession() ||
            host().privateMsgSessionType() == PrivateMsgApi.SESSION_TYPE_FAN_GROUP
        ) {
            writeMsgBtn.visibility = View.GONE
            syncBottomPadding()
        }

        val uid = host().privateMsgUid()
        val sessionType = host().privateMsgSessionType()
        list.clear()
        emoteArray = JSONArray()
        hasOlder = false
        refreshing = false
        pendingManual = null
        isLoadingMore = false
        adapter = PrivateMsgAdapter(list, emoteArray, requireActivity()).also {
            it.onRecall = ::recallMessage
        }
        val manager = CustomLinearManager(requireContext())
        manager.stackFromEnd = true
        msgView.layoutManager = manager
        msgView.adapter = adapter
        msgView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(@NonNull rv: RecyclerView, newState: Int) {
                super.onScrollStateChanged(rv, newState)
                when (newState) {
                    RecyclerView.SCROLL_STATE_DRAGGING -> {
                        if (!rv.canScrollVertically(-1) && !isLoadingMore) loadMore(uid, sessionType)
                    }
                    RecyclerView.SCROLL_STATE_IDLE -> {
                        if (!animVisible) {
                            writeMsgBtn.removeCallbacks(showWriteBtnRunnable)
                            writeMsgBtn.postDelayed(showWriteBtnRunnable, 500)
                        }
                    }
                }
            }

            override fun onScrolled(@NonNull rv: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(rv, dx, dy)
                if (animVisible && rv.canScrollVertically(0) && dy != 0) {
                    animVisible = false
                    writeMsgBtn.startAnimation(getViewAnimation(writeMsgBtn, false, false))
                }
            }
        })
        refresh(manual = false, initial = true)
        parentFragmentManager.setFragmentResultListener(SENT, viewLifecycleOwner) { _, _ ->
            refresh(manual = false)
        }

        writeMsgBtn.setOnClickListener {
            if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) == 0L) {
                MsgUtil.showMsg(com.RobinNotBad.BiliClient.api.ApiErrorText.loginRequired())
            } else {
                host().openWriteReply()
            }
        }
    }

    /** 顶栏手动刷新：无新消息也要提示一句。 */
    fun refreshManually() = refresh(manual = true)

    /** 供卡片页取一个对方昵称兜底（自己发的消息 name 可能是自己，只取对方发的）。 */
    fun firstPeerName(uid: Long): String {
        return list.firstOrNull { it.uid == uid && it.name.isNotEmpty() }?.name.orEmpty()
    }

    private fun recallMessage(msg: PrivateMessage) {
        val uid = host().privateMsgUid()
        CenterThreadPool.run {
            try {
                val result = PrivateMsgApi.recallMsg(
                    SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L), uid, msg.msgId
                )
                activity?.runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    if (result.optInt("code", -1) == 0) {
                        MsgUtil.showMsg(getString(R.string.msg_private_msg_recalled))
                        adapter?.removeMessage(msg)
                        refresh(manual = false)
                    } else {
                        val message = result.optString("message")
                        MsgUtil.showMsg(message.ifEmpty { getString(R.string.msg_private_msg_recall_failed) })
                    }
                }
            } catch (e: Exception) {
                activity?.runOnUiThread { if (isAdded) MsgUtil.err(e) }
            }
        }
    }

    private fun getViewAnimation(
        view: View, showOrHide: Boolean, upOrDown: Boolean
    ): android.view.animation.TranslateAnimation {
        val height = view.measuredHeight + 2
        val anim = android.view.animation.TranslateAnimation(
            0f, 0f,
            (if (showOrHide) (if (upOrDown) height else -height) else 0).toFloat(),
            (if (showOrHide) 0 else (if (upOrDown) -height else height)).toFloat()
        )
        anim.duration = 200
        anim.interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        anim.fillAfter = true
        anim.setAnimationListener(object : android.view.animation.Animation.AnimationListener {
            override fun onAnimationStart(a: android.view.animation.Animation) {
                if (showOrHide) view.visibility = View.VISIBLE
            }
            override fun onAnimationEnd(a: android.view.animation.Animation) {
                if (!showOrHide) view.visibility = View.GONE
            }
            override fun onAnimationRepeat(a: android.view.animation.Animation) {}
        })
        return anim
    }

    /** 请求只解析自己的页面；列表、游标与适配器通知只在当前视图的主线程提交。 */
    private class Page(raw: JSONObject) {
        val messages = PrivateMsgApi.getPrivateMsgList(raw).apply { reverse() }
        val emotes = PrivateMsgApi.getEmoteJsonArray(raw)
        val hasOlder = raw.optInt("has_more") == 1
    }

    private fun fetch(uid: Long, type: Int, size: Int, begin: Long, end: Long,
                      apply: (Result<Page>) -> Unit) {
        val ownerView = view ?: return
        val ownerActivity = requireActivity()
        CenterThreadPool.run {
            val result = try {
                Result.success(Page(PrivateMsgApi.getPrivateMsg(uid, type, size, begin, end)))
            } catch (e: Exception) { Result.failure<Page>(e) }
            ownerActivity.runOnUiThread { if (view === ownerView) apply(result) }
        }
    }

    private fun addEmotes(page: Page) {
        for (i in 0 until page.emotes.length()) emoteArray.put(page.emotes.opt(i))
    }

    private fun refresh(manual: Boolean, initial: Boolean = false) {
        if (refreshing) {
            pendingManual = manual || pendingManual == true
            return
        }
        val uid = host().privateMsgUid()
        val type = host().privateMsgSessionType()
        val begin = list.lastOrNull()?.msgSeqno ?: 0L
        val initialAck = if (initial) host().privateMsgMaxSeqno() else 0L
        refreshing = true
        fetch(uid, type, 50, begin, 0) { result ->
            refreshing = false
            result.onSuccess { page ->
                if (begin == 0L) hasOlder = page.hasOlder
                addEmotes(page)
                // 翻旧消息可能已在头部插入，必须在提交处取当前尾部位置。
                adapter?.appendMessages(page.messages)
                if (!initial && page.messages.isNotEmpty()) msgView.smoothScrollToPosition(list.lastIndex)
                if (manual && page.messages.isEmpty()) MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("已是最新消息"))
                ackTo(if (initial) initialAck else page.messages.lastOrNull()?.msgSeqno ?: 0L, uid, type)
            }.onFailure {
                if (manual || initial) MsgUtil.err(it) else Log.e("PrivateChatFragment", "刷新私信失败", it)
            }
            pendingManual?.let { next ->
                pendingManual = null
                refresh(manual = next)
            }
        }
    }

    private fun ackTo(seqno: Long, uid: Long, sessionType: Int) {
        if (seqno <= 0) return
        if (!SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.PRIVATE_MSG_AUTO_READ_ENABLE, true)) return
        CenterThreadPool.run {
            try {
                val ack = PrivateMsgApi.updateAck(uid, sessionType, seqno)
                if (ack.optInt("code", -1) != 0) {
                    Log.w("PrivateChatFragment", "自动已读返回 $ack")
                } else {
                    activity?.runOnUiThread {
                        if (isAdded) host().onAcked()
                    }
                }
            } catch (e: Exception) {
                Log.e("PrivateChatFragment", "自动已读失败", e)
            }
        }
    }

    private fun loadMore(uid: Long, sessionType: Int) {
        val end = list.firstOrNull()?.msgSeqno ?: return
        if (!hasOlder) {
            MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("没有更多消息了"))
            return
        }
        isLoadingMore = true
        MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("加载更多中..."))
        fetch(uid, sessionType, 15, 0, end) { result ->
            isLoadingMore = false
            result.onSuccess { page ->
                hasOlder = page.hasOlder
                addEmotes(page)
                adapter?.addItem(page.messages)
                MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("已加载更多消息！"))
            }.onFailure { MsgUtil.err(it) }
        }
    }

    override fun onDestroyView() {
        if (::writeMsgBtn.isInitialized) {
            writeMsgBtn.removeCallbacks(showWriteBtnRunnable)
        }
        msgView.adapter = null
        adapter = null
        super.onDestroyView()
    }
}
