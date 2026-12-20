package com.RobinNotBad.BiliClient.activity.message

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.UiText

import android.os.Bundle

import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.message.NoticeAdapter
import com.RobinNotBad.BiliClient.api.MessageApi
import com.RobinNotBad.BiliClient.model.MessageCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MessageAuthorReadStore
import com.RobinNotBad.BiliClient.util.MsgUtil

class NoticeActivity : RefreshListActivity() {
    private var messageList: MutableList<MessageCard> = mutableListOf()
    private var noticeAdapter: NoticeAdapter? = null
    private var cursor: MessageCard.Cursor? = null
    private var pageType: String? = null

    /** 大于 0 时是「某位作者的未读通知」模式：只读、不按整类置读。 */
    private var authorMid = 0L
    private var isAuthorMode = false

    /**
     * 代次 token：下拉刷新 / 回到前台重拉都会 ++，让在途的旧请求作废，
     * 免得旧响应晚到后把刚刷出来的新列表又覆盖回去。
     */
    private var loadGeneration = 0

    /** onCreate 之后 onResume 会紧跟一次，第一次不算「回到前台」 */
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        authorMid = intent.getLongExtra(EXTRA_AUTHOR_MID, 0L)
        isAuthorMode = authorMid > 0L
        if (isAuthorMode) {
            val authorName = intent.getStringExtra(EXTRA_AUTHOR_NAME).orEmpty()
            setPageName(UiText.of(getString(R.string.msg_author_page_title, authorName)))
        } else {
            setPageName(UiText.of("详情"))

            // 跳转方未传 type 时必须直接结束：否则 when 全不匹配、cursor 保持 null，
            // 翻页时 cursor!! 必然 NPE（此前闪退的一个来源）。
            val type = intent.getStringExtra("type")
            if (type == null) {
                finish()
                return
            }
            pageType = type
        }
        messageList = ArrayList()

