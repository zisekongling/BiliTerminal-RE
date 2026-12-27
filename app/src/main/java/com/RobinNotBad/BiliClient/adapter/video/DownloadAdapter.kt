package com.RobinNotBad.BiliClient.adapter.video

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.StandardTypography
import com.RobinNotBad.BiliClient.listener.OnItemClickListener
import com.RobinNotBad.BiliClient.listener.OnItemLongClickListener
import com.RobinNotBad.BiliClient.model.DownloadSection
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.service.formatDownloadSpeed
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.SelectionStyle
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import java.util.Locale

class DownloadAdapter(
    var context: Context,
    var downloadList: ArrayList<DownloadSection>
) : SelectionAdapter<DownloadAdapter.DownloadHolder>() {

    var longClickListener: OnItemLongClickListener? = null
    var clickListener: OnItemClickListener? = null
    /** 已勾选的下载任务 id，页面持有同一个集合引用。 */
    var selectedIds: MutableSet<Long> = HashSet()

    /**
     * 多选态的样式靠 [DownloadHolder.applySelection] 直接改标题文字（主色 + 加粗），
     * 勾选切换走 `notifyItemChanged(position)`。默认交叉淡入动画会让新旧两句标题叠着淡入淡出，
     * 手表屏小、条目又高，看上去就是拖影。关掉内容变化动画，让样式当帧生效。
     */
    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    fun setOnLongClickListener(listener: OnItemLongClickListener) {
        this.longClickListener = listener
    }

    fun setOnClickListener(listener: OnItemClickListener) {
        this.clickListener = listener
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DownloadHolder {
        val view = LayoutInflater.from(this.context).inflate(R.layout.cell_video_local, parent, false)
        StandardTypography.applyRole(view.findViewById(R.id.text_title), R.attr.reBiliTextSizeCardTitle)
        return DownloadHolder(view)
    }

    override fun onBindViewHolder(holder: DownloadHolder, position: Int) {
        if (downloadList.isEmpty()) {
            holder.show(null, context)
            // 复用到的 holder 可能停在多选态（标题主色已由 show(null) 复位），整卡透明度也显式复位
            holder.itemView.alpha = 1f
            holder.showProgress(null, -1f, false)
            holder.itemView.setOnClickListener(null)
            holder.itemView.setOnLongClickListener(null)
            return
        }

        val section = downloadList[position]
        holder.show(section, context)
        holder.applySelection(selectionMode, selectedIds.contains(section.id))

        // 通过进度映射表判断是否在下载中（比 DB 状态更实时）
        val progressInfo = DownloadService.getDownloadProgress(section.id)
        val isDownloading = progressInfo != null

        // 每项显示**自己**的速度（DownloadProgressInfo.speedBps 由该任务自己的采样器给出，
        // 采样器喂的是这条任务的累计字节），不再所有行共用一份全局速度
        val speedBps = progressInfo?.speedBps ?: 0L
        if (isDownloading && speedBps > 0) {
            holder.speed.visibility = View.VISIBLE
            holder.speed.text = formatDownloadSpeed(speedBps)
        } else {
            holder.speed.visibility = View.GONE
        }

        // 显示每项进度条
        if (isDownloading) {
            holder.showProgress(progressInfo!!.state, section.planProgress(progressInfo.progress), true)
        } else {
            holder.showProgress(null, -1f, false)
        }

        holder.itemView.setOnClickListener {
            clickListener?.onItemClick(position)
        }

        holder.itemView.setOnLongClickListener {
            // 多选态长按起手拖动连选（26.12.11）；没装拖动连选时才回落到原来的一次切换
            handleLongPress(position) {
                longClickListener?.onItemLongClick(position)
            }
            true
        }
    }

    /** 占位行（列表为空时那一行）不参与拖动连选。 */
    override fun isSelectableRow(position: Int): Boolean = downloadList.getOrNull(position) != null

    override fun isRowSelected(position: Int): Boolean {
        val section = downloadList.getOrNull(position) ?: return false
        return selectedIds.contains(section.id)
    }

    override fun getItemCount(): Int {
        return if (downloadList.isNotEmpty()) downloadList.size else 1
    }

    class DownloadHolder(@androidx.annotation.NonNull itemView: View) : RecyclerView.ViewHolder(itemView) {
        val title: TextView = itemView.findViewById(R.id.text_title)
        val extra: TextView = itemView.findViewById(R.id.text_extra)
        val cover: ImageView = itemView.findViewById(R.id.img_cover)
        val progress: View = itemView.findViewById(R.id.progress)
        val speed: TextView = itemView.findViewById(R.id.text_speed)

        fun show(section: DownloadSection?, context: Context) {
            if (section == null) {
                title.text = UiText.of("没有下载中的项")
                // 复用到的 holder 可能停在多选态，占位行要把标题色也复位
                title.setTextColor(SelectionStyle.normalColorOf(title))
                extra.text = UiText.of("点击下面继续下载喵？")
                cover.setImageDrawable(GlideUtil.placeholderDrawable(cover.context, R.mipmap.placeholder))
                speed.visibility = View.GONE
                return
            }
            title.text = section.name_short

            // 优先用进度映射表的状态，其次用 DB 状态
            val progressInfo = DownloadService.getDownloadProgress(section.id)
            val displayState = progressInfo?.state ?: section.state

            when (displayState) {
                "preparing" -> extra.text = section.downloadState
                "error" -> {
                    // 失败要说清原因（反馈 #87/#90）：HTTP 403 / 第 2/3 段下载失败 / 拼接校验不过，
                    // 只显示一句「下载出错」用户既不知道能不能重试、也报不出有效信息。
                    // 原因由 DownloadService 落库到 download.fail_reason，这里只负责显示。
                    val reason = section.failReason
                    extra.text = if (reason.isEmpty()) UiText.of("下载出错")
                    else context.getString(R.string.text_download_fail_prefix, reason)
                }
                "none" -> extra.text = UiText.of("等待下载")
                "paused" -> extra.text = UiText.of("已暂停（点击恢复）")
                "downloading" -> if (DownloadService.started)
                    extra.text = UiText.of("下载中（点击暂停）")
                else
                    extra.text = UiText.of("下载中断")
                else -> extra.text = if (progressInfo != null) displayState else "等待中"
            }

            if (section.url_cover.isNotEmpty())
                GlideUtil.with(cover).asDrawable().load(section.url_cover)
                    .transition(GlideUtil.getTransitionOptions())
                    .apply(GlideUtil.withPlaceholder(cover.context, R.mipmap.placeholder))
                    .format(DecodeFormat.PREFER_RGB_565)
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .apply(
                        RequestOptions()
                            .transform(CenterCrop(), RoundedCorners(ToolsUtil.dp2px(5f)))
                            .override(320, 180)
                    )
                    .into(cover)
        }

        /** 画多选态，口径统一在 [SelectionStyle]（理由见那边注释）。 */
        fun applySelection(selectionMode: Boolean, selected: Boolean) {
            SelectionStyle.apply(this, title, selectionMode, selected)
        }

        @SuppressLint("SetTextI18n")
        fun showProgress(state: String?, percent: Float, isDownloading: Boolean) {
            if (!isDownloading || state == null || percent == -1f) {
                progress.visibility = View.GONE
                // 不隐藏 extra，让 show() 控制文本
                return
            }
            progress.visibility = View.VISIBLE
            extra.visibility = View.VISIBLE
            extra.text = state + "：" + String.format(Locale.CHINA, "%.1f", percent * 100) + "%"
            val width = itemView.measuredWidth
            if (width > 0) {
                val layoutParams = progress.layoutParams
                layoutParams.width = (width * percent).toInt()
                progress.layoutParams = layoutParams
            } else {
                progress.post {
                    val measuredWidth = itemView.measuredWidth
                    if (measuredWidth > 0) {
                        val layoutParams = progress.layoutParams
                        layoutParams.width = (measuredWidth * percent).toInt()
                        progress.layoutParams = layoutParams
                    }
                }
            }
        }
    }
}
