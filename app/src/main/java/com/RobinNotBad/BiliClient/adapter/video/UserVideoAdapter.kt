package com.RobinNotBad.BiliClient.adapter.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.video.series.UserSeriesActivity
import com.RobinNotBad.BiliClient.adapter.dynamic.DynamicHolder
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.appearance.VideoCardLayouts
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.view.LongPressDelay

class UserVideoAdapter(
    val context: Context,
    val mid: Long,
    val videoCardList: List<VideoCard>
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val inline = (context as? android.app.Activity)?.let { host ->
        InlineVideoSelection(host, this, videoCardList) { it - 1 }
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        inline?.exit()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 0) {
            val view = LayoutInflater.from(context).inflate(R.layout.cell_goto, parent, false)
            return object : RecyclerView.ViewHolder(view) {}
        } else {
            val view = VideoCardLayouts.inflateCard(LayoutInflater.from(this.context), parent)
            return VideoCardHolder(view)
        }
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (position == 0) {
            val textView = holder.itemView.findViewById<TextView>(R.id.text)
            textView.text = UiText.of("视频系列")
            holder.itemView.setOnClickListener {
                if (inline?.active == true) return@setOnClickListener
                val intent = Intent(context, UserSeriesActivity::class.java)
                intent.putExtra("mid", mid)
                context.startActivity(intent)
            }
        } else {
            val realPosition = position - 1
            if (realPosition < 0 || realPosition >= videoCardList.size)
                return
            val videoCardHolder = holder as VideoCardHolder
            val videoCard = videoCardList[realPosition]

            videoCardHolder.showVideoCard(videoCard, context)

            if (inline?.active == true) return inline.bind(videoCardHolder, videoCard)
            videoCardHolder.applySelection(false, false)
            val select = inline?.let { controller -> { controller.enter(holder.itemView, videoCard) } }
            LongPressDelay.attachLongPress(
                holder.itemView,
                onClick = { TerminalContext.getInstance().enterVideoDetailPage(context, videoCard.aid, videoCard.bvid) },
                onLongPress = {
                    holder.itemView.isPressed = false
                    if (VideoCardMenu.availableFor(videoCard)) VideoCardMenu.show(context, videoCard, onMultiSelect = select)
                }
            )
            // 右下角三点（26.12.10，「还原B站」布局才有）：与长按弹同一个菜单
            videoCardHolder.bindMoreButton(VideoCardMenu.availableFor(videoCard)) {
                VideoCardMenu.show(context, videoCard, onMultiSelect = select)
            }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is DynamicHolder)
            (holder as DynamicHolder).extraCard.removeAllViews()
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int {
        return if (videoCardList != null) videoCardList.size + 1 else 1
    }

    override fun getItemViewType(position: Int): Int {
        return if (position == 0) 0 else 1
    }
}
