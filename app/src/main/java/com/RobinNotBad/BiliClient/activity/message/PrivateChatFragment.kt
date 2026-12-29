package com.RobinNotBad.BiliClient.activity.message

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.NonNull
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.reply.WriteReplyActivity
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

import java.util.Collections
import java.util.Timer
import java.util.TimerTask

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

    var allMsg = JSONObject()
    var list: MutableList<PrivateMessage> = Collections.synchronizedList(ArrayList())
    var emoteArray = JSONArray()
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
            val needed = if (writeMsgBtn.visibility == View.VISIBLE) {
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
        val maxSeqno = host().privateMsgMaxSeqno()

        CenterThreadPool.run {
            try {
                allMsg = PrivateMsgApi.getPrivateMsg(uid, sessionType, 50, 0, 0)
                list = PrivateMsgApi.getPrivateMsgList(allMsg)
                Collections.reverse(list)
                emoteArray = PrivateMsgApi.getEmoteJsonArray(allMsg)
                val hostActivity = activity ?: return@run
                adapter = PrivateMsgAdapter(list, emoteArray, hostActivity)
                adapter!!.onRecall = { msg -> recallMessage(msg) }

                if (maxSeqno > 0) ackTo(maxSeqno, uid, sessionType)
                else Log.w("PrivateChatFragment", "缺 max_seqno，跳过自动已读")

                activity?.runOnUiThread {
                    if (!isAdded || isDetached) return@runOnUiThread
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
                }
            } catch (e: Exception) {
                activity?.runOnUiThread { if (isAdded) MsgUtil.err(e) }
            }
        }

        writeMsgBtn.setOnClickListener {
            if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) == 0L) {
                MsgUtil.showMsg(com.RobinNotBad.BiliClient.api.ApiErrorText.loginRequired())
            } else {
                host().openWriteReply()
            }
        }
    }

    /** 写完私信返回由宿主 launcher 驱动，这里只负责重拉消息。 */
    fun refreshAfterSend() = refresh(manual = false)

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

    private fun refresh(manual: Boolean) {
        val uid = host().privateMsgUid()
        val sessionType = host().privateMsgSessionType()
        CenterThreadPool.run {
            try {
                val oldSize = list.size
                if (oldSize == 0) {
                    val firstMsg = PrivateMsgApi.getPrivateMsg(uid, sessionType, 50, 0, 0)
                    val firstList = PrivateMsgApi.getPrivateMsgList(firstMsg)
                    val emotes = PrivateMsgApi.getEmoteJsonArray(firstMsg)
                    Collections.reverse(firstList)
                    allMsg = firstMsg
                    activity?.runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        for (i in 0 until emotes.length()) emoteArray.put(emotes.getJSONObject(i))
                        list.clear()
                        list.addAll(firstList)
                        adapter?.notifyDataSetChanged()
                        if (firstList.isNotEmpty()) msgView.smoothScrollToPosition(list.size - 1)
                        else if (manual) MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("已是最新消息"))
                    }
                    if (firstList.isNotEmpty()) ackTo(firstList.last().msgSeqno, uid, sessionType)
                    return@run
                }
                val lastSeqno = list.getOrNull(oldSize - 1)?.msgSeqno ?: return@run
                val result = PrivateMsgApi.getPrivateMsg(uid, sessionType, 50, lastSeqno, 0)
                val newList = PrivateMsgApi.getPrivateMsgList(result)
                if (newList.isEmpty()) {
                    if (manual) activity?.runOnUiThread { MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("已是最新消息")) }
                    return@run
                }
                val emotes = PrivateMsgApi.getEmoteJsonArray(result)
                Collections.reverse(newList)
                activity?.runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    for (i in 0 until emotes.length()) emoteArray.put(emotes.getJSONObject(i))
                    for (msg in newList) {
                        list.add(msg)
                        adapter?.notifyItemInserted(list.size - 1)
                    }
                    adapter?.notifyItemRangeChanged(oldSize - 1, list.size)
                    msgView.smoothScrollToPosition(list.size - 1)
                }
                ackTo(newList.last().msgSeqno, uid, sessionType)
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    if (manual) MsgUtil.err(e) else Log.e("PrivateChatFragment", "刷新私信失败", e)
                }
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

    @SuppressLint("SuspiciousIndentation")
    private fun loadMore(uid: Long, sessionType: Int) {
        isLoadingMore = true
        MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("加载更多中..."))
        CenterThreadPool.run {
            try {
                if (allMsg.getInt("has_more") == 1) {
                    allMsg = PrivateMsgApi.getPrivateMsg(uid, sessionType, 15, 0, list[0].msgSeqno)
                    val newList = PrivateMsgApi.getPrivateMsgList(allMsg)
                    Collections.reverse(newList)
                    val emotes = PrivateMsgApi.getEmoteJsonArray(allMsg)
                    for (i in 0 until emotes.length()) {
                        emoteArray.put(emotes.getJSONObject(i))
                    }
                    activity?.runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        adapter!!.addItem(newList)
                        MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("已加载更多消息！"))
                    }
                    isLoadingMore = false
                } else activity?.runOnUiThread {
                    isLoadingMore = false
                    if (isAdded) MsgUtil.showMsg(com.RobinNotBad.BiliClient.util.UiText.of("没有更多消息了"))
                }
            } catch (e: Exception) {
                isLoadingMore = false
                activity?.runOnUiThread { if (isAdded) MsgUtil.err(e) }
            }
        }
    }

    override fun onDestroyView() {
        if (::writeMsgBtn.isInitialized) {
            writeMsgBtn.removeCallbacks(showWriteBtnRunnable)
        }
        super.onDestroyView()
    }
}
