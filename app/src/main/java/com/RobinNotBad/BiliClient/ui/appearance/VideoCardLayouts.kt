package com.RobinNotBad.BiliClient.ui.appearance

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.RobinNotBad.BiliClient.R

/**
 * 视频卡片布局的唯一出口（反馈 #481）。
 *
 * <p>列表条目的布局在 `onCreateViewHolder` 里 inflate，一处写死 `R.layout.cell_video_list` 就意味着
 * 换样式必须改遍所有调用点；集中到这里之后，「视频卡片样式」设置只需 [CardStyle] 一个判据。
 *
 * <p>**两个布局的 id 必须完全一致**（`cardView` / `img_cover` / `text_title` / `text_viewcount` /
 * `text_upname` / `text_duration` / `extra_text`）：`adapter/video/VideoCardHolder` 按 id findViewById，
 * 而那些 id 是跨包事实协议（见 `docs/architecture-map.md` 第 7 节），换布局不许换 id。
 */
object VideoCardLayouts {
    /**
     * 按当前设置 inflate 一张视频卡片。
     *
     * @param attachToRoot 为 true 时返回的 View **已经挂在** parent 上（投稿页预览就是这种用法），
     *                     此时 [VideoCardHolder] 应拿返回的 View 本身；为 false 时返回游离的条目视图。
     */
    fun inflateCard(inflater: LayoutInflater, parent: ViewGroup?, attachToRoot: Boolean = false): View {
        val layoutRes = if (CardStyle.isBig()) R.layout.cell_video_big else R.layout.cell_video_list
        return inflater.inflate(layoutRes, parent, attachToRoot)
    }
}
