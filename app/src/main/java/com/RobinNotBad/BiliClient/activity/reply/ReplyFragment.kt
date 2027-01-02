package com.RobinNotBad.BiliClient.activity.reply

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.activity.video.ShortVideoDetailWarm
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.api.ReplySectionMode
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.event.ReplyEvent
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.LocalReplyCache
import com.RobinNotBad.BiliClient.util.ReplyFetchPolicy
import com.RobinNotBad.BiliClient.util.ReplyPresence
import com.RobinNotBad.BiliClient.util.ReplyState
import com.RobinNotBad.BiliClient.util.ReplyStateStore
import com.RobinNotBad.BiliClient.util.ReplyTombstoneStore
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TimeUtil
import com.RobinNotBad.BiliClient.util.view.LandscapeContent
import java.util.Collections
import java.util.HashSet
import java.util.Locale

class ReplyFragment : RefreshListFragment() {

    private var dontload: Boolean = false
    var aid: Long = 0
    var mid: Long = 0
    var sort: Int = 3
    var type: Int = 0
    var count: Int = 0
    var replyList: ArrayList<Reply>? = null
    var replyAdapter: ReplyAdapter? = null
    var replyType: Int = ReplyApi.REPLY_TYPE_VIDEO
    private var seek: Long = 0

    /**
     * 评论里的时间戳点了要往哪走（视频详情页注入成"从这里起播"）。
     * 没注入时评论区行为与从前完全一致——本 Fragment 也用在动态、消息等没有视频上下文的场景。
     * 带自定义 setter：adapter 可能先建、后注入（宿主拿到 VideoInfo 的时机晚于首屏渲染）。
     */
    var onSeekToTime: ((Int) -> Unit)? = null
        set(value) {
            field = value
            replyAdapter?.onSeekToTime = value
        }

    /** 视频总时长（秒），用于校验评论时间戳没越界；0 表示未知，不做时间戳识别。 */
    var videoDurationSec: Int = 0
        set(value) {
            field = value
            replyAdapter?.videoDurationSec = value
        }

    // 翻页游标会被后台线程读写，标 @Volatile 保证可见性：
    // 否则主线程刚清空的游标，后台线程可能还拿着旧值去请求上一页
    @Volatile
    private var pagination: String = ""

    private var isManager: Boolean = false

    // 评论主题状态：UP 主关闭/当前视频评论功能关闭时在评论页显示对应提示，精选/筛选时把输入提示带到输入框。
    // 只在主楼首页响应里更新；翻页、楼中楼请求不改这两个值。
    private var sectionMode: ReplySectionMode = ReplySectionMode.UNKNOWN
    private var sectionInputHint: String? = null

    // 加载世代号：每次 refresh（下拉刷新、换排序、换视频）都自增。
    // 所有异步回调都要跟出发时记下的世代号比对，不是当前世代就直接丢弃；
    // 否则旧请求的响应会覆盖新请求刚拉到的列表，评论区表现为"跳来跳去"
    @Volatile
    private var loadGeneration: Int = 0

    // 是否真的拉到评论末尾。用 @Volatile 是因为它会在后台线程的重试循环里被反复读、在主线程被写；
    // 父类的 bottom 是给滚动监听用的界面状态，不能拿来当线程间的同步标志
    @Volatile
    private var isEnd: Boolean = false

    // 空页用尽后的冷却截止时间（毫秒时间戳）。这段时间里继续往下滚不发请求，
    // 过后允许用户自己再试一次——见 [continueLoading] 里的空页分支注释。
    @Volatile
    private var retryCooldownUntil: Long = 0L

    // 已经进过列表的 rpid。翻页/下拉刷新时服务端会把同一条评论再吐一遍（置顶、游标回退、
    // 刚发完评论服务端列表还没稳定都会出现），不去重就会出现两条一样的评论、位号整体错位。
    // 用同步 Set：写入在主线程，翻页过滤在后台线程。
    @Volatile
    private var loadedRpids: MutableSet<Long> = Collections.synchronizedSet(HashSet<Long>())

    // 本页自己刚发出去的评论。分页失败/首屏刷不出来时拿它把评论补回列表，
    // 不让"我明明发出去了"变成一片空白（详见 util/ReplyFetchPolicy.kt 的 LocalReplyCache）
    private val localReplies = LocalReplyCache()

    private var account: Long = 0L

    // 跨页状态监听：别的页面点赞/点踩/删除后，这里立即把对应条目刷新掉。
    // 必须在 onDestroyView 里摘掉，否则页面销毁后仍被 Store 持有着，回调里碰 view 会崩、页面也回收不了
    private val storeListener: ReplyStateStore.Listener = object : ReplyStateStore.Listener {
        override fun onReplyStateChanged(state: ReplyState) {
            runOnUiThread { applyStateFromStore(state) }
        }
    }

