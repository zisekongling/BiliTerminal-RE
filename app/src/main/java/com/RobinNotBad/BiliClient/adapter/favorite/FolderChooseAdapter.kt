package com.RobinNotBad.BiliClient.adapter.favorite

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.UiText
import com.google.android.material.card.MaterialCardView
import java.lang.ref.WeakReference

internal class FolderChooseAdapter(
    private val context: Activity,
    private val folderList: ArrayList<String>,
    private val mediaIdList: ArrayList<Long>,
    private val chooseState: ArrayList<Boolean>,
    private val countList: ArrayList<Int>,
    private val maxCountList: ArrayList<Int>,
    private val aid: Long,
    private val accountGeneration: Long,
    restoredOutcome: FavoritePickerOutcome?,
    private val onRequestFinished: (addedSuccessfully: Boolean) -> Unit,
) : RecyclerView.Adapter<FolderChooseAdapter.FolderHolder>() {

    private val selection = FavoritePickerState(chooseState, countList, restoredOutcome)
    val adding: Boolean get() = selection.pending != null
    val outcome: FavoritePickerOutcome? get() = selection.outcome

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderHolder {
        val view = LayoutInflater.from(this.context).inflate(R.layout.cell_folder_choose, parent, false)
        return FolderHolder(view)
    }

    override fun onBindViewHolder(holder: FolderHolder, position: Int) {
        if (position !in folderList.indices || position !in chooseState.indices || position !in mediaIdList.indices ||
            position !in countList.indices || position !in maxCountList.indices) return

        val cardView = holder.itemView as MaterialCardView
        holder.folder_name.text = folderList[position]
        holder.count.text = countList[position].toString() + "/" + maxCountList[position]
        renderCard(cardView, position)
        holder.itemView.setOnClickListener {
            // 回收后的 holder 不能继续使用绑定时的位置；完成回调也只通知实际变更项。
            val index = holder.bindingAdapterPosition
            if (index !in mediaIdList.indices || context.isFinishing || context.isDestroyed ||
                NetWorkUtil.getAccountGeneration() != accountGeneration) return@setOnClickListener
            val operation = selection.begin(index) ?: return@setOnClickListener
            renderCard(cardView, index)
            dispatchRequest(WeakReference(this), aid, mediaIdList[index], accountGeneration, operation)
        }
    }

    override fun getItemCount(): Int = folderList.size

    class FolderHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val folder_name: TextView = itemView.findViewById(R.id.text)
        val count: TextView = itemView.findViewById(R.id.text_count)
    }

    private fun renderCard(card: MaterialCardView, position: Int) {
        val selected = chooseState[position]
        val pending = selection.pending?.position == position
        card.strokeColor = when {
            pending && selected -> ColorScheme.withPrimaryAlpha(0x99)
            pending -> ColorScheme.DIVIDER
            selected -> ColorScheme.PRIMARY
            else -> ColorScheme.BORDER
        }
        card.strokeWidth = ToolsUtil.dp2px(if (selected) 1f else 0.1f)
    }

    /** 主线程提交状态、清请求锁、更新当前行；已退出或旧账号的回调不再碰界面。 */
    private fun completeRequest(operation: FavoritePickerState.Operation, result: Int?, error: Exception?): Boolean {
        val current = !context.isFinishing && !context.isDestroyed && NetWorkUtil.getAccountGeneration() == accountGeneration
        val success = current && result == 0 && error == null
        if (!selection.complete(operation, success)) return false
        if (current) {
            notifyItemChanged(operation.position)
            if (error != null) MsgUtil.err(context.getString(R.string.msg_favorite_action_failed), error)
            else if (!success && result != null) {
                val template = if (operation.add) "添加失败！错误码：%1\$s" else "删除失败！错误码：%1\$s"
                MsgUtil.showMsg(UiText.fmt(UiText.of(template), result))
            }
        }
        if (!context.isFinishing && !context.isDestroyed) onRequestFinished(success && operation.add)
        return current
    }

    companion object {
        /** 网络线程只持有弱引用，不因慢响应延长已经退出/重建的 Activity 生命周期。 */
        private fun dispatchRequest(
            owner: WeakReference<FolderChooseAdapter>,
            aid: Long,
            mediaId: Long,
            generation: Long,
            operation: FavoritePickerState.Operation,
        ) {
            CenterThreadPool.run {
                var result: Int? = null
                var error: Exception? = null
                try {
                    if (NetWorkUtil.getAccountGeneration() == generation) {
                        result = if (operation.add) FavoriteApi.addFavorite(aid, mediaId)
                            else FavoriteApi.deleteFavorite(aid, mediaId)
                    }
                } catch (e: Exception) {
                    error = e
                }
                CenterThreadPool.runOnUiThread {
                    val applied = owner.get()?.completeRequest(operation, result, error) == true
                    if (!applied && NetWorkUtil.getAccountGeneration() == generation && (result == 0 || error != null)) {
                        // 返回超时或重建后才收到回包：不操作旧界面，下次进详情靠服务端重新核对。
                        TerminalContext.getInstance().invalidateCachedVideo(aid, null)
                    }
                }
            }
        }
    }
}
