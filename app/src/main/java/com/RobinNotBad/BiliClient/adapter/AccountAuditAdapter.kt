package com.RobinNotBad.BiliClient.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.NonNull
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.AccountAuditLog
import com.RobinNotBad.BiliClient.util.TimeUtil

/**
 * 登录活动记录列表。一条记录只有三行：动作（含原因/条数）、账号、时间。
 *
 * 这里刻意不提供长按/点击——记录是只读的，能做的唯一操作是整页清空，
 * 免得有人把某一条当凭据点开看。
 */
class AccountAuditAdapter(
    private val context: Context,
    private val entries: MutableList<AccountAuditLog.Entry>
) : RecyclerView.Adapter<AccountAuditAdapter.ViewHolder>() {

    @NonNull
    override fun onCreateViewHolder(@NonNull parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(context).inflate(R.layout.cell_account_audit, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(@NonNull holder: ViewHolder, position: Int) {
        if (position < 0 || position >= entries.size) return
        val entry = entries[position] ?: return

        holder.action.text = actionText(entry)
        holder.target.text = targetText(entry)
        holder.time.text = context.getString(R.string.account_audit_time, TimeUtil.formatDateTime(entry.at))
    }

    override fun getItemCount(): Int = entries.size

    /** 动作名；退出登录补上来路（被动失效才补，手动退出是默认语义，写了反而啰嗦）。 */
    private fun actionText(entry: AccountAuditLog.Entry): String {
        val base = when (entry.action) {
            AccountAuditLog.Action.LOGIN -> R.string.account_audit_action_login
            AccountAuditLog.Action.RENEW -> R.string.account_audit_action_renew
            AccountAuditLog.Action.SWITCH -> R.string.account_audit_action_switch
            AccountAuditLog.Action.LOGOUT -> R.string.account_audit_action_logout
            AccountAuditLog.Action.IMPORT -> R.string.account_audit_action_import
        }
        val name = context.getString(base)
        return when {
            entry.action == AccountAuditLog.Action.LOGOUT &&
                entry.reason == AccountAuditLog.REASON_LOGOUT_EXPIRED ->
                name + "（" + context.getString(R.string.account_audit_reason_expired) + "）"

            entry.action == AccountAuditLog.Action.IMPORT ->
                name + "（" + context.getString(
                    R.string.account_audit_import_detail, entry.added, entry.updated
                ) + "）"

            else -> name
        }
    }

    /**
     * 账号：备注名 + UID。备注名可能为空（记录写完之后账号被删了），
     * 这时只给 UID，实在连 UID 都没有（批量导入）才说「未登录账号」。
     */
    private fun targetText(entry: AccountAuditLog.Entry): String {
        val label = entry.label.trim()
        return when {
            label.isNotEmpty() -> context.getString(
                R.string.account_audit_target_named, label, entry.mid
            )

            entry.mid > 0L -> context.getString(R.string.account_audit_target_uid, entry.mid)
            else -> context.getString(R.string.account_audit_target_unknown)
        }
    }

    class ViewHolder(@NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val action: TextView = itemView.findViewById(R.id.audit_action)
        val target: TextView = itemView.findViewById(R.id.audit_target)
        val time: TextView = itemView.findViewById(R.id.audit_time)
    }
}
