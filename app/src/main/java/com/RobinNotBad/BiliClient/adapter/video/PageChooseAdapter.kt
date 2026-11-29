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
        if (previous in nameList.indices) notifyItemChanged(previous)
        if (index in nameList.indices) notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(this.context).inflate(R.layout.cell_choose, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        if (position < 0 || position >= nameList.size)
            return

        // 反馈 #309：标出的那一行标题前挂「[上次看到]」。用 ResumeMark.withTitle 保持
        // 与缓存卡片、合集页同一份文案；选集行本身就是「第几 P」，所以不再拼页号。
        val isResume = position == resumeIndex
        holder.folder_name.text = if (isResume)
            ResumeMark.withTitle(context, nameList[position])
        else
            nameList[position]

        // 每集时长（用户要求：选集界面在每一集旁边单独标注）。holder 会复用，
        // 所以每条分支都要显式赋值，否则上一行的时长/标记会留在这一行上。
        // 标了「上次看到」的那一行右侧换成进度（位置 / 总时长），信息比单给时长更多。
        val seconds = durationList?.getOrNull(position) ?: 0L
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
            onItemClickListener?.onItemClick(position)
        }

        holder.itemView.setOnLongClickListener {
            if (onItemLongClickListener != null) {
                onItemLongClickListener!!.onItemLongClick(position)
                true
            } else
                false
        }
    }

    override fun getItemCount(): Int {
        return if (nameList != null) nameList.size else 0
    }

    class Holder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val folder_name: TextView = itemView.findViewById(R.id.text)

        /** 右侧时长；不传 durationList 的页面里它一直是 gone */
        val duration: TextView = itemView.findViewById(R.id.text_page_duration)
    }
}
