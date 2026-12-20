package com.RobinNotBad.BiliClient.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.TerminalDialog

/** 两个排序页共用的列表末行，不占用常驻屏幕空间。 */
internal class ResetEntryOrderHolder private constructor(view: View) : RecyclerView.ViewHolder(view) {
    fun bind(@StringRes message: Int, reset: () -> Unit) {
        itemView.setOnClickListener {
            val context = it.context
            TerminalDialog.confirm(
                context, context.getString(R.string.settings_reset_entry_order), context.getString(message),
                confirmText = context.getString(R.string.settings_reset_order_confirm), confirmIsDanger = false,
                onConfirm = reset
            ).show()
        }
    }

    companion object {
        fun create(parent: ViewGroup) = ResetEntryOrderHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_settings_reset_entry_order, parent, false)
        )
    }
}
