package com.RobinNotBad.BiliClient.adapter.video

import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.series.SeriesInfoActivity
import com.RobinNotBad.BiliClient.model.Series
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.UiText

class SeriesCardAdapter(
    val context: Context,
    // 26.10.04 批次 3（B5）：类型由 List 改为 MutableList —— 翻页时要往同一个列表里追加，
    // 否则 notifyItemRangeInserted 报出的数量与 getItemCount() 对不上。
    val seasonList: MutableList<Series>
) : RecyclerView.Adapter<VideoCardHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VideoCardHolder {
        val view = VideoCardLayouts.inflateCard(LayoutInflater.from(this.context), parent)
        return VideoCardHolder(view)
    }

    override fun onBindViewHolder(holder: VideoCardHolder, position: Int) {
        if (position < 0 || position >= seasonList.size)
            return
        val series = seasonList[position]

        // 反馈 #1015：series.total 是合集内的视频个数（接口 meta.total），
        // seasons_series_list 的 meta 里根本没有合集级播放量字段。原先直接把它塞给
        // VideoCard 构造器的第 3 个参数 view（播放量），于是 ▷ 图标旁显示的是 ▷2、▷8
        // 这类视频数，用户当成"看不到具体播放量"。改为：播放量位传空串（showVideoCard
        // 对空 view 会整行隐藏），视频数并入副标题行——「共N个视频 · 简介」。
        val countText = UiText.fmt("共%1\$s个视频", series.total)
        val intro = series.intro?.takeIf { it.isNotBlank() }
        val subtitle = if (intro != null) UiText.fmt("%1\$s · %2\$s", countText, intro) else countText
        val videoCard = VideoCard(series.title, subtitle, "", series.cover, 0, "", "series")
        holder.showVideoCard(videoCard, context)

        holder.itemView.setOnClickListener {
            val intent = Intent(context, SeriesInfoActivity::class.java)
            intent.putExtra("type", series.type)
            intent.putExtra("mid", series.mid)
            intent.putExtra("sid", series.id)
            intent.putExtra("name", series.title)
            // 详情页头部的封面/简介/总数此前恒为空：这三个字段在列表数据里本来就有，
            // 只是没传过去，导致详情页永远显示占位图、"这里没有简介哦"、"共"。
            intent.putExtra("cover", series.cover)
            intent.putExtra("intro", series.intro)
            intent.putExtra("total", series.total)
            context.startActivity(intent)
        }
    }

    override fun getItemCount(): Int {
        return seasonList.size
    }
}