package com.RobinNotBad.BiliClient.adapter.user

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.ElectricUser
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions

class ElectricUserAdapter(
    private val context: Context,
    private val userList: List<ElectricUser>
) : RecyclerView.Adapter<ElectricUserAdapter.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(context).inflate(R.layout.cell_electric_user, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val user = userList[position]

        holder.userName.text = user.uname

        // 26.11.30 崩溃 #435/#424（`You cannot start a load for a destroyed activity`，OPPO OWW231）：
        // 堆栈走的是 RecyclerView 的 GapWorker 预取（prefetchPositionWithDeadline → bindViewHolder），
        // 页面 finish 后预取任务还在队列里，这里一 bind 就撞上 Glide 的 assertNotDestroyed。
        // 改走 GlideUtil.with(view)：宿主 Activity 还活着就绑它的生命周期，已销毁 / 正在 finish 时
        // 回落 Application 级，与 EmoteActivity、UserListAdapter 同一套防护。
        GlideUtil.with(holder.userAvatar)
            .asDrawable()
            .load(GlideUtil.url(user.avatar))
            .apply(GlideUtil.thumbOptionsCover(holder.userAvatar))
            .transition(GlideUtil.getTransitionOptions())
            .apply(GlideUtil.withPlaceholder(context, R.mipmap.akari))
            .apply(RequestOptions.circleCropTransform())
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .into(holder.userAvatar)

        if (user.message != null && user.message.isNotEmpty()) {
            holder.userMessage.visibility = View.VISIBLE
            holder.userMessage.text = user.message
        } else {
            holder.userMessage.visibility = View.GONE
        }

        holder.itemView.setOnClickListener {
            BiliTerminal.jumpToUser(context, user.pay_mid)
        }
    }

    override fun getItemCount(): Int {
        return userList.size
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        lateinit var userAvatar: ImageView
        lateinit var userName: TextView
        lateinit var userMessage: TextView

        init {
            userAvatar = itemView.findViewById(R.id.userAvatar)
            userName = itemView.findViewById(R.id.userName)
            userMessage = itemView.findViewById(R.id.userMessage)
        }
    }
}
