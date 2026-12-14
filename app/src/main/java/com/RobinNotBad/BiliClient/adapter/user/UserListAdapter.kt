package com.RobinNotBad.BiliClient.adapter.user

import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.UserInfo
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.button.MaterialButton

/**
 * 用户列表（关注 / 粉丝 / 搜索用户 / 赞助者 / 黑名单共用）。
 *
 * [followBack] 非空时，每一行右侧会出现「回关」按钮——**只对「我还没关注」的人显示**
 * （判据是 `UserInfo.followed`，由 `FollowApi.appendRelationUsers` 按 `attribute` 算出来）。
 * 这个回调由页面自己决定传不传：目前只有「关注了我」（自己的粉丝列表）会传，
 * 其余列表不传，按钮就一直是 GONE，不会多占一行宽度。
 *
 * [rowAction] 是另一种行尾动作（26.12.12 加，黑名单页的「解除」）：与回关不同，它**每一行都显示**，
 * 按钮文案由 [rowActionLabel] 给。两者互斥——同一个页面只会用到其中一个。
 */
open class UserListAdapter(
    val context: Context,
    val userList: List<UserInfo>,
    private val followBack: ((UserInfo) -> Unit)? = null,
    private val rowActionLabel: String? = null,
    private val rowAction: ((UserInfo) -> Unit)? = null
) : RecyclerView.Adapter<UserListAdapter.Holder>() {

    companion object {
        // 复用静态 RequestOptions，避免每次 bind 都创建新对象
        private val AVATAR_OPTIONS: RequestOptions = RequestOptions()
            .circleCrop()
            .format(DecodeFormat.PREFER_RGB_565)
            .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
            .override(128) // 头像只需要小尺寸，限制解码大小减少内存占用
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(context).inflate(R.layout.cell_user_list, parent, false)
        // 玻璃质感：本 cell 是单层 FrameLayout + 写死的 bg_card_rounded（不透明 shape），
        // 不读 materialCardViewStyle，主题覆盖层够不着 → 建 holder 时换成玻璃面板（关闭时不动）。
        GlassStyle.applyCardBackground(view)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        if (position < 0 || position >= userList.size)
            return
        val user = userList[position] ?: return

        holder.name.text = user.name
        // 缓存解析后的颜色值，避免重复 parseColor
        holder.name.setTextColor(holder.getCachedColor(user.vip_nickname_color))

        holder.desc.text = user.sign

        // 徽章：数据层（FollowApi）已经把「是不是自己的列表」折进 mutualFollow / specialFollow，
        // 这里只负责显隐；Holder 复用必须每次重置，否则上一条的徽章会残留到非互关项。
        // cell_up_list 没有这个控件（UpListAdapter 复用本 Holder），所以用可空引用。
        holder.badge?.visibility = if (user.mutualFollow) View.VISIBLE else View.GONE
        holder.specialBadge?.visibility = if (user.specialFollow) View.VISIBLE else View.GONE

        // 「回关」：没传回调（其它列表）或已经关注过，都不显示。
        // 行尾动作（黑名单的「解除」）另一套：每一行都显示，文案由适配器给。
        // 两个分支每次 bind 都写一遍——Holder 是复用的，上一条的按钮不清会残留到别人行上。
        val showFollowBack = followBack != null && !user.followed
        val showRowAction = rowAction != null && !rowActionLabel.isNullOrEmpty()
        holder.followBackBtn?.let { button ->
            button.visibility = if (showFollowBack || showRowAction) View.VISIBLE else View.GONE
            button.text = if (showRowAction) rowActionLabel else context.getString(R.string.btn_follow_back)
        }

        if (user.avatar.isNullOrEmpty()) {
            holder.avatar.visibility = View.GONE
            holder.desc.isSingleLine = false
        } else {
            // 使用 holder.itemView 作为 Glide 的 lifecycle 绑定，确保 View 回收时自动取消请求。
            // 但 Glide.with(context) 仍会在宿主 Activity 销毁时抛
            // "You cannot start a load for a destroyed activity"（线上实测 2 例：列表回到前台
            // 时网络数据才回来，onBind 撞上正在 finish 的页面），所以先过 canLoad。
            if (GlideUtil.canLoad(holder.itemView)) {
                val ctx = holder.itemView.context
                Glide.with(ctx)
                    .asDrawable()
                    .load(GlideUtil.url(user.avatar))
                    .skipMemoryCache(false)
                    .apply(AVATAR_OPTIONS)
                    // 占位图不放进静态 AVATAR_OPTIONS：静态常量拿不到 Context，而占位图必须按控件
                    // 派生新实例（GlideUtil 缓存的是 ConstantState，同一实例挂到多个 ImageView 上
                    // 会让 bounds / Callback 互相打架）。withPlaceholder 一次性设好占位 + 兜底。
                    .apply(GlideUtil.withPlaceholder(ctx, R.mipmap.akari))
                    .into(holder.avatar)
            }
            holder.avatar.visibility = View.VISIBLE
            holder.desc.isSingleLine = true
        }
    }

    override fun getItemCount(): Int {
        return userList.size
    }

    open inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val name: TextView = itemView.findViewById(R.id.userName)
        val desc: TextView = itemView.findViewById(R.id.userDesc)
        val avatar: ImageView = itemView.findViewById(R.id.userAvatar)

        /** 互关徽章；只有 cell_user_list 有这个控件，子类换布局（cell_up_list）时为 null。 */
        val badge: TextView? = itemView.findViewById(R.id.mutualBadge)

        /** 特别关注徽章；换布局时同样为 null，语义同 [badge]。 */
        val specialBadge: TextView? = itemView.findViewById(R.id.specialBadge)

        /** 「回关」按钮；只有 cell_user_list 有它，子类换布局（cell_up_list）时为 null。 */
        val followBackBtn: MaterialButton? = itemView.findViewById(R.id.followBackBtn)

        // 缓存上次解析的颜色值和原始字符串，避免重复调用 Color.parseColor
        private var cachedColorString: String? = null
        private var cachedColor: Int = ColorScheme.TEXT_PRIMARY

        fun getCachedColor(colorString: String?): Int {
            // 非大会员昵称走主题正文色（原写死纯白，在暖白 / 冷白主题里都显得突兀）
            if (colorString.isNullOrEmpty()) {
                return ColorScheme.TEXT_PRIMARY
            }
            if (colorString == cachedColorString) {
                return cachedColor
            }
            cachedColorString = colorString
            cachedColor = try {
                Color.parseColor(colorString)
            } catch (e: IllegalArgumentException) {
                ColorScheme.TEXT_PRIMARY
            }
            return cachedColor
        }

        init {
            // 金色跟着亮/暗模式走（亮色模式用更深的金），布局里的 @color/gold 只是兜底
            specialBadge?.setTextColor(ColorScheme.getGold(itemView.context))
            // 点击事件只在创建时设置一次，避免 onBindViewHolder 中重复创建 lambda
            itemView.setOnClickListener {
                val position = bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) return@setOnClickListener
                val user = userList.getOrNull(position) ?: return@setOnClickListener
                if (user.mid != -1L) {
                    BiliTerminal.jumpToUser(context, user.mid)
                }
            }
            // 「回关」/ 「解除」按钮：位置现取现用（列表在请求返回前可能被翻页/刷新换过内容）
            followBackBtn?.setOnClickListener {
                val position = bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) return@setOnClickListener
                val user = userList.getOrNull(position) ?: return@setOnClickListener
                if (rowAction != null && !rowActionLabel.isNullOrEmpty()) {
                    rowAction.invoke(user)
                } else if (!user.followed) {
                    followBack?.invoke(user)
                }
            }
        }
    }
}
