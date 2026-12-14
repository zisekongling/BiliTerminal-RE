package com.RobinNotBad.BiliClient.adapter.file

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.util.FileBrowserPolicy
import java.io.File

/**
 * 文件管理器列表的一行。两种行混在同一个列表里：
 * 真实条目（[Entry]）与一条动作（[Action]，「授予所有文件访问」这类入口）；
 * 两种行的点击语义不同，所以用 sealed 分开，而不是塞进一个带空文件字段的结构。
 */
sealed class FileRow {
    abstract val title: String
    abstract val subtitle: String?
    abstract val iconRes: Int

    /** 磁盘上的一个条目。[kind] 在建行时算好，绑定阶段不再访问文件系统。 */
    data class Entry(
        val file: File,
        val kind: FileBrowserPolicy.Kind,
        override val title: String,
        override val subtitle: String?,
        override val iconRes: Int
    ) : FileRow()

    /** 不是文件的一条动作行（授权、读不到目录的说明）。点击行为随行携带。 */
    data class Action(
        override val title: String,
        override val subtitle: String?,
        override val iconRes: Int,
        val onClick: () -> Unit
    ) : FileRow()
}

/**
 * 文件管理器列表适配器。行数不多（一个目录几百项以内），整表刷新比为每个改动算 diff 更划算，
 * 也避免目录切换时的动画开销——手表上动画本身就是成本。
 */
class FileEntryAdapter : RecyclerView.Adapter<FileEntryAdapter.Holder>() {

    var onItemClickListener: OnItemClickListener? = null
    var onItemLongClickListener: OnItemLongClickListener? = null

    private var rows: List<FileRow> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(items: List<FileRow>) {
        rows = items
        notifyDataSetChanged()
    }

    /** 取某一行的数据；越界或已过期返回 null，调用方据此直接忽略这次点击。 */
    fun rowAt(position: Int): FileRow? = rows.getOrNull(position)

    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.cell_file_entry, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.icon.setImageResource(row.iconRes)
        holder.title.text = row.title
        val subtitle = row.subtitle
        if (subtitle.isNullOrEmpty()) {
            holder.subtitle.visibility = View.GONE
        } else {
            holder.subtitle.text = subtitle
            holder.subtitle.visibility = View.VISIBLE
        }
        holder.itemView.setOnClickListener {
            val position1 = holder.adapterPosition
            if (position1 != RecyclerView.NO_POSITION) onItemClickListener?.onItemClick(position1)
        }
        holder.itemView.setOnLongClickListener {
            val position1 = holder.adapterPosition
            val listener = onItemLongClickListener
            if (position1 == RecyclerView.NO_POSITION || listener == null) {
                false
            } else {
                listener.onItemLongClick(position1)
                true
            }
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.icon)
        val title: TextView = view.findViewById(R.id.text)
        val subtitle: TextView = view.findViewById(R.id.text_subtitle)
    }
}
