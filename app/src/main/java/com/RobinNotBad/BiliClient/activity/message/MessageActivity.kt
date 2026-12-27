package com.RobinNotBad.BiliClient.activity.message

import com.RobinNotBad.BiliClient.util.UiText

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.activity.base.adaptLegacyRefreshDistance
import com.RobinNotBad.BiliClient.activity.user.FollowUsersActivity
import com.RobinNotBad.BiliClient.adapter.message.PrivateMsgSessionsAdapter
import com.RobinNotBad.BiliClient.api.MessageApi
import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.model.MessageAuthorUnread
import com.RobinNotBad.BiliClient.model.PrivateMsgSession
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.ui.widget.RotaryNestedScrollView
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MessageAuthorReadStore
import com.RobinNotBad.BiliClient.util.MsgNotifier
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SessionSorter
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.google.android.material.card.MaterialCardView

import org.json.JSONObject

class MessageActivity : InstanceActivity() {
    private lateinit var sessionsView: RecyclerView
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout

    /** 这一页真正的滚动容器：RecyclerView 在里面被撑成整页高，滚动由它负责（见 onCreate） */
    private lateinit var scrollView: RotaryNestedScrollView

    /** 会话数据源。适配器跟这里共用同一个 ArrayList，追加页时直接往里 add 就行 */
    private var sessionsList = ArrayList<PrivateMsgSession>()
    private var userMap = HashMap<Long, UserInfo>()
    private var sessionAdapter: PrivateMsgSessionsAdapter? = null

    /** 服务端是否表示还有更多会话（`data.has_more`） */
    private var hasMore = false

    /** 正在拉下一页。滚动监听会连着回调很多次，靠它防重复触发 */
    private var isLoadingMore = false

    /** 下一页游标：已加载会话里最老的 session_ts（微秒）。0 表示还没成功拉过第一页 */
    private var nextEndTs = 0L

    /** 「没有更多会话了」只提示一次，别每次滚到底都弹 */
    private var endTipShown = false

    /**
     * 整表重拉的代次。发完私信返回的刷新、下拉刷新、长按菜单动作后的刷新可能撞车，
     * 晚到的旧响应靠它丢掉，免得把新数据又盖回旧的。
     */
    private var loadGeneration = 0

