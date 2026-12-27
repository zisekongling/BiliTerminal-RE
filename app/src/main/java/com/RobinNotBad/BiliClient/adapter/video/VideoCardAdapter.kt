package com.RobinNotBad.BiliClient.adapter.video

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.ResumeMark
import com.RobinNotBad.BiliClient.util.view.TopRowOffsetPolicy
import com.google.android.material.color.MaterialColors

class VideoCardAdapter(
    val context: Context,
    val videoCardList: List<VideoCard>,
    private val allowVideoBatch: Boolean = false
) : SelectionAdapter<RecyclerView.ViewHolder>() {

    private val inline = if (allowVideoBatch && context is android.app.Activity)
        InlineVideoSelection(context, this, videoCardList, ::cardIndex) else null

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        inline?.exit()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    var longClickListener: OnItemLongClickListener? = null
    /** 自定义点击监听器，如果设置了则覆盖默认的视频详情页跳转行为 */
    var onItemClickListener: ((Int, VideoCard) -> Unit)? = null

    /**
     * 「减少推荐」动作本体，由信息流页面注入（[VideoCardMenu.Action.REDUCE_RECOMMEND]）。
     *
     * 为什么不在这个适配器里实现：这个动作依赖「这条卡片在信息流里的位置」与 track 信息
     * （同一条卡片在别的地方出现时带的 track 参数并不相同），适配器只拿得到 [VideoCard]，
     * 拿不到那些上下文。目前只有 [com.RobinNotBad.BiliClient.activity.video.RecommendActivity]
     * 的首页推荐流会注入；不设置（null）时菜单里不出现这一项——排行、搜索、UP 主空间
     * 这类列表本来也没有推荐可减。
     */
    var onReduceRecommend: ((VideoCard) -> Unit)? = null

    /**
     * 「屏蔽作者」动作本体，由信息流页面注入（[VideoCardMenu.Action.BLOCK_AUTHOR]）。
     *
     * 落库在可选私有功能里（经 `OptionalFeatures.blockAuthor` 转发）；这里拿到的回调只负责
     * **页面侧的事**：把该作者的卡片从当前列表里立刻移除，不用等下拉刷新。不设置（null）时
     * 菜单里不出现这一项——排行、收藏夹这些列表既不参与推荐流也不按名单过滤，给个按钮只会误导。
     *
     * 条目要不要出现由 [com.RobinNotBad.BiliClient.util.OptionalFeatures.hasBlockAuthor] 决定：
     * 没有私有实现时页面不设回调，这一项自然不出现。
     */
    var onBlockAuthor: ((VideoCard) -> Unit)? = null

    /** 已勾选的 aid 集合（页面持有同一个引用） */
    var selectedAids: MutableSet<Long> = HashSet()

    /**
     * 「上次看到」要标在哪一条上（控制台反馈 #324）：传 aid，0 表示不标。
     *
     * 为什么放在适配器上而不是做成一整个包装类型：这个适配器被十几个列表页共用，
     * 加参数会波及所有调用方；页面只要在造好列表后设一次这个值，
     * 并在回前台时改一次再刷新，就够用。默认 0 时行为与改动前完全一致。
     */
    var resumeAid: Long = 0L

    /**
     * 是否按「还原B站」的网格卡形态 inflate（26.12.10）。
     *
     * 只有推荐页设 true：卡片长成手机端 B 站首页那种「封面在上、标题与作者在下」的格子，
     * 列数由页面的 GridLayoutManager 决定；其余列表保持横向卡。
     * 默认 false = 既有页面一个像素都不变。
     *
     * **要在挂上 RecyclerView 之前设**——onCreateViewHolder 只在第一次见到某个条目时读它。
     */
    var gridCard: Boolean = false

    /**
     * 顶部那张「回到上一批」卡片（控制台反馈 #311；26.12.11 按 #520 改成「左边回到上一批 + 右边刷新」）。
     *
     * 为什么做成适配器里的一种条目、而不是页面布局里加一行：用户选的口径是「列表最上面
     * 插一张卡片」，卡片要跟着列表一起滚走；做成固定行会一直占掉 300×300 上的一整条高度。
     *
     * 这个适配器被十几个列表页共用（排行/热门/搜索/收藏夹/稍后再看……），所以默认是
     * `null`（= 不插这一项），只有推荐页显式调用 [showTopRow] 才出现。
     *
     * #520 起卡片只有一行标题（副标题去掉了，卡片更矮），右侧多一枚「刷新」按钮：
     * [onClick] 是卡片其余区域的点击（「回到上一批」，点一下就换回，不加防误触），
     * 右侧按钮用于锁定或解除锁定。两者各自独立、互不触发。
     */
    data class TopRowSpec(
        val title: String,
        val canRestore: Boolean,
        val locked: Boolean,
        val onClick: () -> Unit,
        val onToggleLock: () -> Unit
    )

    private var topRow: TopRowSpec? = null

    /** 显示（或更新）顶部卡片；本来没有就插一条。 */
    fun showTopRow(spec: TopRowSpec) {
        val had = topRow != null
        topRow = spec
        if (had) notifyItemChanged(0) else notifyItemInserted(0)
    }

    /** 收起顶部卡片；本来就没有则什么都不做（避免多余的 notify 把列表动画搅乱）。 */
    fun hideTopRow() {
        if (topRow == null) return
        topRow = null
        notifyItemRemoved(0)
    }

    private companion object {
        const val TYPE_CARD = 0
        const val TYPE_TOP_ROW = 1

        /** 顶部卡片的 stable id：取 Long 最小值，绝不会撞上真实卡片的 aid / bvid 哈希。 */
        const val ID_TOP_ROW = Long.MIN_VALUE
    }

    init {
        setHasStableIds(true)
    }

    /**
     * 关掉「同一项内容变化」的动画。
     *
     * <h3>为什么必须关</h3>
     * 多选态的样式靠 [VideoCardHolder.applySelection] 直接改标题文字（引导符 + 主色），
     * 勾选/取消勾选走的是 `notifyItemChanged(position)`。`RecyclerView` 默认挂
     * `DefaultItemAnimator`，它处理 `notifyItemChanged` 的方式是**另建一个 ViewHolder 做交叉淡入**
     * （`canReuseUpdatedViewHolder` 在 `supportsChangeAnimations = true` 时返回 false）。
     * 于是每次勾选都是一次「旧样式渐隐 + 新样式渐显」：手表屏小、条目又高，淡入期间能明显看到
     * 两句标题叠在一起，快速连点几下更是拖影；而弹窗里的多选是点击即变，两边观感对不上。
     *
     * `supportsChangeAnimations = false` 让 `RecyclerView` 复用原 ViewHolder、不做交叉淡入，
     * `applySelection` 写下的样式直接落到这一帧。只影响「内容变化」这一类动画，
     * 增删/移动动画不受影响。
     *
     * （26.11.11 反馈 #140 之前这里是 `itemView.alpha` 压暗，会被动画收尾改回 1f；
     * 改成 glyph + 主色之后 alpha 这条因果没了，但「交叉淡入导致样式滞后」的理由仍然成立。）
     */
    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    fun setOnLongClickListener(listener: OnItemLongClickListener) {
        this.longClickListener = listener
    }

    override fun getItemId(position: Int): Long {
        if (topRow != null && position == 0) return ID_TOP_ROW
        val card = videoCardList[cardIndex(position)]
        return if (card.aid != 0L) card.aid else card.bvid.hashCode().toLong()
    }

    override fun getItemViewType(position: Int): Int =
        if (topRow != null && position == 0) TYPE_TOP_ROW else TYPE_CARD

    /** 列表项下标 → [videoCardList] 下标（有顶部卡片时整体后移一位）。 */
    private fun cardIndex(position: Int): Int = TopRowOffsetPolicy.cardIndex(position, topRow != null)

    /**
     * 某个 aid 在当前列表里的**行下标**（含顶部卡片造成的位移），找不到返回 -1。
     *
     * 页面拿它来滚到「上次看到」那一行：aid 是业务主键，比记住下标稳——
     * 列表被刷新、插入顶部卡片之后，下标会整体错位，aid 不会。
     */
    fun positionOfAid(aid: Long): Int {
        if (aid <= 0L) return -1
        val index = videoCardList.indexOfFirst { it.aid == aid }
        if (index < 0) return -1
        return TopRowOffsetPolicy.adapterPosition(index, topRow != null)
    }

    /**
     * 卡片下标 → 本适配器的**行下标**（顶部卡片占了第 0 项）。
     *
     * 页面调 `notifyItemInserted/Removed/RangeInserted` 时**必须**经 [notifyCardsInserted] /
     * [notifyCardRemoved] 换算：直接传卡片下标会整体错一位——26.12.01 控制台反馈 #349
     * 的「刷新后新卡片被挤到屏幕上方」就是这么来的。
     */
    fun adapterPositionOfCard(cardIndex: Int): Int =
        TopRowOffsetPolicy.adapterPosition(cardIndex, topRow != null)

    /** 通知「从卡片下标 [firstCardIndex] 起插入了 [count] 张卡片」，顶部卡片造成的位移在这里吸收掉。 */
    fun notifyCardsInserted(firstCardIndex: Int, count: Int) {
        if (count <= 0) return
        notifyItemRangeInserted(adapterPositionOfCard(firstCardIndex), count)
    }

    /** 通知「卡片下标 [cardIndex] 的卡片被删掉了」；下标越界（-1）时什么都不做。 */
    fun notifyCardRemoved(cardIndex: Int) {
        if (cardIndex < 0) return
        notifyItemRemoved(adapterPositionOfCard(cardIndex))
    }

    /**
     * [position] 是不是顶部那张「回到上一批」卡片。
     *
     * 网格布局（「还原B站」推荐页）靠它让顶部卡片占满整行，不然它只占第一列。
     */
    fun isTopRowPosition(position: Int): Boolean = topRow != null && position == 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(this.context)
        return if (viewType == TYPE_TOP_ROW)
            TopRowHolder(inflater.inflate(R.layout.cell_restore_batch, parent, false))
        else
            VideoCardHolder(
                VideoCardLayouts.inflateCard(
                    inflater,
                    parent,
                    attachToRoot = false,
                    variant = if (gridCard) VideoCardLayouts.Variant.GRID else VideoCardLayouts.Variant.LIST
                )
            )
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val spec = topRow
        if (spec != null && position == 0) {
            (holder as? TopRowHolder)?.bind(spec)
            return
        }
        val cardPosition = cardIndex(position)
        if (cardPosition < 0 || cardPosition >= videoCardList.size)
            return
        val videoCard = videoCardList[cardPosition]
        val cardHolder = holder as? VideoCardHolder ?: return

        cardHolder.showVideoCard(videoCard, context)
        // 反馈 #324：标题前挂「[上次看到]」。必须用 ResumeMark.withTitle（TextUtils.concat）
        // 而不是字符串相加——showVideoCard 会给某些标题套颜色 span，转成 String 会丢。
        if (resumeAid != 0L && videoCard.aid == resumeAid)
            cardHolder.title.text = ResumeMark.withTitle(context, cardHolder.title.text)
        if (inline?.active == true) return inline.bind(cardHolder, videoCard)
        cardHolder.bindClick(videoCard, context, cardPosition, object : View.OnLongClickListener {
            override fun onLongClick(v: View): Boolean {
                // 多选态长按起手拖动连选（26.12.11）：行下标取现算的，卡片下标才是页面认的那个
                handleLongPress(holder.bindingAdapterPosition) {
                    // 页面显式注册的长按行为优先于「长按快捷操作」这个全局便利功能。
                    // 稍后再看 / 收藏夹等页面的「长按两次删除」是原版终端就有的功能，之前被快速缓存顶掉，
                    // 表现为长按只会弹出缓存清晰度选择页、删除功能消失（issue #2）。
                    if (longClickListener != null) {
                        longClickListener!!.onItemLongClick(cardPosition)
                    } else {
                        // 没有自定义长按的浏览类列表（推荐 / 排行 / 搜索等）才回落到「操作菜单」。
                        // 26.11.08 起这条回落路径不再是「直接快速缓存」：长按先弹菜单，
                        // 缓存只是菜单里的一项（VideoCardMenu.Action.CACHE），旧链路本身没变。
                        // 弹窗后抬手不能再由 View 排队执行单击（点击标记可能已被异步清掉）。
                        if (allowVideoBatch) v.isPressed = false
                        showCardMenu(videoCard, cardHolder.itemView)
                    }
                }
                // 长按已被消费：抬手后别再补发一次点击（进详情 / 播放）。VideoCardHolder 自己也会
                // 用 suppressClickAfterLongPress 吞一次，这里返回 true 是让系统别再派发长按事件
                return true
            }
        })
        // 右下角三点（26.12.10，「还原B站」的两份布局才有这个控件）：与长按弹的是同一个菜单。
        // 页面注册了自定义长按（稍后再看/收藏夹的两次删除）时三点照样给操作菜单——
        // 「更多操作」本来就是显式入口，不该跟着长按一起消失。
        cardHolder.bindMoreButton(quickMenuAvailable(videoCard)) { showCardMenu(videoCard, cardHolder.itemView) }
        // 如果设置了自定义点击监听器，覆盖默认行为
        if (onItemClickListener != null) {
            cardHolder.setCustomClickCallback { onItemClickListener!!.invoke(cardPosition, videoCard) }
        }

        cardHolder.applySelection(selectionMode, selectedAids.contains(videoCard.aid))
    }

    // ==================== 拖动连选（26.12.11） ====================

    /**
     * 拖动连选碰到第 position 行。
     *
     * 基类那套按行下标调 toggle 在这里不成立：本适配器的行下标可能被顶部「回到上一批」
     * 卡片整体后移一位，而页面（收藏夹）的 toggle 收的是**卡片下标**。所以换算成卡片下标
     * 再交给页面，勾选集合仍由页面维护。
     */
    override fun dragSelectAt(position: Int, anchor: Boolean): Boolean {
        if (!selectionMode) return false
        val cardPosition = cardIndex(position)
        var card: VideoCard? = null
        if (cardPosition >= 0 && cardPosition < videoCardList.size) card = videoCardList[cardPosition]
        if (card == null) return false
        val toggle = onSelectionDragToggle ?: return false
        // 锚点只加不减：长按落在已勾选的卡片上就保持
        if (anchor && selectedAids.contains(card.aid)) return true
        toggle.invoke(cardPosition)
        return true
    }

    /**
     * 长按 / 三点这个「卡片操作菜单」在这张卡上有没有内容。
     *
     * 三个排除条件都是既有行为：全局关掉了「长按快捷操作」、直播间卡片（没有投稿 aid）、
     * 私有功能产出的卡片（没有 B 站 aid/cid，由门面判断跳过）。三种情况菜单都弹不出来，
     * 所以三点也一起藏掉，不留一个点了没反应的图标。
     */
    private fun quickMenuAvailable(videoCard: VideoCard): Boolean =
        VideoCardMenu.availableFor(
            videoCard,
            reduceRecommendAvailable = onReduceRecommend != null,
            blockAuthorAvailable = onBlockAuthor != null
        )

    /**
     * 弹卡片操作菜单。**长按与右下角三点共用这一个入口**，别在两处各拼一份参数——
     * 「减少推荐 / 屏蔽作者」这两项是否出现取决于页面注入了什么回调，两份拼法迟早会对不上。
     */
    private fun showCardMenu(videoCard: VideoCard, view: View): Boolean =
        VideoCardMenu.show(
            context,
            videoCard,
            reduceRecommendAvailable = onReduceRecommend != null,
            onReduceRecommend = { onReduceRecommend?.invoke(videoCard) },
            blockAuthorAvailable = onBlockAuthor != null,
            onBlockAuthor = { onBlockAuthor?.invoke(videoCard) },
            onMultiSelect = if (inline != null && quickMenuAvailable(videoCard))
                ({ inline.enter(view, videoCard) }) else null
        )

    override fun getItemCount(): Int {
        val cards = if (videoCardList != null) videoCardList.size else 0
        return cards + if (topRow != null) 1 else 0
    }

    /**
     * 顶部「回到上一批」卡片（控制台反馈 #311；#520 起右侧多一枚「刷新」按钮）。
     * 只有一个文本加两个图标，不需要单独的 ViewHolder 文件。
     */
    private class TopRowHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.text_restore_title)
        private val lock: ImageView = view.findViewById(R.id.btn_restore_lock)

        init {
            ImageViewCompat.setImageTintList(
                lock,
                ColorStateList.valueOf(MaterialColors.getColor(lock, android.R.attr.colorForeground))
            )
        }

        fun bind(spec: TopRowSpec) {
            title.text = spec.title
            itemView.setOnClickListener(if (spec.canRestore) View.OnClickListener { spec.onClick() } else null)
            itemView.isClickable = spec.canRestore
            itemView.isFocusable = spec.canRestore
            title.alpha = if (spec.canRestore) 1f else 0.65f
            val context = lock.context
            lock.setImageResource(if (spec.locked) R.drawable.icon_player_lock else R.drawable.icon_player_unlock)
            lock.contentDescription = context.getString(
                if (spec.locked) R.string.recommend_unlock else R.string.recommend_lock
            )
            lock.isSelected = spec.locked
            lock.setOnClickListener { spec.onToggleLock() }
        }
    }
}
