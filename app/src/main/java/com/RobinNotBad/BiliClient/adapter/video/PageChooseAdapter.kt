package com.RobinNotBad.BiliClient.adapter.video

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.util.DurationText
import com.RobinNotBad.BiliClient.util.ResumeMark

/**
 * 选集界面（在线多 P 的 [com.RobinNotBad.BiliClient.activity.video.MultiPageActivity]、
 * 缓存多 P 的 [com.RobinNotBad.BiliClient.activity.video.local.LocalPageChooseActivity]）的行列表。
 *
 * @param nameList 每一集的标题
 * @param durationList 每一集的时长（秒），与 [nameList] **同下标**；未知的写 0，
 *   列表比标题短也行（越界按下标取不到就当作未知）。传 null 或不传即完全不显示时长——
 *   搜索建议、搜索历史、清晰度选择、通用选择页都复用这份 cell_choose 布局，它们不传。
 */
class PageChooseAdapter(
    val context: Context,
    val nameList: ArrayList<String>,
    private val durationList: List<Long>? = null
) : RecyclerView.Adapter<PageChooseAdapter.Holder>() {

    var onItemClickListener: OnItemClickListener? = null
    var onItemLongClickListener: OnItemLongClickListener? = null

    /**
     * 首行表头（如选集页的「下载全部分P」）。
     *
     * 只有 [com.RobinNotBad.BiliClient.activity.video.MultiPageActivity] 的下载模式会设它；
     * 缓存选集、搜索建议、清晰度选择、通用选择页都不设，行为与改动前完全一致。
     * 设了表头时列表长度 +1，但**分P 行的回调仍然传分P 下标**（不减偏移）——各页面都把它
     * 直接当 pagenames 的下标用；只有表头那一行走 [onHeaderClickListener]。
     *
     * 必须在把这个适配器交给 RecyclerView 之前设好，运行中改长度不会自动通知。
     */
    var headerText: String? = null

    /** 表头被点击；只在设了 [headerText] 时才会触发。 */
    var onHeaderClickListener: (() -> Unit)? = null

    /** 表头占的行数：设了文案是 1，否则 0。 */
    private val headerOffset: Int
        get() = if (headerText.isNullOrEmpty()) 0 else 1

    /** 分P 下标 → 列表行号（表头占一行时要 +1）；给 scrollToPosition 这类按行号的调用用。 */
    fun positionOfPage(index: Int): Int = index + headerOffset

    /**
     * 「上次看到」标在哪一行（-1 = 不标）。
     *
     * 只由缓存选集页（LocalPageChooseActivity）读完每页进度后设置；搜索建议、历史、
     * 清晰度选择、通用选择页复用同一份 cell_choose 布局却从不设置，-1 时显示与改动前一致。
     */
    var resumeIndex: Int = -1
        private set

    /** 那一行右侧的进度文案「12:34 / 45:10」；与 [resumeIndex] 一起设置。 */
    var resumeTimeText: String? = null
        private set

    /** 设置「上次看到」标记（反馈 #309）；只重绑前后受影响的两行。 */
    fun setResumeMarker(index: Int, text: String?) {
        if (resumeIndex == index && resumeTimeText == text) return
        val previous = resumeIndex
        resumeIndex = index
        resumeTimeText = text
        if (previous in nameList.indices) notifyItemChanged(previous + headerOffset)
        if (index in nameList.indices) notifyItemChanged(index + headerOffset)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(this.context).inflate(R.layout.cell_choose, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        // 首行是表头（「下载全部分P」这类操作行），不是某一集：标题照给，右侧时长位让出来供整行点击
        if (headerOffset == 1 && position == 0) {
            holder.folder_name.text = headerText
            holder.duration.text = ""
            holder.duration.visibility = View.GONE
            holder.itemView.setOnClickListener { onHeaderClickListener?.invoke() }
            holder.itemView.setOnLongClickListener(null)
            return
        }

        val index = position - headerOffset
        if (index < 0 || index >= nameList.size)
            return

        // 反馈 #309：标出的那一行标题前挂「[上次看到]」。用 ResumeMark.withTitle 保持
        // 与缓存卡片、合集页同一份文案；选集行本身就是「第几 P」，所以不再拼页号。
        val isResume = index == resumeIndex
        holder.folder_name.text = if (isResume)
            ResumeMark.withTitle(context, nameList[index])
        else
            nameList[index]

        // 每集时长（用户要求：选集界面在每一集旁边单独标注）。holder 会复用，
        // 所以每条分支都要显式赋值，否则上一行的时长/标记会留在这一行上。
        // 标了「上次看到」的那一行右侧换成进度（位置 / 总时长），信息比单给时长更多。
        val seconds = durationList?.getOrNull(index) ?: 0L
        val resumeText = if (isResume) resumeTimeText else null
        when {
            !resumeText.isNullOrEmpty() -> {
                holder.duration.text = resumeText
                holder.duration.visibility = View.VISIBLE
            }
            seconds > 0L -> {
                holder.duration.text = DurationText.format(seconds)
                holder.duration.visibility = View.VISIBLE
            }
            else -> {
                holder.duration.text = ""
                holder.duration.visibility = View.GONE
            }
        }

        holder.itemView.setOnClickListener {
            onItemClickListener?.onItemClick(index)
        }

        holder.itemView.setOnLongClickListener {
            if (onItemLongClickListener != null) {
                onItemLongClickListener!!.onItemLongClick(index)
                true
            } else
                false
        }
    }

    override fun getItemCount(): Int {
        return nameList.size + headerOffset
    }

    class Holder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val folder_name: TextView = itemView.findViewById(R.id.text)

        /** 右侧时长；不传 durationList 的页面里它一直是 gone */
        val duration: TextView = itemView.findViewById(R.id.text_page_duration)
    }
}