    /**
     * Android 13+ 弹通知需要 POST_NOTIFICATIONS 运行时权限；没授权时
     * [MsgNotifier.notifyNewMessages] 会因 `areNotificationsEnabled()` 为 false 直接放弃。
     * 放在消息页请求最自然：用户此刻正在看消息，能理解为什么要通知。
     */
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /**
     * 会话页返回（反馈 #166：给某人发完私信退出后，那个人该重新排到最上面）。
     *
     * 只在会话页回 RESULT_OK 时重拉：会话页只在"真的发出消息"时才置结果
     * （见 PrivateMsgActivity.writeMsgLauncher 与 WriteReplyActivity 的发送成功分支），
     * 单纯点进去看一眼就返回不会触发，所以不用无条件 onResume 重拉——那种写法每次返回
     * 都要整表替换一次（闪一下、丢滚动位置、多一个网络往返），代价白付。
     */
    private val sessionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            when (result.resultCode) {
                RESULT_OK -> loadSessions(scrollToListTop = true)
                // 26.11.30：会话页把会话读成已读（ack 成功）也回一个码，返回时重拉一次列表。
                // 不重拉的话，刚读掉的那行未读还停在列表上（两个页面各持一份会话对象，
                // 那边清零这边看不见），用户看到的就是「点进去也消不掉」。这种返回不滚回顶部。
                RESULT_FIRST_USER -> loadSessions()
            }
        }

    /** 通知页可能消费服务端未读，返回后更新一键已读所用的分类快照。 */
    private val noticeLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (::swipeRefreshLayout.isInitialized) loadSessions()
        }

    /** 从某位作者的未读详情返回：那边加载成功即登记本地已读并回 RESULT_OK，这里重拉作者角标。 */
    private val authorUnreadLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) loadSessions()
        }

    /**
     * 可选功能页面的返回（只有私有构建里才有这种页面）。
     *
     * 那几个页面改完会回 RESULT_OK（改的又正好是列表上看得到的标记与排序），
     * 所以只要改过就按服务端状态重拉一次；点进去看一眼不会有 RESULT_OK。
     */
    private val optionalPageLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) loadSessions()
        }

    /**
     * 会话列表长按菜单的宿主回调。
     *
     * 菜单在私有侧（没有 `private/` 时门面恒为空、长按什么都不发生），
     * 但「改完重拉列表」和「用 launcher 开页并接住返回结果」是这一页才有的能力，
     * 私有侧拿不到，所以由这里提供。
     */
    private val sessionMenuHost = object : OptionalFeatures.ChatSessionMenuHost {
        override fun onOptionalSessionsChanged() {
            loadSessions()
        }

        override fun onOpenOptionalPage(intent: Intent) {
            optionalPageLauncher.launch(intent)
        }
    }

    @SuppressLint("SetTextI18n", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        asyncInflate(R.layout.activity_message) { _, _ ->
            swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
            swipeRefreshLayout.adaptLegacyRefreshDistance()
            // 下拉刷新：首屏加载期间先禁用，加载成功或失败后都打开（见 loadSessions / onSessionsFailed）。
            // 没有这个监听时，isEnabled 打开也拉不动，用户只能退出去重进。
            swipeRefreshLayout.setOnRefreshListener { loadSessions(refreshFans = true) }
            swipeRefreshLayout.isEnabled = false
            swipeRefreshLayout.isRefreshing = true

            val settingBtn = findViewById<MaterialCardView>(R.id.setting_btn)
            settingBtn.setOnClickListener {
                val intent = Intent(this, MessageSettingsActivity::class.java)
                startActivity(intent)
            }

            // 一键已读消息（26.12.05）：私信会话逐条 update_ack + 系统通知 acknowledgeSystem 是真已读；
            // 回复/赞/@ 没有置读接口，只把本地角标清零并如实提示「刷新后会恢复」。
            findViewById<MaterialCardView>(R.id.mark_all_read_btn).setOnClickListener { promptMarkAllRead() }

            val reply = findViewById<MaterialCardView>(R.id.reply)
            reply.setOnClickListener {
                val intent = Intent()
                intent.setClass(this, NoticeActivity::class.java)
                intent.putExtra("type", "reply")
                noticeLauncher.launch(intent)
                (findViewById<TextView>(R.id.reply_text)).text = UiText.of("回复我的")
            }

            val like = findViewById<MaterialCardView>(R.id.like)
            like.setOnClickListener {
                val intent = Intent()
                intent.setClass(this, NoticeActivity::class.java)
                intent.putExtra("type", "like")
                noticeLauncher.launch(intent)
                (findViewById<TextView>(R.id.like_text)).text = UiText.of("收到的赞")
            }

            // 「关注了我」（26.12.12）：自己的粉丝列表 + 回关，页内判据见 FollowUsersActivity.selfFans。
            // 刻意**不显示未读数、也不调** `x/relation/followers/unread/count`：那个接口一调就会把
            // B 站自己的「新粉丝」未读重置掉，只是看一眼消息页就把红点吃掉，副作用太大。
            findViewById<MaterialCardView>(R.id.fans).setOnClickListener {
                val selfMid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
                if (selfMid == 0L) {
                    MsgUtil.showMsg(getString(R.string.msg_fans_need_login))
                    return@setOnClickListener
                }
                startActivity(
                    Intent(this, FollowUsersActivity::class.java)
                        .putExtra("mid", selfMid)
                        .putExtra("mode", 1)
                )
            }

            val at = findViewById<MaterialCardView>(R.id.at)
            at.setOnClickListener {
                val intent = Intent()
                intent.setClass(this, NoticeActivity::class.java)
                intent.putExtra("type", "at")
                noticeLauncher.launch(intent)
                (findViewById<TextView>(R.id.at_text)).text = UiText.of("@我")
            }

            val system = findViewById<MaterialCardView>(R.id.system)
            system.setOnClickListener {
                val intent = Intent()
                intent.setClass(this, NoticeActivity::class.java)
                intent.putExtra("type", "system")
                noticeLauncher.launch(intent)
            }

            sessionsView = findViewById(R.id.sessions_list)
            sessionsView.isNestedScrollingEnabled = false

            // 这一页实际的滚动容器是外层 NestedScrollView：里面的 RecyclerView 高度是
            // match_parent，被 ScrollView 用 UNSPECIFIED 量成整页高，自己滚不动。
            // 所以「加载更多」挂在它的滚动上，而不是 RecyclerView 上（反馈 #166）。
            scrollView = findViewById(R.id.scrollView)
            scrollView.isFocusable = true
            scrollView.isFocusableInTouchMode = true
            scrollView.requestFocus()
            scrollView.setOnScrollChangeListener(
                NestedScrollView.OnScrollChangeListener { _: NestedScrollView, _: Int, _: Int, _: Int, _: Int ->
                    maybeLoadMoreIfNearBottom()
                }
            )

            loadSessions()

            // 教程改由 BaseActivity 按 Tutorials 注册表集中触发
        }
    }

    // ==================== 一键已读私信（26.12.05） ====================

    /** 正在批量置读：确认框与结果提示期间再点不重复发请求 */
    private var markingAllRead = false

    /** 成功加载的当前页快照；刷新中或失败时不允许旧请求作为「全部已读」依据。 */
    private var readSnapshot: MessageReadSnapshot? = null
    private var loadAccount: MessageReadAccount? = null

    private fun currentReadAccount() = MessageReadAccount(
        SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L),
        NetWorkUtil.getAccountGeneration()
    )

    private fun promptMarkAllRead() {
        if (markingAllRead) return
        val snapshot = readSnapshot
        if (snapshot == null || !snapshot.owns(currentReadAccount(), loadGeneration)) {
            MsgUtil.showMsg(getString(R.string.msg_read_unknown))
            return
        }
        val plan = snapshot.plan(sessionsList)
        if (!plan.hasAction) {
            MsgUtil.showMsg(getString(when {
                plan.incompleteSessions -> R.string.msg_read_unloaded
                plan.unknownCounts -> R.string.msg_read_unknown
                else -> R.string.msg_read_no_unread
            }))
            return
        }
        val message = ArrayList<String>()
        if (plan.requests.isNotEmpty()) message.add(getString(R.string.msg_read_confirm_message, plan.requests.size))
        if (plan.system) message.add(getString(R.string.msg_read_confirm_system))
        if (plan.localOnly) message.add(getString(R.string.msg_read_fake_cleared))
        if (plan.incompleteSessions) message.add(getString(R.string.msg_read_unloaded))
        if (plan.unknownCounts) message.add(getString(R.string.msg_read_partial_unknown))
        TerminalDialog.confirm(
            context = this,
            title = getString(R.string.msg_read_confirm_title),
            message = message.joinToString("\n"),
            confirmText = getString(R.string.msg_read_confirm_action),
            cancelText = getString(R.string.btn_cancel),
            confirmIsDanger = false
        ) {
            if (!markingAllRead && snapshot.owns(currentReadAccount(), loadGeneration)) {
                markAllRead(snapshot, plan)
            } else if (!markingAllRead) {
                MsgUtil.showMsg(getString(R.string.msg_read_unknown))
            }
        }.show()
    }

    /** 不再无条件清总数：重拉后只用当前账号的私信真值更新菜单临时角标。 */
    private fun markAllRead(snapshot: MessageReadSnapshot, plan: MessageReadPlan) {
        markingAllRead = true
        readSnapshot = null
        CenterThreadPool.run {
            val result = plan.execute(
                isCurrent = { snapshot.account == currentReadAccount() },
                ack = { req ->
                    try {
                        PrivateMsgApi.updateAck(req.talkerId, req.sessionType, req.ackSeqno)
                            .optInt("code", -1) == 0
                    } catch (e: Exception) {
                        Logu.w("MessageActivity", "一键已读会话失败: " + e.message)
                        false
                    }
                },
                ackSystem = {
                    try {
                        MessageApi.acknowledgeSystem(true) {
                            snapshot.account == currentReadAccount()
                        } == 0
                    } catch (e: Exception) {
                        Logu.w("MessageActivity", "一键已读系统通知失败: " + e.message)
                        false
                    }
                }
            )
            runOnUiThread {
                markingAllRead = false
                if (isDestroyed || result.interrupted || snapshot.account != currentReadAccount()) return@runOnUiThread
                val text = StringBuilder(getString(R.string.msg_read_result, result.ok, result.failed))
                if (result.systemOk == false) text.append('\n').append(getString(R.string.msg_read_system_failed))
                if (result.systemOk == true) text.append('\n').append(getString(R.string.msg_read_system_done))
                if (plan.localOnly) text.append('\n').append(getString(R.string.msg_read_fake_cleared))
                if (plan.incompleteSessions) text.append('\n').append(getString(R.string.msg_read_unloaded))
                if (plan.unknownCounts) text.append('\n').append(getString(R.string.msg_read_partial_unknown))
                MsgUtil.showMsgLong(text.toString())
                loadSessions()
            }
        }
    }

    // ==================== 未读通知作者 ====================

    /**
     * 后台读取三类通知的最新页并按作者聚合，再画消息页顶部的作者条。
     *
     * 列表请求全部走带未来游标的只读预览，进入消息页不会把别人的未读点赞 / 回复 / @ 一起清掉。
     * 失败保留上一次画面，不把角标误画成 0。
     */
    private fun loadUnreadAuthors(stats: JSONObject, parentGeneration: Int) {
        val account = loadAccount ?: return
        CenterThreadPool.run {
            val groups = try {
                MessageApi.loadUnreadAuthors(stats, MessageAuthorReadStore.getAcknowledged())
            } catch (e: Exception) {
                Logu.w("MessageActivity", "未读通知作者加载失败：" + e.message)
                null
            }
            runOnUiThread {
                if (isDestroyed || parentGeneration != loadGeneration || account != currentReadAccount()) return@runOnUiThread
                if (groups != null) renderUnreadAuthors(groups)
            }
        }
    }

    private fun renderUnreadAuthors(groups: List<MessageAuthorUnread>) {
        val section = findViewById<View>(R.id.author_unread_section) ?: return
        val list = findViewById<LinearLayout>(R.id.author_unread_list) ?: return
        list.removeAllViews()
        if (groups.isEmpty()) {
            section.visibility = View.GONE
            return
        }

        for (group in groups) {
            val item = layoutInflater.inflate(R.layout.cell_unread_author, list, false)
            val avatar = item.findViewById<ImageView>(R.id.author_avatar)
            val badge = item.findViewById<TextView>(R.id.author_unread_badge)
            val name = item.findViewById<TextView>(R.id.author_name)

            name.text = group.name
            badge.text = getString(R.string.msg_author_unread_badge, group.count)
            badge.visibility = if (group.count > 0) View.VISIBLE else View.GONE
            GlideUtil.requestRound(avatar, group.avatar, R.mipmap.akari)

            item.contentDescription = getString(
                R.string.msg_author_unread_a11y, group.name, group.count
            )
            item.setOnClickListener { openUnreadAuthor(group) }
            list.addView(item)
        }
        section.visibility = View.VISIBLE
    }

    private fun openUnreadAuthor(group: MessageAuthorUnread) {
        val intent = Intent(this, NoticeActivity::class.java)
            .putExtra(NoticeActivity.EXTRA_AUTHOR_MID, group.mid)
            .putExtra(NoticeActivity.EXTRA_AUTHOR_NAME, group.name)
        authorUnreadLauncher.launch(intent)
    }

    /**
     * 请求通知权限（仅 Android 13+）。
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED
        ) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * 拉第一页会话并刷新界面。长按菜单里的动作改过服务端状态后由适配器回调再次调用
     * （服务端才是唯一真相）。
     *
     * @param scrollToListTop 刷新后是否滚回列表顶部。只在「发完私信返回」时为 true，
     *                        让刚聊过的那个人露在最上面（反馈 #166）。
     * @param refreshFans     是否忽略「新增粉丝数」的缓存重算一次（下拉刷新 = 用户主动要最新值）。
     */
    private fun loadSessions(scrollToListTop: Boolean = false, refreshFans: Boolean = false) {
        val generation = ++loadGeneration
        val account = currentReadAccount()
        loadAccount = account
        readSnapshot = null
        CenterThreadPool.run {
            // #177：四个请求以前挤在同一个 try 里，任何一个挂了整页就是空白。
            // 现在按「通知计数 / 会话列表 / 头像昵称 / 私信未读」四段各自兜底：
            // 计数与昵称失败都还能出内容，只有会话列表本身失败才整体报错。
            val stats: JSONObject? = try {
                MessageApi.getUnread()
            } catch (e: Exception) {
                // 顶部括号里的数字而已，拉不到就不画——写 0 会让用户以为真没有新提醒
                Logu.w("MessageActivity", "通知计数加载失败：" + e.message)
                null
            }
            val page = try {
                PrivateMsgApi.getSessionsPage(PrivateMsgApi.SESSIONS_PAGE_SIZE, 0)
            } catch (e: Exception) {
                Logu.w("MessageActivity", "会话列表加载失败：" + e.message)
                onSessionsFailed(e, account, generation)
                return@run
            }
            val list = page.sessions
            // 必须在混入群会话前取得个人页自己的游标。
            val individualEndTs = MessageSessionPageCursor.oldest(list)
            // 应援团 / 官方群（26.11.23）：它们在另一份列表里（get_sessions 的请求参数
            // session_type=3），用户会话那一页根本不含它们，所以原来一条都看不到。
            // 用户拍板「有未读才混排进主列表」：只并未读>0 的，免得一堆老群把手表那一屏塞满。
            // 这一份拉失败不影响主列表——群消息少看一次比整页空白好。
            val groupSessions = try {
                PrivateMsgApi.getSessionsPage(
                    PrivateMsgApi.SESSIONS_PAGE_SIZE, 0, PrivateMsgApi.LIST_TYPE_FAN_GROUP
                ).sessions.filter { it.unreadTotal() > 0 }
            } catch (e: Exception) {
                Logu.w("MessageActivity", "应援团会话加载失败：" + e.message)
                emptyList<PrivateMsgSession>()
            }
            for (group in groupSessions) {
                if (list.none { it.talkerUid == group.talkerUid && it.sessionType == group.sessionType }) list.add(group)
            }
            // 置顶优先 → 未读优先 → 维持服务端原序。原先只按「未读优先」排，
            // 会把置顶但没未读的会话挤到下面去（见 SessionSorter 的类注释）。
            SessionSorter.sort(list)
            val uidList = ArrayList<Long>()
            for (item in list) {
                // 系统会话（UP主小助手 / 系统通知 / 客服…）的 talker_id 是服务端合成的，
                // 粉丝团会话的 talker_id 是粉丝团 id——两者都查不到 user/cards，
                // 塞进去还会让这个批量接口整单失败、连累正常会话的昵称头像
                if (!item.isSystem() && !item.isFanGroup()) uidList.add(item.talkerUid)
            }
            // 查不到名字头像不该让整页消失：适配器会回落到会话自带的名字与 mid
            val users = try {
                PrivateMsgApi.getUsersInfo(uidList)
            } catch (e: Exception) {
                Logu.w("MessageActivity", "会话用户信息加载失败：" + e.message)
                HashMap<Long, UserInfo>()
            }
            // 角标只写回「私信未读的真值」：通知类（回复/赞/@）在这一页顶部就有计数、
            // 点进去就是全量列表，按老语义视为已看；私信未读则要靠会话页的 update_ack 逐条消，
            // 在这里清零就会「清零→回菜单又被刷新器恢复」地反复闪（26.11.20）。
            // 取不到真值时留 -1，回主线程就不写，保留原值。
            val privateUnread = try {
                MessageApi.checkPrivateMsgUnread(true)
            } catch (e: Exception) {
                MsgUtil.err(e)
                -1
            }
            val adapter = PrivateMsgSessionsAdapter(
                this, list, users,
                onOpenSession = { session -> openSession(session) },
                sessionMenuHost = sessionMenuHost
            )
            runOnUiThread {
                // 晚到的旧响应直接丢，别把刚刷新出来的新顺序又盖回去
                if (isDestroyed || generation != loadGeneration || account != currentReadAccount()) return@runOnUiThread
                swipeRefreshLayout.isRefreshing = false
                // 成功路径同样要放开下拉刷新：只在失败时打开的话，首屏成功后它永远停在禁用态
                swipeRefreshLayout.isEnabled = true
                // #177：计数拉不到就保持按钮原样，不画「(0 未读)」
                val unreadStats = stats
                val counts = NoticeReadCounts.from(unreadStats)
                // 未返回的类别不覆盖旧提示；明确的 0 才能去掉分类数字。
                fun paintNotice(id: Int, label: String, count: Int?) {
                    if (count == null) return
                    findViewById<TextView>(id).text = label +
                            if (count > 0) ("(" + count + UiText.of("未读)")) else ""
                }
                paintNotice(R.id.reply_text, UiText.of("回复我的"), counts?.reply)
                paintNotice(R.id.like_text, UiText.of("收到的赞"), counts?.like)
                paintNotice(R.id.at_text, UiText.of("@我"), counts?.at)
                // 分类数据不完整不能把旧作者条画成空。
                if (unreadStats != null && counts?.localCountsKnown == true) loadUnreadAuthors(unreadStats, generation)
                sessionsList = list
                userMap = users
                hasMore = page.hasMore
                nextEndTs = individualEndTs
                readSnapshot = MessageReadSnapshot(
                    account, generation, counts, privateUnread.takeIf { it >= 0 }
                )
                isLoadingMore = false
                endTipShown = false
                sessionAdapter = adapter
                sessionsView.layoutManager = CustomLinearManager(this)
                sessionsView.adapter = adapter
                // 只清「确实看完了」的部分：通知类已视为已看，私信未读按服务端真值写回，
                // 用户每读完一条会话再回来，这个数就会降一格，直到 0
                if (privateUnread >= 0) {
                    SharedPreferencesUtil.putInt(SharedPreferencesUtil.MESSAGE_UPDATE_NUM, privateUnread)
                    // 真清零了才撤通知（否则"看过了通知还在"）
                    if (privateUnread == 0) MsgNotifier.cancel(this)
                }
                // 发完私信回来：滚回列表顶部，让刚聊过的那个人露出来（#166）
                if (scrollToListTop) sessionsView.post {
                    scrollView.smoothScrollTo(0, sessionsView.top)
                }
                // 第一页撑不满一屏就先续下一页：内容不够高时滚不动，
                // 光靠滚动监听永远触发不了加载（#166）
                sessionsView.post { maybeLoadMoreIfNearBottom() }
                // 「关注了我」卡片上的新增粉丝数：独立于会话列表，慢一点回来也不影响这一页
                refreshFansNewCount(refreshFans)
            }
        }
    }

    /**
     * 刷新「关注了我」卡片上的新增粉丝数。
     *
     * <p>数字怎么算由可选私有功能决定（公开侧只负责画）：`null`（没有基准 / 没算出来）
     * 就退回纯「关注了我」，不画一个假的 0。
     */
    private fun refreshFansNewCount(force: Boolean) {
        val label = findViewById<TextView>(R.id.fans_text) ?: return
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) == 0L) {
            label.text = getString(R.string.text_message_fans)
            return
        }
        // 先把上次的结果画上（不发请求），再后台更新：反复进出消息页时数字不会闪一下空白
        paintFansNewCount(label, OptionalFeatures.fansNewCountCached())
        CenterThreadPool.run {
            val count = OptionalFeatures.fansNewCountRefresh(force)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                paintFansNewCount(label, count)
            }
        }
    }

    /** 把「关注了我」的角标画上去：[count] 为 -1（或 0）时只留纯文字。 */
    private fun paintFansNewCount(label: TextView, count: Int) {
        val badge = OptionalFeatures.fansNewCountBadge(count)
        label.text = if (badge == null) {
            getString(R.string.text_message_fans)
        } else {
            getString(R.string.text_message_fans) + (OptionalFeatures.fansNewBadgeLabel(this, badge) ?: "")
        }
    }

    /**
     * 从「关注了我」页返回时重画一次数字：那一页会把基准推到现在看到的最新一条，
     * 刚看过的那些不该再算作「新增」。只看缓存，不发请求。
     */
    override fun onResume() {
        super.onResume()
        if (::swipeRefreshLayout.isInitialized) {
            if (loadAccount != currentReadAccount()) loadSessions()
            else refreshFansNewCount(force = false)
        }
    }

    /**
     * 会话列表这一跳失败时复位界面并给出提示（反馈 #177）。
     *
     * 不复位的话下拉刷新会一直转圈、SwipeRefreshLayout 还停在禁用态，用户除了杀进程没有别的办法；
     * 也不清空已有列表——已经看到的内容比空白页有用，下拉一次就是重试。
     */
    private fun onSessionsFailed(e: Exception, account: MessageReadAccount, generation: Int) {
        runOnUiThread {
            if (isDestroyed || generation != loadGeneration || account != currentReadAccount()) return@runOnUiThread
            swipeRefreshLayout.isRefreshing = false
            swipeRefreshLayout.isEnabled = true
            MsgUtil.err(e)
        }
    }

    /** 打开某个会话页。走 launcher 而不是直接 startActivity，是为了收到「发过私信」的结果（#166）。 */
    private fun openSession(session: PrivateMsgSession) {
        val intent = Intent(this, PrivateMsgActivity::class.java)
        intent.putExtra("uid", session.talkerUid)
        // 已读到哪一条（26.11.23）：会话页拿它当 update_ack 的 ack_seqno。
        // 之前这里什么也没传，会话页只能 ack 0，服务端不认，未读永远消不掉（#281）。
        intent.putExtra(PrivateMsgActivity.EXTRA_MAX_SEQNO, session.maxSeqno)
        // 系统会话没有真实 mid，标题只能用会话自带的账号名（26.11.20）
        if (session.isSystem()) {
            intent.putExtra(PrivateMsgActivity.EXTRA_SYSTEM_NAME, session.accountName)
        } else if (session.isFanGroup()) {
            // 粉丝团会话的 talker_id 是粉丝团 id，同样查不到用户资料，标题用团名兜底（26.11.23）
            intent.putExtra(PrivateMsgActivity.EXTRA_SESSION_NAME, session.groupName)
        }
        // 拉消息与已读都要按会话类型走：粉丝团是 session_type=2（26.11.23）
        intent.putExtra(PrivateMsgActivity.EXTRA_SESSION_TYPE, session.sessionType)
        // 置顶 / 免打扰（26.12.12）：聊天页左滑打开「用户简略页」时直接带过去，省一次请求
        intent.putExtra(PrivateMsgActivity.EXTRA_TOP, session.isTop())
        intent.putExtra(PrivateMsgActivity.EXTRA_DND, session.isDnd())
        sessionLauncher.launch(intent)
    }

    /** 列表里最老的 session_ts，作为下一页的 end_ts 游标；都没有时间戳时返回 0。 */
    /**
     * 加载下一页会话（反馈 #166：原来只拉一页 size=20，看着就是「十几个就不加载了」）。
     *
     * 拿已加载会话里最老的 session_ts 当 `end_ts` 往更早翻，接口说明见
     * [PrivateMsgApi.getSessionsPage]。新页只在页内排一次序后追加，不整表重排——
     * 服务端已经把「置顶 → 时间倒序」给好了，跨页顺序不会有实质变化。
     */
    private fun loadMoreSessions() {
        if (isLoadingMore || !hasMore) return
        // 整表刷新期间旧列表仍在屏幕上，不能用新代次替旧游标发请求。
        if (readSnapshot?.owns(currentReadAccount(), loadGeneration) != true) return
        val cursor = nextEndTs
        if (cursor <= 0L) {
            // 一个 session_ts 都没拿到就没法翻页：宁可停下并提示，也别拿 0 反复拉同一页
            markNoMore(incomplete = true)
            return
        }
        val account = loadAccount ?: return
        if (account != currentReadAccount()) return
        isLoadingMore = true
        val generation = loadGeneration
        // 主线程先拍一份已显示会话的 uid 快照，后台线程只拿它过滤，不去读会变的 sessionsList
        val knownSessions = sessionsList.mapTo(HashSet()) { it.sessionType to it.talkerUid }
        MsgUtil.showMsg(UiText.of("加载更多中..."))
        CenterThreadPool.run {
            try {
                val page = PrivateMsgApi.getSessionsPage(PrivateMsgApi.SESSIONS_PAGE_SIZE, cursor)
                val nextCursor = MessageSessionPageCursor.next(page.sessions, cursor)
                val fresh = ArrayList<PrivateMsgSession>()
                for (item in page.sessions) {
                    if (knownSessions.add(item.sessionType to item.talkerUid)) fresh.add(item)
                }
                SessionSorter.sort(fresh)
                val uidList = ArrayList<Long>()
                for (item in fresh) if (!item.isSystem()) uidList.add(item.talkerUid)
                val users =
                    if (uidList.isEmpty()) HashMap<Long, UserInfo>() else PrivateMsgApi.getUsersInfo(uidList)
                runOnUiThread {
                    if (isDestroyed || generation != loadGeneration || account != currentReadAccount()) return@runOnUiThread
                    isLoadingMore = false
                    userMap.putAll(users)
                    sessionAdapter?.appendSessions(fresh)
                    // 即使这一页全是重复行，只要原始个人页游标正常推进，就继续。
                    // 相等或逆向游标不能再发同一页；保留新行，明确提示未能继续。
                    if (page.hasMore && nextCursor == null) {
                        markNoMore(incomplete = true)
                        return@runOnUiThread
                    }
                    if (nextCursor != null) nextEndTs = nextCursor
                    hasMore = page.hasMore
                    if (hasMore) sessionsView.post { maybeLoadMoreIfNearBottom() } else markNoMore()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    // 失败要复位，滚到底再触发一次就能重试；旧页不能改新页状态。
                    if (isDestroyed || generation != loadGeneration || account != currentReadAccount()) return@runOnUiThread
                    isLoadingMore = false
                    MsgUtil.err(e)
                }
            }
        }
    }

    /** 到底了：关掉继续加载，并且只提示一次。 */
    private fun markNoMore(incomplete: Boolean = false) {
        hasMore = false
        if (endTipShown) return
        endTipShown = true
        MsgUtil.showMsg(if (incomplete) getString(R.string.msg_read_pagination_stalled) else UiText.of("没有更多会话了"))
    }

    /**
     * 内容不满一屏、或已滚到离底部不到半屏时，接着拉下一页。
     *
     * 用半屏当阈值而不是固定像素：手表屏幕差得多，固定值在小屏上等于到底才拉（要空等一次
     * 网络），在大屏上又太早。这里没有现成的 dp 换算工具，按屏幕比例最稳。
     */
    private fun maybeLoadMoreIfNearBottom() {
        if (!hasMore || isLoadingMore) return
        val content = scrollView.getChildAt(0)?.height ?: return
        val remaining = content - (scrollView.scrollY + scrollView.height)
        if (remaining <= scrollView.height / 2) loadMoreSessions()
    }
}
