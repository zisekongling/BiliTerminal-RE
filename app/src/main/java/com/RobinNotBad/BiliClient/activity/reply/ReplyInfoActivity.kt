package com.RobinNotBad.BiliClient.activity.reply

import com.RobinNotBad.BiliClient.util.UiText

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.ReplyAdapter
import com.RobinNotBad.BiliClient.api.ReplyApi
import com.RobinNotBad.BiliClient.event.ReplyEvent
import com.RobinNotBad.BiliClient.model.ContentType
import com.RobinNotBad.BiliClient.model.Reply
import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.ui.widget.recycler.CustomLinearManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.CommentTimeJump
import com.RobinNotBad.BiliClient.util.DeepLinkRoute
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.ReplyState
import com.RobinNotBad.BiliClient.util.ReplyStateStore
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.LandscapeContent
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.google.android.material.color.MaterialColors
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import java.util.Collections
import java.util.HashSet

class ReplyInfoActivity : BaseActivity() {

    companion object {
        internal const val EXTRA_SHARED_REPLY = "shared_reply_rpid"
        private const val LOOKUP_BUDGET_MS = 8_000L
    }

    private var sharedTarget: DeepLinkRoute.Target.VideoComment? = null
    private var sharedFlash: ValueAnimator? = null
    private var flashGeneration = 0
    private var flashAlpha = 0

