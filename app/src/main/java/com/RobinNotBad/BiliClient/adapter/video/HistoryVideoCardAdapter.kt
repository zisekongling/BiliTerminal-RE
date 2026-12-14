package com.RobinNotBad.BiliClient.adapter.video

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.TimeUtil
import java.util.Locale

class HistoryVideoCardAdapter(
    private val context: Context,
    private val videoCardList: List<VideoCard>
) : RecyclerView.Adapter<VideoCardHolder>() {

    private var videoList: List<VideoCard> = videoCardList
    private var onLongClickListener: ((Int) -> Unit)? = null

    init {
        setHasStableIds(true)
    }

    fun setOnLongClickListener(listener: (Int) -> Unit) {
        onLongClickListener = listener
    }

    override fun getItemViewType(position: Int): Int = 0

    override fun getItemId(position: Int): Long {
        val item = videoList[position]
        return if (item.aid != 0L) item.aid else item.bvid.hashCode().toLong()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VideoCardHolder {
        val view = VideoCardLayouts.inflateCard(LayoutInflater.from(context), parent)
        return VideoCardHolder(view)
    }

    override fun onBindViewHolder(holder: VideoCardHolder, position: Int) {
        val videoCard = videoList[position]
        holder.showVideoCard(videoCard, context)
        holder.bindClick(videoCard, context, position, object : View.OnLongClickListener {
            override fun onLongClick(v: View): Boolean {
                // 与 VideoCardAdapter 一致：页面显式注册的长按（历史记录的「长按两次删除」）
                // 优先于「长按快捷操作」，没有自定义长按的列表才回落到操作菜单
                if (onLongClickListener != null) {
                    onLongClickListener!!.invoke(position)
                } else if (VideoCardMenu.availableFor(videoCard)) {
                    VideoCardMenu.show(context, videoCard)
                }
                return true
            }
        })
        // 右下角三点（26.12.10，「还原B站」布局才有）：与长按弹同一个菜单。
        // 本页长按是「两次确认删除」，三点仍然给操作菜单——「更多操作」是显式入口。
        holder.bindMoreButton(VideoCardMenu.availableFor(videoCard)) {
            VideoCardMenu.show(context, videoCard)
        }

        // 在进度文字后追加观看时间
        if (videoCard.viewAt > 0) {
            val timeStr = TimeUtil.formatTime(videoCard.viewAt * 1000, Locale.CHINESE)
            holder.viewCount.text = "${videoCard.view}  $timeStr"
        }

    }

    override fun getItemCount(): Int = videoList.size

    fun updateList(newList: List<VideoCard>) {
        videoList = newList
        notifyDataSetChanged()
    }
}
