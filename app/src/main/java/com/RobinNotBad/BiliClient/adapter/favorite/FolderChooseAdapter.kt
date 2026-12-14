package com.RobinNotBad.BiliClient.adapter.favorite

import com.RobinNotBad.BiliClient.util.UiText

import android.app.Activity
import android.content.Context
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
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.google.android.material.card.MaterialCardView

class FolderChooseAdapter(
    private val context: Context,
    private val folderList: ArrayList<String>,
    private val mediaIdList: ArrayList<Long>,
    private val chooseState: ArrayList<Boolean>,
    private val countList: ArrayList<Int>,
    private val maxCountList: ArrayList<Int>,
    private val aid: Long
) : RecyclerView.Adapter<FolderChooseAdapter.FolderHolder>() {

    var adding: Boolean = false
    var added: Boolean = false
    var changed: Boolean = false

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderHolder {
        val view = LayoutInflater.from(this.context).inflate(R.layout.cell_folder_choose, parent, false)
        return FolderHolder(view)
    }

    override fun onBindViewHolder(holder: FolderHolder, position: Int) {
        if (position < 0 || position >= folderList.size)
            return
        if (position >= chooseState.size || position >= mediaIdList.size)
            return
        if (position >= countList.size || position >= maxCountList.size)
            return

        val cardView = holder.itemView as MaterialCardView

        holder.folder_name.text = folderList[position]
        holder.count.text = countList[position].toString() + "/" + maxCountList[position]
        setCardView(cardView, chooseState[position])

        holder.itemView.setOnClickListener {
            if (!adding && position < chooseState.size && position < mediaIdList.size) {
                adding = true
                cardView.strokeColor = ColorScheme.withPrimaryAlpha(0x99)
                cardView.strokeWidth = ToolsUtil.dp2px(1f)

                if (chooseState[position]) {
                    CenterThreadPool.run {
                        try {
                            val result = FavoriteApi.deleteFavorite(aid, mediaIdList[position])
                            adding = false
                            if (result == 0) {
                                chooseState[position] = false
                                (context as Activity).runOnUiThread { setCardView(cardView, false) }
                                changed = true
                            } else
                                (context as Activity).runOnUiThread {
                                    MsgUtil.showMsg(UiText.fmt(UiText.of("删除失败！错误码：%1\$s"), result))
                                    setCardView(cardView, true)
                                }
                        } catch (e: Exception) {
                            // 失败必须复位「添加中」锁并还原描边：旧实现只 printStackTrace，adding 永远停在
                            // true、这一行描边卡在临时半透明主色，从此点不动（只能退出重进）。
                            onRequestFailed(cardView, chooseState[position], e)
                        }
                    }
                } else {
                    cardView.strokeColor = ColorScheme.DIVIDER
                    cardView.strokeWidth = ToolsUtil.dp2px(0.1f)
                    CenterThreadPool.run {
                        try {
                            val result = FavoriteApi.addFavorite(aid, mediaIdList[position])
                            adding = false
                            if (result == 0) {
                                chooseState[position] = true
                                (context as Activity).runOnUiThread { setCardView(cardView, true) }
                                changed = true
                                added = true
                            } else
                                (context as Activity).runOnUiThread {
                                    MsgUtil.showMsg(UiText.fmt(UiText.of("添加失败！错误码：%1\$s"), result))
                                    setCardView(cardView, false)
                                }
                            if (SharedPreferencesUtil.getBoolean("fav_single", false))
                                (context as Activity).finish()
                        } catch (e: Exception) {
                            onRequestFailed(cardView, chooseState[position], e)
                        }
                    }
                }
            }
        }

    }

    override fun getItemCount(): Int {
        return folderList.size
    }

    class FolderHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val folder_name: TextView = itemView.findViewById(R.id.text)
        val count: TextView = itemView.findViewById(R.id.text_count)
    }

    /**
     * 请求失败时的收尾：复位「添加中」锁，并把这一行描边还原成它当前的真实状态。
     *
     * 参数 state 传 chooseState[position] 而不是写死 true/false：删除失败该行仍是已收藏、
     * 添加失败该行仍未收藏，两边的正确描边正好相反，由状态本身决定才不会写反。
     */
    private fun onRequestFailed(cardView: MaterialCardView, state: Boolean, e: Exception) {
        adding = false
        val activity = context as? Activity ?: return
        activity.runOnUiThread {
            setCardView(cardView, state)
            MsgUtil.err(context.getString(R.string.msg_favorite_action_failed), e)
        }
    }

    private fun setCardView(cardView: MaterialCardView, bool: Boolean) {
        if (bool) {
            cardView.strokeColor = ColorScheme.PRIMARY
            cardView.strokeWidth = ToolsUtil.dp2px(1f)
        } else {
            cardView.strokeColor =
                ColorScheme.BORDER
            cardView.strokeWidth = ToolsUtil.dp2px(0.1f)
        }
    }

    fun isAllDeleted(): Boolean {
        for (b in chooseState) {
            if (b)
                return false
        }
        return true
    }
}
