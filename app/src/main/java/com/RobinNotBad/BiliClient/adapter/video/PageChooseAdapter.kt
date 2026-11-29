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

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(this.context).inflate(R.layout.cell_choose, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        if (position < 0 || position >= nameList.size)
            return

        holder.folder_name.text = nameList[position]

        // 每集时长（用户要求：选集界面在每一集旁边单独标注）。holder 会复用，
        // 所以能显示和不能显示两个分支都要显式赋值，否则上一行的时长会留在这一行上。
        val seconds = durationList?.getOrNull(position) ?: 0L
        if (seconds > 0L) {
            holder.duration.text = DurationText.format(seconds)
            holder.duration.visibility = View.VISIBLE
        } else {
            holder.duration.text = ""
            holder.duration.visibility = View.GONE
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
