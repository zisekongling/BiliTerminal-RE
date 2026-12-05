package com.RobinNotBad.BiliClient.adapter.video

import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.util.view.SelectionStyle

/**
 * 多选列表的公共基类（26.12.05 抽出来）。
 *
 * 谁在用：收藏夹视频列表 [VideoCardAdapter]、下载列表 [DownloadAdapter]、缓存列表
 * [CacheListAdapter]、缓存文件夹页 [LocalFolderAdapter]。它们原先各自写一份 `selectionMode`
 * 字段与「主色 + 加粗」的绘制，现在只留 [SelectionStyle] 一处实现。
 *
 * 约定：**勾中哪些条目由页面持有**（`selectedAids` / `selectedIds` / `selectedVideoTitles`
 * 这类集合），适配器只在绑定时按集合画样式，不在内部维护勾选状态——删除、刷新、重排之后
 * 集合仍然对得上，也不会出现页面与列表两份真相。
 *
 * 两个入口：整行（顺便清压暗）与只改文字。视觉口径与理由见 [SelectionStyle]。
 */
abstract class SelectionAdapter<VH : RecyclerView.ViewHolder> : RecyclerView.Adapter<VH>() {

    /**
     * 多选模式开关。
     *
     * 打开后条目点击 / 长按改由页面处理成勾选切换，列表这边只负责按选中集合画样式；
     * 关掉即恢复正常点击。
     */
    var selectionMode: Boolean = false

    /** 画一行的选中态（含整行透明度兜底），适用于整卡式条目。 */
    protected fun applySelection(holder: RecyclerView.ViewHolder, label: TextView, selected: Boolean) {
        SelectionStyle.apply(holder, label, selectionMode, selected)
    }

    /** 只改文字的选中态，不碰整行透明度。 */
    protected fun applySelection(label: TextView, selected: Boolean) {
        SelectionStyle.apply(label, selectionMode, selected)
    }
}