    companion object {
        // 单次翻页的总超时上限。没有这个兜底时，只要服务端把连接吊住，
        // isLoading / isRefreshing 就永远不复位，评论区从此彻底卡死（再也上拉不动）
        private const val LOAD_DEADLINE_MS = 30_000L

        // 连续空页的容忍次数。服务端偶发返回空页就判定"到底了"会丢内容，
        // 但无限重试又会造成请求风暴，所以两者取一个上限
        private const val MAX_EMPTY_PAGES = 5

        // 空页用尽后的冷却时长。不能直接封口（那就是 #171「评论只翻得动三四条」），
        // 也不能立刻再打一轮（那就是请求风暴），所以冷却这么久再放行一次重试
        private const val EMPTY_PAGE_COOLDOWN_MS = 15_000L
        fun newInstance(aid: Long, type: Int): ReplyFragment {
            val fragment = ReplyFragment()
            val args = Bundle()
            args.putLong("aid", aid)
            args.putInt("type", type)
            fragment.arguments = args
            return fragment
        }

        fun newInstance(aid: Long, type: Int, dontload: Boolean): ReplyFragment {
            val fragment = ReplyFragment()
            val args = Bundle()
            args.putLong("aid", aid)
            args.putInt("type", type)
            args.putBoolean("dontload", dontload)
            fragment.arguments = args
            return fragment
        }

        fun newInstance(aid: Long, type: Int, seek_rpid: Long): ReplyFragment {
            val fragment = ReplyFragment()
            val args = Bundle()
            args.putLong("aid", aid)
            args.putInt("type", type)
            args.putLong("seek", seek_rpid)
            fragment.arguments = args
            return fragment
        }

        fun newInstance(aid: Long, type: Int, dontload: Boolean, seek_rpid: Long): ReplyFragment {
            val fragment = ReplyFragment()
            val args = Bundle()
            args.putLong("aid", aid)
            args.putInt("type", type)
            args.putBoolean("dontload", dontload)
            args.putLong("seek", seek_rpid)
            fragment.arguments = args
            return fragment
        }

        fun newInstance(aid: Long, type: Int, count: Int, seek_rpid: Long, up_mid: Long): ReplyFragment {
            val fragment = ReplyFragment()
            val args = Bundle()
            args.putLong("aid", aid)
            args.putInt("count", count)
            args.putInt("type", type)
            args.putLong("seek", seek_rpid)
            args.putLong("mid", up_mid)
            fragment.arguments = args
            return fragment
        }

    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (arguments != null) {
            aid = arguments!!.getLong("aid", 0)
            count = arguments!!.getInt("count", 0)
            type = arguments!!.getInt("type", 0)
            replyType = type
            dontload = arguments!!.getBoolean("dontload", false)
            seek = arguments!!.getLong("seek", -1)
            mid = arguments!!.getLong("mid", -1)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        setForceSingleColumn()
        super.onViewCreated(view, savedInstanceState)

        LandscapeContent.applyTo(recyclerView)

        setOnRefreshListener { refresh(aid) }
        setOnLoadMoreListener { continueLoading(it) }

        Log.e("debug-av号", aid.toString())

        replyList = ArrayList()

        account = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        ReplyStateStore.instance.addListener(storeListener)

        if (!dontload) refresh(aid)
    }

    override fun onDestroyView() {
        // 必须在 view 销毁时摘监听：Store 是进程内的，留着这个 fragment 就回收不掉，
        // 回调里再碰 recyclerView 就是 null/已销毁的 view
        ReplyStateStore.instance.removeListener(storeListener)
        super.onDestroyView()
    }

    fun setManager(source: Any?) {
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) == 0L) return

