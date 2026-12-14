package com.RobinNotBad.BiliClient.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.NonNull
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.BlockedUser
import com.RobinNotBad.BiliClient.util.TimeUtil

/**
 * 社区小黑屋（封禁公示）列表的适配器（26.12.12）。
 *
 * 每行只放「用户名 / 处罚 / 事由 / 原因与来源 / 时间」五层文字，不加载头像（理由见
 * `cell_blocked_user.xml` 顶部注释）。点一行进详情页看裁决正文。
 *
 * @param onItemClick 点击回调；由列表页负责跳转
 */
class BlockedUserAdapter(
    private val context: Context,
    private val list: MutableList<BlockedUser>,
    private val onItemClick: (BlockedUser) -> Unit
) : RecyclerView.Adapter<BlockedUserAdapter.Holder>() {

    @NonNull
    override fun onCreateViewHolder(@NonNull parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(context).inflate(R.layout.cell_blocked_user, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(@NonNull holder: Holder, position: Int) {
        if (position < 0 || position >= list.size) return
        val user = list[position]

        holder.name.text = user.name.ifEmpty { context.getString(R.string.blackroom_anonymous) }
        holder.punish.text = punishText(user)
        holder.punishTitle.text = user.punishTitle
        holder.punishTitle.visibility =
            if (user.punishTitle.isEmpty()) View.GONE else View.VISIBLE
        // 空行整行收掉：TextView 即使没字也占一行高，手表上一行 12sp 就是一块空白
        val reason = reasonText(user)
        holder.reason.text = reason
        holder.reason.visibility = if (reason.isEmpty()) View.GONE else View.VISIBLE
        val time = timeText(user)
        holder.info.text = context.getString(R.string.blackroom_punish_time, time)
        holder.info.visibility = if (time.isEmpty()) View.GONE else View.VISIBLE
        holder.itemView.setOnClickListener { onItemClick(user) }
    }

    override fun getItemCount(): Int = list.size

    /**
     * 处罚文案：`永久封禁` 直接用接口给的类型名；有期限的补上天数（「封禁 · 15 天」）。
     * 类型名缺失时退回「封禁」，别让这一格空着。
     */
    private fun punishText(user: BlockedUser): String {
        val typeName = user.punishTypeName.ifEmpty {
            context.getString(if (user.blockedForever) R.string.blackroom_punish_forever
            else R.string.blackroom_punish)
        }
        return if (!user.blockedForever && user.blockedDays > 0) {
            context.getString(R.string.blackroom_punish_with_days, typeName, user.blockedDays)
        } else {
            typeName
        }
    }

    /** 「原因：… · 来源：…」；两者都缺时返回空串（整行不占高度，靠 visibility 收掉）。 */
    private fun reasonText(user: BlockedUser): String {
        val reason = user.reasonTypeName
        val origin = user.originTypeName
        return when {
            reason.isNotEmpty() && origin.isNotEmpty() ->
                context.getString(R.string.blackroom_reason_and_origin, reason, origin)
            reason.isNotEmpty() -> context.getString(R.string.blackroom_reason, reason)
            origin.isNotEmpty() -> context.getString(R.string.blackroom_origin, origin)
            else -> ""
        }
    }

    private fun timeText(user: BlockedUser): String {
        val seconds = if (user.punishTime > 0) user.punishTime else user.ctime
        return if (seconds > 0) TimeUtil.formatDateTime(seconds * 1000) else ""
    }

    class Holder(@NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val name: TextView = itemView.findViewById(R.id.name)
        val punish: TextView = itemView.findViewById(R.id.punish)
        val punishTitle: TextView = itemView.findViewById(R.id.punish_title)
        val reason: TextView = itemView.findViewById(R.id.reason)
        val info: TextView = itemView.findViewById(R.id.info)
    }
}