        setOnLoadMoreListener { continueLoading() }
        // 下拉刷新：新点赞 / 新回复只能靠重新拉第一页才看得到（26.11.11 反馈 #150）
        setOnRefreshListener { loadFirstPage() }
        // 首屏失败时点空态文案重试
        setOnEmptyRetry(Runnable { loadFirstPage() })
        loadFirstPage()
    }

    /**
     * 回到前台重拉第一页。原来只在 onCreate 拉一次：切出去再回来、或从通知点进来，
     * 看到的还是进页面那一刻的旧列表，新回复 / 新点赞永远不出现（26.11.11 反馈 #150）。
     */
    override fun onResume() {
        super.onResume()
        // 作者详情只展示进入那一刻仍未读的通知，已登记本地已读；返回前台不重拉清空画面。
        if (isAuthorMode) return
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        if (pageType != null) loadFirstPage()
    }

    /**
     * 首屏加载 / 下拉刷新 / 回到前台重拉都走这里。
     *
     * 两个关键点：
     * 1. 无论成功失败都必须调用 setRefreshing(false) 复位刷新状态 —— 基类 RefreshListActivity
     *    的翻页入口守卫含 swipeRefreshLayout.isRefreshing，首屏失败时若不复位，列表会永久卡死；
     * 2. **失败不等于到底**：旧代码在 catch 里 bottom = true，一次请求失败之后就再也不能翻页，
     *    断网进页面就是永久空白（26.11.11 反馈 #150）。这里失败只回 bottom = false 并给可重试空态。
     */
    private fun loadFirstPage() {
        val gen = ++loadGeneration
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                var newCursor: MessageCard.Cursor? = null
                val fresh = ArrayList<MessageCard>()
                var authorKeys: List<String>? = null
                if (isAuthorMode) {
                    val stats = MessageApi.getUnread()
                    val groups = MessageApi.loadUnreadAuthors(
                        stats, MessageAuthorReadStore.getAcknowledged()
                    )
                    val group = groups.firstOrNull { it.mid == authorMid }
                    if (group != null) {
                        fresh.addAll(group.notices)
                        authorKeys = group.keys
                    }
                } else when (pageType) {
                    "like" -> {
                        val pair = MessageApi.getLikeMsg(0, 0)
                        newCursor = pair.first
                        LikeNoticeOrdering.appendPage(fresh, pair.second)
                    }
                    "reply" -> {
                        val pair = MessageApi.getReplyMsg(0, 0)
                        newCursor = pair.first
                        fresh.addAll(pair.second)
                    }
                    "at" -> {
                        val pair = MessageApi.getAtMsg(0, 0)
                        newCursor = pair.first
                        fresh.addAll(pair.second)
                    }
                    // 系统通知是一次性列表（没有翻页游标），但**有已读游标**：
                    // 拉完就把这批标成已读，否则角标里这一类永远清不掉（26.11.23）
                    "system" -> {
                        fresh.addAll(MessageApi.getSystemMsg())
                        markSystemRead()
                    }
                }

                runOnUiThread {
                    // Activity 已销毁、或这次请求已被更新的请求作废时直接丢弃
                    if (isDestroyed || gen != loadGeneration) return@runOnUiThread
                    cursor = newCursor
                    // 就地替换内容：NoticeAdapter 持有的是同一个 list 引用，直接换引用会继续显示旧数据
                    messageList.clear()
                    messageList.addAll(fresh)
                    page = 1
                    if (isAuthorMode) {
                        bottom = true
                        val keysToAck = authorKeys
                        if (keysToAck != null && keysToAck.isNotEmpty()) {
                            MessageAuthorReadStore.acknowledge(keysToAck)
                        }
                        // 成功加载后都让消息页重算作者角标：即使期间服务端已读掉最后一条，
                        // 这里也应刷新父页，而不是把旧角标留在屏幕上。失败分支不置结果。
                        setResult(RESULT_OK)
                    } else {
                        bottom = "system" == pageType || (newCursor?.is_end ?: false)
                    }
                    if (noticeAdapter == null) {
                        noticeAdapter = NoticeAdapter(this, messageList)
                        setAdapter(noticeAdapter!!)
                    } else {
                        noticeAdapter!!.notifyDataSetChanged()
                    }
                    if (messageList.isEmpty()) {
                        if (isAuthorMode) {
                            emptyView?.text = getString(R.string.msg_author_empty)
                        }
                        showEmptyView()
                    } else hideEmptyView()
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                MsgUtil.err(e)
                runOnUiThread {
                    if (isDestroyed || gen != loadGeneration) return@runOnUiThread
                    bottom = false
                    if (isAuthorMode) {
                        emptyView?.text = getString(R.string.msg_author_load_failed)
                        showEmptyView()
                    } else if (messageList.isEmpty()) showEmptyView()
                    setRefreshing(false)
                }
            }
        }
    }

    /**
     * 系统通知置读（26.11.23）。
     *
     * 失败只记日志：读通知这件事本身已经成功了，不能因为一次 update_cursor 失败，
     * 就把整个列表判成加载失败、把用户已经看到的内容撤掉。
     */
    private fun markSystemRead() {
        try {
            val code = MessageApi.acknowledgeSystem()
            if (code != 0) Logu.w("NoticeActivity", "系统通知置读失败 code=" + code)
        } catch (e: Exception) {
            Logu.w("NoticeActivity", "系统通知置读异常: " + e.javaClass.simpleName + " " + e.message)
        }
    }

    private fun continueLoading() {
        if (isAuthorMode) {
            bottom = true
            setRefreshing(false)
            return
        }
        val gen = loadGeneration
        val cur = cursor
        val type = pageType
        if (cur == null || (type != "like" && type != "reply" && type != "at")) {
            bottom = true
            setRefreshing(false)
            return
        }
        CenterThreadPool.run {
            try {
                val pair = when (type) {
                    "like" -> MessageApi.getLikeMsg(cur.id, cur.time)
                    "reply" -> MessageApi.getReplyMsg(cur.id, cur.time)
                    else -> MessageApi.getAtMsg(cur.id, cur.time)
                }
                runOnUiThread {
                    // 检查代次之后再改游标和列表，避免旧翻页请求污染刚刷新的首屏。
                    if (isDestroyed || gen != loadGeneration) return@runOnUiThread
                    val lastSize = messageList.size
                    val reordered = if (type == "like") {
                        LikeNoticeOrdering.appendPage(messageList, pair.second)
                    } else {
                        messageList.addAll(pair.second)
                        false
                    }
                    cursor = pair.first
                    bottom = cursor?.is_end ?: true
                    if (reordered) {
                        noticeAdapter?.notifyDataSetChanged()
                    } else if (messageList.size > lastSize) {
                        noticeAdapter?.notifyItemRangeInserted(lastSize, messageList.size - lastSize)
                    }
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                MsgUtil.err(e)
                runOnUiThread {
                    if (isDestroyed || gen != loadGeneration) return@runOnUiThread
                    // 失败只是这一页没拿到，**不是到底**：只回退页码并复位刷新，
                    // bottom 保持 false，用户滑到底还能再试（旧代码在这里 bottom = true，
                    // 一次失败就永久锁死翻页）
                    page--
                    setRefreshing(false)
                }
            }
        }
    }

    companion object {
        const val EXTRA_AUTHOR_MID = "message_author_mid"
        const val EXTRA_AUTHOR_NAME = "message_author_name"
    }
}