        try {
            if (source != null) {
                if (source is List<*>) {
                    val staffs = source as List<UserInfo>
                    for (userInfo in staffs) {
                        if (userInfo.mid == SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)) {
                            isManager = true
                            break
                        }
                    }
                } else if (source is UserInfo) {
                    isManager = source.mid == SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
                }
            }
        } catch (e: Exception) {
            MsgUtil.err(e)
        }
    }

    /**
     * 保证 adapter 存在并跟当前的列表/类型/计数同步。
     *
     * <p>首屏数据、失败兜底、自己发评论三条路都可能先于首屏响应到达界面，统一走这里，
     * 避免每条路径各写一份"先 new adapter 再 setAdapter"（写漏一处就是空列表或类型错）。
     */
    private fun ensureReplyAdapter() {
        val list = replyList ?: return
        val existing = replyAdapter
        // 评论来源变了（换视频、或首屏兜底换了评论区类型）就必须重建：
        // oid/type 是 adapter 的 val，留着旧值会把后续点赞发到错的评论区
        if (existing != null && (existing.oid != aid || existing.replyType != replyType)) {
            existing.retireWriteTarget()
            replyAdapter = null
        }
        if (replyAdapter == null) {
            val adapter = ReplyAdapter(requireContext(), list, aid, mid, 0L, replyType, sort, replyType)
            adapter.count = count.toLong()
            adapter.isManager = isManager
            // 空态可能先于 adapter 到来（如首屏还没回来就判定为空），重建时一起补上
            adapter.emptyMessage = emptyHint
            adapter.sectionMode = sectionMode
            adapter.inputHint = currentInputHint()
            // 时间戳跳播的两个注入值要跟着新 adapter 走，否则重建后点了没反应
            adapter.onSeekToTime = onSeekToTime
            adapter.videoDurationSec = videoDurationSec
            replyAdapter = adapter
            setOnSortSwitch()
            setAdapter(adapter)
        } else {
            existing!!.sort = sort
            // 计数可能是 getReplyCount 补回来的，adapter 上的旧值要跟着更新（"共 N 条评论"）
            existing.count = count.toLong()
            existing.emptyMessage = emptyHint
            existing.sectionMode = sectionMode
            existing.inputHint = currentInputHint()
            existing.notifyDataSetChanged()
        }
    }

    /** 精选/筛选评论时输入框要显示的提示；服务端没给具体文案时退回默认的精选提示。 */
    private fun currentInputHint(): CharSequence? {
        if (sectionMode != ReplySectionMode.CURATED) return null
        val fromServer = sectionInputHint?.trim()
        if (!fromServer.isNullOrEmpty()) return fromServer
        return context?.getString(R.string.hint_reply_mode_curated)
    }

    /** 关闭评论区时评论页要显示的那句话；未关闭返回 null。 */
    private fun closedHintRes(): Int? = when (sectionMode) {
        ReplySectionMode.CLOSED -> R.string.text_reply_mode_closed
        ReplySectionMode.CLOSED_BY_UP -> R.string.text_reply_mode_up_closed
        else -> null
    }

    /** 当前要显示的空态提示；null 表示不显示。见 [ReplyAdapter.emptyMessage]。 */
    private var emptyHint: CharSequence? = null

    /**
     * 设置评论列表的空态提示，null 表示收起。
     *
     * <p>空态做成列表里的一行（带评论写评论行的下面），而不是基类那个盖住整页的浮层：
     * 浮层会把整个 RecyclerView 设成 GONE，于是 0 条评论时「写评论」按钮跟着消失——
     * 用户不但看不到「共 0 条评论」，也没法发第一条评论（26.12.12 修复）。
     */
    private fun setEmptyHint(message: CharSequence?) {
        emptyHint = message
        val adapter = replyAdapter ?: return
        // 文案没变就不重绑：刷新路径刚做完一次整表刷新，再刷一遍会让头像/图片重载、画面闪一下
        if (adapter.emptyMessage == message) return
        adapter.emptyMessage = message
        adapter.notifyDataSetChanged()
    }

    /**
     * 把本页自己刚发出去的评论补回列表。
     *
     * <p>只在「服务端这一页没给全」时才有内容可补：正常刷新会先 clear 再 addAll，
     * 补回的是本地 cache 里还没过期、且服务端列表里确实没有的那些。
     *
     * <p>反馈 #987：补完本地 cache 再做一遍**留档核对**（[mergeTombstones]）——
     * 被秒删/审核中的评论靠持久化留档长期补显，而不是 5 分钟窗口一过就凭空消失。
     */
    private fun mergeLocalReplies() {
        val list = replyList ?: return
        val merged = localReplies.mergeInto(list, System.currentTimeMillis())
        val tombstonesChanged = mergeTombstones(list)
        if (merged.isEmpty() && !tombstonesChanged) return
        for (reply in merged) {
            if (reply.rpid > 0) loadedRpids.add(reply.rpid)
        }
        replyAdapter?.notifyDataSetChanged()
    }

    /**
     * 翻页路径的留档复活核对（反馈 #987）。
     *
     * <p>下拉刷新会走 [mergeTombstones] 全量核对，但翻页不会：被留档的评论如果恰好在
     * 这一页里「复活」（审核通过后放出），不核对的话列表会同时出现幽灵条目和服务端
     * 真身两行，要等下次下拉刷新才纠正。这里对翻页新拿到的条目做增量核对。
     *
     * <p>只做「撤销留档 + 摘幽灵」，不补显——补显在 [mergeTombstones] 里。
     * 必须在主线程调用（与翻页 runOnUiThread 的约定一致）。
     *
     * @param incoming 本页从服务端拿到的条目（已滤掉别处删除）
     */
    private fun revokeTombstonesIfVisible(incoming: List<Reply>): Boolean {
        if (incoming.isEmpty() || account <= 0L) return false
        val records = ReplyTombstoneStore.list(account, aid, replyType)
        if (records.isEmpty()) return false
        val recorded = HashSet<Long>(records.size * 2)
        for (record in records) recorded.add(record.rpid)
        val list = replyList ?: return false
        var changed = false
        for (item in incoming) {
            if (item.rpid <= 0 || !recorded.contains(item.rpid)) continue
            ReplyTombstoneStore.remove(account, aid, replyType, item.rpid)
            val index = list.indexOfFirst { it.presenceStatus != null && it.rpid == item.rpid }
            if (index >= 0) {
                list.removeAt(index)
                changed = true
            }
        }
        return changed
    }

    /**
     * 留档核对与幽灵条目补显（反馈 #987「被秒删的评论要能显示」）。
     *
     * 每次刷新拿到服务端列表后逐条核对当前账号在该评论区的留档：
     * - **评论回来了**（审核通过/此前误判）：撤销留档（复活），并把上一轮补显的幽灵条目摘掉，
     *   让真正的服务端条目接管——否则同一 rpid 会出现「幽灵 + 真身」两行；
     * - **评论还没回来**：把留档以幽灵条目补回列表顶部，带上状态角标
     *   （审核中/仅自己可见/已删除…，文案见 [ReplyPresence.statusText]）。
     *
     * 留档**只对本机当前账号生效**（uid 维度），换账号不显示别人的留档。
     *
     * @return 列表是否被改动过（调用方据此决定要不要 notifyDataSetChanged）
     */
    private fun mergeTombstones(list: MutableList<Reply>): Boolean {
        if (account <= 0L) return false
        val records = ReplyTombstoneStore.list(account, aid, replyType)
        if (records.isEmpty()) return false
        var changed = false
        val nowMs = System.currentTimeMillis()
        // 幽灵条目的 sender 统一取一次当前账号（留档都是「我发的评论」）
        var ghostSender: UserInfo? = null
        for (record in records) {
            val ghostIndex = list.indexOfFirst { it.presenceStatus != null && it.rpid == record.rpid }
            if (ReplyApi.containsReplyId(list, record.rpid)) {
                // 复活：撤销留档；幽灵条目还在列表就摘掉（服务端真身已经在了）
                ReplyTombstoneStore.remove(account, aid, replyType, record.rpid)
                if (ghostIndex >= 0) {
                    list.removeAt(ghostIndex)
                    changed = true
                }
                continue
            }
            if (ghostIndex >= 0) continue // 本轮已经补显过（fallback 重拉等路径会重复进来）
            val sender = ghostSender ?: run {
                val info = UserInfo()
                info.mid = account
                for (accountInfo in AccountManager.getAccounts()) {
                    if (accountInfo.mid == account) {
                        info.name = accountInfo.name
                        info.avatar = accountInfo.avatar
                        break
                    }
                }
                if (info.name.isNullOrEmpty()) info.name = "我"
                ghostSender = info
                info
            }
            val timeLabel = if (record.postTime > 0L && nowMs - record.postTime >= 60_000L) {
                TimeUtil.formatDateTime(record.postTime, Locale.SIMPLIFIED_CHINESE)
            } else {
                UiText.of("刚刚")
            }
            val ghost = Reply()
            ghost.rpid = record.rpid
            ghost.oid = record.oid
            ghost.ctime = record.postTime / 1000
            ghost.pubTime = timeLabel + UiText.of(" · ") + ReplyPresence.statusText(record.status)
            ghost.message = record.message
            ghost.presenceStatus = record.status
            ghost.forceDelete = false
            ghost.sender = sender
            list.add(0, ghost)
            changed = true
        }
        return changed
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun continueLoading(page: Int) {
        // 已经到底或不再允许上拉，直接复位并撤退：这一步避免了"到底后每次滚动都再发一轮请求"
        if (isEnd || bottom) {
            setRefreshing(false)
            return
        }

        // 上一轮空页用尽后的冷却期内直接撤退：不发请求，也不改 bottom，
        // 冷却结束后用户再往下滚就会真的重试（见下面空页分支的注释）
        if (System.currentTimeMillis() < retryCooldownUntil) {
            setRefreshing(false)
            return
        }

        // 记下本次加载的世代号与截止时间。世代号用于丢弃过期响应，截止时间用于给重试兜底，
        // 两者共同保证既不会用旧数据覆盖新列表，也不会因为重试把请求打爆
        val generation = loadGeneration
        val seen = loadedRpids
        var cursor = pagination
        val deadline = System.currentTimeMillis() + LOAD_DEADLINE_MS

        CenterThreadPool.run {
            var emptyPages = 0
            try {
                while (!isEnd && !bottom && emptyPages < MAX_EMPTY_PAGES && System.currentTimeMillis() < deadline) {
                    // 每轮开始前先确认自己还是当前世代，过期就立刻撤退，绝不碰数据源
                    if (generation != loadGeneration) return@run

                    // 发请求前记下修订号：响应回来合并状态时用它判断"这次读是不是已经过时"
                    val read = ReplyStateStore.instance.beginRead()

                    val list = ArrayList<Reply>()
                    val pageState = ReplyApi.getRepliesLazy(aid, 0, cursor, type, sort, list)
                    val result = pageState.first

                    if (generation != loadGeneration) return@run

                    if (result == ReplyApi.PAGE_ERROR) {
                        // 失败也必须复位加载状态，否则下拉/上拉会永远卡在转圈
                        runOnUiThread {
                            if (generation == loadGeneration) loadFail()
                        }
                        return@run
                    }

                    if (result == ReplyApi.PAGE_EMPTY) {
                        // 服务端偶发空页：带着原游标重试同一页，重试次数和总时长都受上面的循环条件约束
                        emptyPages++
                        // 空页正是 #171「翻不动」的直接征兆（部分会话第 2 页起恒返回空页而 code=0），
                        // 把判定依据一起打出来，线上再有人报就能直接看出是不是这条路
                        Log.w(
                            "debug",
                            "reply-empty-page n=" + emptyPages +
                                " cursorLen=" + pagination.length +
                                " sort=" + sort + " replyType=" + replyType +
                                " loaded=" + (replyList?.size ?: 0)
                        )
                        try {
                            Thread.sleep(500L)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return@run
                        }
                        continue
                    }

                    val nextPagination = pageState.second
                    val finalEnd = result == ReplyApi.PAGE_END

                    // 第 1 层兜底：跨页去重。置顶/游标回退/刚发完评论时服务端会把同一 rpid 再吐一遍，
                    // 不去重列表里就会同时出现两条一样的评论，后面"按可见位置插入"的位号也会整体错位。
                    ReplyApi.filterDuplicateReplies(list, seen)

                    if (list.isEmpty()) {
                        // 空列表且已到底，直接收尾
                        if (finalEnd) {
                            runOnUiThread {
                                if (generation != loadGeneration) return@runOnUiThread
                                pagination = nextPagination
                                isEnd = true
                                bottom = true
                                setRefreshing(false)
                            }
                            return@run
                        }
                        // 整页都是重复项（或服务端就是空页）：游标必须推进，
                        // 否则会卡在同一页上反复拉同一批重复数据
                        cursor = nextPagination
                        emptyPages++
                        continue
                    }

                    // 数据改动与 notify 必须同在主线程执行，否则列表下标会错位甚至越界崩溃
                    runOnUiThread {
                        if (generation != loadGeneration) return@runOnUiThread
                        Log.e("debug", if (finalEnd) "到底了" else "下一页")
                        // 只有真正拿到响应才推进游标，避免空页把游标冲掉导致整段内容缺失
                        pagination = nextPagination
                        if (finalEnd) {
                            isEnd = true
                            bottom = true
                        }
                        // 服务端快照先入库（供其它页面合并），再把已在别处删掉的条目挡在列表外
                        ReplyStateStore.instance.observeReplies(list, account, replyType, aid, read)
                        // 反馈 #987：翻页路径的留档复活核对——被留档的评论恰好在其他页「复活」时，
                        // 不核对就会出现「幽灵条目 + 服务端真身」两行并存，要等下次刷新才纠正
                        val revokedTombstone = revokeTombstonesIfVisible(list)
                        val visible = ArrayList<Reply>(list.size)
                        for (item in list) {
                            if (item == null) continue
                            if (ReplyStateStore.instance.applyTo(item, account, replyType, aid)) continue
                            visible.add(item)
                        }
                        if (visible.isEmpty()) {
                            // 整页都被"已在别处删除"过滤掉了：当成空页处理，别把界面刷成空的
                            if (revokedTombstone) replyAdapter?.notifyDataSetChanged()
                            setRefreshing(false)
                            return@runOnUiThread
                        }
                        val startIndex = replyList!!.size
                        replyList!!.addAll(visible)
                        if (revokedTombstone) {
                            // 同帧已移除旧幽灵条目，直接整表刷新，避免混用 notifyDataSetChanged 与 RangeInserted
                            replyAdapter?.notifyDataSetChanged()
                        } else {
                            replyAdapter?.notifyItemRangeInserted(startIndex + 1, visible.size)
                        }
                        setRefreshing(false)
                    }
                    return@run
                }

                // 走到这里说明是空页用尽或超时退出——**这并不等于真的没有更多评论**。
                // 26.11.16 之前这里直接 isEnd = bottom = true，等于把"这一页拉不出来"判成"到底了"，
                // 父类 RefreshListFragment 的 !bottom 守卫（:66 / :77）随即永久挡住翻页，
                // 除下拉刷新外没有任何恢复路径——反馈 #171「评论区只能翻到三四条」就是这么来的
                // （服务端对部分会话第 2 页起恒返回空页，code 仍是 0）。
                // 现在改成"冷却"：不封口，但冷却期内 [continueLoading] 直接撤退，
                // 滚动监听既不会打出请求风暴，冷却结束后用户还能自己再试一次。
                runOnUiThread {
                    if (generation != loadGeneration) return@runOnUiThread
                    pagination = cursor
                    retryCooldownUntil = System.currentTimeMillis() + EMPTY_PAGE_COOLDOWN_MS
                    setRefreshing(false)
                    if (emptyPages >= MAX_EMPTY_PAGES)
                        MsgUtil.showMsgLong(UiText.of("评论加载不出来，稍后下拉重试"))
                }
            } catch (e: Exception) {
                // 异常路径同样要复位加载状态并回退页码，这是父类"加载完必须 setRefreshing(false)"的硬约定
                runOnUiThread {
                    if (generation == loadGeneration) loadFail(e)
                }
            }
        }
    }

    /**
     * 收到「新评论发出去了」的事件（父 Activity 的 EventBus 订阅转进来，或评论详情页自己发）。
     *
     * <p>两点必须守住：
     * ① **按 rpid 去重**：EventBus 订阅是 sticky=true，页面重建后会再投递一次同一个事件，
     *    不挡就会出现两条一样的评论；
     * ② 楼中楼按 `root`（父评论 rpid）找父行，不能用事件里的 pos——翻页/插队后
     *    那个位置早就不对了，会把回复挂到别的评论下面。
     */
    fun notifyReplyInserted(replyEvent: ReplyEvent) {
        val reply = replyEvent.message ?: return
        val rpid = reply.rpid

        // 这个回调来自 EventBus 的 ThreadMode.ASYNC，实际跑在后台线程上。
        // 因此数据的增删和 RecyclerView 的通知必须一起丢到主线程执行：
        // 后台改数据源、主线程读数据源会出现"数据改了但通知的位号对不上"，
        // 轻则插入位置错乱，重则下标越界直接崩
        runOnUiThread {
            // EventBus 在后台收事件、在主线程插入；排队期间可能已切到另一集。
            if (replyEvent.oid != aid) return@runOnUiThread
            val list = replyList ?: return@runOnUiThread
            if (rpid > 0 && ReplyApi.containsReplyId(list, rpid)) return@runOnUiThread

            if (replyEvent.isRootReply()) {
                // 记住自己刚发的评论：后续下拉刷新失败/服务端列表没立刻包含它时还能补回来。
                // 反馈 #987：留档幽灵条目（presenceStatus != null）已持久化在 ReplyTombstoneStore，
                // 不进 localReplies 与 loadedRpids——否则删留档后 5 分钟内刷新会再次冒出，
                // 且翻页去重会挡掉服务端真正复活的那条评论。
                if (reply.presenceStatus == null) {
                    localReplies.remember(reply, System.currentTimeMillis())
                    if (rpid > 0) loadedRpids.add(rpid)
                }

                val wasEmpty = list.isEmpty()
                val adapter = replyAdapter
                if (adapter == null) {
                    // 首屏还没回来就在空评论区发出了第一条：先建适配器，整表刷新
                    list.add(0, reply)
                    ensureReplyAdapter()
                    scrollToFirstDataRow()
                    return@runOnUiThread
                }

                val layoutManager = recyclerView.layoutManager as? LinearLayoutManager
                val firstVisible = layoutManager?.findFirstCompletelyVisibleItemPosition() ?: 0
                // adapter 第 0 位是"写评论"头部，所以可见位号减 1 才是数据下标
                val dataIndex = if (firstVisible > 1) firstVisible - 1 else 0
                val insertIndex = dataIndex.coerceIn(0, list.size)
                list.add(insertIndex, reply)
                val adapterPos = insertIndex + 1
                if (wasEmpty) {
                    // 空态行要跟首条评论一起撤掉。这里不走 setEmptyHint()——它在提示文案没有
                    // 变化时会提前返回以免多余重绑，但这条路径必须重绑（新评论要显示出来）
                    emptyHint = null
                    adapter.emptyMessage = null
                    adapter.notifyDataSetChanged()
                    scrollToFirstDataRow()
                } else {
                    adapter.notifyItemInserted(adapterPos)
                    adapter.notifyItemRangeChanged(adapterPos, list.size + 1 - adapterPos)
                    layoutManager?.scrollToPositionWithOffset(adapterPos, 0)
                }
            } else {
                val parentIndex = list.indexOfFirst { it.rpid == reply.root }
                if (parentIndex < 0) return@runOnUiThread
                val parent = list[parentIndex]
                if (parent.childMsgList == null) parent.childMsgList = ArrayList()
                parent.childMsgList!!.add(reply)
                parent.childCount++
                val adapterPos = if (replyAdapter?.isDetail == true && parentIndex == 0) 0 else parentIndex + 1
                replyAdapter?.notifyItemChanged(adapterPos)
            }
        }
    }

    private fun scrollToFirstDataRow() {
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
        layoutManager.scrollToPositionWithOffset(0, 0)
    }

    /**
     * 把另一页写下的状态变化应用到本页：找到那条评论就地改赞/踩，或在别处被删时把它从列表摘掉。
     */
    private fun applyStateFromStore(state: ReplyState) {
        if (!isAdded) return
        val adapter = replyAdapter ?: return
        if (!adapter.applyState(state)) return
        // 删除后列表可能空了，收起"正在加载"并给一句提示，别让用户对着空白页以为崩了
        if (replyList?.isEmpty() == true) {
            setEmptyHint(getString(R.string.text_list_empty))
        }
    }

    /** 在任何网络工作之前切换目标；同一集下拉或换排序仍可继续使用原列表。只在主线程调用。 */
    internal fun beginReplyRefresh(targetOid: Long): Int {
        // 进入新世代：此前所有在途请求的响应都会被下面的世代号比对丢弃
        val generation = ++loadGeneration
        pagination = ""
        isEnd = false
        bottom = false
        retryCooldownUntil = 0L
        if (aid != targetOid) {
            aid = targetOid
            replyAdapter?.retireWriteTarget()
            replyAdapter = null
            if (view != null) recyclerView.adapter = null
            replyList?.clear()
            localReplies.clear()
            count = 0
            emptyHint = null
            sectionMode = ReplySectionMode.UNKNOWN
            sectionInputHint = null
            // seek 是导航显式传入的楼层，首次解析出真正的分集 oid 时也要保留。
        }
        // 在途的旧翻页只可改动自己的去重表，不能抢占新集尚未显示的 rpid。
        loadedRpids = Collections.synchronizedSet(HashSet<Long>())
        return generation
    }

    @SuppressLint("NotifyDataSetChanged")
    fun refresh(aid: Long) {
        val generation = beginReplyRefresh(aid)
        val requestedSeek = seek
        val requestedSort = sort
        val requestedType = type
        val initialCount = count
        // #781：只向普通视频详情汇报本视频的主楼首页；楼层定位、翻页和换类型兜底不作证。
        val videoHost = activity as? VideoInfoActivity
        videoHost?.updateCommentMode(aid, ReplySectionMode.UNKNOWN)
        val host = videoHost?.takeIf {
            requestedType == ReplyApi.REPLY_TYPE_VIDEO && requestedSeek <= 0 && aid > 0
        }
        account = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        setRefreshing(true)
        CenterThreadPool.run {
            try {
                // 发请求前记下修订号，供合并状态时判断"这次读是不是已经过时"
                val read = ReplyStateStore.instance.beginRead()

                // 评论区不可用的兜底：没有 oid 时接口必然失败，先把本地能显示的显示出来，
                // 再给一句明确的话，别让用户看着转圈等一个永远不会成功的请求
                if (aid <= 0) {
                    runOnUiThread {
                        if (generation != loadGeneration) return@runOnUiThread
                        if (!isAdded) {
                            setRefreshing(false)
                            return@runOnUiThread
                        }
                        if (replyList == null) replyList = ArrayList()
                        replyList!!.clear()
                        sectionMode = ReplySectionMode.UNKNOWN
                        sectionInputHint = null
                        mergeLocalReplies()
                        ensureReplyAdapter()
                        setRefreshing(false)
                        // 列表一条都没有：用列表里的空态行常驻显示这句话（26.12.10，LL19）；有本地评论时仍弹 Toast
                        if (replyList!!.isEmpty()) {
                            setEmptyHint(getString(R.string.reply_port_empty_retry))
                        } else {
                            // 之前空过一次、这次有本地评论了：先收回空态，否则空态行会一直挂着
                            setEmptyHint(null)
                            MsgUtil.showMsgLong(getString(R.string.reply_port_empty_retry))
                        }
                    }
                    return@run
                }

                var workingType = requestedType
                var workingSort = requestedSort
                var fetchedCount = initialCount
                var list = ArrayList<Reply>()
                var detectedMode = ReplySectionMode.UNKNOWN
                var detectedHint: String? = null
                // 评论区状态不限于视频详情：动态、专栏等主楼首页也读同一份响应，只是不往视频页汇报
                val reader = ReplyApi.SectionModeListener { mode, hint ->
                    detectedMode = mode
                    detectedHint = hint
                }
                var pageState: android.util.Pair<Int, String>
                // 短视频播放时预热过的评论首页：命中就直接渲染，省掉等待网络的首屏空白
                val warmed = ShortVideoDetailWarm.takeReply(aid, workingType, workingSort, requestedSeek)
                if (warmed != null) {
                    list = ArrayList(warmed.replies)
                    detectedMode = warmed.mode
                    detectedHint = warmed.hint
                    pageState = android.util.Pair(warmed.pageState, warmed.cursor)
                } else {
                    pageState = ReplyApi.getRepliesLazy(aid, requestedSeek, "", workingType, workingSort, list, reader)
                }
                if (host != null && requestedSeek <= 0 && detectedMode != ReplySectionMode.UNKNOWN) {
                    runOnUiThread {
                        if (generation == loadGeneration && this.aid == aid && activity === host) {
                            host.updateCommentMode(aid, detectedMode)
                        }
                    }
                }
                var result = pageState.first

                // 计数兜底：列表接口不一定给出总数，补一次用来判断"空列表到底是真没有还是没刷出来"
                if (!detectedMode.isClosed() && fetchedCount <= 0 && requestedSeek <= 0) {
                    try {
                        val declared = ReplyApi.getReplyCount(aid, workingType)
                        if (declared > 0) fetchedCount = declared.toInt()
                    } catch (e: Exception) {
                        Log.e("ReplyFragment", "getReplyCount failed: ${e.message}")
                    }
                }

                // 第 3 层兜底：主路径"成功但没内容、而服务端说有评论"时，换排序 → 换评论区类型重拉。
                // 单次失败不换、有内容不换——换类型会改变这份列表的语义，不能随便动
                if (result != ReplyApi.PAGE_ERROR &&
                    ReplyFetchPolicy.shouldTryFirstPageFallback(list.size, fetchedCount, requestedSeek)
                ) {
                    for (attempt in ReplyFetchPolicy.firstPageFallbackPlan(requestedType, requestedSort)) {
                        if (attempt.type == workingType && attempt.sort == workingSort) continue
                        val retryList = ArrayList<Reply>()
                        val retryState = ReplyApi.getRepliesLazy(aid, requestedSeek, "", attempt.type, attempt.sort, retryList)
                        if (retryState.first != ReplyApi.PAGE_ERROR && retryList.isNotEmpty()) {
                            workingType = attempt.type
                            workingSort = attempt.sort
                            list = retryList
                            pageState = retryState
                            result = retryState.first
                            Log.e("ReplyFragment", "first page fallback hit: type=$workingType sort=$workingSort")
                            break
                        }
                    }
                }

                if (generation != loadGeneration) return@run
                val nextPagination = pageState.second

                if (result == ReplyApi.PAGE_ERROR) {
                    // 第 2 层兜底：这一页彻底拉不到时，至少把本页自己刚发的评论显示出来，
                    // 用户看到的是"我发的还在"，而不是一片空白
                    runOnUiThread {
                        if (generation != loadGeneration) return@runOnUiThread
                        if (!isAdded) {
                            setRefreshing(false)
                            return@runOnUiThread
                        }
                        sectionMode = detectedMode
                        sectionInputHint = detectedHint
                        count = fetchedCount
                        if (replyList == null) replyList = ArrayList()
                        replyList!!.clear()
                        mergeLocalReplies()
                        ensureReplyAdapter()
                        setRefreshing(false)
                        if (replyList!!.isEmpty()) {
                            setEmptyHint(getString(closedHintRes() ?: R.string.reply_port_empty_retry))
                        } else {
                            setEmptyHint(null)
                            MsgUtil.showMsgLong(getString(R.string.reply_port_local_only))
                        }
                    }
                    return@run
                }

                val finalEnd = result == ReplyApi.PAGE_END
                runOnUiThread {
                    // 不是当前世代说明又发起了新的刷新，转圈由新世代负责，这里不能去动它
                    if (generation != loadGeneration) return@runOnUiThread
                    // 已经不在界面上也要复位加载状态，守住"任何路径都必须 setRefreshing(false)"这条约定
                    if (!isAdded) {
                        setRefreshing(false)
                        return@runOnUiThread
                    }
                    Log.e("debug", if (finalEnd) "到底了" else "下一页")

                    // 换类型/换排序成功时把界面与 adapter 一起切过去，否则后续翻页会按错的类型去拉
                    if (workingType != type || workingSort != sort) {
                        type = workingType
                        replyType = workingType
                        sort = workingSort
                    }

                    sectionMode = detectedMode
                    sectionInputHint = detectedHint
                    count = fetchedCount
                    pagination = nextPagination
                    if (finalEnd) {
                        isEnd = true
                        bottom = true
                    }

                    ReplyStateStore.instance.observeReplies(list, account, replyType, aid, read)
                    if (replyList == null) replyList = ArrayList()
                    replyList!!.clear()
                    for (item in list) {
                        if (item == null) continue
                        // 已在别处被删的评论不再回到列表（本地删除优先于服务端列表）
                        if (ReplyStateStore.instance.applyTo(item, account, replyType, aid)) continue
                        replyList!!.add(item)
                        if (item.rpid > 0) loadedRpids.add(item.rpid)
                    }
                    mergeLocalReplies()
                    ensureReplyAdapter()
                    // 列表一条都没有时亮空态，别让用户对着空白页猜是「没有评论」还是「没刷出来」：
                    // count > 0 说明服务端声明有评论、只是没刷出来，用带重试的说法；真 0 条走默认空态。
                    if (replyList!!.isEmpty()) {
                        if (sectionMode.isClosed()) {
                            // 服务端偶尔用 code=0 回空列表但主题已关闭：仍按关闭原因提示
                            setEmptyHint(getString(closedHintRes() ?: R.string.reply_port_empty_retry))
                        } else if (count > 0) {
                            // 文案与空态行一致（空态常驻），不再叠一条同文案的 Toast
                            setEmptyHint(getString(R.string.reply_port_empty_retry))
                        } else {
                            setEmptyHint(getString(R.string.text_list_empty))
                        }
                    } else {
                        // 之前空过一次、这次刷出来了：必须收回空态，否则空态行会一直挂着
                        setEmptyHint(null)
                    }
                    // 列表已经交给界面了，加载状态必须复位，否则翻页会永久卡死
                    setRefreshing(false)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == loadGeneration) loadFail(e)
                }
            }
        }
    }

    private fun setOnSortSwitch() {
        replyAdapter!!.setOnSortSwitchListener {
            sort = if (sort == 2) 3 else 2
            replyAdapter!!.sort = this.sort
            refresh(aid)
        }
    }
}