    // Draw over the current matching holder, never mutate a recyclable row's background.
    private val flashDecoration = object : RecyclerView.ItemDecoration() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bounds = RectF()
        override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            if (flashAlpha <= 0) return
            val position = sharedAdapterPosition() ?: return
            val holder = parent.findViewHolderForAdapterPosition(position) ?: return
            if (holder.bindingAdapterPosition != position) return
            val row = holder.itemView
            if (!row.isShown) return
            bounds.set(row.left + row.translationX, row.top + row.translationY,
                row.right + row.translationX, row.bottom + row.translationY)
            paint.color = MaterialColors.getColor(parent, com.google.android.material.R.attr.colorPrimary)
            paint.alpha = flashAlpha
            val radius = 7f * resources.displayMetrics.density
            canvas.drawRoundRect(bounds, radius, radius, paint)
        }
    }

    private var oid: Long = 0
    private var rpid: Long = 0
    private var up_mid: Long = 0
    private var sort: Int = 0
    private var isManager: Boolean = false
    private lateinit var type: ContentType
    private lateinit var recyclerView: RecyclerView
    private lateinit var refreshLayout: SwipeRefreshLayout
    private lateinit var emptyTip: TextView
    private var replyList: ArrayList<Reply>? = null
    private var replyAdapter: ReplyAdapter? = null
    private var bottom: Boolean = false
    private var page: Int = 1
    private var refreshing: Boolean = false

    // 已经进过列表的 rpid（含根评论与楼中楼）。详情页也会收到 sticky 的 ReplyEvent，
    // 页面重建后 EventBus 会再投一次，不去重就会多出一条一模一样的回复
    private val loadedRpids: MutableSet<Long> = Collections.synchronizedSet(HashSet<Long>())
    private var account: Long = 0L

    /**
     * 本页的根评论 rpid。ReplyAdapter 用它判断「同一条评论的楼层页是不是已经开着」，
     * 避免详情页里再点又叠一层（#236）。
     */
    internal fun rootRpid(): Long = rpid

    /**
     * 「评论区时间戳点了从那一刻起播」要用的视频信息（见 [CommentTimeJump]）。
     * 楼层页自己按 aid 取一次；上游视频详情页几乎必然已经把它留在 TerminalContext 的内存缓存里，
     * 所以这里基本不花钱。拿不到就保持老行为：时间戳还是普通文字。
     */
    private var commentVideoInfo: VideoInfo? = null

    internal fun cardVideo(): ReplyCard.Video? {
        if (oid <= 0 || type != ContentType.Video) return null
        val info = commentVideoInfo?.takeIf { it.aid == oid }
        return ReplyCard.Video(oid, info?.title ?: intent.getStringExtra("reply_card_title"),
            info?.cover ?: intent.getStringExtra("reply_card_cover"))
    }

    /**
     * 接上「评论里的时间戳可点」——与视频详情页同一份口径（时长按第 1P、起播走 seekToMs）。
     *
     * 只有从视频详情页进来时才会调这里（Intent 带了 EXTRA_VIDEO_DURATION）；
     * 动态、消息、番剧的评论区没有视频上下文，不接，行为与从前完全一致。
     * 起播由播放器盖在本页上，返回后仍停在楼层页，读评论的位置不会丢。
     */
    private fun bindCommentTimeJump() {
        TerminalContext.getInstance().getVideoInfoByAidOrBvId(oid, null).observe(this) { result ->
            result.onSuccess { info ->
                commentVideoInfo = info
                applyCommentTimeJump()
            }
        }
    }

    /**
     * 把时长与起播回调灌给当前 adapter。
     *
     * adapter 可能还没建好（首屏还在加载），那就先记在 [commentVideoInfo] 上，
     * 等 onCreate / refresh 里建完 adapter 后再调一次本方法补上。
     */
    private fun applyCommentTimeJump() {
        val info = commentVideoInfo ?: return
        val adapter = replyAdapter ?: return
        val duration = CommentTimeJump.durationSec(info)
        if (duration <= 0) return
        // 已经在渲染之后才拿到时长（首次取视频信息时缓存未命中）：已渲染的行还是纯文本，
        // 要整表重绑一次才会变回可点
        val needRebind = adapter.videoDurationSec != duration || adapter.onSeekToTime == null
        adapter.videoDurationSec = duration
        adapter.onSeekToTime = { seconds -> CommentTimeJump.playFrom(info, seconds) }
        if (needRebind && adapter.itemCount > 0) {
            recyclerView.post { if (replyAdapter === adapter) adapter.notifyDataSetChanged() }
        }
    }

    // 跨页状态监听：列表页把某条楼中楼点赞/点踩/删掉后，这里立即同步
    private val storeListener: ReplyStateStore.Listener = object : ReplyStateStore.Listener {
        override fun onReplyStateChanged(state: ReplyState) {
            runOnUiThread { applyStateFromStore(state) }
        }
    }

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_refresh)

        val intent = intent
        rpid = intent.getLongExtra("rpid", 0)
        oid = intent.getLongExtra("oid", 0)
        try {
            type = ContentType.getContentType(intent.getIntExtra("type", 1))
        } catch (e: ContentType.TerminalIllegalTypeCodeException) {
            throw RuntimeException(e)
        }
        val sharedRpid = intent.getLongExtra(EXTRA_SHARED_REPLY, 0L)
        if (type == ContentType.Video && oid > 0 && rpid > 0 && sharedRpid > 0) {
            sharedTarget = DeepLinkRoute.Target.VideoComment(oid, rpid, sharedRpid)
        }
        up_mid = intent.getLongExtra("up_mid", -1)
        isManager = intent.getBooleanExtra("is_manager", false)

        account = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        ReplyStateStore.instance.addListener(storeListener)

        refreshLayout = findViewById(R.id.swipeRefreshLayout)
        recyclerView = findViewById(R.id.recyclerView)
        recyclerView.layoutManager = CustomLinearManager(this)
        emptyTip = findViewById(R.id.emptyTip)
        replyList = ArrayList()
        refreshLayout.setOnRefreshListener { if (!refreshing) refresh() }

        // 评论里的时间戳：从视频详情页进来时上游才会带上「有时长」这个标记，
        // 本页据此接上"从该秒起播"；没有视频上下文的入口不传，时间戳照旧是普通文字。
        // 放在视图初始化之后调，缓存命中时 LiveData 是同步投递的，别让回调先摸到空的 recyclerView
        val commentVideoDuration = intent.getIntExtra(CommentTimeJump.EXTRA_VIDEO_DURATION, 0)
        if ((commentVideoDuration > 0 || sharedTarget != null) && type == ContentType.Video) {
            bindCommentTimeJump()
        }

        setPageName(UiText.of("评论详情"))
        if (sharedTarget != null) {
            recyclerView.addItemDecoration(flashDecoration)
            ReplyReturnTopAction.bindDetail(this, recyclerView) {
                TerminalContext.getInstance().enterVideoDetailPage(this, oid)
            }
        } else {
            ReplyReturnTopAction.bindDetail(this, recyclerView)
        }

        LandscapeContent.applyTo(recyclerView)
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                super.onScrollStateChanged(recyclerView, newState)
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                val manager = recyclerView.layoutManager as LinearLayoutManager
                val lastItemPosition = manager.findLastVisibleItemPosition()
                val itemCount = manager.itemCount
                if (itemCount > 0 && lastItemPosition >= (itemCount - 3) && dy > 0 && !refreshing && !bottom) {
                    refreshing = true
                    CenterThreadPool.run { continueLoading() }
                }
            }
        })

        refreshing = true
        refreshLayout.isRefreshing = true
        TerminalContext.getInstance().getReply(type, oid, rpid).observe(this) { rootReplyResult ->
            rootReplyResult.onSuccess { rootReply ->
                if (!validSharedRoot(rootReply)) {
                    onPullDataFailed(IllegalStateException("评论与分享地址不匹配"))
                    return@onSuccess
                }
                val read = ReplyStateStore.instance.beginRead()
                val fetched = ArrayList<Reply>()
                val future = CenterThreadPool.supplyAsyncWithFuture { fetchInitialReplies(rootReply, fetched) }
                CenterThreadPool.observe(future, loaded@{ initial ->
                    if (isFinishing || isDestroyed) return@loaded
                    val result = initial.status
                    page = initial.lastPage
                    if (result != -1 || sharedTarget != null) {
                        ReplyStateStore.instance.observeReplies(listOf(rootReply), account, type.typeCode, oid, read)
                        val visible = ArrayList<Reply>()
                        visible.add(rootReply)
                        if (rootReply.rpid > 0) loadedRpids.add(rootReply.rpid)
                        ReplyApi.filterDuplicateReplies(fetched, loadedRpids)
                        for (item in fetched) {
                            if (item == null) continue
                            // 已在别处被删除的楼中楼不再显示（本地删除优先于服务端列表）
                            if (ReplyStateStore.instance.applyTo(item, account, type.typeCode, oid)) continue
                            visible.add(item)
                            if (item.rpid > 0) loadedRpids.add(item.rpid)
                        }
                        replyList!!.clear()
                        replyList!!.addAll(visible)
                        replyAdapter = ReplyAdapter(this, replyList!!, oid, up_mid, rpid, type.typeCode, sort, type.typeCode)
                        replyAdapter!!.isManager = isManager
                        replyAdapter!!.isDetail = true
                        // 评论里的时间戳：从视频详情页进来时才有，建完 adapter 立刻接上
                        applyCommentTimeJump()
                        setOnSortSwitch()
                        recyclerView.adapter = replyAdapter
                        refreshing = false
                        refreshLayout.isRefreshing = false
                        updateEmptyTip()
                        bottom = result != 0
                        focusSharedReply()
                    } else {
                        onPullDataFailed(IllegalStateException("评论加载失败"))
                    }
                }, { error -> onPullDataFailed(Exception(error)) })
            }.onFailure { error -> onPullDataFailed(Exception(error)) }
        }
    }

    override fun onDestroy() {
        // 必须摘监听：Store 是进程内单例，留着这个 Activity 就回收不掉，
        // 回调里再碰已销毁的 view 会崩
        ReplyStateStore.instance.removeListener(storeListener)
        flashGeneration++
        sharedFlash?.cancel()
        sharedFlash = null
        flashAlpha = 0
        super.onDestroy()
    }

    private fun onPullDataFailed(e: Exception) {
        if (isFinishing || isDestroyed) return
        if (sharedTarget != null) {
            MsgUtil.showMsgLong(getString(R.string.reply_card_target_unavailable))
        } else {
            MsgUtil.err(e)
        }
        refreshing = false
        refreshLayout.isRefreshing = false
        updateEmptyTip()
    }

    private fun validSharedRoot(reply: Reply): Boolean =
        sharedTarget?.let { reply.oid == it.aid && reply.rpid == it.root && reply.root == 0L } ?: true

    /**
     * 优先从已经获取的楼层或 seek_rpid 响应精确找目标；必要时有限翻页。
     * 不相信服务端一定返回了目标，必须核对 oid、root、rpid 三者。
     * 保留第一页以及实际成功加载的后续页，下次滚动从最后一页继续。
     */
    private fun fetchInitialReplies(rootReply: Reply, output: ArrayList<Reply>): SharedReplyLookup.Result {
        val target = sharedTarget
        val deadline = SystemClock.elapsedRealtime() + LOOKUP_BUDGET_MS
        val status = try {
            ReplyApi.getReplies(oid, rpid, 1, type, sort, output)
        } catch (e: Exception) {
            if (target == null) throw e
            -1
        }
        if (target == null || target.rpid == target.root) return SharedReplyLookup.Result(status, 1)
        fun matches(reply: Reply) = target.matches(reply.oid, reply.root, reply.rpid)
        return SharedReplyLookup.locate(
            status, output, rootReply.childMsgList.orEmpty(), ::matches,
            { !isFinishing && !isDestroyed && !Thread.currentThread().isInterrupted &&
                SystemClock.elapsedRealtime() < deadline },
            seek = {
                // seek_rpid 有时只定位根评论；只接受与分享链接三种 ID 都吻合的回复。
                try {
                    val candidates = ArrayList<Reply>()
                    val lookup = ReplyApi.getRepliesLazy(oid, target.rpid, "", type.typeCode, 2, candidates)
                    if (lookup.first == ReplyApi.PAGE_ERROR) null
                    else candidates.firstOrNull(::matches) ?: candidates.asSequence()
                        .filter { it.oid == target.aid && it.rpid == target.root && it.root == 0L }
                        .flatMap { it.childMsgList.orEmpty().asSequence() }
                        .firstOrNull(::matches)
                } catch (_: Exception) { null }
            },
            loadPage = { number, more ->
                try { ReplyApi.getReplies(oid, rpid, number, type, sort, more) }
                catch (_: Exception) { -1 }
            }
        )
    }

    private fun sharedAdapterPosition(): Int? {
        val target = sharedTarget ?: return null
        val index = replyList?.indexOfFirst { target.matches(it.oid, it.root, it.rpid) } ?: -1
        return SharedReplyLookup.adapterPosition(index)
    }

    private fun focusSharedReply() {
        if (sharedTarget == null) return
        val position = sharedAdapterPosition()
        flashGeneration++
        sharedFlash?.cancel()
        flashAlpha = 0
        recyclerView.invalidate()
        if (position == null) {
            MsgUtil.showMsgLong(getString(R.string.reply_card_target_unavailable))
            return
        }
        (recyclerView.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(position, 0)
        val generation = flashGeneration
        // Wait for the scroll/layout to bind the target, so no other row flashes for an instant.
        recyclerView.doOnPreDraw {
            if (generation != flashGeneration || isFinishing || isDestroyed) return@doOnPreDraw
            val current = sharedAdapterPosition() ?: return@doOnPreDraw
            if (recyclerView.findViewHolderForAdapterPosition(current) == null) return@doOnPreDraw
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = SharedReplyLookup.FLASH_DURATION_MS
                repeatCount = SharedReplyLookup.FLASH_COUNT - 1
                repeatMode = ValueAnimator.RESTART
                interpolator = LinearInterpolator()
                addUpdateListener {
                    flashAlpha = SharedReplyLookup.flashAlpha(it.animatedValue as Float)
                    recyclerView.postInvalidateOnAnimation()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        flashAlpha = 0
                        recyclerView.invalidate()
                        if (sharedFlash === animation) sharedFlash = null
                    }
                })
            }
            sharedFlash = animator
            animator.start()
        }
    }

    /**
     * 列表空了就把布局里的空态（「啥都木有~」）亮出来，有数据就收回去（26.12.10，LL14）。
     *
     * 只切 emptyTip 的可见性、不把 recyclerView 藏起来：本页没有空态点击重试，
     * 下拉刷新是唯一的重试入口，藏掉列表会让 SwipeRefreshLayout 没有可滑动的子视图。
     * 失败回调（CenterThreadPool.observe 的 onFailure）跑在后台线程，所以统一回主线程再碰视图。
     */
    private fun updateEmptyTip() {
        runOnUiThread {
            emptyTip.visibility = if (replyList?.isEmpty() != false) View.VISIBLE else View.GONE
        }
    }

    /**
     * 收到别的页面的状态变化。
     *
     * <p>本页的**根评论**被别人删掉时直接退出：详情页剩下的全是它的楼中楼，
     * 根没了留一个空壳页面没有意义。楼中楼的变化交给 adapter 就地刷新。
     */
    private fun applyStateFromStore(state: ReplyState) {
        if (isFinishing) return
        if (state.deleted && state.rpid == rpid) {
            MsgUtil.showMsg(getString(R.string.reply_port_deleted))
            finish()
            return
        }
        replyAdapter?.applyState(state)
    }

    private fun continueLoading() {
        runOnUiThread { refreshLayout.isRefreshing = true }
        page++
        try {
            val read = ReplyStateStore.instance.beginRead()
            val list = ArrayList<Reply>()
            val result = ReplyApi.getReplies(oid, rpid, page, type, sort, list)
            if (result != -1) {
                // 跨页去重：楼中楼接口在翻页时也会重复吐同一条（尤其排序/游标回退时）
                ReplyApi.filterDuplicateReplies(list, loadedRpids)
                val visible = ArrayList<Reply>(list.size)
                for (item in list) {
                    if (item == null) continue
                    if (ReplyStateStore.instance.applyTo(item, account, type.typeCode, oid)) continue
                    visible.add(item)
                    if (item.rpid > 0) loadedRpids.add(item.rpid)
                }
                runOnUiThread {
                    if (visible.isEmpty()) {
                        refreshLayout.isRefreshing = false
                        return@runOnUiThread
                    }
                    val startIndex = replyList!!.size
                    ReplyStateStore.instance.observeReplies(visible, account, type.typeCode, oid, read)
                    replyList!!.addAll(visible)
                    if (sort == Reply.SORT_LIKE) {
                        // 热度排序下新一页要并进全局排序，插入位置不再是「接在末尾」，只能整体重排
                        applySort()
                    } else {
                        // 数据下标 i >= 1 的楼中楼在 adapter 里的位置是 i + 1
                        // （第 0 位是根评论、第 1 位是"写评论"头部）
                        val firstAdapterPos = startIndex + 1
                        replyAdapter!!.notifyItemRangeInserted(firstAdapterPos, visible.size)
                    }
                    refreshLayout.isRefreshing = false
                }
                if (result == 1) {
                    bottom = true
                }
            } else {
                // -1 是接口明确的失败码（ReplyApi.getReplies）：这一页没拿到，
                // page 要退回去（page++ 在 try 之前），转圈也要停，否则会一直转
                page--
                runOnUiThread { refreshLayout.isRefreshing = false }
            }
            refreshing = false
        } catch (e: Exception) {
            // 失败同样要退回 page 并复位 refreshing：只停转圈的话，
            // onScrolled 里的 !refreshing 判定让「加载更多」被永久锁死
            page--
            refreshing = false
            runOnUiThread {
                MsgUtil.err(e)
                refreshLayout.isRefreshing = false
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun refresh() {
        val previousPage = page
        refreshing = true
        refreshLayout.isRefreshing = true
        // 仅在真正替换列表时清空 loadedRpids，避免刷新失败保留旧列表时去重集合被提前清零。

        TerminalContext.getInstance().getReply(type, oid, rpid).observe(this) { rootReplyResult ->
            rootReplyResult.onSuccess { rootReply ->
                if (!validSharedRoot(rootReply)) {
                    onPullDataFailed(IllegalStateException("评论与分享地址不匹配"))
                    return@onSuccess
                }
                val read = ReplyStateStore.instance.beginRead()
                val list = ArrayList<Reply>()
                val future = CenterThreadPool.supplyAsyncWithFuture { fetchInitialReplies(rootReply, list) }
                CenterThreadPool.observe(future, loaded@{ initial ->
                    if (isFinishing || isDestroyed) return@loaded
                    val result = initial.status
                    val targetFound = sharedTarget?.let { target ->
                        list.any { target.matches(it.oid, it.root, it.rpid) } ||
                            target.matches(rootReply.oid, rootReply.root, rootReply.rpid)
                    } == true
                    if (result != -1 || (sharedTarget != null && (targetFound || replyList.isNullOrEmpty()))) {
                        runOnUiThread {
                            page = initial.lastPage
                            loadedRpids.clear()
                            ReplyStateStore.instance.observeReplies(listOf(rootReply), account, type.typeCode, oid, read)
                            val visible = ArrayList<Reply>(list.size + 1)
                            visible.add(rootReply)
                            if (rootReply.rpid > 0) loadedRpids.add(rootReply.rpid)
                            ReplyApi.filterDuplicateReplies(list, loadedRpids)
                            for (item in list) {
                                if (item == null) continue
                                if (ReplyStateStore.instance.applyTo(item, account, type.typeCode, oid)) continue
                                visible.add(item)
                            }
                            replyList!!.clear()
                            replyList!!.addAll(visible)
                            if (replyAdapter == null) {
                                replyAdapter = ReplyAdapter(this, replyList!!, oid, up_mid, rpid, type.typeCode, sort, type.typeCode)
                                replyAdapter!!.isDetail = true
                                setOnSortSwitch()
                                recyclerView.adapter = replyAdapter
                                applyCommentTimeJump()
                            }
                            // 刷新拿回来的是服务端顺序，但用户可能正选着「热度排序」，要重排一次
                            applySort()
                            refreshing = false
                            refreshLayout.isRefreshing = false
                            updateEmptyTip()
                            bottom = result != 0
                            focusSharedReply()
                        }
                    } else {
                        page = previousPage
                        onPullDataFailed(IllegalStateException("评论加载失败"))
                    }
                }, { error ->
                    this.onPullDataFailed(Exception(error))
                })
            }.onFailure { error ->
                this.onPullDataFailed(Exception(error))
            }
        }
    }

    /**
     * 楼中楼排序开关。
     *
     * 服务端 {@code /x/v2/reply/reply} 没有 sort 参数（见 api/ReplyApi.java 的 getReplies），
     * 传了也不生效，所以这里**不重新请求**，只对已加载的评论重排：
     * 0=按时间（就是服务端返回的回复顺序）、1=按点赞数降序。
     * 翻页时新数据会并进来重新排（见 continueLoading）。
     */
    private fun setOnSortSwitch() {
        replyAdapter!!.setOnSortSwitchListener {
            sort = if (sort == Reply.SORT_TIME) Reply.SORT_LIKE else Reply.SORT_TIME
            // 适配器里另有一份 sort，用来显示排序按钮的文案，必须一起改，否则按钮文字不变
            replyAdapter!!.sort = sort
            applySort()
        }
    }

    /**
     * 按当前 [sort] 重排已加载的评论并刷新列表。
     *
     * 第 0 位是根评论（所有楼中楼回复的父评论），不能参与排序，所以 fromIndex = 1。
     * 重排后整体重绑：同一条评论会换行，用局部 notify 会错行。
     */
    @SuppressLint("NotifyDataSetChanged")
    private fun applySort() {
        val list = replyList ?: return
        Reply.sortReplies(list, sort, 1)
        replyAdapter?.notifyDataSetChanged()
    }

    override fun eventBusEnabled(): Boolean {
        return true
    }

    /**
     * 收到「有新回复发出来了」的事件。
     *
     * <p>和列表页一样，这个订阅是 sticky 的，页面重建后会重投一次，所以必须按 rpid 去重；
     * 另外本页只关心「根评论自己」和「挂在根评论下的楼中楼」，别的评论区的回复直接忽略。
     * 事件来自 EventBus 的 ASYNC 线程，数据改动与 notify 全部在主线程做。
     */
    @Subscribe(threadMode = ThreadMode.ASYNC, sticky = true, priority = 1)
    fun onEvent(event: ReplyEvent) {
        if (event.oid != oid) return
        val message = event.message ?: return
        // 本页只关心「这个根评论自己」和「挂在它下面的楼中楼」，别的评论区的回复直接忽略
        if (message.rpid != rpid && message.root != rpid) return
        val newRpid = message.rpid

        runOnUiThread {
            val list = replyList ?: return@runOnUiThread
            val adapter = replyAdapter ?: return@runOnUiThread
            // sticky 重投递 / 同时收到两次：已在列表里就不再插一遍
            if (newRpid > 0 && ReplyApi.containsReplyId(list, newRpid)) return@runOnUiThread
            list.add(message)
            if (newRpid > 0) loadedRpids.add(newRpid)
            if (sort == Reply.SORT_LIKE) {
                applySort()
            } else {
                // 数据下标 i >= 1 → adapter 位置 i + 1（第 0 位根评论、第 1 位写评论头部）
                val adapterPos = list.size
                adapter.notifyItemInserted(adapterPos)
                adapter.notifyItemRangeChanged(adapterPos, list.size + 1 - adapterPos)
                val layoutManager = recyclerView.layoutManager as? LinearLayoutManager
                layoutManager?.scrollToPositionWithOffset(adapterPos, 0)
            }
        }
    }
}
