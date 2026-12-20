package com.RobinNotBad.BiliClient.adapter.dynamic

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResultLauncher
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.ListChooseActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicTopicActivity
import com.RobinNotBad.BiliClient.activity.dynamic.send.SendDynamicActivity
import com.RobinNotBad.BiliClient.activity.live.FollowLiveActivity
import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.model.Dynamic
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.google.android.material.button.MaterialButton

class DynamicAdapter(
    private val context: Context,
    private val dynamicList: List<Dynamic>,
    private val recyclerView: RecyclerView,
    var recentUpList: List<DynamicApi.UpInfo>?
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val dynamicActivity: DynamicActivity = context as DynamicActivity
    private val writeDynamicLauncher: ActivityResultLauncher<Intent> = dynamicActivity.writeDynamicLauncher

    private fun showRecentUp(): Boolean {
        return SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.RECENT_UP_DISPLAY_ENABLE, true)
                && recentUpList != null && !recentUpList!!.isEmpty()
    }

    /** 当前 adapter 是否真的带着「最近更新的 UP 主」这一项；分页通知的偏移必须与它一致。 */
    fun hasRecentUp(): Boolean = showRecentUp()

    override fun getItemViewType(position: Int): Int {
        if (position == 0) {
            return 0
        } else if (position == 1 && showRecentUp()) {
            return 2
        } else {
            return 1
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            val view = LayoutInflater.from(this.context).inflate(R.layout.cell_dynamic_action, parent, false)
            return WriteDynamic(view)
        } else if (viewType == 2) {
            val view = LayoutInflater.from(this.context).inflate(R.layout.cell_recent_up_list, parent, false)
            return RecentUpListHolder(view)
        } else {
            return DynamicHolder(
                LayoutInflater.from(this.context).inflate(R.layout.cell_dynamic, parent, false),
                dynamicActivity, false
            )
        }
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is WriteDynamic) {
            val writeDynamic = holder
            writeDynamic.write_dynamic.setOnClickListener {
                val intent = Intent()
                intent.setClass(context, SendDynamicActivity::class.java)
                writeDynamicLauncher.launch(intent)
            }
            writeDynamic.type.setOnClickListener {
                // 显示文案与筛选类型的取值分开传：取值是稳定 key，列表项文案可以随便迁移/本地化，
                // 以前只在传输时把首项包了 UiText，页面上却按显示串反查取值，两边一旦不同步就选不中
                dynamicActivity.selectTypeLauncher
                    .launch(
                        Intent().setClass(context, ListChooseActivity::class.java)
                            .putExtra("title", UiText.of("选择类型"))
                            .putExtra("items", java.util.ArrayList(listOf(UiText.of("全部"), UiText.of("视频投稿"), UiText.of("追番"), UiText.of("专栏"))))
                            .putExtra("values", java.util.ArrayList(listOf("all", "video", "pgc", "article")))
                    )
            }
            writeDynamic.live.setOnClickListener {
                val intent = Intent(context, FollowLiveActivity::class.java)
                context.startActivity(intent)
            }
            writeDynamic.topic.setOnClickListener {
                context.startActivity(Intent(context, DynamicTopicActivity::class.java))
            }
        } else if (holder is RecentUpListHolder) {
            val recentUpListHolder = holder
            if (recentUpListHolder.recentUpAdapter == null) {
                val layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                layoutManager.recycleChildrenOnDetach = true
                recentUpListHolder.recentUpRecyclerView.layoutManager = layoutManager
                recentUpListHolder.recentUpRecyclerView.setItemViewCacheSize(8)
                recentUpListHolder.recentUpAdapter = RecentUpAdapter(context, recentUpList!!)
                recentUpListHolder.recentUpRecyclerView.adapter = recentUpListHolder.recentUpAdapter
            } else if (recentUpListHolder.recentUpAdapter!!.upList !== recentUpList) {
                recentUpListHolder.recentUpAdapter!!.upList = recentUpList!!
                recentUpListHolder.recentUpAdapter!!.notifyDataSetChanged()
            }
        } else if (holder is DynamicHolder) {
            val realPosition = position - (if (showRecentUp()) 2 else 1)
            if (realPosition < 0 || realPosition >= dynamicList.size)
                return

            val dynamic = dynamicList[realPosition] ?: return

            val dynamicHolder = holder
            dynamicHolder.showDynamic(context, dynamic, true)

            if (dynamic.dynamic_forward != null) {
                val childCard = dynamicHolder.cell_dynamic_child
                if (dynamicHolder.childDynamicHolder == null) {
                    dynamicHolder.childDynamicHolder = DynamicHolder(childCard, dynamicActivity, true)
                }
                dynamicHolder.childDynamicHolder!!.showDynamic(context, dynamic.dynamic_forward!!, true)
                childCard.visibility = View.VISIBLE
            } else {
                dynamicHolder.cell_dynamic_child.visibility = View.GONE
            }

            // 通过 setManageAction 注入动作，而不是直接 setOnLongClickListener：
            // 后者会覆盖 DynamicHolder 内部的入口，「点击」和「长按」就会各走一条路。
            dynamicHolder.setManageAction(
                DynamicHolder.getManageAction(
                    dynamicActivity, dynamicList,
                    realPosition, this, showRecentUp()
                )
            )
            if (dynamic.canDelete || dynamic.canEdit)
                dynamicHolder.item_dynamic_delete!!.visibility = View.VISIBLE
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        // 复用前清掉「同 URL 跳过加载」的缓存，否则 recycled 的 holder 会残留上一个动态的头图/配图
        if (holder is DynamicHolder) {
            holder.clearImageCache()
        }
    }

    override fun getItemCount(): Int {
        val baseCount = if (dynamicList != null) dynamicList.size + 1 else 1
        return if (showRecentUp()) baseCount + 1 else baseCount
    }

    class WriteDynamic(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val write_dynamic: MaterialButton = itemView.findViewById(R.id.write_dynamic)
        val type: MaterialButton = itemView.findViewById(R.id.type)
        val live: MaterialButton = itemView.findViewById(R.id.live)
        val topic: MaterialButton = itemView.findViewById(R.id.topic)
    }

    class RecentUpListHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val recentUpRecyclerView: RecyclerView = itemView.findViewById(R.id.recentUpRecyclerView)
        var recentUpAdapter: RecentUpAdapter? = null
    }
}
