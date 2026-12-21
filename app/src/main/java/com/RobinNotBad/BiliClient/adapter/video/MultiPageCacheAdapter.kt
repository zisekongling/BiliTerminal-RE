package com.RobinNotBad.BiliClient.adapter.video

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.MultiPageCacheSelection

/**
 * 多 P 投稿缓存页的列表：**单层平铺**——第 0 行清晰度入口、第 1 行「全选 / 全不选」、
 * 之后每个分 P 一行（用户 26.12.05 定的口径：多 P 没有「季」这一层，不套番剧那套折叠分组）。
 *
 * 复用番剧缓存页的三套现成行布局，保证两边观感与配色一致：
 * - 清晰度行 [R.layout.item_bangumi_cache_quality]（「清晰度：1080P ›」）
 * - 全选行 [R.layout.cell_bangumi_cache_season]（借用季头：左侧计数、右侧一个动作字）
 * - 分 P 行 [R.layout.cell_bangumi_cache_episode]（「名字 + 勾选标记 / 状态字」）
 *
 * 行数恒为 `2 + 分P数`，没有折叠，所以不需要番剧那边维护「扁平行数组」的 rebuild。
 * 勾选判定全部走 [MultiPageCacheSelection]，适配器自己不做算术。
 */
class MultiPageCacheAdapter(
    private val onQualityClick: () -> Unit,
    private val onSelectAllClick: () -> Unit,
    private val onTogglePage: (Int) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    /** 分 P 的显示名（宿主已按「名字为空则 P1/P2…」填好），下标即分 P 下标。 */
    private val pageNames = ArrayList<String>()

    /** 每页的锁定状态字：null = 可勾；「已下载」/「队列中」= 勾不动，行尾直接写这个字。 */
    private var lockLabels: Array<String?> = emptyArray()

    private var checked: BooleanArray = BooleanArray(0)

    /** 头部那行显示的清晰度文案（「清晰度：1080P」里的那半截）。 */
    private var qualityLabel: String = ""

    /** 换清晰度：只刷新第 0 行。 */
    fun setQualityLabel(label: String) {
        if (label == qualityLabel) return
        qualityLabel = label
        notifyItemChanged(0)
    }

    /** 装填时一次恢复勾选，锁住的行除外；多 P 原入口仍默认全不选。 */
    @JvmOverloads
    @SuppressLint("NotifyDataSetChanged")
    fun setPages(names: List<String>, labels: Array<String?>, select: (Int) -> Boolean = { false }) {
        pageNames.clear()
        pageNames.addAll(names)
        lockLabels = Array(pageNames.size) { index -> labels.getOrNull(index) }
        checked = BooleanArray(pageNames.size) { lockLabels[it] == null && select(it) }
        notifyDataSetChanged()
    }

    /** 磁盘/队列状态是后台查出来的：先画空列表，查完只补状态字，不动勾选位。 */
    @SuppressLint("NotifyDataSetChanged")
    fun setLockLabels(labels: Array<String?>) {
        if (pageNames.isEmpty()) return
        lockLabels = Array(pageNames.size) { index -> labels.getOrNull(index) }
        // 状态变锁的页要把勾撤掉，否则底部会数出「勾着但下不了」的页
        // 只撤锁住的那几页：状态是后台查完才回来的，这期间用户可能已经勾了几行，
        // 不能顺手把可勾的页一起清掉
        for (index in 0 until pageNames.size) if (lockLabels[index] != null) checked[index] = false
        notifyDataSetChanged()
    }

    fun selectableCount(): Int = MultiPageCacheSelection.selectableCount(lockedFlags())

    fun selectedCount(): Int = MultiPageCacheSelection.selectedCount(lockedFlags(), checked)

    fun allSelected(): Boolean = MultiPageCacheSelection.allSelected(lockedFlags(), checked)

    fun selectedIndices(): List<Int> = MultiPageCacheSelection.selectedIndices(lockedFlags(), checked)

    /** 点某一页：锁住的页点不动。返回这一页现在是否勾上。 */
    fun togglePage(index: Int): Boolean {
        val now = MultiPageCacheSelection.toggle(lockedFlags(), checked, index)
        if (index in 0 until pageCount()) {
            notifyItemChanged(index + HEAD_ROWS)
            notifyItemChanged(TYPE_SELECT_ALL)
        }
        return now
    }

    /** 「全选 / 全不选」：锁住的页一律跳过。 */
    @SuppressLint("NotifyDataSetChanged")
    fun selectAll(select: Boolean) {
        MultiPageCacheSelection.applySelectAll(lockedFlags(), checked, select)
        notifyDataSetChanged()
    }

    private fun lockedFlags(): BooleanArray =
        BooleanArray(pageNames.size) { lockLabels.getOrNull(it) != null }

    private fun pageCount(): Int = pageNames.size

    override fun getItemCount(): Int = HEAD_ROWS + pageCount()

    override fun getItemViewType(position: Int): Int = when (position) {
        TYPE_QUALITY -> TYPE_QUALITY
        TYPE_SELECT_ALL -> TYPE_SELECT_ALL
        else -> TYPE_PAGE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_QUALITY -> QualityHolder(inflater.inflate(R.layout.item_bangumi_cache_quality, parent, false))
            TYPE_SELECT_ALL -> SelectAllHolder(inflater.inflate(R.layout.cell_bangumi_cache_season, parent, false))
            else -> PageHolder(inflater.inflate(R.layout.cell_bangumi_cache_episode, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is QualityHolder -> holder.bind()
            is SelectAllHolder -> holder.bind()
            is PageHolder -> holder.bind(position - HEAD_ROWS)
        }
    }

    /** 第 0 行「清晰度：xxx ›」：点一下由宿主去弹清晰度页。 */
    private inner class QualityHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val text: TextView = view.findViewById(R.id.text_quality)
        private val arrow: TextView = view.findViewById(R.id.quality_arrow)

        fun bind() {
            val context = itemView.context
            text.text = context.getString(R.string.uitext_bangumicache_002, qualityLabel)
            text.setTextColor(ColorScheme.getTextPrimary(context))
            arrow.setTextColor(ColorScheme.getTextSecondary(context))
            itemView.setOnClickListener { onQualityClick() }
        }
    }

    /** 第 1 行「已选 N/M ／ 全选」：整行可点，手表屏小，别让用户去瞄那个字。 */
    private inner class SelectAllHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val arrow: TextView = view.findViewById(R.id.season_arrow)
        private val title: TextView = view.findViewById(R.id.season_title)
        private val count: TextView = view.findViewById(R.id.season_count)
        private val action: TextView = view.findViewById(R.id.season_action)

        fun bind() {
            val context = itemView.context
            val selectable = selectableCount()
            val selected = selectedCount()

            // 这一行不是可展开的季，箭头没有意义
            arrow.visibility = View.GONE
            count.visibility = View.GONE

            title.text = context.getString(R.string.uitext_multipagecache_003, selected, selectable)
            title.setTextColor(ColorScheme.getTextPrimary(context))

            // 一页都不能勾（全下过了）时没得选
            action.visibility = if (selectable == 0) View.GONE else View.VISIBLE
            action.text = context.getString(
                if (allSelected()) R.string.uitext_bangumiinfofragment_031
                else R.string.uitext_multipagecache_002
            )
            action.setTextColor(ColorScheme.getPrimary(context))

            itemView.setOnClickListener { onSelectAllClick() }
            action.setOnClickListener { onSelectAllClick() }
        }
    }

    /** 分 P 行：名字 + 勾选标记；已下载 / 队列中的页直接写状态字，不摆假勾选圈。 */
    private inner class PageHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.episode_title)
        private val badge: TextView = view.findViewById(R.id.episode_badge)
        private val check: TextView = view.findViewById(R.id.episode_check)

        fun bind(index: Int) {
            val context = itemView.context
            val lockLabel = lockLabels.getOrNull(index)
            val isChecked = checked.getOrNull(index) == true

            title.text = pageNames.getOrNull(index).orEmpty()
            title.setTextColor(
                when {
                    lockLabel != null -> ColorScheme.getTextTertiary(context)
                    isChecked -> ColorScheme.getTextPrimary(context)
                    else -> ColorScheme.getTextSecondary(context)
                }
            )

            // 投稿的分 P 没有会员/限免角标那一套，占位留着但不显示
            badge.visibility = View.GONE

            when {
                lockLabel != null -> {
                    check.text = lockLabel
                    check.setTextColor(ColorScheme.getTextTertiary(context))
                    itemView.isClickable = false
                    itemView.setOnClickListener(null)
                }
                else -> {
                    check.text = if (isChecked) GLYPH_CHECKED else GLYPH_UNCHECKED
                    check.setTextColor(
                        if (isChecked) ColorScheme.getPrimary(context)
                        else ColorScheme.getTextTertiary(context)
                    )
                    itemView.isClickable = true
                    itemView.setOnClickListener { onTogglePage(index) }
                }
            }
        }
    }

    companion object {
        private const val TYPE_QUALITY = 0
        private const val TYPE_SELECT_ALL = 1
        private const val TYPE_PAGE = 2

        /** 清晰度行 + 全选行。 */
        private const val HEAD_ROWS = 2

        /** 勾选标记：与详情页/番剧缓存页保持同一套字符。 */
        private const val GLYPH_CHECKED = "✓"
        private const val GLYPH_UNCHECKED = "○"
    }
}
