package com.RobinNotBad.BiliClient.activity.message

import android.app.Activity
import android.content.Intent
import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.InputDevice
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.NonNull
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.theme.MessagePresentationViews
import androidx.recyclerview.widget.LinearLayoutManager
import com.RobinNotBad.BiliClient.activity.EmoteActivity
import com.RobinNotBad.BiliClient.activity.ImagePickerActivity
import com.RobinNotBad.BiliClient.api.EmoteApi
import com.RobinNotBad.BiliClient.ui.appearance.theme.AppThemeStore
import com.RobinNotBad.BiliClient.ui.appearance.theme.MessageComposerSpec
import com.RobinNotBad.BiliClient.adapter.message.PrivateMsgAdapter
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.model.PrivateMessage
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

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

    private var composer: InlinePrivateComposer? = null
    private val privateSender = NativePrivateSender()
    private var sendObserver: NativePrivateSender.Observer? = null
    private val pickInlineImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) it.data?.data?.let { uri -> composer?.setImage(uri.toString()) }
    }
    private val pickInlineEmote = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) it.data?.getStringExtra("text")?.let { value -> composer?.insertEmote(value) }
    }

    private var isLoadingMore = false
    private var animTimer: Timer? = null
    private var animVisible = true

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_private_chat, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        msgView = view.findViewById(R.id.msg_view)
        writeMsgBtn = view.findViewById(R.id.write_msg_btn)

        if (host().isSystemSession() ||
            host().privateMsgSessionType() == PrivateMsgApi.SESSION_TYPE_FAN_GROUP
        ) {
            writeMsgBtn.visibility = View.GONE
        }

        val uid = host().privateMsgUid()
        val sessionType = host().privateMsgSessionType()
        val maxSeqno = host().privateMsgMaxSeqno()
        val canCompose = !host().isSystemSession() && sessionType == PrivateMsgApi.SESSION_TYPE_USER && uid > 0
        // Only a native peer conversation is eligible; service/system/group views keep their UI.
        val hasPlugins = canCompose && !requireActivity().isFinishing && AppThemeStore.hasActivePluginOverrides(requireContext().filesDir)
        val presentation = if (hasPlugins) (requireActivity() as? BaseActivity)?.resolvedAppearance()
            ?.takeUnless { it.watchComfort.nativeLayout }?.nativeModules?.message else null
        MessagePresentationViews.spaceRows(msgView, presentation?.rowGapDp)
        if (canCompose && !requireActivity().isFinishing) {
            val dir = requireContext().filesDir
            val authored = if (hasPlugins) {
                val store = AppThemeStore.get(dir)
                val cfg = store.currentConfig()
                val def = store.registry.get(cfg.pageThemeOverrides["message.private"] ?: cfg.effectiveThemeId)
                def?.messageComposer?.takeIf { it.valid() && MessageComposerSpec.CAPABILITY in def.manifest.requires }
            } else null
            // A theme trial can expire while typing. Keep one host-default editor for this recreated
            // chat so Android can restore its native text/selection, but do not retain the old theme.
            // Decorating bubbles alone must not change how the host opens its editor. A declared
            // tool grid does need the native inline editor, with stock controls when v1 is absent.
            val spec = authored ?: if (presentation?.toolColumns != null || savedInstanceState?.getBoolean("dm.compose.hasDraft") == true)
                MessageComposerSpec() else null
            if (spec != null && view is RelativeLayout) {
                composer = InlinePrivateComposer(requireActivity(), view, msgView, writeMsgBtn as TextView, spec,
                    jump = { if (list.isNotEmpty()) msgView.scrollToPosition(list.lastIndex) },
                    pickImage = { pickInlineImage.launch(ImagePickerActivity.intent(requireContext())) },
                    pickEmote = { pickInlineEmote.launch(Intent(requireContext(), EmoteActivity::class.java).putExtra("from", EmoteApi.BUSINESS_IM)) },
                    toolColumns = presentation?.toolColumns ?: 1,
                    send = { text, image ->
                        privateSender.send(requireActivity(), uid, text, image)
                    })
                composer?.restore(savedInstanceState)
                val observer = object : NativePrivateSender.Observer {
                    override fun onSendingChanged(sending: Boolean) {
                        composer?.sending(sending)
                    }

                    override fun onSendResult(result: NativePrivateSender.SendResult) {
                        if (!isAdded || host().privateMsgUid() != uid) return
                        composer?.sending(false)
                        if (result.imageDelivered) composer?.setImage(null)
                        if (result.success) {
                            composer?.sent(); host().onSentMessage()
                            if (this@PrivateChatFragment.view != null) refreshAfterSend()
                        }
                    }
                }
                sendObserver = observer
                privateSender.observe(uid, observer)
                // 不等第一批消息返回才安装：慢网或空会话也能收起；所有事件照常交给列表。
                val blank = ComposerBlankTap(ViewConfiguration.get(view.context).scaledTouchSlop,
                    ViewConfiguration.getLongPressTimeout())
                msgView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
                    override fun onInterceptTouchEvent(rv: RecyclerView, event: MotionEvent): Boolean {
                        if (composer?.expanded != true) { blank.cancel(); return false }
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> blank.down(rv.findChildViewUnder(event.x, event.y) == null,
                                event.x, event.y, event.eventTime)
                            MotionEvent.ACTION_MOVE -> blank.move(event.x, event.y)
                            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> blank.cancel()
                            MotionEvent.ACTION_UP -> if (blank.up(rv.findChildViewUnder(event.x, event.y) == null,
                                event.x, event.y, event.eventTime)) composer?.onListGesture()
                        }
                        return false
                    }
                })
                msgView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                        if (newState == RecyclerView.SCROLL_STATE_DRAGGING) composer?.onListGesture()
                    }
                })
                // 展开态焦点在输入框，表冠事件不会经过列表；挂在页面根视图上才能收到，
                // 返回 false 让事件继续冒泡到宿主，由宿主完成兜底滚动。
                view.setOnGenericMotionListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_SCROLL &&
                        event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER) &&
                        event.getAxisValue(MotionEvent.AXIS_SCROLL) != 0f) composer?.onListGesture()
                    false // 表冠仍交给原生 RotaryRecyclerView，不重复滚动。
                }
            }
        }

        CenterThreadPool.run {
            try {
                allMsg = PrivateMsgApi.getPrivateMsg(uid, sessionType, 50, 0, 0)
                list = PrivateMsgApi.getPrivateMsgList(allMsg)
                Collections.reverse(list)
                emoteArray = PrivateMsgApi.getEmoteJsonArray(allMsg)
                val hostActivity = activity ?: return@run
                adapter = PrivateMsgAdapter(list, emoteArray, hostActivity, presentation)
                adapter!!.onRecall = { msg -> recallMessage(msg) }

                if (maxSeqno > 0) ackTo(maxSeqno, uid, sessionType)
                else Log.w("PrivateChatFragment", "缺 max_seqno，跳过自动已读")

                activity?.runOnUiThread {
                    if (!isAdded || this@PrivateChatFragment.view !== view) return@runOnUiThread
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
                                    if (composer == null && canCompose && !animVisible) {
                                        animTimer?.cancel()
                                        animTimer = Timer()
                                        animTimer!!.schedule(object : TimerTask() {
                                            override fun run() {
                                                activity?.runOnUiThread {
                                                    if (!isAdded) return@runOnUiThread
                                                    writeMsgBtn.startAnimation(
                                                        getViewAnimation(writeMsgBtn, true, true)
                                                    )
                                                    writeMsgBtn.postDelayed({ animVisible = true }, 200)
                                                }
                                            }
                                        }, 500)
                                    }
                                }
                            }
                        }

                        override fun onScrolled(@NonNull rv: RecyclerView, dx: Int, dy: Int) {
                            super.onScrolled(rv, dx, dy)
                            if (!rv.canScrollVertically(1)) composer?.reachedBottom()
                            if (composer == null && canCompose && animVisible && rv.canScrollVertically(0) && dy != 0) {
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
            } else if (composer != null) {
                composer?.launcherClick()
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
        val currentView = view ?: return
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
                        if (view !== currentView || list.isNotEmpty()) return@runOnUiThread
                        for (i in 0 until emotes.length()) emoteArray.put(emotes.getJSONObject(i))
                        list.clear()
                        list.addAll(firstList)
                        adapter?.notifyDataSetChanged()
                        if (firstList.isNotEmpty()) {
                            if (composer?.expanded != true) msgView.smoothScrollToPosition(list.size - 1)
                        }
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
                    if (view !== currentView) return@runOnUiThread
                    // 同时手动刷新或发送后刷新只消费一次；不能因为重复响应又点亮“新消息”。
                    val lastDisplayed = list.lastOrNull()?.msgSeqno ?: 0L
                    val fresh = newList.filter { it.msgSeqno > lastDisplayed }.distinctBy { it.msgSeqno }
                    if (fresh.isEmpty()) return@runOnUiThread
                    for (i in 0 until emotes.length()) emoteArray.put(emotes.getJSONObject(i))
                    val holdPosition = composer?.expanded == true ||
                        (manual && fresh.any { it.uid == uid } && composer?.incoming(!msgView.canScrollVertically(1)) == true)
                    // stackFromEnd normally follows inserts. Anchor the same native row/pixel if
                    // the user is editing or reading history; do not focus the list or the launcher.
                    val layout = msgView.layoutManager as? LinearLayoutManager
                    val anchor = if (holdPosition && layout != null) {
                        val pos = layout.findFirstVisibleItemPosition()
                        layout.findViewByPosition(pos)?.let { pos to (layout.getDecoratedTop(it) - msgView.paddingTop) }
                    } else null
                    val first = list.size
                    list.addAll(fresh)
                    adapter?.notifyItemRangeInserted(first, fresh.size)
                    if (first > 0) adapter?.notifyItemChanged(first - 1)
                    if (anchor != null) layout?.scrollToPositionWithOffset(anchor.first, anchor.second)
                    else if (!holdPosition) msgView.smoothScrollToPosition(list.lastIndex)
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
                    for (i in 0 until PrivateMsgApi.getEmoteJsonArray(allMsg).length()) {
                        emoteArray.put(PrivateMsgApi.getEmoteJsonArray(allMsg).getJSONObject(i))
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

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        composer?.save(outState)
    }

    override fun onDestroyView() {
        sendObserver?.let { privateSender.removeObserver(it) }
        sendObserver = null
        composer = null
        animTimer?.cancel()
        animTimer = null
        super.onDestroyView()
    }
}
