package com.RobinNotBad.BiliClient.adapter.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.JumpToPlayerActivity
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity
import com.RobinNotBad.BiliClient.api.BangumiApi
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.DurationText
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.LongPressDelay
import com.RobinNotBad.BiliClient.util.view.SelectionStyle
import com.bumptech.glide.Glide
import com.google.android.material.color.MaterialColors
import com.google.android.material.card.MaterialCardView
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle

class VideoCardHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
    lateinit var title: TextView
    lateinit var upName: TextView
    lateinit var viewCount: TextView
    lateinit var cover: ImageView

    /**
     * 封面右下角的时长角标（反馈 #303）。
     *
     * 可空：只有 `cell_video_list.xml` 与 `cell_dynamic_video.xml` 带这个控件，
     * 别处若有复用 [VideoCardHolder] 的临时布局（如投稿页的预览），拿不到就整块跳过，
     * 不要为了它去要求每个布局都补一个。
     */
    private val durationText: TextView?

    /**
     * 卡片右下角的竖直三点（26.12.10，「还原B站」档）。
     *
     * 可空：只有 `cell_video_bili_grid.xml` 与 `cell_video_bili_list.xml` 带这个控件，
     * 紧凑 / 大图两档、以及动态里的内嵌卡片都没有——拿不到就整块跳过，
     * 所以 [bindMoreButton] 在所有适配器里都能安全调用。
     */
    private val moreButton: ImageView?

    /**
     * 卡片上的「已看 N 集」（反馈 #516）。
     *
     * 可空：只有四份视频卡片布局带这个控件，动态里的内嵌卡片等没有——拿不到就整块跳过，
     * 理由同 [durationText]。
     */
    private val watchedText: TextView?

    private var lastCoverUrl: String? = null
    private var boundVideoCard: VideoCard? = null
    private var boundContext: Context? = null
    // 风格切换会重建列表，标题中的直播与系列标记也应跟随新页面取色。
    private val strict = UiStyle.isStrict()

    init {
        title = itemView.findViewById(R.id.text_title)
        upName = itemView.findViewById(R.id.text_upname)
        viewCount = itemView.findViewById(R.id.text_viewcount)
        cover = itemView.findViewById(R.id.img_cover)
        durationText = itemView.findViewById(R.id.text_duration)
        watchedText = itemView.findViewById(R.id.text_watched)
        moreButton = itemView.findViewById(R.id.btn_more)
        if (strict && itemView.id == R.id.cardView && itemView is MaterialCardView) {
            // Wear Card 默认最小高度 64dp、内边距 12dp。沿用四档封面约束和标题行数。
            val res = itemView.resources
            itemView.minimumHeight = (64 * res.displayMetrics.density + 0.5f).toInt()
            val content = itemView.getChildAt(0)
            val padding = res.getDimensionPixelSize(R.dimen.space_md)
            content.setPadding(padding, padding, padding, padding)
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.strict_title_medium))
            durationText?.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.strict_body_small))
        }
        // 着色在这里做、不写进布局的 android:tint：本机 minSdk 19，那条属性是 API 21 才有的，
        // 低版本上会被静默忽略，深色主题下三点直接看不见（同 ShortVideoNewUi 的兜底）。
        moreButton?.let {
            ImageViewCompat.setImageTintList(
                it,
                ColorStateList.valueOf(
                    MaterialColors.getColor(it, com.google.android.material.R.attr.colorOnSurfaceVariant)
                )
            )
        }
    }

    /**
     * 装或卸右下角的三点按钮（26.12.10）。
     *
     * 三点和长按走的是**同一个**菜单：调用方把「长按时用的那个函数」原样传进来，
     * 别在两处各写一份动作表，否则两边迟早对不上。
     *
     * @param visible 这张卡有没有可做的动作；false 或控件不存在时一律隐藏，不留空白占位
     * @param onClick 点击三点的动作；为 null 时同 hidden
     */
    fun bindMoreButton(visible: Boolean, onClick: (() -> Unit)?) {
        val button = moreButton
        if (!visible || onClick == null) {
            button?.visibility = View.GONE
            button?.setOnClickListener(null)
            return
        }
        button?.visibility = View.VISIBLE
        button?.setOnClickListener { onClick.invoke() }
    }

    private var longPressRunnable: Runnable? = null
    private var customClickCallback: (() -> Unit)? = null

    /**
     * 长按已经处理过这次触摸，抬手时不要再当成点击。
     *
     * <h3>为什么需要它</h3>
     * 下面那个 `setOnTouchListener` 对 `ACTION_DOWN` 返回 `false`——不吞事件，是为了让条目
     * 自己继续处理滚动/点击。代价是 `View.onTouchEvent` 照样会在 `ACTION_UP` 上补发一次
     * `performClick()`。于是同一次长按会走两条路：「按住 [LongPressDelay.CARD_MS] 后的长按回调」
     * 和「抬手时的点击」。
     *
     * 在多选态里这两条路都是 `toggleSelected(position)`：长按先把它选上，抬手立刻又取消，
     * 净效果是**长按选不中任何条目**。不在多选态时则是「长按弹了菜单，抬手又跳进了视频详情页」。
     * 所以长按回调一旦真的执行，就把这个标记立起来，让紧随其后的那次点击自己吞掉。
     */
    private var suppressClickAfterLongPress = false

    fun bindClick(videoCard: VideoCard, context: Context, position: Int, longClickListener: View.OnLongClickListener?) {
        this.boundVideoCard = videoCard
        this.boundContext = context

        // 先清除旧的触摸检测
        longPressRunnable?.let { itemView.removeCallbacks(it) }
        customClickCallback = null
        // 复用同一个 ViewHolder 绑定新条目时，上一次遗留的标记必须清零
        suppressClickAfterLongPress = false

        // 设置点击事件
        itemView.setOnClickListener {
            if (suppressClickAfterLongPress) {
                suppressClickAfterLongPress = false
                return@setOnClickListener
            }
            if (customClickCallback != null) {
                customClickCallback!!.invoke()
            } else if (boundVideoCard != null && boundContext != null) {
                when (boundVideoCard!!.type) {
                    "video" -> TerminalContext.getInstance().enterVideoDetailPage(boundContext!!, boundVideoCard!!.aid, boundVideoCard!!.bvid, "video")
                    "media_bangumi" -> {
                        val card = boundVideoCard!!
                        val ctx = boundContext!!
                        if (card.epid > 0L) {
                            // 历史记录来源的番剧卡片：aid(history.oid) 是剧集 avid，不能当 media_id。
                            // 这类卡片可以直接续播：拿 epid 反查剧集的 aid/cid/所属季，凑齐播放数据就起播，
                            // 省掉"先进详情页再点播放"的绕路。反查是网络请求，放线程池，别卡主线程
                            CenterThreadPool.run {
                                try {
                                    val result = BangumiApi.getEpisodeFromEpid(card.epid)
                                    val data = result.episode.toPlayerData(result.seasonId, result.seasonType)
                                    // 历史里的进度是秒、PlayerData.progress 是毫秒，换算只做这一次
                                    if (card.progress > 0) data.progress = card.progress * 1000
                                    val intent = Intent(ctx, JumpToPlayerActivity::class.java)
                                    intent.putExtra("data", data)
                                    // 反馈 #516：历史里点番剧照旧直接播放，退出播放器后落到该番剧的详情页。
                                    // media_id 就在同一趟季详情响应里（EpisodeResult.mediaId），不用再反查一次；
                                    // 没取到时 JumpToPlayerActivity 会按判据放弃跳转，不会跳到空白页。
                                    intent.putExtra(JumpToPlayerActivity.EXTRA_OPEN_BANGUMI_DETAIL, true)
                                    intent.putExtra(JumpToPlayerActivity.EXTRA_BANGUMI_MEDIA_ID, result.mediaId)
                                    ctx.startActivity(intent)
                                } catch (e: Exception) {
                                    // 反查失败（网络异常/接口变更）时退回老口径：先反查 media_id 进详情页
                                    e.printStackTrace()
                                    openBangumiDetailPage(ctx, card)
                                }
                            }
                        } else {
                            // 追番列表/动态等来源的卡片，aid 已经是 media_id，走原来的跳转
                            TerminalContext.getInstance().enterVideoDetailPage(ctx, card.aid, null, "media")
                        }
                    }
                    // 其它私有功能自定义的卡片类型（如 Bangumi 独有条目）：交给门面处理，
                    // 返回 true 表示已跳转；公开构建里没有这类卡片。
                    else -> OptionalFeatures.handleVideoCardClick(boundContext!!, boundVideoCard!!)
                }
            }
        }

        if (longClickListener != null) {
            itemView.setOnTouchListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        // 新的一次按压从干净的标记开始：拖动连选一旦接管事件，本 View 收不到抬手，
                        // 上一次长按立起的标记没人清，下一次点击就会被它吞掉一次（26.12.11）
                        suppressClickAfterLongPress = false
                        longPressRunnable?.let { v.removeCallbacks(it) }
                        longPressRunnable = Runnable {
                            // 标记必须在回调之前立起来：回调本身可能同步弹出菜单/切换选中态
                            suppressClickAfterLongPress = true
                            longClickListener.onLongClick(v)
                        }
                        v.postDelayed(longPressRunnable, LongPressDelay.CARD_MS)
                        false
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        longPressRunnable?.let { v.removeCallbacks(it) }
                        longPressRunnable = null
                        // 长按立起的标记只该吞掉「同一次手势抬手时补发的那次点击」。
                        // 以前只在点击分支里清：这次手势若没有补发点击（被滑动取消、或长按回调把事件接管了），
                        // 标记会一直留到下一次真实点击上，表现为「长按之后点条目没反应」。
                        // post 让清理排在本次事件分发结束之后：既不提前清掉要吞的那次点击，又不污染后续点击。
                        if (suppressClickAfterLongPress) v.post { suppressClickAfterLongPress = false }
                        false
                    }
                    else -> false
                }
            }
        } else {
            itemView.setOnTouchListener(null)
        }
    }

    /**
     * 设置自定义点击回调，覆盖默认的视频详情页跳转
     */
    fun setCustomClickCallback(callback: () -> Unit) {
        this.customClickCallback = callback
    }

    /**
     * 多选模式下的选中样式，口径统一在 [SelectionStyle]：选中「主色 + 加粗」、未选中回常态色与
     * 常规字重、行首不加任何引导符、不整卡压暗（理由见那边注释）。
     *
     * 不做新控件、也不动 `cell_video_list.xml` 的 id——那些 id 是跨包事实协议
     * （见 `docs/architecture-map.md` 第 7 节），为多选再引入一个 id 不值得。
     */
    fun applySelection(selectionMode: Boolean, selected: Boolean) {
        SelectionStyle.apply(this, title, selectionMode, selected)
    }

    @SuppressLint("SetTextI18n")
    fun showVideoCard(videoCard: VideoCard, context: Context) {
        val strUpName = videoCard.upName
        // 两个分支都要显式设可见性：holder 会被复用，上一条置了 GONE、这一条有值时不恢复就一直不显示
        if (strUpName == null || strUpName.isEmpty()) {
            upName.visibility = View.GONE
        } else {
            upName.visibility = View.VISIBLE
            upName.text = strUpName
        }

        val strViewCount = videoCard.view
        if (strViewCount == null || strViewCount.isEmpty()) {
            viewCount.visibility = View.GONE
        } else {
            viewCount.visibility = View.VISIBLE
            viewCount.text = strViewCount
        }

        // 时长角标（反馈 #303）：开关在「设置 → 界面与外观」，26.11.29 起**默认开**。
        // 没有时长（消息卡片、番剧这类接口不给字段）就继续保持隐藏。
        // holder 会被复用，显示与隐藏两支都要显式设置，理由同上面的 upName。
        val badge = durationText
        if (badge != null) {
            val seconds = videoCard.duration
            if (seconds > 0L && SharedPreferencesUtil.getBoolean(
                    SettingsKeys.SHOW_VIDEO_DURATION,
                    SettingsKeys.SHOW_VIDEO_DURATION_DEFAULT
                )
            ) {
                badge.visibility = View.VISIBLE
                badge.text = DurationText.format(seconds)
            } else {
                badge.visibility = View.GONE
            }
        }

        // 「已看 N 集」（反馈 #516）：只有追番列表的卡片带这个值，0（接口没给 / 不是数字）就整行隐藏。
        // holder 会被复用，显示与隐藏两支都要显式设置，理由同上面的 upName。
        val watched = watchedText
        if (watched != null) {
            val count = videoCard.watchedCount
            if (count > 0) {
                watched.visibility = View.VISIBLE
                watched.text = context.getString(R.string.text_bangumi_watched_count, count)
            } else {
                watched.visibility = View.GONE
            }
        }

        try {
            // 封面占半屏以上：用 url_hq（80q/1024w）而不是列表默认的 512w，
            // 否则在 1080p 屏幕上被放大后明显发虚。
            // 私有功能产出的卡片（封面可能带 query 串，加后缀会 404）由门面给出最终地址。
            val coverUrl = OptionalFeatures.coverUrlOverride(videoCard) ?: GlideUtil.url_hq(videoCard.cover)
            if (coverUrl != lastCoverUrl) {
                lastCoverUrl = coverUrl
                GlideUtil.with(cover).asDrawable().load(coverUrl)
                    // 封面是 centerCrop 语义（见 getRequestOptions），降采样跟它对齐
                    .apply(GlideUtil.thumbOptionsCover(cover))
                    .transition(GlideUtil.getTransitionOptions())
                    .apply(GlideUtil.withPlaceholder(cover.context, R.mipmap.placeholder))
                    .format(DecodeFormat.PREFER_ARGB_8888)
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .apply(if (strict) WEAR_OPTIONS else getRequestOptions())
                    .into(cover)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        when (videoCard.type) {
            "live" -> {
                val sstrLive = SpannableString(UiText.of("[直播]") + StringUtil.htmlToString(videoCard.title))
                sstrLive.setSpan(titleColorSpanFor(title.context), 0, 4,
                    Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                title.text = sstrLive
            }
            "series" -> {
                val sstrSeries = SpannableString(UiText.of("[系列]") + StringUtil.htmlToString(videoCard.title))
                sstrSeries.setSpan(titleColorSpanFor(title.context), 0, 4,
                    Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                title.text = sstrSeries
            }
            else -> title.text = StringUtil.htmlToString(videoCard.title)
        }
    }

    /**
     * 番剧历史卡片的兜底跳转：先把 epid 反查成 media_id，再进详情页。
     *
     * <p>直接续播失败（网络异常/接口变更）时走这条路，等价于改动前的行为，
     * 顺便把 epid 和已看进度带进详情页用于定位上次观看的那一集。
     */
    private fun openBangumiDetailPage(ctx: Context, card: VideoCard) {
        val mediaId = BangumiApi.getMdidFromEpid(card.epid)
        if (mediaId != null && mediaId > 0L) {
            val intent = Intent(ctx, VideoInfoActivity::class.java)
            intent.putExtra("aid", mediaId)
            intent.putExtra("type", "media")
            intent.putExtra("epid", card.epid)
            // 键名带 _sec 后缀：PlayerActivity 读的 extra 也叫 "progress" 但单位是毫秒，
            // 两者若被同一条 Intent 转发会静默差 1000 倍，所以这里用独立键名
            intent.putExtra("progress_sec", card.progress)
            intent.putExtra("seekReply", -1L)
            ctx.startActivity(intent)
        } else MsgUtil.showMsg(UiText.of("番剧信息获取失败"))
    }

    companion object {
        private val WEAR_OPTIONS by lazy {
            RequestOptions().transform(CenterCrop(), RoundedCorners(ToolsUtil.dp2px(8f)))
        }

        // 缓存最近一次主色对应的 Span：修复旧静态 val 冻结启动时主题色的遗留缺陷，
        // 同时保持主题未变时列表绑定零分配，并响应单页/插件主色覆盖。
        @Volatile
        private var cachedTitleSpanColor: Int = 0
        @Volatile
        private var cachedTitleSpan: ForegroundColorSpan? = null

        private fun titleColorSpanFor(context: Context): ForegroundColorSpan {
            val color = com.RobinNotBad.BiliClient.ui.appearance.theme.ComponentRenderer.resolvePrimaryColor(context)
            val existing = cachedTitleSpan
            if (existing != null && cachedTitleSpanColor == color) return existing
            val created = ForegroundColorSpan(color)
            cachedTitleSpanColor = color
            cachedTitleSpan = created
            return created
        }

        @JvmStatic
        fun getRequestOptions(): RequestOptions = REQUEST_OPTIONS

        /**
         * 列表封面的圆角裁剪参数，进程内缓存一份。
         *
         * <p>此前每次绑定都 new 一个 [RequestOptions]：快速滑动时每个条目都分配一次，
         * Glide 内部还会再拷贝一份，纯粹白烧。圆角换算用的 dp2px 读的是应用级 density
         * （BiliTerminal.context），进程存活期内不会变，缓存是安全的——「设置Density」
         * 只改每个 Activity 自己的 Resources，影响不到这里。
         *
         * <p>不再写死 override(400, 225) + sizeMultiplier(0.85)：
         * 那会把解码尺寸锁在约 340×191 的绝对像素，而列表封面显示区在 1080p 屏上约 519px 宽，
         * 必然被放大糊掉；交给 Glide 按 ImageView 实测尺寸解码即可。
         */
        private val REQUEST_OPTIONS: RequestOptions by lazy {
            RequestOptions()
                .transform(CenterCrop(), RoundedCorners(ToolsUtil.dp2px(5f)))
        }
    }
}
